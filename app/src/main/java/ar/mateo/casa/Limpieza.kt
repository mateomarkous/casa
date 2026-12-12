package ar.mateo.casa

import android.content.Context

/**
 * Arranque de la aspiradora.
 *
 * Si la aspiradora cortó sola, a veces sigue informando "encendida" (power_go = true) aunque esté quieta.
 * En ese estado la orden "prender" no hace nada, porque ya figura prendida. Por eso, si la veo así,
 * primero mando "apagar" y 2 segundos después "prender".
 *
 * Hasta la compilación #71 este archivo tenía la "limpieza larga" (Cuánto limpiar y volver a arrancarla sola).
 * Se sacó en la compilación #72 a pedido de Mateo: no funcionaba bien.
 */
object Limpieza {
    private const val PAUSA_MS = 2_000L

    /** Figura encendida pero está quieta: hay que apagarla antes de volver a prenderla. */
    fun trabada(d: Device): Boolean {
        val start = d.vacuumStartCode() ?: return false
        return d.bool(start) == true && !d.vacuumCleaning() && d.str("status") != "goto_charge"
    }

    private fun ordenes(d: Device, mode: String?): List<Pair<String, Any?>>? {
        val start = d.vacuumStartCode() ?: return null
        return if (mode != null) listOf("mode" to mode, start to true) else listOf(start to true)
    }

    /** Desde la app (botón Limpiar, un modo, la tarjeta del inicio o Me voy). [mode] = null sigue con el actual. */
    fun arrancar(d: Device, mode: String?) {
        val cmds = ordenes(d, mode) ?: return
        if (trabada(d)) {
            Casa.send(d.id, d.vacuumStartCode()!! to false)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Casa.send(d.id, *cmds.toTypedArray()) }, PAUSA_MS)
        } else Casa.send(d.id, *cmds.toTypedArray())
    }

    /** Sin la app abierta (widget, cortina, atajo). [d] tiene que tener el estado recién pedido. Corre en un hilo aparte. */
    fun arrancarBg(ctx: Context, d: Device, cmds: List<Pair<String, Any?>>): Boolean {
        if (trabada(d)) {
            Bg.send(ctx, d.id, listOf(d.vacuumStartCode()!! to false))
            Thread.sleep(PAUSA_MS)
        }
        return Bg.send(ctx, d.id, cmds)
    }

    /** Borra lo que haya quedado guardado de la limpieza larga (#71), incluido un "Volver a la base" pendiente. */
    fun limpiarRestos(ctx: Context) {
        try {
            Store.init(ctx)
            if (Store.getString("vs_limpio") == "1") return
            val sch = Store.getString("vs_sch")?.toLongOrNull() ?: 0L
            if (sch > 0) {
                Schedules.init(ctx)
                Schedules.list.firstOrNull { it.id == sch && it.temp }?.let { Schedules.remove(it) }
            }
            listOf("vs_id", "vs_mode", "vs_t0", "vs_last", "vs_seen", "vs_n", "vs_until", "vs_sch", "vs_dur")
                .forEach { if (Store.getString(it) != null) Store.putString(it, "") }
            Store.putString("vs_limpio", "1")
        } catch (_: Throwable) {}
    }
}
