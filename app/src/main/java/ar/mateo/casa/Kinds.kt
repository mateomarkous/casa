package ar.mateo.casa

import kotlinx.serialization.json.JsonPrimitive

enum class Kind { VACUUM, LIGHT, PLUG, SWITCH, OTHER }

fun Device.kind(): Kind = when (category) {
    "sd" -> Kind.VACUUM
    "dj", "dd", "fwd", "xdd", "dc", "fwl", "tgq", "tgkg" -> Kind.LIGHT
    "cz", "pc", "wkcz" -> Kind.PLUG
    "kg", "tdq", "clkg", "ckmkzq" -> Kind.SWITCH
    else -> if (functions.containsKey("power_go")) Kind.VACUUM else Kind.OTHER
}

private val POWER_CODES = listOf("switch", "switch_led", "switch_1", "switch_2", "switch_3", "switch_4", "switch_5", "switch_6",
    "switch_led_1", "switch_led_2", "switch_led_3")

/** Los "botones de prender/apagar" que tiene el equipo (un enchufe tiene 1, una llave doble tiene 2...). */
fun Device.powerCodes(): List<String> =
    if (kind() == Kind.VACUUM) emptyList()
    else POWER_CODES.filter { functions[it]?.type.equals("Boolean", true) }

fun Device.isOn(): Boolean = powerCodes().any { bool(it) == true }

/** Código de cuenta atrás que corresponde a un interruptor (switch_1 -> countdown_1). */
fun Device.countdownFor(power: String): String? {
    val n = power.substringAfterLast('_').toIntOrNull()
    val cands = if (n != null && power.startsWith("switch_") && !power.startsWith("switch_led")) listOf("countdown_$n")
    else listOf("countdown", "countdown_1", GHome.COUNTDOWN)
    return cands.firstOrNull { functions[it]?.type.equals("Integer", true) }
}

fun Device.switchName(code: String, index: Int, total: Int): String {
    Store.getString("name:$id:$code")?.let { return it }
    if (total <= 1) return name
    return "Interruptor ${index + 1}"
}

// ---------- Aspiradora ----------
fun Device.vacuumStartCode(): String? = listOf("power_go", "power").firstOrNull { can(it) }
fun Device.vacuumDockCmd(): Pair<String, Any>? = when {
    can("switch_charge") -> "switch_charge" to true
    functions["mode"]?.range?.contains("chargego") == true -> "mode" to "chargego"
    else -> null
}
fun Device.vacuumCleaning(): Boolean {
    val st = str("status") ?: ""
    return bool("power_go") == true && st !in listOf("charging", "charge_done", "standby", "sleep", "paused", "pause", "goto_charge", "fully_charged")
}
/** En movimiento: limpiando o volviendo a la base (el botón de encendido la apaga). */
fun Device.vacuumActive(): Boolean = vacuumCleaning() || str("status") == "goto_charge"
/** Órdenes para apagarla donde está: frena la limpieza (y la vuelta a la base si iba en camino). */
fun Device.vacuumStopCmds(): List<Pair<String, Any?>> {
    val out = mutableListOf<Pair<String, Any?>>()
    if (str("status") == "goto_charge" && functions["mode"]?.range?.contains("standby") == true) out += "mode" to "standby"
    vacuumStartCode()?.let { out += it to false }
    return out
}
/** Errores activos de la aspiradora (dato "fault", bit a bit). */
fun Device.faults(): List<String> {
    val v = num("fault") ?: return emptyList()
    if (v == 0L) return emptyList()
    val names = mapOf(
        "edge_sweep" to "Cepillo lateral trabado", "middle_sweep" to "Cepillo central trabado",
        "left_wheel" to "Rueda izquierda trabada", "right_wheel" to "Rueda derecha trabada",
        "garbage_box" to "Falta el depósito de basura", "land_check" to "Sensor de piso: levantada o sensores sucios",
        "collision" to "Paragolpes trabado", "give_up" to "No encontró la base", "low_power" to "Batería muy baja",
        "fan" to "Problema en el motor de succión", "dwheel" to "Rueda trabada", "uwheel" to "Rueda delantera trabada",
        "trapped" to "Quedó atascada", "shut_down" to "Se apagó sola",
    )
    val labels = statusSpecs["fault"]?.values?.let { txt ->
        Regex("\"label\"\\s*:\\s*\\[([^\\]]*)\\]").find(txt)?.groupValues?.get(1)
            ?.split(",")?.map { it.trim().trim('"') }
    } ?: names.keys.toList()
    return labels.mapIndexedNotNull { i, l -> if ((v shr i) and 1L == 1L) names[l] ?: l else null }
}
fun Device.battery(): Long? = num("battery_percentage") ?: num("electricity_left") ?: num("residual_electricity")

/** Códigos que ya tienen su propio control en la pantalla del equipo. */
fun Device.handledCodes(): Set<String> {
    val s = mutableSetOf<String>()
    powerCodes().forEach { s += it; countdownFor(it)?.let { c -> s += c } }
    if (kind() == Kind.VACUUM) {
        s += setOf("power_go", "power", "switch_charge", "mode", "suction", "cistern", "direction_control", "pause", "seek",
            "clean_area", "clean_time", "status", "battery_percentage", "electricity_left", "residual_electricity")
        consumables().forEach { s += it.code; it.reset?.let { r -> s += r } }
    }
    return s
}

// ---------- Textos en castellano ----------
private val LABELS = mapOf(
    // modos aspiradora
    "smart" to "Auto", "auto" to "Auto", "wall_follow" to "Pared", "spiral" to "Espiral", "random" to "Aleatorio",
    "zigzag" to "Zigzag", "chargego" to "A la base", "single" to "Puntual", "partial_bow" to "Zona", "point" to "Puntual",
    "manual" to "Manual", "edge" to "Bordes", "standby" to "En espera",
    // succión / agua
    "gentle" to "Suave", "quiet" to "Silencioso", "normal" to "Normal", "strong" to "Fuerte", "max" to "Máx",
    "closed" to "Apagado", "close" to "Apagado", "low" to "Bajo", "middle" to "Medio", "medium" to "Medio", "high" to "Alto",
    "sweep" to "Solo barrer", "mop" to "Solo mopa", "sweep_mop" to "Barrer y fregar", "only_sweep" to "Solo barrer", "only_mop" to "Solo mopa",
    // estados
    "charging" to "Cargando", "charge_done" to "Carga completa", "fully_charged" to "Carga completa", "cleaning" to "Limpiando",
    "goto_charge" to "Volviendo a la base", "paused" to "En pausa", "pause" to "En pausa", "sleep" to "Durmiendo",
    "working" to "Limpiando", "fault" to "Con error", "fresh" to "Máx", "max" to "Máx", "smart_clean" to "Limpiando", "wall_clean" to "Limpiando bordes",
    "spot_clean" to "Limpieza puntual", "fully_charge" to "Carga completa", "chargecompleted" to "Carga completa", "docking" to "Volviendo a la base", "mop_clean" to "Fregando",
    // direcciones
    "forward" to "Adelante", "backward" to "Atrás", "turn_left" to "Izquierda", "turn_right" to "Derecha", "stop" to "Parar",
    // otros
    "power_on" to "Encendido", "power_off" to "Apagado", "relay" to "Según estado", "pos" to "Según posición", "none" to "Ninguno",
    "on" to "Encendido", "off" to "Apagado", "memory" to "Último estado",
)

private val CODE_LABELS = mapOf(
    "relay_status" to "Al volver la luz", "light_mode" to "Luz indicadora", "child_lock" to "Bloqueo infantil",
    "mode" to "Modo", "suction" to "Potencia de succión", "cistern" to "Flujo de agua", "seek" to "Buscar aspiradora",
    "volume_set" to "Volumen", "switch_disturb" to "No molestar", "break_clean" to "Retomar limpieza", "reset_map" to "Reiniciar mapa",
    "bright_value" to "Brillo", "temp_value" to "Tono", "work_mode" to "Modo", "switch_backlight" to "Luz de fondo",
    "cur_power" to "Consumo actual", "backlight_switch" to "Luz de fondo", "switch_inching" to "Impulso", "led_switch" to "Luz del botón", "cur_voltage" to "Voltaje", "cur_current" to "Corriente", "add_ele" to "Energía",
)

fun label(v: String): String = LABELS[v.lowercase()] ?: v.replace('_', ' ').replaceFirstChar { it.uppercase() }
fun codeLabel(code: String, spec: Spec?): String =
    CODE_LABELS[code] ?: spec?.name?.takeIf { it.isNotBlank() && !it.contains('_') } ?: label(code)

fun formatValue(spec: Spec?, raw: Long): String {
    val sc = spec?.scale ?: 0
    val v = if (sc > 0) raw / Math.pow(10.0, sc.toDouble()) else raw.toDouble()
    val txt = if (sc > 0) "%.${sc}f".format(v) else raw.toString()
    return (txt + " " + (spec?.unit ?: "")).trim()
}

fun Device.statusLine(): String {
    if (!online) return "Sin conexión"
    return when (kind()) {
        Kind.VACUUM -> {
            val st = str("status")?.let { label(it) } ?: if (vacuumCleaning()) "Limpiando" else "En espera"
            battery()?.let { "$st · $it%" } ?: st
        }
        else -> {
            val pcs = powerCodes()
            if (pcs.isEmpty()) productName
            else if (pcs.size == 1) {
                val on = bool(pcs[0]) == true
                val cd = countdownFor(pcs[0])?.let { num(it) } ?: 0
                if (cd > 0) (if (on) "Prendido" else "Apagado") + " · cambia en ${fmtDuration(cd)}" else if (on) "Prendido" else "Apagado"
            } else {
                val n = pcs.count { bool(it) == true }
                if (n == 0) "Todo apagado" else "$n de ${pcs.size} prendidos"
            }
        }
    }
}

fun fmtDuration(sec: Long): String {
    val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
    return when { h > 0 -> "${h} h ${m} min"; m > 0 -> "$m min"; else -> "$s s" }
}

fun JsonPrimitive.asLongOrNull(): Long? = content.toLongOrNull() ?: content.toDoubleOrNull()?.toLong()


/** Repuestos de la aspiradora (cepillos, filtro): vida útil restante y cómo reiniciarla. */
data class Consumable(val code: String, val name: String, val percent: Long, val reset: String?)

fun Device.consumables(): List<Consumable> {
    val names = mapOf("edge_brush" to "Cepillo lateral", "side_brush" to "Cepillo lateral", "roll_brush" to "Cepillo central",
        "main_brush" to "Cepillo central", "filter" to "Filtro", "duster_cloth" to "Mopa", "mop" to "Mopa")
    return names.keys.mapNotNull { c ->
        val v = num(c) ?: return@mapNotNull null
        val spec = statusSpecs[c] ?: functions[c]
        val max = spec?.max?.takeIf { it > 0 } ?: 100
        val pct = if (spec?.unit == "%" || max == 100L) v else (v * 100 / max)
        Consumable(c, names[c]!!, pct.coerceIn(0, 100), listOf("reset_$c").firstOrNull { functions[it]?.type.equals("Boolean", true) })
    }
}

/** Modos de limpieza que se muestran como tarjetas (sin "en espera" ni "volver a la base"). */
fun Device.vacuumModes(): List<String> =
    functions["mode"]?.range?.filter { it !in setOf("standby", "chargego", "sleep", "pause") } ?: emptyList()

/** Texto para un valor de lista según el código (ej. "Al volver la luz": 0/1/2). */
fun enumLabel(code: String, v: String): String = when (code) {
    "relay_status" -> mapOf("0" to "Apagado", "1" to "Prendido", "2" to "Como estaba", "power_off" to "Apagado",
        "power_on" to "Prendido", "last" to "Como estaba", "memory" to "Como estaba")[v] ?: label(v)
    "light_mode" -> mapOf("relay" to "Según estado", "pos" to "Para ubicarla", "none" to "Apagada", "on" to "Siempre", "off" to "Apagada")[v] ?: label(v)
    else -> label(v)
}
