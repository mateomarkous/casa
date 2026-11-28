package ar.mateo.casa

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.Executors

/** Guarda la sesión de Tuya en el celular (nunca sale del teléfono). */
object Store {
    private lateinit var p: SharedPreferences
    fun init(ctx: Context) { if (!::p.isInitialized) p = ctx.applicationContext.getSharedPreferences("casa", Context.MODE_PRIVATE) }

    fun session(): Session? {
        val ep = p.getString("endpoint", null) ?: return null
        return Session(
            userCode = p.getString("userCode", "")!!,
            endpoint = ep,
            terminalId = p.getString("terminal", "")!!,
            token = TokenInfo(
                p.getString("access", "")!!, p.getString("refresh", "")!!,
                p.getLong("expire", 0), p.getString("uid", "")!!,
            ),
        )
    }

    fun saveSession(s: Session) {
        p.edit()
            .putString("userCode", s.userCode).putString("endpoint", s.endpoint).putString("terminal", s.terminalId)
            .putString("access", s.token.accessToken).putString("refresh", s.token.refreshToken)
            .putLong("expire", s.token.expireAt).putString("uid", s.token.uid)
            .apply()
    }

    fun clearSession() { p.edit().remove("endpoint").remove("access").remove("refresh").apply() }

    var lastUserCode: String
        get() = p.getString("userCode", "") ?: ""
        set(v) { p.edit().putString("userCode", v).apply() }

    fun getString(k: String): String? = p.getString(k, null)
    fun putString(k: String, v: String) { p.edit().putString(k, v).apply() }
}

/** Estado de la app compartido por todas las pantallas. */
object Casa {
    private val io = Executors.newFixedThreadPool(4)
    private var api: TuyaApi? = null

    val loggedIn = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val homes = mutableStateListOf<Home>()
    val devices = mutableStateMapOf<String, Device>()
    val order = mutableStateListOf<String>()
    val scenes = mutableStateListOf<Scene>()
    val busy = mutableStateMapOf<String, Boolean>()

    fun init(ctx: Context) {
        Store.init(ctx)
        Schedules.init(ctx)
        val s = Store.session()
        if (s != null && api == null) { api = TuyaApi(s) { Store.saveSession(it) }; loggedIn.value = true }
    }

    /** Para usar fuera de la UI (horarios). */
    fun apiOrNull(ctx: Context): TuyaApi? {
        Store.init(ctx)
        api?.let { return it }
        val s = Store.session() ?: return null
        return TuyaApi(s) { Store.saveSession(it) }.also { api = it }
    }

    fun onLogin(s: Session) {
        Store.saveSession(s)
        api = TuyaApi(s) { Store.saveSession(it) }
        loggedIn.value = true
        refresh(full = true)
    }

    fun logout() {
        Store.clearSession(); api = null; loggedIn.value = false
        devices.clear(); order.clear(); homes.clear(); scenes.clear()
    }

    private fun ui(block: () -> Unit) = android.os.Handler(android.os.Looper.getMainLooper()).post(block)

    fun refresh(full: Boolean = false) {
        val a = api ?: return
        if (full) loading.value = true
        io.execute {
            try {
                val hs = a.homes()
                val list = mutableListOf<Device>()
                val sc = mutableListOf<Scene>()
                for (h in hs) {
                    for (d in a.devices(h.id)) {
                        val old = devices[d.id]
                        val withSpecs = if (old != null && old.functions.isNotEmpty() && !full) {
                            d.copy(functions = old.functions, statusSpecs = old.statusSpecs, room = old.room)
                        } else {
                            val (f, st) = try { a.specs(d.id) } catch (_: Exception) { emptyMap<String, Spec>() to emptyMap() }
                            d.copy(functions = f, statusSpecs = st, room = a.room(d.id) ?: old?.room)
                        }
                        list += withSpecs
                    }
                    if (full || scenes.isEmpty()) sc += try { a.scenes(h.id) } catch (_: Exception) { emptyList() }
                }
                ui {
                    homes.clear(); homes.addAll(hs)
                    list.forEach { if (busy[it.id] != true) devices[it.id] = it }
                    val ids = list.map { it.id }
                    devices.keys.filter { it !in ids }.forEach { devices.remove(it) }
                    order.clear(); order.addAll(list.sortedWith(compareBy({ it.room ?: "~" }, { it.name })).map { it.id })
                    if (full || scenes.isEmpty()) { scenes.clear(); scenes.addAll(sc) }
                    error.value = null
                    loading.value = false
                }
            } catch (e: Exception) {
                ui {
                    loading.value = false
                    error.value = friendly(e)
                    if (e is TuyaException && (e.code == "1010" || e.code == "1004" || e.msg().contains("token", true))) logout()
                }
            }
        }
    }

    private fun Exception.msg() = message ?: ""

    fun friendly(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "Sin internet"
        is java.net.SocketTimeoutException -> "Tuya no responde, probá de nuevo"
        is TuyaException -> e.message ?: "Error de Tuya"
        else -> e.message ?: "Algo falló"
    }

    /** Manda una orden y actualiza la pantalla al instante (sin esperar a Tuya). */
    fun send(deviceId: String, vararg cmds: Pair<String, Any?>) {
        val a = api ?: return
        devices[deviceId]?.let { d ->
            val st = d.status.toMutableMap()
            cmds.forEach { (c, v) -> st[c] = TuyaApi.toJson(v) }
            devices[deviceId] = d.copy(status = st)
        }
        busy[deviceId] = true
        io.execute {
            try { a.send(deviceId, cmds.toList()); ui { error.value = null } }
            catch (e: Exception) { ui { error.value = "No se pudo: " + friendly(e) } }
            finally {
                Thread.sleep(1500)
                ui { busy.remove(deviceId) }
                refreshOne(deviceId)
            }
        }
    }

    fun refreshOne(deviceId: String) {
        val a = api ?: return
        io.execute {
            try {
                val old = devices[deviceId] ?: return@execute
                val d = a.devicesById(listOf(deviceId)) { old.homeId }.firstOrNull() ?: return@execute
                ui { if (busy[deviceId] != true) devices[deviceId] = d.copy(functions = old.functions, statusSpecs = old.statusSpecs, room = old.room) }
            } catch (_: Exception) {}
        }
    }

    fun runScene(s: Scene, done: (String?) -> Unit) {
        val a = api ?: return
        io.execute {
            val r = try { a.triggerScene(s.homeId, s.id); null } catch (e: Exception) { friendly(e) }
            ui { done(r) }
        }
    }

    /** Resumen técnico (sin claves ni tokens) para mejorar la app. */
    fun diagnostic(): String {
        val arr = devices.values.map { d ->
            JsonObject(mapOf(
                "name" to JsonPrimitive(d.name),
                "category" to JsonPrimitive(d.category),
                "product" to JsonPrimitive(d.productName),
                "room" to JsonPrimitive(d.room ?: ""),
                "status" to JsonObject(d.status),
                "functions" to JsonObject(d.functions.mapValues { (_, s) -> specJson(s) }),
                "statusSpecs" to JsonObject(d.statusSpecs.mapValues { (_, s) -> specJson(s) }),
            ))
        }
        return kotlinx.serialization.json.JsonArray(arr).toString()
    }

    private fun specJson(s: Spec): JsonElement = JsonObject(mapOf(
        "type" to JsonPrimitive(s.type), "values" to JsonPrimitive(s.values), "name" to JsonPrimitive(s.name ?: ""),
    ))

    fun exec(block: () -> Unit) = io.execute(block)
    fun main(block: () -> Unit) = ui(block)
}

@Suppress("unused")
private fun JsonElement.objOrNull(): JsonObject? = try { jsonObject } catch (_: Exception) { null }
