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
 * Se sacó en la compilación #73 a pedido de Mateo: no funcionaba bien.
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
        largaPedida = 0L
        if (trabada(d)) {
            Casa.send(d.id, d.vacuumStartCode()!! to false)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Casa.send(d.id, *cmds.toTypedArray()) }, PAUSA_MS)
            Casa.potencia(d.id, PAUSA_MS + POTENCIA_MS)
        } else {
            Casa.send(d.id, *cmds.toTypedArray())
            Casa.potencia(d.id, POTENCIA_MS)
        }
    }

    /** Sin la app abierta (widget, cortina, atajo). [d] tiene que tener el estado recién pedido. Corre en un hilo aparte. */
    fun arrancarBg(ctx: Context, d: Device, cmds: List<Pair<String, Any?>>): Boolean {
        if (trabada(d)) {
            Bg.send(ctx, d.id, listOf(d.vacuumStartCode()!! to false))
            Thread.sleep(PAUSA_MS)
        }
        if (!Bg.send(ctx, d.id, cmds)) return false
        // En otro hilo, para no demorar el aviso ni el widget
        kotlin.concurrent.thread { Thread.sleep(POTENCIA_MS); potenciaMaxBg(ctx, d) }
        return true
    }

    // ---------- Succión siempre al máximo ----------
    // Mateo la quiere siempre en Máx. La aspiradora arranca con la última potencia que tuvo, así que en cada
    // arranque se la mando aparte y unos segundos después: si Tuya la rechazara, la limpieza arranca igual.
    const val POTENCIA_MS = 3_000L

    /** Pone la succión al máximo, salvo que esté solo trapeando. Nunca tira error. Llamar desde un hilo aparte. */
    fun potenciaMax(a: TuyaApi, d: Device): Boolean {
        val now = try { a.devicesById(listOf(d.id)) { d.homeId }.firstOrNull()?.let { d.copy(status = it.status) } }
            catch (_: Exception) { null } ?: d
        var ok = false
        // "Máx" no figura en la nube: primero va el más alto que sí figura (Fuerte), por si Máx no entra.
        now.maxSuctionSteps().forEach { v ->
            try { a.send(d.id, listOf("suction" to v)); ok = true } catch (_: Exception) {}
        }
        return ok
    }

    /** Sin pantalla: prueba cada cuenta hasta que una la acepte. */
    fun potenciaMaxBg(ctx: Context, d: Device) {
        try { for (a in Casa.allApis(ctx)) if (potenciaMax(a, d)) return } catch (_: Exception) {}
    }

    /** La orden hace arrancar la aspiradora. */
    fun esArranque(d: Device, cmds: List<Pair<String, Any?>>): Boolean {
        val start = d.vacuumStartCode() ?: return false
        return cmds.any { (c, v) -> c == start && TuyaApi.toJson(v).toString() == "true" }
    }

    // ---------- Volver a la base ----------
    // En Tuya hay una automatización ("limpieza larga") que vuelve a prender la aspiradora cuando se va a la base
    // con batería. Para que se quede, Mateo armó en Tuya la escena "Volver a base": pausa esa automatización y
    // la manda a la base (otra automatización la reactiva cuando empieza a cargar). Por eso, si la escena existe,
    // Casa la usa en vez de mandar la orden directa. Si no existe, manda la orden de siempre.
    private val ESCENA_BASE = setOf("volver a base", "volver a la base", "a la base")

    private fun limpio(nombre: String) = nombre.trim().lowercase().replace(Regex("\\s+"), " ")

    fun esEscenaBase(nombre: String): Boolean = limpio(nombre) in ESCENA_BASE

    /** Es la orden de volver a la base (y no otra). */
    fun esOrdenBase(cmds: List<Pair<String, Any?>>): Boolean = cmds.any { (c, v) ->
        val t = TuyaApi.toJson(v).toString().trim('"')
        (c == "mode" && t == "chargego") || (c == "switch_charge" && t == "true")
    }

    /** Corre la escena de Tuya. Devuelve false si la escena no existe; si Tuya falla, tira el error. */
    private fun porEscena(a: TuyaApi, homeId: String, es: (String) -> Boolean = ::esEscenaBase): Boolean {
        val s = a.scenes(homeId).firstOrNull { es(it.name) } ?: run {
            Registro.add(Registro.ASPIRADORA, "No encontré en Tuya la escena que hacía falta", true)
            return false
        }
        try { a.triggerScene(homeId, s.id) }
        catch (e: Exception) { Registro.add(Registro.ASPIRADORA, "Escena de Tuya «${s.name}» → falló (${Registro.motivo(e)})", true); throw e }
        Registro.add(Registro.ASPIRADORA, "Escena de Tuya «${s.name}» → Tuya la aceptó")
        return true
    }

    /** Manda la aspiradora a la base para que se quede. Usa internet: llamar siempre desde un hilo aparte. */
    fun aLaBase(a: TuyaApi, deviceId: String, homeId: String, cmds: List<Pair<String, Any?>>) {
        if (!porEscena(a, homeId)) a.send(deviceId, cmds)
    }

    /** Sin pantalla (batería baja): prueba cada cuenta hasta que una la acepte. */
    fun aLaBaseBg(ctx: Context, d: Device, cmd: Pair<String, Any?>): Boolean {
        for (a in Casa.allApis(ctx)) {
            try { aLaBase(a, d.id, d.homeId, listOf(cmd)); return true } catch (_: Exception) {}
        }
        return false
    }

    // ---------- Limpieza larga ----------
    // Por defecto la limpieza es normal: la automatización "limpieza larga" de Tuya está apagada. La escena
    // "Iniciar limpieza larga" prende la aspiradora y a los 10 segundos activa esa automatización; otra
    // ("Terminar limpieza larga") la apaga cuando empieza a cargar. Todo corre en Tuya: Casa solo da la orden.
    private val ESCENA_LARGA = setOf("iniciar limpieza larga", "arrancar limpieza larga")

    /** Tiempo que puede tardar la escena en activar la automatización, contado desde que se pidió (con margen). */
    const val LARGA_MS = 20_000L

    /** Cuándo se pidió la última limpieza larga (0 = ninguna, o después se pidió otra cosa). */
    @Volatile var largaPedida = 0L

    /** Activa la limpieza larga. Devuelve false si la escena no existe en Tuya. Llamar desde un hilo aparte. */
    fun activarLarga(a: TuyaApi, homeId: String): Boolean = porEscena(a, homeId) { limpio(it) in ESCENA_LARGA }

    /** Sin pantalla (Me voy desde la cortina o un acceso). Si la escena no existe, queda la limpieza normal. */
    fun activarLargaBg(ctx: Context, d: Device): Boolean {
        var error = false
        for (a in Casa.allApis(ctx)) {
            try { if (activarLarga(a, d.homeId)) return true } catch (_: Exception) { error = true }
        }
        return !error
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
