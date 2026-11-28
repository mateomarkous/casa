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

/** Guarda las sesiones (Tuya, Macroled...) en el celular. Nunca salen del teléfono. Cuenta 0 = la principal. */
object Store {
    private lateinit var p: SharedPreferences
    fun init(ctx: Context) { if (!::p.isInitialized) p = ctx.applicationContext.getSharedPreferences("casa", Context.MODE_PRIVATE) }
    private fun k(slot: Int, key: String) = if (slot == 0) key else "a${slot}_$key"

    fun session(slot: Int = 0): Session? {
        val ep = p.getString(k(slot, "endpoint"), null) ?: return null
        return Session(
            userCode = p.getString(k(slot, "userCode"), "")!!,
            endpoint = ep,
            terminalId = p.getString(k(slot, "terminal"), "")!!,
            token = TokenInfo(
                p.getString(k(slot, "access"), "")!!, p.getString(k(slot, "refresh"), "")!!,
                p.getLong(k(slot, "expire"), 0), p.getString(k(slot, "uid"), "")!!,
            ),
        )
    }

    fun saveSession(s: Session, slot: Int = 0) {
        p.edit()
            .putString(k(slot, "userCode"), s.userCode).putString(k(slot, "endpoint"), s.endpoint).putString(k(slot, "terminal"), s.terminalId)
            .putString(k(slot, "access"), s.token.accessToken).putString(k(slot, "refresh"), s.token.refreshToken)
            .putLong(k(slot, "expire"), s.token.expireAt).putString(k(slot, "uid"), s.token.uid)
            .apply()
    }

    fun clearSession(slot: Int = 0) {
        p.edit().remove(k(slot, "endpoint")).remove(k(slot, "access")).remove(k(slot, "refresh")).remove(k(slot, "label")).apply()
    }

    /** Cuentas guardadas (número de cuenta). */
    fun slots(): List<Int> = (0..5).filter { p.getString(k(it, "endpoint"), null) != null }
    fun freeSlot(): Int = (1..5).first { p.getString(k(it, "endpoint"), null) == null }
    fun label(slot: Int): String = p.getString(k(slot, "label"), null) ?: if (slot == 0) "Tuya" else "Cuenta ${slot + 1}"
    fun setLabel(slot: Int, l: String) { p.edit().putString(k(slot, "label"), l).apply() }

    var lastUserCode: String
        get() = p.getString("userCode", "") ?: ""
        set(v) { p.edit().putString("userCode", v).apply() }

    fun getString(k: String): String? = p.getString(k, null)
    fun putString(k: String, v: String) { p.edit().putString(k, v).apply() }
}

/** Estado de la app compartido por todas las pantallas. */
object Casa {
    private val io = Executors.newFixedThreadPool(4)
    private val apis = java.util.concurrent.ConcurrentHashMap<Int, TuyaApi>()

    val loggedIn = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val homes = mutableStateListOf<Home>()
    val devices = mutableStateMapOf<String, Device>()
    val order = mutableStateListOf<String>()
    val scenes = mutableStateListOf<Scene>()
    val busy = mutableStateMapOf<String, Boolean>()
    val accounts = mutableStateListOf<Int>()

    private fun makeApi(slot: Int, s: Session) = TuyaApi(s) { Store.saveSession(it, slot) }

    private fun loadApis() {
        for (slot in Store.slots()) if (!apis.containsKey(slot)) Store.session(slot)?.let { apis[slot] = makeApi(slot, it) }
    }

    private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        Store.init(ctx)
        Schedules.init(ctx)
        loadApis()
        accounts.clear(); accounts.addAll(apis.keys.sorted())
        loggedIn.value = apis.containsKey(0)
    }

    private fun isGoogle(id: String) = id.startsWith(GHome.PREFIX)

    /** Para usar fuera de la UI (horarios): todas las cuentas. */
    fun allApis(ctx: Context): List<TuyaApi> {
        Store.init(ctx)
        loadApis()
        return apis.keys.sorted().mapNotNull { apis[it] }
    }

    fun onLogin(s: Session) {
        Store.saveSession(s, 0)
        apis[0] = makeApi(0, s)
        accounts.clear(); accounts.addAll(apis.keys.sorted())
        loggedIn.value = true
        refresh(full = true)
    }

    /** Suma otra cuenta (por ejemplo la de Macroled). */
    fun addAccount(s: Session, label: String) {
        val slot = Store.freeSlot()
        Store.saveSession(s, slot); Store.setLabel(slot, label)
        apis[slot] = makeApi(slot, s)
        accounts.clear(); accounts.addAll(apis.keys.sorted())
        refresh(full = true)
    }

    fun removeAccount(slot: Int) {
        if (slot == 0) { logout(); return }
        Store.clearSession(slot); apis.remove(slot)
        accounts.remove(slot)
        devices.keys.filter { devices[it]?.account == slot }.forEach { devices.remove(it) }
        order.removeAll { it !in devices.keys }
        scenes.removeAll { it.account == slot }
    }

    fun logout() {
        Store.slots().forEach { Store.clearSession(it) }
        apis.clear(); accounts.clear(); loggedIn.value = false
        devices.clear(); order.clear(); homes.clear(); scenes.clear()
    }

    private fun ui(block: () -> Unit) = android.os.Handler(android.os.Looper.getMainLooper()).post(block)

    fun refresh(full: Boolean = false) {
        if (apis.isEmpty()) return
        if (full) loading.value = true
        val wantScenes = full || scenes.isEmpty()
        io.execute {
            val hs = mutableListOf<Home>()
            val list = mutableListOf<Device>()
            val sc = mutableListOf<Scene>()
            var err: Exception? = null
            val failed = mutableSetOf<Int>()
            for ((slot, a) in apis.entries.sortedBy { it.key }) {
                try {
                    val myHomes = a.homes()
                    hs += myHomes
                    for (h in myHomes) {
                        for (d0 in a.devices(h.id)) {
                            val d = d0.copy(account = slot)
                            val old = devices[d.id]
                            list += if (old != null && old.functions.isNotEmpty() && !full) {
                                d.copy(functions = old.functions, statusSpecs = old.statusSpecs, room = old.room)
                            } else {
                                val (f, st) = try { a.specs(d.id) } catch (_: Exception) { emptyMap<String, Spec>() to emptyMap() }
                                d.copy(functions = f, statusSpecs = st, room = a.room(d.id) ?: old?.room)
                            }
                        }
                        if (wantScenes) sc += try { a.scenes(h.id).map { it.copy(account = slot) } } catch (_: Exception) { emptyList() }
                    }
                } catch (e: Exception) {
                    err = e; failed += slot
                    // conserva lo que ya se veía de esa cuenta
                    list += devices.values.filter { it.account == slot }
                }
            }
            // Equipos de Google Home (Macroled, etc.)
            val ctx = appCtx
            if (ctx != null && GHome.enabled) {
                try { list += kotlinx.coroutines.runBlocking { GHome.devices(ctx) } }
                catch (e: Throwable) {
                    list += devices.values.filter { isGoogle(it.id) }
                    if (err == null) err = Exception("Google Home: " + (e.message ?: "no responde"))
                }
            }
            ui {
                homes.clear(); homes.addAll(hs)
                list.forEach { if (busy[it.id] != true) devices[it.id] = it }
                val ids = list.map { it.id }
                devices.keys.filter { it !in ids }.forEach { devices.remove(it) }
                order.clear(); order.addAll(list.sortedWith(compareBy({ it.room ?: "~" }, { it.name })).map { it.id })
                if (wantScenes) { scenes.clear(); scenes.addAll(sc) }
                loading.value = false
                val e = err
                error.value = e?.let { (if (failed.any { it != 0 }) "${Store.label(failed.first())}: " else "") + friendly(it) }
                if (e is TuyaException && 0 in failed && (e.code == "1010" || e.code == "1004" || e.msg().contains("token", true))) logout()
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
        if (isGoogle(deviceId)) { sendGoogle(deviceId, cmds.toList()); return }
        val a = apis[devices[deviceId]?.account ?: 0] ?: return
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

    private fun sendGoogle(deviceId: String, cmds: List<Pair<String, Any?>>) {
        val ctx = appCtx ?: return
        val before = devices[deviceId]?.bool(GHome.SWITCH)
        devices[deviceId]?.let { d ->
            val st = d.status.toMutableMap()
            cmds.forEach { (c, v) -> st[c] = TuyaApi.toJson(v) }
            devices[deviceId] = d.copy(status = st)
        }
        busy[deviceId] = true
        io.execute {
            try { kotlinx.coroutines.runBlocking { GHome.apply(ctx, deviceId, cmds, before) }; ui { error.value = null } }
            catch (e: Throwable) { ui { error.value = "No se pudo: " + (e.message ?: "Google Home no responde") } }
            finally {
                Thread.sleep(1500)
                ui { busy.remove(deviceId); refresh() }
            }
        }
    }

    fun refreshOne(deviceId: String) {
        if (isGoogle(deviceId)) { refresh(); return }
        val slot = devices[deviceId]?.account ?: 0
        val a = apis[slot] ?: return
        io.execute {
            try {
                val old = devices[deviceId] ?: return@execute
                val d = a.devicesById(listOf(deviceId)) { old.homeId }.firstOrNull() ?: return@execute
                ui { if (busy[deviceId] != true) devices[deviceId] = d.copy(functions = old.functions, statusSpecs = old.statusSpecs, room = old.room, account = slot) }
            } catch (_: Exception) {}
        }
    }

    fun runScene(s: Scene, done: (String?) -> Unit) {
        val a = apis[s.account] ?: return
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
