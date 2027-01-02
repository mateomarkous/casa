package ar.mateo.casa

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cliente de la nube de Tuya usando el login por QR de la app Tuya / Smart Life
 * (el mismo acceso que usa Home Assistant). No necesita cuenta de desarrollador.
 */
object TuyaConst {
    const val CLIENT_ID = "HA_3y9q4ak7g4ephrvke"
    const val SCHEMA = "haauthorize"
    const val LOGIN_HOST = "https://apigw.iotbing.com"
}

val JsonFmt = Json { ignoreUnknownKeys = true; isLenient = true }

class TuyaException(val code: String, msg: String) : IOException(msg)

data class TokenInfo(
    val accessToken: String,
    val refreshToken: String,
    val expireAt: Long, // ms
    val uid: String,
)

private fun JsonElement?.s(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
private fun JsonObject.str(k: String): String? = this[k].s()
private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() ?: it.content.toLongOrNull() }

private fun httpRaw(method: String, url: String, body: String? = null, headers: Map<String, String> = emptyMap()): String {
    val c = URL(url).openConnection() as HttpURLConnection
    c.requestMethod = method
    c.connectTimeout = 15000
    c.readTimeout = 20000
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    if (body != null) {
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
    }
    val code = c.responseCode
    val stream = if (code in 200..299) c.inputStream else c.errorStream
    val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
    if (code !in 200..299) throw IOException("HTTP $code")
    return text
}

/** Paso 1 y 2 del login: pedir el QR y esperar a que se escanee. */
object TuyaLogin {
    /** Devuelve el contenido del QR (para dibujarlo) y el token para consultar el resultado. */
    fun requestQr(userCode: String): Pair<String, String> {
        val u = URLEncoder.encode(userCode.trim(), "UTF-8")
        val txt = httpRaw("POST", "${TuyaConst.LOGIN_HOST}/v1.0/m/life/home-assistant/qrcode/tokens?clientid=${TuyaConst.CLIENT_ID}&usercode=$u&schema=${TuyaConst.SCHEMA}", "")
        val o = JsonFmt.parseToJsonElement(txt).jsonObject
        if (o["success"].s() != "true") throw TuyaException(o.str("code") ?: "", o.str("msg") ?: "No se pudo generar el QR")
        val token = o["result"]!!.jsonObject.str("qrcode")!!
        return "tuyaSmart--qrLogin?token=$token" to token
    }

    /** null = todavía no se escaneó. */
    fun result(qrToken: String, userCode: String): Session? {
        val u = URLEncoder.encode(userCode.trim(), "UTF-8")
        val txt = httpRaw("GET", "${TuyaConst.LOGIN_HOST}/v1.0/m/life/home-assistant/qrcode/tokens/$qrToken?clientid=${TuyaConst.CLIENT_ID}&usercode=$u")
        val o = JsonFmt.parseToJsonElement(txt).jsonObject
        if (o["success"].s() != "true") return null
        val r = o["result"]!!.jsonObject
        val t = o.long("t") ?: System.currentTimeMillis()
        return Session(
            userCode = userCode.trim(),
            endpoint = r.str("endpoint")!!,
            terminalId = r.str("terminal_id") ?: "",
            token = TokenInfo(
                accessToken = r.str("access_token")!!,
                refreshToken = r.str("refresh_token")!!,
                expireAt = t + (r.long("expire_time") ?: 7200) * 1000,
                uid = r.str("uid") ?: "",
            ),
        )
    }
}

data class Session(val userCode: String, val endpoint: String, val terminalId: String, val token: TokenInfo)

class TuyaApi(private var session: Session, private val onToken: (Session) -> Unit) {
    private val rnd = SecureRandom()
    private val lock = Any()

    fun get(path: String, params: Map<String, Any?>? = null): JsonElement? = request("GET", path, params, null)
    fun post(path: String, body: JsonObject? = null): JsonElement? = request("POST", path, null, body)

    private fun refreshIfNeeded() {
        synchronized(lock) {
            if (session.token.expireAt - 60_000 > System.currentTimeMillis()) return
            val r = doRequest("GET", "/v1.0/m/token/" + session.token.refreshToken, null, null)?.jsonObject ?: return
            val t = lastT ?: System.currentTimeMillis()
            session = session.copy(
                token = TokenInfo(
                    accessToken = r.str("accessToken")!!,
                    refreshToken = r.str("refreshToken")!!,
                    expireAt = t + (r.long("expireTime") ?: 7200) * 1000,
                    uid = r.str("uid") ?: session.token.uid,
                )
            )
            onToken(session)
        }
    }

    private var lastT: Long? = null

    private fun request(method: String, path: String, params: Map<String, Any?>?, body: JsonObject?): JsonElement? {
        refreshIfNeeded()
        return doRequest(method, path, params, body)
    }

    private fun doRequest(method: String, path: String, params: Map<String, Any?>?, body: JsonObject?): JsonElement? {
        val rid = UUID.randomUUID().toString()
        val hashKey = md5Hex(rid + session.token.refreshToken)
        val secret = hmacSha256Hex(rid.toByteArray(), hashKey.toByteArray()).substring(0, 16)

        var queryEnc = ""
        var url = session.endpoint + path
        if (!params.isNullOrEmpty()) {
            val json = JsonObject(params.mapValues { (_, v) -> toJson(v) }).toString()
            queryEnc = encrypt(json, secret)
            url += "?encdata=" + URLEncoder.encode(queryEnc, "UTF-8")
        }
        var bodyStr: String? = null
        var bodyEnc = ""
        if (body != null && body.isNotEmpty()) {
            bodyEnc = encrypt(body.toString(), secret)
            bodyStr = JsonObject(mapOf("encdata" to JsonPrimitive(bodyEnc))).toString()
        }
        val t = System.currentTimeMillis().toString()
        val headers = linkedMapOf(
            "X-appKey" to TuyaConst.CLIENT_ID,
            "X-requestId" to rid,
            "X-sid" to "",
            "X-time" to t,
        )
        if (session.token.accessToken.isNotEmpty()) headers["X-token"] = session.token.accessToken
        val signStr = listOf("X-appKey", "X-requestId", "X-sid", "X-time", "X-token")
            .mapNotNull { k -> headers[k]?.takeIf { it.isNotEmpty() }?.let { "$k=$it" } }
            .joinToString("||") + queryEnc + bodyEnc
        headers["X-sign"] = hmacSha256Hex(hashKey.toByteArray(), signStr.toByteArray())

        val txt = httpRaw(method, url, bodyStr ?: if (method == "POST") "" else null, headers)
        val o = JsonFmt.parseToJsonElement(txt).jsonObject
        lastT = o.long("t")
        if (o["success"].s() != "true") throw TuyaException(o.str("code") ?: "", o.str("msg") ?: "Error de Tuya")
        val res = o["result"] ?: return null
        val enc = res.s() ?: return res
        val plain = decrypt(enc, secret)
        return try { JsonFmt.parseToJsonElement(plain) } catch (_: Exception) { JsonPrimitive(plain) }
    }

    private fun nonce(): String {
        val chars = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
        return (1..12).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    private fun encrypt(plain: String, secret: String): String {
        val n = nonce().toByteArray()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret.toByteArray(), "AES"), GCMParameterSpec(128, n))
        val ct = c.doFinal(plain.toByteArray())
        val b64 = java.util.Base64.getEncoder()
        return b64.encodeToString(n) + b64.encodeToString(ct)
    }

    private fun decrypt(data: String, secret: String): String {
        val raw = java.util.Base64.getDecoder().decode(data)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret.toByteArray(), "AES"), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12))
    }

    // ---------- Endpoints ----------

    fun homes(): List<Home> = get("/v1.0/m/life/users/homes")?.jsonArray?.map {
        val o = it.jsonObject
        Home(o.str("ownerId") ?: o.str("homeId") ?: "", o.str("name") ?: "Casa")
    } ?: emptyList()

    fun devices(homeId: String): List<Device> =
        get("/v1.0/m/life/ha/home/devices", mapOf("homeId" to homeId))?.jsonArray?.map { parseDevice(it.jsonObject, homeId) } ?: emptyList()

    fun devicesById(ids: List<String>, homeOf: (String) -> String): List<Device> =
        get("/v1.0/m/life/ha/devices/detail", mapOf("devIds" to ids.joinToString(",")))?.jsonArray
            ?.map { val o = it.jsonObject; parseDevice(o, homeOf(o.str("id") ?: "")) } ?: emptyList()

    fun specs(deviceId: String): Pair<Map<String, Spec>, Map<String, Spec>> {
        val r = get("/v1.1/m/life/$deviceId/specifications")?.jsonObject ?: return emptyMap<String, Spec>() to emptyMap()
        fun parse(k: String) = (r[k] as? JsonArray)?.associate {
            val o = it.jsonObject
            val code = o.str("code") ?: ""
            code to Spec(code, o.str("type") ?: "", o.str("values") ?: "{}", o.str("name"))
        } ?: emptyMap()
        return parse("functions") to parse("status")
    }

    fun room(deviceId: String): String? = try {
        get("/v1.0/m/thing/ha/$deviceId/room")?.let { (it as? JsonObject)?.str("name") }
    } catch (_: Exception) { null }

    fun scenes(homeId: String): List<Scene> = get("/v1.0/m/scene/ha/home/scenes", mapOf("homeId" to homeId))?.jsonArray?.map {
        val o = it.jsonObject
        Scene(o.str("scene_id") ?: o.str("id") ?: "", o.str("name") ?: "Escena", homeId, o.str("enabled") != "false")
    } ?: emptyList()

    fun triggerScene(homeId: String, sceneId: String) {
        post("/v1.0/m/scene/ha/trigger", JsonObject(mapOf("homeId" to JsonPrimitive(homeId), "sceneId" to JsonPrimitive(sceneId))))
    }

    /** Manda una orden y la anota en el registro (aceptada o no). */
    fun send(deviceId: String, commands: List<Pair<String, Any?>>) {
        try { mandar(deviceId, commands) } catch (e: Exception) { Registro.orden(deviceId, commands, e); throw e }
        Registro.orden(deviceId, commands, null)
    }

    private fun mandar(deviceId: String, commands: List<Pair<String, Any?>>) {
        val arr = JsonArray(commands.map { (c, v) -> JsonObject(mapOf("code" to JsonPrimitive(c), "value" to toJson(v))) })
        try { post("/v1.1/m/thing/$deviceId/commands", JsonObject(mapOf("commands" to arr))) }
        catch (e: TuyaException) {
            // Valores que la app Tuya usa pero la nube no declara: probamos por propiedades.
            val props = JsonObject(commands.associate { (c, v) -> c to toJson(v) }).toString()
            try { post("/v2.0/m/thing/$deviceId/shadow/properties/issue", JsonObject(mapOf("properties" to JsonPrimitive(props)))) }
            catch (_: Exception) { throw e }
        }
    }

    private fun parseDevice(o: JsonObject, homeId: String): Device {
        val status = linkedMapOf<String, JsonElement>()
        (o["status"] as? JsonArray)?.forEach { st ->
            val so = st.jsonObject
            val code = so.str("code")
            if (code != null) status[code] = so["value"] ?: JsonNull
        }
        return Device(
            id = o.str("id") ?: "",
            name = o.str("name") ?: "Dispositivo",
            category = o.str("category") ?: "",
            productName = o.str("product_name") ?: "",
            icon = o.str("icon"),
            online = o.str("online") == "true",
            homeId = homeId,
            status = status,
        )
    }

    companion object {
        fun toJson(v: Any?): JsonElement = when (v) {
            null -> JsonNull
            is JsonElement -> v
            is Boolean -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        }
        fun md5Hex(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        fun hmacSha256Hex(key: ByteArray, msg: ByteArray): String {
            val m = Mac.getInstance("HmacSHA256"); m.init(SecretKeySpec(key, "HmacSHA256"))
            return m.doFinal(msg).joinToString("") { "%02x".format(it) }
        }
    }
}

// ---------- Modelos ----------

data class Home(val id: String, val name: String)
data class Scene(val id: String, val name: String, val homeId: String, val enabled: Boolean, val account: Int = 0)

/** Una función/estado de un equipo. values es JSON: {"range":[...]} o {"min":..,"max":..,"step":..,"scale":..,"unit":..} */
data class Spec(val code: String, val type: String, val values: String, val name: String?) {
    private val v: JsonObject? by lazy { try { JsonFmt.parseToJsonElement(values) as? JsonObject } catch (_: Exception) { null } }
    val range: List<String> get() = (v?.get("range") as? JsonArray)?.mapNotNull { it.s() } ?: emptyList()
    val min: Long get() = v?.long("min") ?: 0
    val max: Long get() = v?.long("max") ?: 100
    val step: Long get() = (v?.long("step") ?: 1).coerceAtLeast(1)
    val scale: Int get() = (v?.long("scale") ?: 0).toInt()
    val unit: String get() = v?.str("unit") ?: ""
}

data class Device(
    val id: String,
    val name: String,
    val category: String,
    val productName: String,
    val icon: String?,
    val online: Boolean,
    val homeId: String,
    val status: Map<String, JsonElement>,
    val functions: Map<String, Spec> = emptyMap(),
    val statusSpecs: Map<String, Spec> = emptyMap(),
    val room: String? = null,
    val account: Int = 0,
) {
    fun bool(code: String): Boolean? = (status[code] as? JsonPrimitive)?.booleanOrNull
    fun num(code: String): Long? = (status[code] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    fun str(code: String): String? = status[code].s()
    fun can(code: String) = functions.containsKey(code)
}
