package ar.mateo.casa

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import java.util.Calendar

/**
 * Limpieza larga de la aspiradora.
 *
 * - "Cuánto limpiar" (vs_dur): -1 = como siempre, 0 = hasta que pida cargar, N = minutos.
 * - Al arrancarla desde Casa con una duración elegida, se abre una limpieza larga:
 *   si tiene tiempo, un temporizador interno de una sola vez (como los horarios) la manda a la base al final.
 * - Mientras Casa está abierta y a la vista, si la aspiradora corta sola con más de 20% de batería,
 *   la vuelve a arrancar. Con la app cerrada no mira nada (no gasta batería).
 * - Si la apagás o la mandás a la base desde Casa (app, widget o cortina), la limpieza larga termina
 *   y no se vuelve a prender.
 */
object Limpieza {
    /** Cambia cuando algo de la limpieza larga cambia (para redibujar). */
    val version = mutableIntStateOf(0)

    private const val MIN_BAT = 20L
    private const val ESPERA_MS = 60_000L          // tiempo que le doy para arrancar antes de volver a probar
    private const val APP_CERRADA_MS = 5 * 60_000L  // si la app no miró en 5 min, no la arranco sola
    private const val TOPE_MS = 4 * 3_600_000L      // "hasta que pida cargar": tope de seguridad
    private const val MAX_REINTENTOS = 20

    var duracion: Int
        get() = Store.getString("vs_dur")?.toIntOrNull() ?: -1
        set(v) { Store.putString("vs_dur", v.toString()); version.intValue++ }

    private fun l(k: String) = Store.getString(k)?.toLongOrNull() ?: 0L
    private fun putL(k: String, v: Long) = Store.putString(k, v.toString())

    fun idActiva(): String? = Store.getString("vs_id")?.takeIf { it.isNotEmpty() }
    fun activa(id: String) = idActiva() == id
    fun hasta(): Long = l("vs_until")
    fun reintentos(): Int = l("vs_n").toInt()

    /** "hasta las 14:30" o "hasta que pida cargar". */
    fun hastaTexto(): String {
        val u = hasta()
        if (u <= 0) return "hasta que pida cargar"
        val c = Calendar.getInstance().apply { timeInMillis = u }
        return "hasta las %02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    private fun autoMode(d: Device) = d.functions["mode"]?.range?.firstOrNull { it == "smart" || it == "auto" }

    /**
     * Arranca la aspiradora desde la app (botón Limpiar, un modo o la tarjeta del inicio).
     * [mode] = modo pedido, o null para seguir con el actual.
     */
    fun arrancar(ctx: Context, d: Device, mode: String?) {
        val start = d.vacuumStartCode() ?: return
        val dur = duracion
        if (dur >= 0) {
            val modo = mode ?: d.str("mode")?.takeIf { it in d.vacuumModes() } ?: autoMode(d)
            abrir(ctx, d, modo, dur)
        }
        if (mode != null) Casa.send(d.id, "mode" to mode, start to true) else Casa.send(d.id, start to true)
    }

    private fun abrir(ctx: Context, d: Device, modo: String?, dur: Int) {
        cerrar(ctx)
        val now = System.currentTimeMillis()
        Store.putString("vs_id", d.id)
        Store.putString("vs_mode", modo ?: "")
        putL("vs_t0", now); putL("vs_last", now); putL("vs_seen", now); putL("vs_n", 0)
        putL("vs_until", if (dur > 0) now + dur * 60_000L else 0)
        if (dur > 0) d.vacuumDockCmd()?.let { (code, value) ->
            val at = now + dur * 60_000L
            val c = Calendar.getInstance().apply { timeInMillis = at }
            val s = Schedule(
                id = now, deviceId = d.id, deviceName = d.name,
                hour = c.get(Calendar.HOUR_OF_DAY), minute = c.get(Calendar.MINUTE), days = 0,
                label = "Volver a la base", commands = listOf(code to TuyaApi.toJson(value)),
                at = at, temp = true,
            )
            putL("vs_sch", s.id)
            Schedules.init(ctx)
            Schedules.upsert(s)
        }
        version.intValue++
    }

    /** Termina la limpieza larga (no toca la aspiradora). */
    fun cerrar(ctx: Context?) {
        val sch = l("vs_sch")
        Store.putString("vs_id", "")
        putL("vs_sch", 0)
        if (sch > 0 && ctx != null) {
            Schedules.init(ctx)
            Casa.main { Schedules.list.firstOrNull { it.id == sch }?.let { Schedules.remove(it) } }
        }
        Casa.main { version.intValue++ }
    }

    /** Se llama con cada orden que Casa manda (app, widget, cortina): si es apagar o ir a la base, termina. */
    fun onCommand(ctx: Context?, deviceId: String, cmds: List<Pair<String, Any?>>) {
        if (!activa(deviceId)) return
        val stop = cmds.any { (c, v) ->
            ((c == "power_go" || c == "power") && v == false) ||
                (c == "mode" && (v == "chargego" || v == "standby")) ||
                (c == "switch_charge" && v == true)
        }
        if (stop) cerrar(ctx)
    }

    /** Revisión con cada actualización de la app, solo mientras está a la vista. */
    fun tick(ctx: Context?, list: List<Device>) {
        val id = idActiva() ?: return
        val d = list.firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()
        val seen = l("vs_seen"); putL("vs_seen", now)
        val until = hasta()
        val cleaning = d.vacuumCleaning()
        // Se cumplió el tiempo: el temporizador ya la manda a la base.
        if (until > 0 && now >= until) { cerrar(ctx); return }
        if (until == 0L && now - l("vs_t0") > TOPE_MS) { cerrar(ctx); return }
        // La app estuvo cerrada: si ya no limpia, no la arranco sola.
        if (now - seen > APP_CERRADA_MS && !cleaning) { cerrar(ctx); return }
        if (cleaning || !d.online) return
        if (d.faults().isNotEmpty()) { cerrar(ctx); return }
        if ((d.battery() ?: 100L) <= MIN_BAT) { cerrar(ctx); return } // se va a cargar: lo respeto
        if (now - l("vs_last") < ESPERA_MS) return
        val n = reintentos()
        if (n >= MAX_REINTENTOS) { cerrar(ctx); return }
        val start = d.vacuumStartCode() ?: return
        putL("vs_n", (n + 1).toLong()); putL("vs_last", now)
        val modo = Store.getString("vs_mode")?.takeIf { it.isNotEmpty() && d.functions["mode"]?.range?.contains(it) == true }
        if (modo != null) Casa.send(d.id, "mode" to modo, start to true) else Casa.send(d.id, start to true)
        version.intValue++
    }
}
