package ar.mateo.casa

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Registro de todo lo que pasa en Casa: qué se tocó, qué orden salió, si Tuya la aceptó y cómo cambió cada equipo.
 * Sirve para entender una falla después de que pasó.
 *
 * Es un archivo de texto en el celu. No consulta internet, no despierta al celu y no corre solo: anota únicamente
 * cuando Casa ya está haciendo algo. Nunca guarda claves ni sesiones. Si algo del registro falla, se ignora.
 */
object Registro {
    const val CASA = "Casa"
    const val ASPIRADORA = "Aspiradora"
    const val EQUIPOS = "Equipos"
    const val CARGADOR = "Cargador"
    const val HORARIOS = "Horarios"

    private const val MAX_BYTES = 150_000L
    private const val QUEDAN = 900

    data class Linea(val hora: String, val tema: String, val falla: Boolean, val texto: String)

    @Volatile private var app: Context? = null
    private val hilo = Executors.newSingleThreadExecutor { r -> Thread(r, "registro").apply { isDaemon = true } }
    private fun archivo(): File? = app?.let { File(it.filesDir, "registro.txt") }

    /** Lo llama Store.init, así queda listo desde cualquier entrada (app, widget, rutina, horario). */
    fun init(ctx: Context) {
        if (app != null) return
        synchronized(this) { if (app != null) return; app = ctx.applicationContext }
        try {
            val antes = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try {
                    val donde = e.stackTrace.filter { it.className.startsWith("ar.mateo") }.take(3).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
                    escribir(linea(CASA, "Casa se cerró por un error: ${e.javaClass.simpleName} ${e.message.orEmpty().take(120)} $donde", true))
                } catch (_: Throwable) {}
                antes?.uncaughtException(t, e)
            }
        } catch (_: Throwable) {}
        try {
            val v = BuildConfig.VERSION_NAME
            if (Store.getString("reg_ver") != v) { Store.putString("reg_ver", v); add(CASA, "Casa v$v instalada") }
        } catch (_: Throwable) {}
    }

    private fun linea(tema: String, texto: String, falla: Boolean): String =
        SimpleDateFormat("dd/MM HH:mm:ss", Locale("es")).format(Date()) + "|$tema|${if (falla) "1" else "0"}|" +
            texto.replace('\n', ' ').replace('|', '/').take(400) + "\n"

    @Synchronized private fun escribir(l: String) {
        val f = archivo() ?: return
        f.appendText(l)
        if (f.length() > MAX_BYTES) {
            val t = File(f.path + ".tmp")
            t.writeText(f.readLines().takeLast(QUEDAN).joinToString("\n", postfix = "\n"))
            t.renameTo(f)
        }
    }

    fun add(tema: String, texto: String, falla: Boolean = false) {
        try { val l = linea(tema, texto, falla); hilo.execute { try { escribir(l) } catch (_: Throwable) {} } } catch (_: Throwable) {}
    }

    /** Lo más nuevo primero. */
    fun lineas(): List<Linea> = try {
        synchronized(this) { archivo()?.takeIf { it.exists() }?.readLines() ?: emptyList() }.mapNotNull { l ->
            l.split("|", limit = 4).takeIf { it.size == 4 }?.let { Linea(it[0], it[1], it[2] == "1", it[3]) }
        }.reversed()
    } catch (_: Throwable) { emptyList() }

    // ---------- Órdenes ----------

    private fun equipo(id: String): Device? = Casa.devices[id] ?: try { DeviceCache.read().firstOrNull { it.id == id } } catch (_: Throwable) { null }

    private fun valor(v: Any?): String = TuyaApi.toJson(v).toString().trim('"')

    private fun orden(d: Device?, c: String, v: Any?): String {
        val x = valor(v)
        val on = when (x) { "true" -> "prender"; "false" -> "apagar"; else -> null }
        val pcs = d?.powerCodes().orEmpty()
        return when {
            d?.kind() == Kind.VACUUM && c == d.vacuumStartCode() && on != null -> on
            c in pcs && on != null -> if (pcs.size > 1) "$on ${d!!.switchName(c, pcs.indexOf(c), pcs.size)}" else on
            c == "suction" -> "potencia ${nombreValor(x)}"
            c == "mode" -> if (x == "chargego") "volver a la base" else "modo ${nombreValor(x)}"
            else -> "$c = ${x.take(40)}"
        }
    }

    /** Toda orden que Casa le manda a Tuya pasa por acá, venga de donde venga. [err] = null si Tuya la aceptó. */
    fun orden(deviceId: String, cmds: List<Pair<String, Any?>>, err: Exception?) {
        try {
            // El control manual manda muchas por segundo: solo interesa si falla.
            if (err == null && cmds.all { it.first == "direction_control" }) return
            val d = equipo(deviceId)
            val que = cmds.joinToString(" + ") { (c, v) -> orden(d, c, v) }
            add(if (d?.kind() == Kind.VACUUM) ASPIRADORA else EQUIPOS,
                "${d?.name ?: "Equipo"}: $que → " + if (err == null) "Tuya la aceptó" else "falló (${motivo(err)})", err != null)
        } catch (_: Throwable) {}
    }

    fun motivo(e: Exception) = Casa.friendly(e) + ((e as? TuyaException)?.code?.takeIf { it.isNotBlank() }?.let { " · código $it" } ?: "")

    // ---------- Cambios de estado ----------

    private fun nombreValor(x: String) = when (x) {
        "smart", "auto" -> "Auto"; "fresh", "max" -> "Máx"; "strong" -> "Fuerte"; "normal" -> "Normal"; "gentle" -> "Suave"
        "goto_charge" -> "volviendo a la base"; "charging" -> "cargando en la base"; "charge_done", "fully_charged" -> "en la base, carga completa"
        "standby" -> "quieta (en espera)"; "sleep" -> "durmiendo"
        "smart_clean", "cleaning", "wall_clean", "spot_clean" -> "limpiando"; else -> x
    }

    @Volatile private var alAbrir = false

    /** Compara con lo último que se vio y anota solo lo que cambió. [ds] son estados que Casa ya había pedido. */
    @Synchronized fun estados(ds: List<Device>) {
        for (d in ds) try {
            val vac = d.kind() == Kind.VACUUM
            val fallas = if (vac) d.faults() else emptyList()
            val pcs = d.powerCodes()
            val firma = if (!d.online) "sin conexión"
            else if (vac) "${d.str("status")},${d.vacuumStartCode()?.let { d.bool(it) }},${d.str("suction")},${fallas.joinToString("/")}"
            else pcs.joinToString(",") { "${d.bool(it)}" }
            val k = "reg_e_${d.id}"
            val antes = Store.getString(k)
            if (antes == firma && !(vac && alAbrir)) continue
            if (antes != firma) Store.putString(k, firma)
            val texto = when {
                !d.online -> "sin conexión"
                vac -> listOfNotNull(
                    if (d.vacuumCleaning()) "limpiando" else nombreValor(d.str("status") ?: "sin dato"),
                    if (Limpieza.trabada(d)) "figura prendida pero está quieta" else null,
                    d.battery()?.let { "batería $it%" },
                    d.str("suction")?.let { "potencia ${nombreValor(it)}" },
                    d.num("clean_time")?.let { "lleva $it min y ${formatValue(d.statusSpecs["clean_area"], d.num("clean_area") ?: 0L)}" }?.takeIf { d.vacuumCleaning() },
                    fallas.takeIf { it.isNotEmpty() }?.let { "ERROR: ${it.joinToString(", ")}" },
                ).joinToString(" · ")
                pcs.isEmpty() -> continue
                else -> pcs.mapIndexed { i, c -> (if (pcs.size > 1) d.switchName(c, i, pcs.size) + " " else "") + if (d.bool(c) == true) "prendido" else "apagado" }.joinToString(" · ")
            }
            add(if (vac) ASPIRADORA else EQUIPOS, "${d.name} está: $texto", !d.online || fallas.isNotEmpty())
        } catch (_: Throwable) {}
        if (ds.any { it.kind() == Kind.VACUUM }) alAbrir = false
    }

    private var errAntes: String? = null

    /** Conexión con Tuya: anota cuando se corta y cuando vuelve, no en cada intento. */
    @Synchronized fun conexion(err: String?) {
        if (err == errAntes) return
        add(CASA, if (err == null) "Volvió la conexión" else "No pude actualizar: $err", err != null)
        errAntes = err
    }

    // ---------- La app ----------

    fun abierta(ctx: Context) {
        alAbrir = true
        add(CASA, "Abriste Casa")
        if (Build.VERSION.SDK_INT >= 30) hilo.execute {
            try {
                val visto = Store.getString("reg_exit")?.toLongOrNull() ?: 0L
                val l = ctx.getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 8)
                    .filter { it.timestamp > visto }
                if (l.isEmpty()) return@execute
                Store.putString("reg_exit", l.maxOf { it.timestamp }.toString())
                l.filter { it.reason == android.app.ApplicationExitInfo.REASON_ANR || it.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE }.forEach {
                    escribir(linea(CASA, "Android cerró Casa porque se colgó, el " + SimpleDateFormat("dd/MM HH:mm", Locale("es")).format(Date(it.timestamp)), true))
                }
            } catch (_: Throwable) {}
        }
    }

    /** Lo que se manda con "Enviar diagnóstico": primero qué pasó, después cómo está cada equipo. */
    fun diagnostico(): String {
        val l = lineas().take(600)
        return "CASA v${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · " +
            SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale("es")).format(Date()) +
            "\n\n== REGISTRO (lo más nuevo primero) ==\n" + l.joinToString("\n") { "${it.hora}  [${it.tema}] ${if (it.falla) "FALLA · " else ""}${it.texto}" } +
            "\n\n== EQUIPOS AHORA ==\n" + Casa.diagnostic()
    }
}

@Composable
fun RegistroCard() {
    val ctx = LocalContext.current
    FoldCard("Registro y diagnóstico", "Qué hizo Casa y cuándo", Modifier.fillMaxWidth()) {
        var todas by remember { mutableStateOf(emptyList<Registro.Linea>()) }
        var filtro by remember { mutableStateOf("todo") }
        var cuantas by remember { mutableIntStateOf(25) }
        LaunchedEffect(Unit) {
            while (true) {
                todas = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Registro.lineas() }
                kotlinx.coroutines.delay(5000)
            }
        }
        val l = when (filtro) {
            "asp" -> todas.filter { it.tema == Registro.ASPIRADORA }
            "car" -> todas.filter { it.tema == Registro.CARGADOR }
            "fal" -> todas.filter { it.falla }
            else -> todas
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Si algo falla, tocá Enviar diagnóstico. Lleva este registro y cómo está cada equipo, sin contraseñas ni claves.", color = C.Sub, fontSize = 14.sp)
            BigButton("Enviar diagnóstico", Modifier.fillMaxWidth(), filled = false) {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Registro.diagnostico()), "Enviar diagnóstico"))
            }
            Segmented(listOf("todo" to "Todo", "asp" to "Aspirad.", "car" to "Cargador", "fal" to "Fallas"), filtro, C.Amber) { filtro = it; cuantas = 25 }
            if (l.isEmpty()) Text(if (filtro == "fal") "Ninguna falla anotada." else "Todavía no hay nada anotado.", color = C.Sub, fontSize = 14.sp)
            else Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Card2).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                l.take(cuantas).forEach {
                    Column {
                        Text(it.hora, color = C.Sub, fontSize = 11.sp)
                        Text(it.texto, color = if (it.falla) C.Red else C.Text, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
            if (l.size > cuantas) BigButton("Ver más", Modifier.fillMaxWidth(), filled = false) { cuantas += 50 }
        }
    }
}
