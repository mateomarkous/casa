package ar.mateo.casa

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.thread

// ---------------- Íconos y colores propios ----------------

data class Tint(val id: String, val top: Color, val bottom: Color, val solid: Color)

object Looks {
    val tints = listOf(
        Tint("blue", Color(0xFF5C8EFF), Color(0xFF2D5DE8), Color(0xFF3D73FF)),
        Tint("violet", Color(0xFF9282FF), Color(0xFF5A45E6), Color(0xFF7462F5)),
        Tint("green", Color(0xFF45DB9C), Color(0xFF12A36A), Color(0xFF22B97B)),
        Tint("orange", Color(0xFFFFB45E), Color(0xFFF0761A), Color(0xFFF7922E)),
        Tint("pink", Color(0xFFFF82B5), Color(0xFFE5457F), Color(0xFFF2609A)),
        Tint("teal", Color(0xFF52D3EA), Color(0xFF1C9AC2), Color(0xFF34B5D6)),
    )
    val icons = listOf("bulb", "lamp", "plug", "battery", "charger", "tv", "fan", "switch", "vacuum", "star", "moon", "bolt", "heart")

    /** Para que la pantalla se redibuje al cambiar algo. */
    val version = mutableStateOf(0)

    fun icon(key: String): String? { version.value; return Store.getString("icon:$key") }
    fun tintId(key: String): String? { version.value; return Store.getString("tint:$key") }
    fun setIcon(key: String, v: String) { Store.putString("icon:$key", v); version.value++ }
    fun setTint(key: String, v: String) { Store.putString("tint:$key", v); version.value++ }

    fun tint(key: String, kind: Kind?): Tint =
        tints.firstOrNull { it.id == tintId(key) } ?: if (kind == Kind.VACUUM) tints[1] else tints[0]

    fun defaultIcon(kind: Kind) = when (kind) {
        Kind.LIGHT -> "bulb"; Kind.PLUG -> "plug"; Kind.SWITCH -> "switch"; Kind.VACUUM -> "vacuum"; Kind.OTHER -> "star"
    }
    /** El que eligió Mateo; si no eligió, un enchufe se dibuja según su nombre: cargador = batería, luz = lamparita. */
    fun iconFor(it: Item): String {
        icon(it.key)?.let { i -> return i }
        if (it.kind == Kind.PLUG) {
            val n = "${it.label} ${it.dev.name}".lowercase()
            if ("cargador" in n) return "battery"
            if (Regex("\\b(luz|luces|led|l[aá]mparas?|velador)\\b").containsMatchIn(n)) return "bulb"
        }
        return defaultIcon(it.kind)
    }
}

fun DrawScope.drawIcon(name: String, color: Color) {
    val w = size.minDimension
    val st = Stroke(w * 0.09f, cap = StrokeCap.Round)
    when (name) {
        "bulb" -> drawKind(Kind.LIGHT, color)
        "plug" -> drawKind(Kind.PLUG, color)
        "switch" -> drawKind(Kind.SWITCH, color)
        "vacuum" -> drawKind(Kind.VACUUM, color)
        "lamp" -> {
            val p = Path().apply { moveTo(w * 0.3f, w * 0.1f); lineTo(w * 0.7f, w * 0.1f); lineTo(w * 0.85f, w * 0.45f); lineTo(w * 0.15f, w * 0.45f); close() }
            drawPath(p, color, style = st)
            drawLine(color, Offset(w / 2, w * 0.45f), Offset(w / 2, w * 0.88f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w * 0.3f, w * 0.92f), Offset(w * 0.7f, w * 0.92f), st.width, StrokeCap.Round)
        }
        "battery" -> {
            drawRoundRect(color, Offset(w * 0.04f, w * 0.24f), Size(w * 0.8f, w * 0.52f), CornerRadius(w * 0.14f), style = st)
            drawLine(color, Offset(w * 0.96f, w * 0.42f), Offset(w * 0.96f, w * 0.58f), st.width, StrokeCap.Round)
            val p = Path().apply { moveTo(w * 0.49f, w * 0.34f); lineTo(w * 0.34f, w * 0.52f); lineTo(w * 0.54f, w * 0.52f); lineTo(w * 0.4f, w * 0.67f) }
            drawPath(p, color, style = Stroke(w * 0.08f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        "charger" -> {
            drawRoundRect(color, Offset(w * 0.25f, w * 0.05f), Size(w * 0.5f, w * 0.9f), CornerRadius(w * 0.1f), style = st)
            val p = Path().apply { moveTo(w * 0.55f, w * 0.22f); lineTo(w * 0.4f, w * 0.52f); lineTo(w * 0.6f, w * 0.52f); lineTo(w * 0.45f, w * 0.8f) }
            drawPath(p, color, style = Stroke(w * 0.08f, cap = StrokeCap.Round))
        }
        "tv" -> {
            drawRoundRect(color, Offset(w * 0.05f, w * 0.15f), Size(w * 0.9f, w * 0.6f), CornerRadius(w * 0.1f), style = st)
            drawLine(color, Offset(w * 0.3f, w * 0.92f), Offset(w * 0.7f, w * 0.92f), st.width, StrokeCap.Round)
        }
        "fan" -> {
            for (i in 0 until 3) {
                val a = Math.toRadians(i * 120.0 - 90)
                val c = Offset(w / 2 + (kotlin.math.cos(a) * w * 0.22f).toFloat(), w / 2 + (kotlin.math.sin(a) * w * 0.22f).toFloat())
                drawCircle(color, w * 0.18f, c, style = st)
            }
            drawCircle(color, w * 0.07f, Offset(w / 2, w / 2))
        }
        "star" -> {
            val p = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) w * 0.46f else w * 0.2f
                val a = Math.toRadians(i * 36.0 - 90)
                val x = w / 2 + (kotlin.math.cos(a) * r).toFloat(); val y = w / 2 + (kotlin.math.sin(a) * r).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close(); drawPath(p, color, style = st)
        }
        "moon" -> {
            val a = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(w / 2, w / 2), w * 0.42f)) }
            val b = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.72f, w * 0.3f), w * 0.36f)) }
            drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, a, b), color)
        }
        "bolt" -> {
            val p = Path().apply { moveTo(w * 0.6f, w * 0.03f); lineTo(w * 0.2f, w * 0.56f); lineTo(w * 0.5f, w * 0.56f); lineTo(w * 0.4f, w * 0.97f); lineTo(w * 0.8f, w * 0.42f); lineTo(w * 0.5f, w * 0.42f); close() }
            drawPath(p, color)
        }
        "heart" -> {
            val p = Path().apply {
                moveTo(w / 2, w * 0.88f)
                cubicTo(w * 0.05f, w * 0.55f, w * 0.05f, w * 0.12f, w / 2, w * 0.3f)
                cubicTo(w * 0.95f, w * 0.12f, w * 0.95f, w * 0.55f, w / 2, w * 0.88f)
                close()
            }
            drawPath(p, color)
        }
        else -> drawKind(Kind.OTHER, color)
    }
}

// ---------------- Temporizadores rápidos ----------------

object Timers {
    /** mode 0 = prender por [secs]; mode 1 = cambiar de estado dentro de [secs]. */
    fun set(ctx: Context, it: Item, secs: Long, mode: Int) {
        val code = it.code ?: return
        val cd = it.dev.countdownFor(code)
        if (mode == 0) {
            if (cd != null) Casa.send(it.dev.id, code to true, cd to secs)
            else { Casa.send(it.dev.id, code to true); temp(ctx, it, secs, false) }
        } else {
            if (cd != null) Casa.send(it.dev.id, cd to secs) else temp(ctx, it, secs, !it.on)
        }
    }

    fun cancel(ctx: Context, it: Item) {
        val code = it.code ?: return
        it.dev.countdownFor(code)?.let { cd -> if ((it.dev.num(cd) ?: 0) > 0) Casa.send(it.dev.id, cd to 0) }
        Schedules.removeTemp(ctx, it.dev.id)
    }

    fun remaining(it: Item): Long {
        val code = it.code ?: return 0
        val cd = it.dev.countdownFor(code)?.let { c -> it.dev.num(c) } ?: 0
        return if (cd > 0) cd else Schedules.tempRemaining(it.dev.id)
    }

    private fun temp(ctx: Context, it: Item, secs: Long, target: Boolean) {
        Schedules.init(ctx)
        val at = System.currentTimeMillis() + secs * 1000
        val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val s = Schedule(
            id = System.currentTimeMillis(), deviceId = it.dev.id, deviceName = it.label,
            hour = c.get(java.util.Calendar.HOUR_OF_DAY), minute = c.get(java.util.Calendar.MINUTE), days = 0,
            label = if (target) "Prender" else "Apagar", commands = listOf(it.code!! to JsonPrimitive(target)),
            at = at, temp = true,
        )
        Casa.main { Schedules.upsert(s) }
    }
}

private val TIMES = listOf(15 * 60L to "15 min", 30 * 60L to "30 min", 3600L to "1 h", 2 * 3600L to "2 h", 4 * 3600L to "4 h")

// ---------------- Hoja rápida (mantener apretado) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSheet(key: String, byKey: Map<String, Item>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isFolder = Layout.isFolder(key)
    val folder = if (isFolder) Layout.folders[Layout.fid(key)] else null
    val item = if (!isFolder) byKey[key] else null
    if (folder == null && item == null) { onClose(); return }
    val items = folder?.items?.mapNotNull { byKey[it] } ?: listOfNotNull(item)
    val sw = items.filter { it.switchable }
    val on = sw.any { it.on }
    val tint = Looks.tint(key, item?.kind)

    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = C.Card, dragHandle = {
        Box(Modifier.padding(top = 12.dp).size(40.dp, 5.dp).clip(RoundedCornerShape(50)).background(C.Line))
    }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 18.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Encabezado
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(if (on) tint.solid else C.Card2),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(26.dp)) {
                        if (item != null) drawIcon(Looks.iconFor(item), if (on) Color.White else C.Sub)
                        else drawIcon("star", if (on) Color.White else C.Sub)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(folder?.name ?: item!!.label, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (item != null) item.status() else if (on) "${sw.count { it.on }} de ${sw.size} prendidos" else "Todo apagado",
                        color = C.Sub, fontSize = 14.sp,
                    )
                }
                if (sw.isNotEmpty()) ToggleSwitch(on, tint.solid) { v -> setItems(sw, v); Haptics.tick(ctx) }
            }

            // Temporizador
            if (sw.isNotEmpty()) {
                val rem = sw.maxOfOrNull { Timers.remaining(it) } ?: 0
                if (rem > 0) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(tint.solid.copy(alpha = 0.14f)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text((if (on) "Se apaga en " else "Se prende en ") + fmtDuration(rem), color = C.Text, fontSize = 15.sp,
                            fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text("Cancelar", color = tint.solid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { sw.forEach { Timers.cancel(ctx, it) } }.padding(6.dp))
                    }
                }
                SheetLabel("Prender por")
                TimeChips(tint) { s -> sw.forEach { Timers.set(ctx, it, s, 0) }; Haptics.tick(ctx); onClose() }
                SheetLabel(if (on) "Apagar dentro de" else "Prender dentro de")
                TimeChips(tint) { s -> sw.forEach { Timers.set(ctx, it, s, 1) }; Haptics.tick(ctx); onClose() }
            }

            // Personalizar
            SheetLabel("Color")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(Looks.tints, key = { it.id }) { t ->
                    val sel = t.id == tint.id
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(t.solid)
                            .border(3.dp, if (sel) C.Text else Color.Transparent, CircleShape)
                            .clickable { Looks.setTint(key, t.id) },
                    )
                }
            }
            if (item != null) {
                SheetLabel("Ícono")
                val cur = Looks.iconFor(item)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(Looks.icons) { ic ->
                        val sel = ic == cur
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(if (sel) tint.solid else C.Card2)
                                .clickable { Looks.setIcon(key, ic) },
                            contentAlignment = Alignment.Center,
                        ) { Canvas(Modifier.size(22.dp)) { drawIcon(ic, if (sel) Color.White else C.Sub) } }
                    }
                }
            }

            BigButton(if (folder != null) "Abrir carpeta" else "Ver todo el equipo", Modifier.fillMaxWidth().padding(top = 6.dp), filled = false) {
                onClose()
                if (folder != null) Nav.go(Screen.Folder(folder.id)) else Nav.go(Screen.DeviceDetail(item!!.dev.id))
            }
        }
    }
}

@Composable
private fun SheetLabel(t: String) =
    Text(t.uppercase(), color = C.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(top = 4.dp))

@Composable
private fun TimeChips(tint: Tint, onPick: (Long) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(TIMES) { (s, label) ->
            Box(
                Modifier.height(42.dp).clip(RoundedCornerShape(50)).background(C.Card2).clickable { onPick(s) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

object Haptics {
    fun tick(ctx: Context) {
        try {
            val v = if (android.os.Build.VERSION.SDK_INT >= 31)
                ctx.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") ctx.getSystemService(android.os.Vibrator::class.java)
            v.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_TICK))
        } catch (_: Throwable) {}
    }
    fun heavy(ctx: Context) {
        try {
            val v = if (android.os.Build.VERSION.SDK_INT >= 31)
                ctx.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") ctx.getSystemService(android.os.Vibrator::class.java)
            v.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_HEAVY_CLICK))
        } catch (_: Throwable) {}
    }
}

// ---------------- Widget y botón rápido ----------------

/** Lo que muestran el widget y el botón de la cortina, guardado para usarlo sin abrir la app. */
object Widgets {
    data class Target(val dev: String, val code: String, val home: String)
    /** vac = la aspiradora (tocar: limpiar o volver a la base). sub = la línea de estado chiquita. */
    data class Entry(val name: String, val icon: String, val tint: String, val on: Boolean, val targets: List<Target>, val sub: String = "", val vac: Boolean = false, val key: String = "")

    private const val MAX = 6
    const val VAC = "__vac"

    /** Lo llama la app cada vez que cambia algo en la pantalla principal. */
    fun publish(ctx: Context, rootKeys: List<String>, byKey: Map<String, Item>) {
        val entries = rootKeys.mapNotNull { k ->
            if (Layout.isFolder(k)) {
                val f = Layout.folders[Layout.fid(k)] ?: return@mapNotNull null
                val its = f.items.mapNotNull { byKey[it] }.filter { it.code != null }
                if (its.isEmpty()) null else {
                    val n = its.count { it.on }
                    Entry(f.name, Looks.icon(k) ?: "star", Looks.tint(k, null).id, n > 0, its.map { it.target() }, folderSub(n, its.size), key = k)
                }
            } else {
                val it = byKey[k] ?: return@mapNotNull null
                when {
                    it.kind == Kind.VACUUM -> Entry(it.label, Looks.iconFor(it), Looks.tint(k, it.kind).id, it.dev.vacuumActive(),
                        listOf(Target(it.dev.id, VAC, it.dev.homeId)), vacSub(it.dev), vac = true, key = k)
                    it.code != null -> Entry(it.label, Looks.iconFor(it), Looks.tint(k, it.kind).id, it.on, listOf(it.target()), itemSub(it.dev, it.code, it.on), key = k)
                    else -> null
                }
            }
        }
        val all = byKey.values.filter { it.code != null }
        // no pisar lo que el widget acaba de mandar y la nube todavía no confirmó
        val keep = entries.map { e -> pendingFor(e.key)?.let { t -> if (t != e.on) e.copy(on = t) else e } ?: e }
        save(ctx, "qs_all", keep)
        save(ctx, "widget", keep.take(MAX))
        Shortcuts.update(ctx, keep)
        val n = all.count { it.on }
        save(ctx, "widget_all", listOf(Entry("Todo", "bolt", "blue", n > 0, all.map { it.target() }, folderSub(n, all.size), key = "all")))
        refreshAll(ctx)
    }

    private fun Item.target() = Target(dev.id, code!!, dev.homeId)

    private fun folderSub(n: Int, total: Int) = when { n == 0 -> "Apagado"; n == total -> if (total == 1) "Prendido" else "Todos prendidos"; else -> "$n de $total prendidos" }

    private fun itemSub(d: Device, code: String, on: Boolean): String {
        val cd = d.countdownFor(code)?.let { d.num(it) } ?: 0L
        return when {
            !d.online -> "Sin conexión"
            cd > 0 -> (if (on) "Se apaga en " else "Se prende en ") + fmtDuration(cd)
            on -> "Prendido"
            else -> "Apagado"
        }
    }

    private fun vacSub(d: Device): String {
        if (!d.online) return "Sin conexión"
        d.faults().firstOrNull()?.let { return it }
        val st = d.str("status")?.let { label(it) } ?: if (d.vacuumCleaning()) "Limpiando" else "En espera"
        return d.battery()?.let { "$st · $it%" } ?: st
    }

    /** Actualiza el estado del widget con los equipos recién leídos (lo llaman la app y los avisos). */
    fun sync(ctx: Context, devices: List<Device>) {
        val byId = devices.associateBy { it.id }
        fun upd(e: Entry): Entry {
            val fresh = if (e.vac) {
                val d = byId[e.targets.first().dev] ?: return e
                e.copy(on = d.vacuumActive(), sub = vacSub(d))
            } else {
                val known = e.targets.filter { byId.containsKey(it.dev) }
                if (known.isEmpty()) return e
                val states = known.map { t -> byId[t.dev]!!.bool(t.code) == true }
                val on = states.any { it }
                val sub = if (e.targets.size == 1) itemSub(byId[known[0].dev]!!, known[0].code, on) else folderSub(states.count { it }, e.targets.size)
                e.copy(on = on, sub = sub)
            }
            // si se tocó hace poco y la nube todavía no lo refleja, se mantiene lo tocado
            val p = pendingFor(e.key)
            if (p != null) {
                if (fresh.on == p) clearPending(e.key) else return e
            }
            return fresh
        }
        var changed = false
        for (k in listOf("widget", "widget_all", "qs_all")) {
            val l = load(ctx, k)
            val nl = l.map { upd(it) }
            if (nl != l) { save(ctx, k, nl); changed = true }
        }
        Store.putString("w_ts", System.currentTimeMillis().toString())
        if (changed) refreshAll(ctx)
    }

    // ---- lo que se tocó y espera confirmación de la nube (máx. 20 s) ----
    fun setPending(key: String, target: Boolean) { if (key.isNotEmpty()) Store.putString("wp:$key", "${if (target) 1 else 0}:${System.currentTimeMillis() + 20_000}") }
    fun clearPending(key: String) { Store.putString("wp:$key", "") }
    fun pendingFor(key: String): Boolean? {
        if (key.isEmpty()) return null
        val v = Store.getString("wp:$key")?.takeIf { it.isNotEmpty() } ?: return null
        val (t, until) = v.split(":").let { it[0] to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
        if (System.currentTimeMillis() > until) { clearPending(key); return null }
        return t == "1"
    }

    /** Después de tocar algo: pregunta a la nube hasta que lo confirme (o pasen ~10 s). */
    fun settle(ctx: Context, key: String) {
        repeat(5) {
            Thread.sleep(2000)
            Watcher.fresh(ctx.applicationContext)?.let { sync(ctx, it) }
            if (pendingFor(key) == null) return
        }
        clearPending(key)
        Watcher.fresh(ctx.applicationContext)?.let { sync(ctx, it) }
    }

    fun save(ctx: Context, key: String, l: List<Entry>) {
        Store.init(ctx)
        Store.putString(key, JsonArray(l.map { e ->
            JsonObject(mapOf(
                "n" to JsonPrimitive(e.name), "i" to JsonPrimitive(e.icon), "c" to JsonPrimitive(e.tint), "o" to JsonPrimitive(e.on),
                "s" to JsonPrimitive(e.sub), "v" to JsonPrimitive(e.vac), "k" to JsonPrimitive(e.key),
                "t" to JsonArray(e.targets.map { t -> JsonArray(listOf(JsonPrimitive(t.dev), JsonPrimitive(t.code), JsonPrimitive(t.home))) }),
            ))
        }).toString())
    }

    fun load(ctx: Context, key: String = "widget"): MutableList<Entry> {
        Store.init(ctx)
        val raw = Store.getString(key) ?: return mutableListOf()
        return try {
            Json.parseToJsonElement(raw).jsonArray.map { e ->
                val o = e.jsonObject
                Entry(o["n"]!!.jsonPrimitive.content, o["i"]!!.jsonPrimitive.content, o["c"]!!.jsonPrimitive.content,
                    o["o"]!!.jsonPrimitive.content == "true",
                    o["t"]!!.jsonArray.map { t -> val a = t.jsonArray; Target(a[0].jsonPrimitive.content, a[1].jsonPrimitive.content, a[2].jsonPrimitive.content) },
                    o["s"]?.jsonPrimitive?.content ?: "", o["v"]?.jsonPrimitive?.content == "true", o["k"]?.jsonPrimitive?.content ?: "")
            }.toMutableList()
        } catch (_: Exception) { mutableListOf() }
    }

    /** Prende o apaga una entrada leyendo antes cómo está de verdad. Devuelve el estado nuevo, o null si no se pudo. */
    fun toggle(ctx: Context, e: Entry): Boolean? {
        Store.init(ctx)
        Registro.add(if (e.vac) Registro.ASPIRADORA else Registro.EQUIPOS, "Tocaste ${e.name} en el widget, la cortina o un acceso")
        val apis = Casa.allApis(ctx)
        if (e.vac) {
            val t = e.targets.first()
            var d: Device? = null
            for (api in apis) {
                try { d = api.devicesById(listOf(t.dev)) { t.home }.firstOrNull(); if (d != null) break } catch (_: Exception) {}
            }
            // las funciones (modo, base) vienen de la copia guardada
            val full = DeviceCache.read().firstOrNull { it.id == t.dev }?.let { c -> d?.let { c.copy(status = it.status, online = it.online) } ?: c } ?: return e.on
            return if (full.vacuumActive()) {
                if (Bg.send(ctx, full.id, full.vacuumStopCmds())) false else null
            } else {
                if (full.autoStartCmds()?.let { Limpieza.arrancarBg(ctx, full, it) } == true) true else null
            }
        }
        val tuya = e.targets.filter { !it.dev.startsWith(GHome.PREFIX) }
        var anyOn = false
        var known = false
        val homes = tuya.associate { it.dev to it.home }
        for (api in apis) {
            try {
                val ds = api.devicesById(tuya.map { it.dev }.distinct()) { homes[it] ?: "" }
                ds.forEach { d -> tuya.filter { it.dev == d.id }.forEach { t -> known = true; if (d.bool(t.code) == true) anyOn = true } }
            } catch (_: Exception) {}
        }
        if (!known) anyOn = e.on
        val target = !anyOn
        return if (apply(ctx, e, target) == 0) target else null
    }

    /** Lleva una entrada a un estado (en la aspiradora: true = limpiar, false = apagarla donde está). Devuelve false si no se pudo. */
    fun set(ctx: Context, e: Entry, target: Boolean): Boolean {
        Store.init(ctx)
        Registro.add(if (e.vac) Registro.ASPIRADORA else Registro.EQUIPOS, "Tocaste ${e.name} en el widget o la cortina")
        if (!e.vac) return apply(ctx, e, target) == 0
        val t = e.targets.first()
        val d = DeviceCache.read().firstOrNull { it.id == t.dev } ?: return false
        val now = Watcher.fresh(ctx)?.firstOrNull { it.id == d.id }?.let { f -> d.copy(status = f.status) } ?: d
        return if (target) now.autoStartCmds()?.let { Limpieza.arrancarBg(ctx, now, it) } == true
        else Bg.send(ctx, d.id, now.vacuumStopCmds())
    }

    /** Prende (true) o apaga (false) todo lo de una entrada. Devuelve cuántos equipos no aceptaron la orden. */
    fun apply(ctx: Context, e: Entry, target: Boolean): Int {
        val tuya = e.targets.filter { !it.dev.startsWith(GHome.PREFIX) && it.code != VAC }
        val google = e.targets.filter { it.dev.startsWith(GHome.PREFIX) }
        val apis = Casa.allApis(ctx)
        var fallas = 0
        tuya.groupBy { it.dev }.forEach { (dev, ts) ->
            var ok = false
            for (api in apis) {
                try { api.send(dev, ts.map { it.code to target }); ok = true; break } catch (_: Exception) {}
            }
            if (!ok) fallas++
        }
        google.forEach { t ->
            try { kotlinx.coroutines.runBlocking { GHome.apply(ctx, t.dev, listOf(t.code to target), !target) } } catch (_: Throwable) { fallas++ }
        }
        return fallas
    }

    /**
     * Aviso corto cuando una orden del widget, la cortina o un atajo no llegó (desde la compilación #75).
     * Solo aparece después de que tocaste algo: no revisa nada por su cuenta.
     */
    fun aviso(ctx: Context, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { android.widget.Toast.makeText(ctx.applicationContext, msg, android.widget.Toast.LENGTH_LONG).show() } catch (_: Throwable) {}
        }
    }

    /** Texto del aviso: "No pude prender Living" / "No pude arrancar la aspiradora". */
    fun noPude(e: Entry, target: Boolean): String =
        "No pude " + (if (e.vac) (if (target) "arrancar " else "apagar ") else if (target) "prender " else "apagar ") + e.name +
            ". Revisá que tenga internet y probá de nuevo."

    fun refreshAll(ctx: Context) {
        try {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, CasaWidget::class.java))
            if (ids.isNotEmpty()) m.updateAppWidget(ids, views(ctx))
        } catch (_: Throwable) {}
        refreshTiles(ctx)
    }

    fun refreshTiles(ctx: Context) {
        for (c in listOf(CasaTile::class.java, MeVoyTile::class.java, VacTile::class.java, Fav1Tile::class.java, Fav2Tile::class.java, Fav3Tile::class.java)) {
            try { TileService.requestListeningState(ctx, ComponentName(ctx, c)) } catch (_: Throwable) {}
        }
    }

    /** Dibuja un ícono de la app como imagen para el widget. */
    private fun iconBitmap(name: String, color: Color): android.graphics.Bitmap {
        val px = 96
        val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = androidx.compose.ui.graphics.Canvas(bmp.asImageBitmap())
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, canvas, Size(px.toFloat(), px.toFloat()),
        ) { drawIcon(name, color) }
        return bmp
    }

    fun views(ctx: Context): RemoteViews {
        val rv = RemoteViews(ctx.packageName, R.layout.widget_casa)
        val list = load(ctx)
        rv.removeAllViews(R.id.wrows)
        val onN = list.count { it.on }
        val sum = when { list.isEmpty() -> ""; onN == 0 -> "Todo apagado"; onN == 1 -> "1 prendido"; else -> "$onN prendidos" }
        val ts = Store.getString("w_ts")?.toLongOrNull()?.let {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = it }
            "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
        }
        rv.setTextViewText(R.id.wsum, if (Store.getString("w_busy") == "1") "Actualizando…" else listOfNotNull(sum.ifEmpty { null }, ts?.let { "act. $it" }).joinToString(" · "))
        rv.setViewVisibility(R.id.wempty, if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE)
        val cols = when (list.size) { 1 -> 1; 2, 4 -> 2; else -> 3 }
        list.chunked(cols).forEachIndexed { r, rowItems ->
            val row = RemoteViews(ctx.packageName, R.layout.widget_row)
            for (c in 0 until cols) {
                val i = r * cols + c
                val e = rowItems.getOrNull(c)
                val tile = RemoteViews(ctx.packageName, R.layout.widget_tile)
                if (e == null) {
                    tile.setViewVisibility(R.id.wt, android.view.View.INVISIBLE)
                } else {
                    val tint = Looks.tints.firstOrNull { it.id == e.tint } ?: Looks.tints[0]
                    tile.setInt(R.id.wt, "setBackgroundResource", if (e.on) bgFor(e.tint) else R.drawable.w_off)
                    tile.setImageViewBitmap(R.id.wticon, iconBitmap(e.icon, if (e.on) Color.White else tint.solid))
                    tile.setInt(R.id.wtdot, "setBackgroundResource", if (e.on) R.drawable.w_dot_on else R.drawable.w_dot_off)
                    tile.setTextViewText(R.id.wtname, e.name)
                    // apagado: color del archivo de colores, que sigue el modo claro u oscuro del celu
                    if (e.on) tile.setTextColor(R.id.wtname, 0xFFFFFFFF.toInt())
                    tile.setTextViewText(R.id.wtsub, e.sub.ifBlank { if (e.on) "Prendido" else "Apagado" })
                    if (e.on) tile.setTextColor(R.id.wtsub, 0xD9FFFFFF.toInt())
                    val pi = PendingIntent.getBroadcast(ctx, 100 + i,
                        Intent(ctx, CasaWidget::class.java).setAction(ACTION).putExtra("i", i),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    tile.setOnClickPendingIntent(R.id.wt, pi)
                }
                row.addView(R.id.wrow, tile)
            }
            rv.addView(R.id.wrows, row)
        }
        val open = PendingIntent.getActivity(ctx, 99, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        rv.setOnClickPendingIntent(R.id.wtitle, open)
        rv.setOnClickPendingIntent(R.id.wempty, open)
        val refresh = PendingIntent.getBroadcast(ctx, 98, Intent(ctx, CasaWidget::class.java).setAction(REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        rv.setOnClickPendingIntent(R.id.wrefresh, refresh)
        return rv
    }

    private fun bgFor(tint: String) = when (tint) {
        "violet" -> R.drawable.w_on_violet; "green" -> R.drawable.w_on_green; "orange" -> R.drawable.w_on_orange
        "pink" -> R.drawable.w_on_pink; "teal" -> R.drawable.w_on_teal; else -> R.drawable.w_on
    }

    const val ACTION = "ar.mateo.casa.WIDGET_TOGGLE"
    const val REFRESH = "ar.mateo.casa.WIDGET_REFRESH"
}

class CasaWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        m.updateAppWidget(ids, Widgets.views(ctx))
        // al poner o agrandar el widget, trae el estado real
        val pending = goAsync()
        thread { try { Watcher.fresh(ctx.applicationContext)?.let { Widgets.sync(ctx, it) } } finally { pending.finish() } }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        when (intent.action) {
            Widgets.REFRESH -> {
                Haptics.tick(ctx)
                Store.init(ctx)
                Store.putString("w_busy", "1")
                Widgets.refreshAll(ctx)
                val pending = goAsync()
                thread {
                    try { Watcher.fresh(ctx.applicationContext)?.let { Widgets.sync(ctx, it) } }
                    catch (_: Throwable) {}
                    finally { Store.putString("w_busy", "0"); Widgets.refreshAll(ctx); pending.finish() }
                }
            }
            Widgets.ACTION -> {
                val i = intent.getIntExtra("i", -1)
                val list = Widgets.load(ctx)
                val e = list.getOrNull(i) ?: return
                // respuesta inmediata en pantalla, después la orden real
                list[i] = e.copy(on = !e.on, sub = if (e.vac) (if (e.on) "Apagando…" else "Arrancando…") else if (e.on) "Apagando…" else "Prendiendo…")
                Widgets.save(ctx, "widget", list)
                Widgets.setPending(e.key, !e.on)
                Widgets.refreshAll(ctx)
                Haptics.tick(ctx)
                val pending = goAsync()
                thread {
                    try {
                        // hace lo que se ve: si estaba apagado lo prende, y al revés
                        if (!Widgets.set(ctx, e, !e.on)) Widgets.aviso(ctx, Widgets.noPude(e, !e.on))
                        // confirma con el estado real de la nube
                        Widgets.settle(ctx, e.key)
                    } catch (_: Throwable) {
                    } finally { pending.finish() }
                }
            }
        }
    }
}

