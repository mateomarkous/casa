package ar.mateo.casa

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Copia de tu armado (carpetas, orden, horarios, íconos, colores, nombres, tema y ajustes).
 * Es un archivo que guardás donde quieras con el selector de Android (por ejemplo, tu Drive).
 * Nunca lleva las sesiones ni las claves de Tuya. No usa permisos nuevos ni corre en segundo plano.
 */
object Respaldo {
    private const val FORMATO = "casa-copia"

    /** Claves exactas que entran en la copia. */
    private val EXACTAS = setOf(
        "layout2", "theme", "qs_favs",
        "pc_on", "pc_keys", "pc_target",
        "av_vac", "av_long", "av_maint", "av_lowbat", "av_long_h",
    )

    /** Claves que empiezan así (íconos, colores, nombres de teclas y ajustes de la aspiradora). */
    private val PREFIJOS = listOf("icon:", "tint:", "name:", "suction:", "water:", "sucmax:")

    private fun permitida(k: String) = k in EXACTAS || PREFIJOS.any { k.startsWith(it) && k.length > it.length }

    /** Revisa que el valor tenga sentido antes de escribirlo. */
    private fun valida(k: String, v: String): Boolean {
        if (v.length > 200_000) return false
        return when (k) {
            "theme" -> v in setOf("system", "light", "dark")
            "pc_on" -> v == "0" || v == "1"
            "pc_target" -> v.toIntOrNull()?.let { it in 50..100 } == true
            "av_long_h" -> v.toIntOrNull()?.let { it in 1..24 } == true
            "av_vac", "av_long", "av_maint", "av_lowbat" -> v == "0" || v == "1"
            "layout2" -> try {
                val o = JsonFmt.parseToJsonElement(v).jsonObject
                o["root"]!!.jsonArray; o["folders"]!!.jsonArray; true
            } catch (_: Exception) { false }
            else -> true
        }
    }

    fun nombreArchivo(): String = "Casa copia " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date()) + ".json"

    fun armar(ctx: Context): String {
        Schedules.init(ctx)
        val datos = linkedMapOf<String, JsonPrimitive>()
        for ((k, v) in Store.all()) if (permitida(k) && valida(k, v)) datos[k] = JsonPrimitive(v)
        // Horarios fijos (los temporizadores de una sola vez no se copian)
        val fijos = Schedules.visible().map { it.toJson() }
        return JsonObject(mapOf(
            "formato" to JsonPrimitive(FORMATO),
            "version" to JsonPrimitive(1),
            "app" to JsonPrimitive(BuildConfig.VERSION_NAME),
            "fecha" to JsonPrimitive(System.currentTimeMillis()),
            "datos" to JsonObject(datos),
            "horarios" to kotlinx.serialization.json.JsonArray(fijos),
        )).toString()
    }

    data class Resultado(val ok: Boolean, val texto: String)

    /** Aplica una copia. Solo pisa lo que trae el archivo; lo que no trae queda como está. */
    fun aplicar(ctx: Context, texto: String): Resultado {
        val o = try { JsonFmt.parseToJsonElement(texto).jsonObject } catch (_: Exception) {
            return Resultado(false, "Ese archivo no es una copia de Casa.")
        }
        if (o["formato"]?.jsonPrimitive?.content != FORMATO) return Resultado(false, "Ese archivo no es una copia de Casa.")
        val datos = (o["datos"] as? JsonObject) ?: JsonObject(emptyMap())
        val nuevos = linkedMapOf<String, String>()
        for ((k, e) in datos) {
            val v = (e as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
            if (permitida(k) && valida(k, v)) nuevos[k] = v
        }
        val horarios = (o["horarios"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull {
            try { Schedule.fromJson(it.jsonObject).takeIf { s -> !s.temp } } catch (_: Exception) { null }
        }
        if (nuevos.isEmpty() && horarios == null) return Resultado(false, "La copia está vacía. No cambié nada.")

        Store.putAll(nuevos)
        if (horarios != null) Schedules.replaceFixed(ctx, horarios)

        // Que la app muestre lo restaurado sin cerrarla
        ThemeState.load()
        Layout.reload()
        Looks.version.value++
        try { Widgets.refreshAll(ctx); Widgets.refreshTiles(ctx) } catch (_: Throwable) {}
        Casa.refresh(full = true)

        val carpetas = Layout.folders.size
        val h = horarios?.size ?: Schedules.visible().size
        return Resultado(true, "Listo. Restauré $carpetas carpetas y $h horarios.")
    }
}

@Composable
fun RespaldoCard() {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf(false) }
    var pedirArchivo by remember { mutableStateOf(false) }

    fun avisar(t: String, malo: Boolean) { Casa.main { msg = t; err = malo } }

    val guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val texto = Respaldo.armar(ctx)
        thread {
            try {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(texto.toByteArray()) }
                avisar("Copia guardada.", false)
            } catch (_: Exception) { avisar("No pude guardar la copia. Probá de nuevo.", true) }
        }
    }
    val abrir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        thread {
            val texto = try {
                ctx.contentResolver.openInputStream(uri)!!.use { s -> s.readBytes().takeIf { it.size < 2_000_000 }?.decodeToString() }
            } catch (_: Exception) { null }
            if (texto == null) { avisar("No pude leer ese archivo.", true); return@thread }
            Casa.main {
                val r = Respaldo.aplicar(ctx, texto)
                msg = r.texto; err = !r.ok
            }
        }
    }

    FoldCard("Copia de tu armado", "Guardar o restaurar", Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Guarda carpetas, orden, horarios, íconos, colores, nombres y ajustes en un archivo. Elegí Drive al guardarla y, si cambiás de celu o reinstalás, la restaurás desde acá. No lleva tus sesiones ni claves.",
                color = C.Sub, fontSize = 13.sp,
            )
            msg?.let { Text(it, color = if (err) C.Red else C.Text, fontSize = 13.sp) }
            BigButton("Guardar copia", Modifier.fillMaxWidth()) { msg = null; guardar.launch(Respaldo.nombreArchivo()) }
            BigButton("Restaurar", Modifier.fillMaxWidth(), filled = false) { msg = null; pedirArchivo = true }
        }
    }

    if (pedirArchivo) AlertDialog(
        onDismissRequest = { pedirArchivo = false },
        containerColor = C.Card,
        title = { Text("Restaurar una copia", color = C.Text, fontWeight = FontWeight.SemiBold) },
        text = { Text("Reemplaza tus carpetas, orden, horarios, íconos y ajustes por los de la copia. Tus cuentas y equipos no se tocan.", color = C.Sub) },
        confirmButton = {
            TextButton({ pedirArchivo = false; abrir.launch(arrayOf("*/*")) }) { Text("Elegir archivo", color = C.Amber, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton({ pedirArchivo = false }) { Text("Cancelar", color = C.Sub) } },
    )
}
