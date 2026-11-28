package ar.mateo.casa

import android.content.Context
import androidx.activity.ComponentActivity
import com.google.home.ConsentScreenOptions
import com.google.home.FactoryRegistry
import com.google.home.ForcePermissionFlow
import com.google.home.Home
import com.google.home.HomeClient
import com.google.home.HomeConfig
import com.google.home.PermissionsResultStatus
import com.google.home.PermissionsState
import com.google.home.matter.standard.DimmableLightDevice
import com.google.home.matter.standard.OnOff
import com.google.home.matter.standard.OnOffLightDevice
import com.google.home.matter.standard.OnOffPluginUnitDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Equipos que están en Google Home (por ejemplo los enchufes Macroled).
 * Google solo permite prender y apagar; los temporizadores y horarios los pone Casa.
 */
object GHome {
    const val PREFIX = "g:"
    const val SWITCH = "switch"
    const val COUNTDOWN = "virtual_countdown"
    private var client: HomeClient? = null

    fun client(ctx: Context): HomeClient = client ?: synchronized(this) {
        client ?: Home.getClient(
            ctx.applicationContext,
            homeConfig = HomeConfig(
                coroutineContext = Dispatchers.IO,
                factoryRegistry = FactoryRegistry(
                    types = listOf(OnOffPluginUnitDevice, OnOffLightDevice, DimmableLightDevice),
                    traits = listOf(OnOff),
                ),
            ),
        ).also { client = it }
    }

    var enabled: Boolean
        get() = Store.getString("ghome") == "1"
        set(v) { Store.putString("ghome", if (v) "1" else "0") }

    /** Hay que llamarlo en onCreate de la Activity (antes de que arranque). */
    fun register(activity: ComponentActivity) {
        try { client(activity).registerActivityResultCallerForPermissions(activity) } catch (_: Throwable) {}
    }

    /** Muestra la pantalla de Google para dar acceso. Devuelve null si salió bien, o el error. */
    suspend fun requestAccess(ctx: Context): String? = try {
        val r = client(ctx).requestPermissions(
            ForcePermissionFlow.FORCE_LAUNCH,
            consentScreenOptions = ConsentScreenOptions(structureId = null, allowedStructureIds = emptyList(), isAllowStructureChange = true),
        )
        if (r.status == PermissionsResultStatus.SUCCESS) { enabled = true; null }
        else "Google respondió: ${r.status}"
    } catch (e: Throwable) { e.message ?: e.toString() }

    suspend fun hasAccess(ctx: Context): Boolean = try {
        withTimeout(8000) { client(ctx).hasPermissions().first { it != PermissionsState.PERMISSIONS_STATE_UNINITIALIZED } == PermissionsState.GRANTED }
    } catch (_: Throwable) { false }

    /** Lista los equipos de Google Home que se pueden prender y apagar. */
    suspend fun devices(ctx: Context): List<Device> = withTimeout(20000) {
        val c = client(ctx)
        val out = mutableListOf<Device>()
        for (structure in c.structures().list()) {
            val rooms = try { structure.rooms().list().associate { it.id to it.name } } catch (_: Throwable) { emptyMap() }
            for (d in structure.devices().list()) {
                val types = try { d.types().firstOrNull() } catch (_: Throwable) { null } ?: continue
                val onOff = types.flatMap { t -> try { t.traits() } catch (_: Throwable) { emptyList() } }.filterIsInstance<OnOff>().firstOrNull() ?: continue
                val status = linkedMapOf<String, JsonElement>()
                status[SWITCH] = JsonPrimitive(onOff.onOff == true)
                status[COUNTDOWN] = JsonPrimitive(Schedules.tempRemaining(PREFIX + d.id.id))
                out += Device(
                    id = PREFIX + d.id.id,
                    name = d.name,
                    category = "cz",
                    productName = "Google Home",
                    icon = null,
                    online = true,
                    homeId = "google",
                    status = status,
                    functions = mapOf(
                        SWITCH to Spec(SWITCH, "Boolean", "{}", null),
                        COUNTDOWN to Spec(COUNTDOWN, "Integer", "{\"min\":0,\"max\":86400,\"step\":1}", null),
                    ),
                    room = d.roomId?.let { rooms[it] },
                    account = -1,
                )
            }
        }
        out
    }

    private suspend fun setOn(ctx: Context, deviceId: String, on: Boolean) {
        val id = deviceId.removePrefix(PREFIX)
        val c = client(ctx)
        for (structure in c.structures().list()) {
            val d = structure.devices().list().firstOrNull { it.id.id == id } ?: continue
            val types = d.types().firstOrNull() ?: emptySet()
            val onOff = types.flatMap { it.traits() }.filterIsInstance<OnOff>().firstOrNull()
                ?: throw IllegalStateException("El equipo no se puede prender/apagar")
            if (on) onOff.on() else onOff.off()
            return
        }
        throw IllegalStateException("No encontré el equipo en Google Home")
    }

    /**
     * Aplica órdenes al estilo Tuya a un equipo de Google Home:
     * "switch" = prender/apagar; "virtual_countdown" = en N segundos cambia de estado (lo dispara Casa).
     */
    suspend fun apply(ctx: Context, deviceId: String, cmds: List<Pair<String, Any?>>, currentOn: Boolean?) {
        var state = currentOn
        withTimeout(20000) {
            for ((code, v) in cmds) {
                when (code) {
                    SWITCH -> {
                        val on = asBool(v) ?: continue
                        setOn(ctx, deviceId, on); state = on
                    }
                    COUNTDOWN -> {
                        val secs = asLong(v) ?: 0
                        Schedules.removeTemp(ctx, deviceId)
                        if (secs > 0) Schedules.addTemp(ctx, deviceId, System.currentTimeMillis() + secs * 1000, !(state ?: false))
                    }
                }
            }
        }
    }

    private fun asBool(v: Any?): Boolean? = when (v) {
        is Boolean -> v
        is JsonPrimitive -> v.content.toBooleanStrictOrNull()
        else -> v?.toString()?.toBooleanStrictOrNull()
    }

    private fun asLong(v: Any?): Long? = when (v) {
        is Number -> v.toLong()
        is JsonPrimitive -> v.content.toDoubleOrNull()?.toLong()
        else -> v?.toString()?.toDoubleOrNull()?.toLong()
    }
}
