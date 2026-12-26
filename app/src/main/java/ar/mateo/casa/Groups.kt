package ar.mateo.casa

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Calendar
import kotlin.math.roundToInt

// ---------------- Modelo ----------------

/** Una "tecla" que se puede prender: un enchufe entero, o cada lado de una llave doble. */
data class Item(val dev: Device, val code: String?, val label: String) {
    val key get() = if (code == null) dev.id else "${dev.id}#$code"
    val kind get() = dev.kind()
    val on: Boolean get() = when {
        kind == Kind.VACUUM -> dev.vacuumCleaning()
        code != null -> dev.bool(code) == true
        else -> dev.isOn()
    }
    val switchable get() = dev.online && code != null
    fun status(): String {
        if (!dev.online) return "Sin conexión"
        if (code == null || kind == Kind.VACUUM) return dev.statusLine()
        val cd = dev.countdownFor(code)?.let { dev.num(it) } ?: 0L
        val temp = if (cd > 0) cd else Schedules.tempRemaining(dev.id)
        val base = if (on) "Prendido" else "Apagado"
        return if (temp > 0) "${if (on) "Se apaga" else "Se prende"} en ${fmtDuration(temp)}" else base
    }
}

fun allItems(): List<Item> = Casa.order.mapNotNull { Casa.devices[it] }.flatMap { d ->
    val pcs = d.powerCodes()
    when {
        pcs.size > 1 -> pcs.mapIndexed { i, c -> Item(d, c, d.switchName(c, i, pcs.size)) }
        pcs.size == 1 -> listOf(Item(d, pcs[0], d.name))
        else -> listOf(Item(d, null, d.name))
    }
}

fun kindPlural(k: Kind) = when (k) {
    Kind.LIGHT -> "Luces"; Kind.PLUG -> "Enchufes"; Kind.SWITCH -> "Llaves"; Kind.VACUUM -> "Aspiradora"; Kind.OTHER -> "Otros"
}

/** Manda prender/apagar a varias teclas, juntando las de un mismo equipo en un solo envío. */
/** Botón "Deshacer" que aparece unos segundos después de Apagar/Prender todo o Me voy. */
object Undo {
    val msg = mutableStateOf<String?>(null)
    val stamp = mutableStateOf(0L)
    private var restore: (() -> Unit)? = null
    fun offer(text: String, r: () -> Unit) { restore = r; msg.value = text; stamp.value = System.currentTimeMillis() }
    fun run() { val r = restore; clear(); r?.invoke() }
    fun clear() { restore = null; msg.value = null }

    /** Prende o apaga [items] y ofrece volver cada uno a como estaba. */
    fun setAll(items: List<Item>, on: Boolean, text: String) {
        val changed = items.filter { it.switchable && it.on != on }
        setItems(changed, on)
        if (changed.isNotEmpty()) offer(text) { setItems(changed, !on) }
    }
}

/** Barra "Deshacer" abajo de la pantalla; se va sola a los 5 segundos. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.UndoBar(visible: Boolean) {
    val msg = Undo.msg.value
    val stamp = Undo.stamp.value
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(stamp) { if (msg != null) { kotlinx.coroutines.delay(5_000); if (Undo.stamp.value == stamp) Undo.clear() } }
    if (msg == null || !visible) return
    Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 12.dp)
            .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(22.dp)).background(C.Card)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(msg, color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Deshacer", color = C.Amber, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Haptics.tick(ctx); Undo.run() }
                .padding(horizontal = 14.dp, vertical = 12.dp))
    }
}

fun setItems(items: List<Item>, on: Boolean) {
    items.filter { it.switchable }.groupBy { it.dev.id }.forEach { (id, its) ->
        Casa.send(id, *its.map { it.code!! to on }.toTypedArray())
    }
}

data class Folder(val id: String, val name: String, val items: List<String>)

/** Cómo está ordenada la pantalla principal: equipos sueltos y carpetas ("f:<id>"). */
object Layout {
    val root = mutableStateListOf<String>()
    val folders = mutableStateMapOf<String, Folder>()
    private var loaded = false

    fun isFolder(k: String) = k.startsWith("f:")

    /** Vuelve a leer el armado guardado (después de restaurar una copia). */
    fun reload() { loaded = false; root.clear(); folders.clear(); load() }
    fun fid(k: String) = k.removePrefix("f:")

    fun load() {
        if (loaded) return
        loaded = true
        Store.getString("layout2")?.let { raw ->
            try {
                val o = Json.parseToJsonElement(raw).jsonObject
                o["folders"]!!.jsonArray.forEach { e ->
                    val f = e.jsonObject
                    val id = f["id"]!!.jsonPrimitive.content
                    folders[id] = Folder(id, f["name"]!!.jsonPrimitive.content, f["items"]!!.jsonArray.map { it.jsonPrimitive.content })
                }
                root.addAll(o["root"]!!.jsonArray.map { it.jsonPrimitive.content })
                return
            } catch (_: Exception) { root.clear(); folders.clear() }
        }
        // Pasar los grupos de la versión anterior a carpetas
        val old = Store.getString("groups") ?: return
        try {
            val used = mutableSetOf<String>()
            Json.parseToJsonElement(old).jsonArray.forEach { e ->
                val o = e.jsonObject
                val items = o["items"]!!.jsonArray.map { it.jsonPrimitive.content }.filter { used.add(it) }
                if (items.isNotEmpty()) {
                    val id = o["id"]!!.jsonPrimitive.content
                    folders[id] = Folder(id, o["name"]!!.jsonPrimitive.content, items)
                    root += "f:$id"
                }
            }
            save()
        } catch (_: Exception) {}
    }

    private fun save() {
        Store.putString("layout2", JsonObject(mapOf(
            "root" to JsonArray(root.map { JsonPrimitive(it) }),
            "folders" to JsonArray(folders.values.map {
                JsonObject(mapOf("id" to JsonPrimitive(it.id), "name" to JsonPrimitive(it.name),
                    "items" to JsonArray(it.items.map { k -> JsonPrimitive(k) })))
            }),
        )).toString())
    }

    /** Suma al final los equipos nuevos. No borra nada aunque una cuenta tarde en cargar. */
    fun sync(all: List<Item>) {
        if (all.isEmpty()) return
        val placed = root.toSet() + folders.values.flatMap { it.items }
        val add = all.map { it.key }.filter { it !in placed }
        if (add.isNotEmpty()) { root.addAll(add); save() }
    }

    private fun detach(k: String) {
        root.remove(k)
        folders.values.toList().forEach { f ->
            if (k in f.items) {
                val rest = f.items - k
                if (rest.isEmpty()) { folders.remove(f.id); root.remove("f:${f.id}") } else folders[f.id] = f.copy(items = rest)
            }
        }
    }

    fun moveRoot(a: String, b: String) {
        val i = root.indexOf(a); val j = root.indexOf(b)
        if (i < 0 || j < 0) return
        root.add(j, root.removeAt(i)); save()
    }

    fun moveInFolder(id: String, a: String, b: String) {
        val f = folders[id] ?: return
        val l = f.items.toMutableList()
        val i = l.indexOf(a); val j = l.indexOf(b)
        if (i < 0 || j < 0) return
        l.add(j, l.removeAt(i)); folders[id] = f.copy(items = l); save()
    }

    fun newFolder(name: String, keys: List<String>, at: String? = null): String {
        val id = "c" + System.currentTimeMillis().toString(36)
        val anchor = at ?: keys.firstOrNull { it in root }
        val idx = anchor?.let { root.indexOf(it) } ?: -1
        if (idx >= 0) root.add(idx, "f:$id") else root.add("f:$id")
        keys.forEach { detach(it) }
        folders[id] = Folder(id, name, keys)
        save()
        return id
    }

    fun addToFolder(id: String, keys: List<String>) {
        keys.forEach { detach(it) }
        val f = folders[id] ?: return
        folders[id] = f.copy(items = f.items + keys.filter { it !in f.items })
        save()
    }

    fun removeFromFolder(id: String, k: String) {
        val f = folders[id] ?: return
        val pos = root.indexOf("f:$id")
        detach(k)
        root.add(if (pos >= 0) (pos + 1).coerceAtMost(root.size) else root.size, k)
        save()
    }

    fun rename(id: String, name: String) { folders[id]?.let { folders[id] = it.copy(name = name); save() } }

    fun dissolve(id: String) {
        val f = folders[id] ?: return
        val pos = root.indexOf("f:$id").coerceAtLeast(0)
        root.remove("f:$id"); folders.remove(id)
        root.addAll(pos.coerceAtMost(root.size), f.items)
        save()
    }

    /** Soltar [a] encima de [b]. Devuelve el id de la carpeta nueva si se creó una. */
    fun merge(a: String, b: String): String? {
        if (isFolder(b)) {
            val keys = if (isFolder(a)) folders[fid(a)]?.items ?: emptyList() else listOf(a)
            if (isFolder(a)) { root.remove(a); folders.remove(fid(a)) }
            addToFolder(fid(b), keys)
            return null
        }
        if (isFolder(a)) return null
        return newFolder("Carpeta", listOf(b, a), at = b)
    }
}

object HomeUi {
    var editing by mutableStateOf(false)
    val selected = mutableStateListOf<String>()
    fun stop() { editing = false; selected.clear() }
}

// ---------------- Grilla que se ordena arrastrando ----------------

/**
 * Grilla de 2 columnas. Mantener apretado y arrastrar para mover.
 * Si soltás una tarjeta en el centro de otra (y [canMerge] lo permite), se llama a [onMerge].
 */
@Composable
fun ReorderGrid(
    keys: List<String>,
    editing: Boolean,
    onStartEdit: () -> Unit,
    onMove: (String, String) -> Unit,
    canMerge: (String, String) -> Boolean,
    onMerge: (String, String) -> Unit,
    onLongPress: (String) -> Unit = {},
    /** Tarjeta fija después de la última (no se ordena). */
    tail: (@Composable () -> Unit)? = null,
    tile: @Composable (key: String, highlight: Boolean) -> Unit,
) {
    val gap = 14.dp
    val tileH = 150.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tileW = (maxWidth - gap) / 2
        val dens = LocalDensity.current
        val wPx = with(dens) { tileW.toPx() }
        val hPx = with(dens) { tileH.toPx() }
        val gPx = with(dens) { gap.toPx() }
        var dragKey by remember { mutableStateOf<String?>(null) }
        var dragPos by remember { mutableStateOf(Offset.Zero) }
        var mergeKey by remember { mutableStateOf<String?>(null) }
        var hoverIdx by remember { mutableStateOf(-1) }
        var hoverAt by remember { mutableStateOf(0L) }
        val keysNow by rememberUpdatedState(keys)
        val move by rememberUpdatedState(onMove)
        val merge by rememberUpdatedState(onMerge)
        val can by rememberUpdatedState(canMerge)
        val start by rememberUpdatedState(onStartEdit)
        val longPress by rememberUpdatedState(onLongPress)
        val scope = rememberCoroutineScope()
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var moved by remember { mutableStateOf(0f) }
        fun slot(i: Int) = Offset((i % 2) * (wPx + gPx), (i / 2) * (hPx + gPx))
        val rows = (keys.size + (if (tail != null) 1 else 0) + 1) / 2
        // El temblor solo existe mientras se ordena: si no, la pantalla se redibujaría todo el tiempo y gastaría batería.
        val wiggle = if (editing) rememberInfiniteTransition(label = "w")
            .animateFloat(-1f, 1f, infiniteRepeatable(tween(150), RepeatMode.Reverse), label = "wa") else null

        Box(Modifier.fillMaxWidth().height(if (rows == 0) 0.dp else tileH * rows + gap * (rows - 1))) {
            if (tail != null) {
                val p = slot(keys.size)
                Box(Modifier.offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) }.size(tileW, tileH)) { tail() }
            }
            keys.forEachIndexed { i, k ->
                key(k) {
                    val anim = remember { Animatable(slot(i), Offset.VectorConverter) }
                    val isDrag = dragKey == k
                    LaunchedEffect(i, isDrag, wPx, hPx) {
                        if (!isDrag) anim.animateTo(slot(i), spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                    }
                    val pos = if (isDrag) dragPos else anim.value
                    Box(
                        Modifier
                            .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                            .size(tileW, tileH)
                            .zIndex(if (isDrag) 2f else 0f)
                            .graphicsLayer {
                                val s = if (isDrag) 1.06f else if (mergeKey == k) 0.92f else 1f
                                scaleX = s; scaleY = s
                                rotationZ = if (wiggle != null && !isDrag) wiggle.value * (if (i % 2 == 0) 1f else -1f) else 0f
                            }
                            .pointerInput(k) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        Haptics.heavy(ctx)
                                        dragPos = slot(keysNow.indexOf(k).coerceAtLeast(0))
                                        dragKey = k; mergeKey = null; hoverIdx = -1; moved = 0f
                                    },
                                    onDrag = drag@{ ch, amt ->
                                        ch.consume()
                                        dragPos += amt
                                        val wasStill = moved < 30f
                                        moved += amt.getDistance()
                                        if (wasStill && moved >= 30f) start()
                                        if (moved < 30f) return@drag
                                        val ks = keysNow
                                        val from = ks.indexOf(k)
                                        if (from < 0) return@drag
                                        val c = dragPos + Offset(wPx / 2, hPx / 2)
                                        val col = if (c.x > wPx + gPx / 2) 1 else 0
                                        val row = (c.y / (hPx + gPx)).toInt().coerceIn(0, (ks.size - 1) / 2)
                                        val to = (row * 2 + col).coerceIn(0, ks.lastIndex)
                                        if (to == from) { mergeKey = null; hoverIdx = -1; return@drag }
                                        val tc = slot(to) + Offset(wPx / 2, hPx / 2)
                                        val near = (c - tc).getDistance() < wPx * 0.3f
                                        if (near && can(k, ks[to])) {
                                            mergeKey = ks[to]; hoverIdx = -1
                                        } else {
                                            mergeKey = null
                                            val now = System.currentTimeMillis()
                                            if (hoverIdx != to) { hoverIdx = to; hoverAt = now }
                                            else if (now - hoverAt > 160) { move(k, ks[to]); hoverIdx = -1 }
                                        }
                                    },
                                    onDragEnd = {
                                        val p = dragPos
                                        scope.launch { anim.snapTo(p) }
                                        mergeKey?.let { t -> merge(k, t) }
                                        val still = moved < 30f
                                        dragKey = null; mergeKey = null
                                        if (still) longPress(k)
                                    },
                                    onDragCancel = {
                                        val p = dragPos
                                        scope.launch { anim.snapTo(p) }
                                        dragKey = null; mergeKey = null
                                    },
                                )
                            },
                    ) { tile(k, mergeKey == k) }
                }
            }
        }
    }
}

// ---------------- Pantalla de inicio ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDevices(onSettings: () -> Unit) {
    Layout.load()
    val loading by Casa.loading
    val all = allItems()
    val byKey = all.associateBy { it.key }
    LaunchedEffect(all.map { it.key }) { Layout.sync(all) }
    var onlyOn by rememberSaveable { mutableStateOf(false) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var askNew by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val editing = HomeUi.editing
    BackHandler(enabled = onlyOn && !editing) { onlyOn = false }
    BackHandler(enabled = editing) { HomeUi.stop() }
    val rootKeys = Layout.root.filter { if (Layout.isFolder(it)) Layout.folders.containsKey(Layout.fid(it)) else byKey.containsKey(it) }
    // El widget y el botón de la cortina se actualizan con lo que se ve acá
    val sig = rootKeys.joinToString() + all.joinToString { if (it.on) "1" else "0" } + Looks.version.value
    LaunchedEffect(sig) { if (all.isNotEmpty()) Widgets.publish(ctx, rootKeys, byKey) }
    // Tirar para actualizar: pide el estado una vez (no queda nada corriendo).
    var refreshing by remember { mutableStateOf(false) }
    val pull = rememberPullToRefreshState()
    LaunchedEffect(refreshing) { if (refreshing) { kotlinx.coroutines.delay(10_000); refreshing = false } }

    Box(Modifier.fillMaxSize().pullToRefresh(refreshing, pull, enabled = !editing) {
        refreshing = true; Haptics.tick(ctx); Casa.refresh(done = { refreshing = false })
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (editing) EditHeader { askNew = true }
            else Greeting(onSettings)
            ErrorBanner()
            if (!editing) GroupHero("Toda la casa", all, confirm = true, compact = true,
                nota = if (loading && all.isEmpty()) "Cargando…" else if (onlyOn) "Solo lo prendido · ver todo" else null,
                onResumen = { onlyOn = !onlyOn })
            if (onlyOn && !editing) {
                val on = all.filter { it.on }
                if (on.isEmpty()) Text("No hay nada prendido.", color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(6.dp, 20.dp))
                on.filter { it.kind == Kind.VACUUM }.forEach { v -> VacuumCard(v, false) { sheet = v.key } }
                on.filter { it.kind != Kind.VACUUM }.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().height(150.dp + 14.dp).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        pair.forEach { DeviceTile(it, false, false, false, Modifier.weight(1f)) { tapItem(it, ctx) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                if (rootKeys.isEmpty()) {
                    if (loading) ShimmerTiles()
                    else Text(
                        "No encontré equipos. Si recién agregaste uno en la app Tuya, esperá unos segundos.",
                        color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(6.dp, 20.dp),
                    )
                }
                // La aspiradora va fija arriba, a todo el ancho; el resto se ordena en la grilla
                val (vacKeys, gridKeys) = rootKeys.partition { byKey[it]?.kind == Kind.VACUUM }
                vacKeys.forEach { k -> byKey[k]?.let { v -> key(k) { VacuumCard(v, editing) { sheet = k } } } }
                ReorderGrid(
                    keys = gridKeys,
                    editing = editing,
                    onStartEdit = { HomeUi.editing = true },
                    onMove = { a, b -> Layout.moveRoot(a, b) },
                    canMerge = { a, b -> !Layout.isFolder(a) || Layout.isFolder(b) },
                    onMerge = { a, b -> Layout.merge(a, b)?.let { renameId = it } },
                    onLongPress = { sheet = it },
                    tail = if (editing || all.isEmpty()) null else ({ ByeTile() }),
                ) { k, hl ->
                    if (Layout.isFolder(k)) {
                        val f = Layout.folders[Layout.fid(k)]
                        if (f != null) FolderTile(f, byKey, editing, hl, Modifier.fillMaxSize()) { Nav.go(Screen.Folder(f.id)) }
                    } else {
                        val it = byKey[k]
                        if (it != null) DeviceTile(it, editing, k in HomeUi.selected, hl, Modifier.fillMaxSize()) {
                            if (editing) { if (k in HomeUi.selected) HomeUi.selected.remove(k) else HomeUi.selected.add(k) }
                            else tapItem(it, ctx)
                        }
                    }
                }
            }
            Spacer(Modifier.height(if (editing) 110.dp else 24.dp))
        }

        if (editing && HomeUi.selected.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 12.dp)
                    .shadow(24.dp, RoundedCornerShape(26.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
                    .clip(RoundedCornerShape(26.dp)).background(C.Amber).clickable { askNew = true }
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FolderGlyph(C.OnAccent)
                Spacer(Modifier.width(12.dp))
                Text("Crear carpeta con ${HomeUi.selected.size}", color = C.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text("Cancelar", color = C.OnAccent.copy(alpha = 0.6f), fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { HomeUi.selected.clear() }.padding(6.dp))
            }
        }
        UndoBar(visible = !editing)
        PullToRefreshDefaults.Indicator(
            state = pull, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter),
            containerColor = C.Card, color = C.Amber,
        )
    }

    if (askNew) NameDialog("Nueva carpeta", "", onDismiss = { askNew = false }) { name ->
        askNew = false
        if (HomeUi.selected.isEmpty()) Nav.go(Screen.FolderAdd(Layout.newFolderEmpty(name)))
        else { Layout.newFolder(name, HomeUi.selected.toList()); HomeUi.selected.clear() }
    }
    renameId?.let { id ->
        NameDialog("¿Cómo se llama la carpeta?", "", onDismiss = { renameId = null }) { name -> Layout.rename(id, name); renameId = null }
    }
    sheet?.let { k -> QuickSheet(k, byKey) { sheet = null } }
}

/** Carpeta vacía para llenarla después desde la pantalla de agregar. */
fun Layout.newFolderEmpty(name: String): String = newFolder(name, emptyList())

private fun tapItem(it: Item, ctx: android.content.Context) {
    Haptics.tick(ctx)
    if (it.switchable) setItems(listOf(it), !it.on) else Nav.go(Screen.DeviceDetail(it.dev.id))
}

@Composable
private fun Greeting(onSettings: () -> Unit) {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val hello = when (h) { in 6..12 -> "Buen día"; in 13..19 -> "Buenas tardes"; else -> "Buenas noches" }
    val home = Casa.homes.firstOrNull()?.name?.trim(' ', '.')?.ifBlank { null } ?: "Mi casa"
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(home.uppercase(), color = C.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
                Spacer(Modifier.height(6.dp))
                Text(hello, color = C.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            }
            RoundIcon({ ThemeState.set(if (ThemeState.dark) "light" else "dark") }) {
                Canvas(Modifier.size(20.dp)) { if (ThemeState.dark) drawMoon(C.Text) else drawSun(C.Text) }
            }
            Spacer(Modifier.width(10.dp))
            RoundIcon(onSettings) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.minDimension
                    drawLine(C.Text, Offset(w * 0.1f, w * 0.32f), Offset(w * 0.9f, w * 0.32f), w * 0.11f, StrokeCap.Round)
                    drawLine(C.Text, Offset(w * 0.1f, w * 0.68f), Offset(w * 0.6f, w * 0.68f), w * 0.11f, StrokeCap.Round)
                }
            }
        }
    }
}

/** "Me voy": tarjeta del inicio que va después de los equipos. Pide confirmación. */
@Composable
private fun ByeTile() {
    var askBye by remember { mutableStateOf(false) }
    val byeCtx = androidx.compose.ui.platform.LocalContext.current
    Column(
        Modifier.fillMaxSize()
            .shadow(10.dp, tileShape(), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(tileShape())
            .background(Brush.verticalGradient(listOf(C.CardTop, C.Card)))
            .border(1.dp, C.Line, tileShape())
            .clickable { Haptics.tick(byeCtx); askBye = true }
            .padding(16.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(C.AmberDim), contentAlignment = Alignment.Center) {
            // puerta con flecha de salida (la misma del botón de la cortina)
            Canvas(Modifier.size(24.dp)) {
                val u = size.minDimension / 24f
                fun l(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(C.Amber, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 2f * u, StrokeCap.Round)
                l(10f, 4f, 5f, 4f); l(5f, 4f, 5f, 20f); l(5f, 20f, 10f, 20f)
                l(14f, 8f, 18f, 12f); l(18f, 12f, 14f, 16f); l(18f, 12f, 9f, 12f)
            }
        }
        Spacer(Modifier.weight(1f))
        Text("Me voy", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text("Apaga todo y hace limpieza larga", color = C.Sub, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (askBye) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askBye = false },
        containerColor = C.Card,
        title = { Text("¿Te vas?", color = C.Text, fontWeight = FontWeight.SemiBold) },
        text = { Text("Apago todo lo prendido y arranco la aspiradora en limpieza larga.", color = C.Sub) },
        confirmButton = {
            androidx.compose.material3.TextButton({ askBye = false; Haptics.tick(byeCtx); meVoy() }) {
                Text("Me voy", color = C.Amber, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton({ askBye = false }) { Text("Cancelar", color = C.Sub) } },
    )
}

@Composable
private fun EditHeader(onNewFolder: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ordená tu casa", color = C.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("Listo", color = C.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.shadow(10.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(C.Amber)
                    .clickable { HomeUi.stop() }.padding(horizontal = 20.dp, vertical = 10.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("Mantené apretado y arrastrá para mover. Soltá un equipo encima de otro para armar una carpeta. Tocá varios para agruparlos.",
            color = C.Sub, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.Line, RoundedCornerShape(50)).clickable(onClick = onNewFolder)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlusGlyph(C.Text)
            Spacer(Modifier.width(8.dp))
            Text("Nueva carpeta", color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun RoundIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(46.dp).shadow(10.dp, CircleShape, ambientColor = C.Shadow, spotColor = C.Shadow).clip(CircleShape)
            .background(C.Card).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) C.Amber else C.Card, label = "chip")
    Box(
        Modifier.height(40.dp).shadow(if (selected) 8.dp else 4.dp, RoundedCornerShape(50), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) C.OnAccent else C.Text, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun PlusGlyph(color: Color, s: Int = 12) = Canvas(Modifier.size(s.dp)) {
    val w = size.minDimension
    drawLine(color, Offset(w / 2, 0f), Offset(w / 2, w), w * 0.16f, StrokeCap.Round)
    drawLine(color, Offset(0f, w / 2), Offset(w, w / 2), w * 0.16f, StrokeCap.Round)
}

@Composable
private fun FolderGlyph(color: Color) = Canvas(Modifier.size(18.dp)) {
    val w = size.minDimension
    val r = w * 0.18f
    for (x in 0..1) for (y in 0..1) drawCircle(color, r, Offset(w * (0.27f + 0.46f * x), w * (0.27f + 0.46f * y)))
}

/** Tarjeta con prender/apagar todo (casa entera o carpeta). [nota] reemplaza el resumen; [onResumen] = tocar el texto (solo compacta). */
@Composable
fun GroupHero(title: String, items: List<Item>, confirm: Boolean, compact: Boolean = false, nota: String? = null, onResumen: (() -> Unit)? = null) {
    // Sin cartel (carpetas): prende o apaga al toque y ofrece Deshacer.
    fun direct(on: Boolean) = Undo.setAll(items.filter { it.switchable }, on, if (on) "Prendí $title" else "Apagué $title")
    val sw = items.filter { it.switchable }
    val onN = sw.count { it.on }
    var ask by remember { mutableStateOf<Boolean?>(null) }
    val resumen = if (sw.isEmpty()) "${items.size} equipo${if (items.size != 1) "s" else ""}"
        else if (onN == 0) "Todo apagado" else "$onN de ${sw.size} prendido${if (onN > 1) "s" else ""}"
    if (compact) Row(
        // Un solo renglón, para que el inicio entre en una pantalla
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp).height(72.dp)
            .shadow(14.dp, RoundedCornerShape(24.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(C.CardTop, C.Card)))
            .padding(start = 18.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).let { m -> if (onResumen != null) m.clickable(onClick = onResumen) else m }) {
            Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(nota ?: resumen, color = if (nota != null) C.Amber else C.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (sw.isNotEmpty()) {
            SmallButton("Off", false) { if (confirm) ask = false else direct(false) }
            Spacer(Modifier.width(8.dp))
            SmallButton("On", true) { if (confirm) ask = true else direct(true) }
        }
    } else Column(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 18.dp)
            .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(C.CardTop, C.Card)))
            .padding(20.dp),
    ) {
        Text(title, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(resumen, color = C.Sub, fontSize = 14.sp)
        if (sw.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            val p by animateFloatAsState(onN.toFloat() / sw.size, label = "heroP")
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(C.Card2)) {
                Box(Modifier.fillMaxWidth(p).height(4.dp).clip(RoundedCornerShape(50)).background(C.Amber))
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroButton("Apagar", false, Modifier.weight(1f)) { if (confirm) ask = false else direct(false) }
                HeroButton("Prender", true, Modifier.weight(1f)) { if (confirm) ask = true else direct(true) }
            }
        }
    }
    ask?.let { on ->
        AlertDialog(
            onDismissRequest = { ask = null },
            containerColor = C.Card,
            title = { Text(if (on) "¿Prender todo?" else "¿Apagar todo?", color = C.Text, fontWeight = FontWeight.SemiBold) },
            text = { Text(if (on) "Se prenden todas las luces y enchufes de la casa." else "Se apagan todas las luces y enchufes de la casa.", color = C.Sub) },
            confirmButton = { TextButton({ ask = null; Undo.setAll(sw, on, if (on) "Prendí todo" else "Apagué todo") }) { Text("Sí", color = C.Amber, fontWeight = FontWeight.SemiBold) } },
            dismissButton = { TextButton({ ask = null }) { Text("Cancelar", color = C.Sub) } },
        )
    }
}

@Composable
private fun SmallButton(text: String, light: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(42.dp).widthIn(min = 56.dp).shadow(if (light) 8.dp else 0.dp, RoundedCornerShape(14.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
        .clip(RoundedCornerShape(14.dp)).background(if (light) C.Amber else C.Card2).clickable(onClick = onClick).padding(horizontal = 13.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (light) C.OnAccent else C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

@Composable
private fun HeroButton(text: String, light: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(52.dp).shadow(if (light) 12.dp else 0.dp, RoundedCornerShape(18.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(18.dp)).background(if (light) C.Amber else C.Card2).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        PowerGlyph(Modifier.size(15.dp), if (light) C.OnAccent else C.Text)
        Spacer(Modifier.width(8.dp))
        Text(text, color = if (light) C.OnAccent else C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------- Tarjetas ----------------

@Composable
private fun tileShape() = RoundedCornerShape(28.dp)

/** Tarjeta de equipo: tocás y prende/apaga; la flechita abre todo lo del equipo. */
@Composable
fun DeviceTile(it: Item, editing: Boolean, selected: Boolean, highlight: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val on = it.on
    val vac = it.kind == Kind.VACUUM
    val tint = Looks.tint(it.key, it.kind)
    val top by animateColorAsState(if (on) tint.top else C.CardTop, label = "t1")
    val bottom by animateColorAsState(if (on) tint.bottom else C.Card, label = "t2")
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "press")
    val txt = if (on) C.InvText else C.Text
    val sub = if (on) C.InvSub else C.Sub
    Column(
        modifier
            .shadow(if (on) 20.dp else 10.dp, tileShape(), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(tileShape())
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .let { m -> if (highlight || selected) m.border(2.dp, if (on) Color.White else C.Amber, tileShape()) else m }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = press, indication = null, onClick = onClick)
            .padding(16.dp),
    ) {
        val phoneLvl by PhoneCharge.level
        val isCharger = !vac && PhoneCharge.enabled && phoneLvl >= 0 && it.key in PhoneCharge.keys(Casa.devices.values)
        Row(verticalAlignment = Alignment.Top) {
            val bat = if (vac) it.dev.battery() else if (isCharger && on) phoneLvl.toLong() else null
            if (bat != null) {
                Ring(bat / 100f, 44.dp, if (on) Color.White else if (bat < 20) C.Red else C.Teal,
                    track = if (on) Color(0x33FFFFFF) else C.Card2, stroke = 3.dp) {
                    Canvas(Modifier.size(20.dp)) { drawIcon(Looks.iconFor(it), if (on) C.InvIcon else C.Sub) }
                }
            } else Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) C.InvIconBg else C.Card2), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(22.dp)) { drawIcon(Looks.iconFor(it), if (on) C.InvIcon else C.Sub) }
            }
            Spacer(Modifier.weight(1f))
            if (editing) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(if (selected) (if (on) Color.White else C.Amber) else Color.Transparent)
                        .border(1.5.dp, if (selected) (if (on) Color.White else C.Amber) else sub, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (selected) CheckGlyph(if (on) C.Amber else C.OnAccent) }
            } else {
                if (vac && it.dev.vacuumStartCode() != null) {
                    val d = it.dev
                    val cleaning = d.vacuumActive()
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(if (cleaning) tint.solid else C.Card2)
                            .clickable {
                                Haptics.tick(ctx)
                                if (cleaning) {
                                    // Apaga la aspiradora donde está (no la manda a la base).
                                    Casa.send(d.id, *d.vacuumStopCmds().toTypedArray())
                                } else {
                                    // Arranca la limpieza automática por defecto.
                                    val auto = d.functions["mode"]?.range?.firstOrNull { m -> m == "smart" || m == "auto" }
                                    Limpieza.arrancar(d, auto)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { PowerGlyph(Modifier.size(14.dp), if (cleaning) C.OnAccent else C.Sub) }
                    Spacer(Modifier.width(8.dp))
                }
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(sub.copy(alpha = 0.12f))
                        .clickable { Nav.go(Screen.DeviceDetail(it.dev.id)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(10.dp)) {
                        val w = size.minDimension
                        drawLine(sub, Offset(w * 0.3f, w * 0.05f), Offset(w * 0.75f, w * 0.5f), w * 0.18f, StrokeCap.Round)
                        drawLine(sub, Offset(w * 0.75f, w * 0.5f), Offset(w * 0.3f, w * 0.95f), w * 0.18f, StrokeCap.Round)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(it.label, color = txt, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = 19.sp)
        Text(if (vac) vacStatus(it)
            else if (isCharger && on) "Celu $phoneLvl% · corta al ${PhoneCharge.target}%" else it.status(),
            color = sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Aspiradora en el inicio: a todo el ancho y siempre arriba de la grilla.
 * Prender = limpieza normal en Auto; mientras se mueve dice Apagar (la frena donde está). Larga = limpieza larga.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun VacuumCard(it: Item, editing: Boolean, onLongPress: () -> Unit) {
    val d = it.dev
    val on = it.on
    val active = d.vacuumActive()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tint = Looks.tint(it.key, it.kind)
    val top by animateColorAsState(if (on) tint.top else C.CardTop, label = "v1")
    val bottom by animateColorAsState(if (on) tint.bottom else C.Card, label = "v2")
    val sub = if (on) C.InvSub else C.Sub
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp)
            .shadow(if (on) 20.dp else 10.dp, tileShape(), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(tileShape())
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .combinedClickable(enabled = !editing, onLongClick = { Haptics.heavy(ctx); onLongPress() }) { Haptics.tick(ctx); Nav.go(Screen.DeviceDetail(d.id)) }
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val bat = d.battery()
            Ring((bat ?: 0) / 100f, 44.dp, if (on) Color.White else if (bat != null && bat < 20) C.Red else C.Teal,
                track = if (on) Color(0x33FFFFFF) else C.Card2, stroke = 3.dp) {
                Canvas(Modifier.size(20.dp)) { drawIcon(Looks.iconFor(it), if (on) C.InvIcon else C.Sub) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(it.label, color = if (on) C.InvText else C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(vacStatus(it), color = sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(32.dp).clip(CircleShape).background(sub.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(10.dp)) {
                    val w = size.minDimension
                    drawLine(sub, Offset(w * 0.3f, w * 0.05f), Offset(w * 0.75f, w * 0.5f), w * 0.18f, StrokeCap.Round)
                    drawLine(sub, Offset(w * 0.75f, w * 0.5f), Offset(w * 0.3f, w * 0.95f), w * 0.18f, StrokeCap.Round)
                }
            }
        }
        if (d.vacuumStartCode() != null) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val fg = if (on) tint.bottom else if (active) C.OnAccent else C.Text
                VacButton(if (active) "Apagar" else "Prender", if (on) Color.White else if (active) tint.solid else C.Card2, fg,
                    !editing, Modifier.weight(1f), onClick = {
                        Haptics.tick(ctx)
                        if (active) Casa.send(d.id, *d.vacuumStopCmds().toTypedArray())
                        else Limpieza.arrancar(d, d.functions["mode"]?.range?.firstOrNull { m -> m == "smart" || m == "auto" })
                    }) { PowerGlyph(Modifier.size(15.dp), fg) }
                val fg2 = if (on) C.InvText else C.Text
                VacButton("Larga", if (on) C.InvIconBg else C.Card2, fg2, !editing, Modifier.weight(1f), onClick = {
                    Haptics.tick(ctx)
                    Casa.larga(d.id) { err ->
                        android.widget.Toast.makeText(ctx, err ?: "Limpieza larga activada", android.widget.Toast.LENGTH_LONG).show()
                    }
                }) { LoopGlyph(if (on) fg2 else C.Teal) }
            }
        }
    }
}

@Composable
private fun VacButton(text: String, bg: Color, fg: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    Row(
        modifier.height(44.dp).clip(RoundedCornerShape(16.dp)).background(bg).clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph()
        Spacer(Modifier.width(8.dp))
        Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Flecha que da la vuelta: vuelve a salir sola. */
@Composable
private fun LoopGlyph(c: Color) = Canvas(Modifier.size(14.dp)) {
    val w = size.minDimension
    drawArc(c, -20f, 290f, false, Offset(w * 0.1f, w * 0.1f), androidx.compose.ui.geometry.Size(w * 0.8f, w * 0.8f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.13f, cap = StrokeCap.Round))
    drawLine(c, Offset(w * 0.5f, w * 0.1f), Offset(w * 0.3f, -w * 0.08f), w * 0.13f, StrokeCap.Round)
    drawLine(c, Offset(w * 0.5f, w * 0.1f), Offset(w * 0.32f, w * 0.3f), w * 0.13f, StrokeCap.Round)
}

/** Línea de estado de la aspiradora: error, limpieza en curso o estado. */
private fun vacStatus(it: Item): String =
    it.dev.faults().firstOrNull() ?: vacCleaningText(it.dev) ?: it.dev.str("status")?.let { s -> label(s) } ?: it.status()

/** Mientras limpia: "12 min · 3,3 m²" (lo que lleva la limpieza en curso). */
private fun vacCleaningText(d: Device): String? {
    if (!d.vacuumCleaning()) return null
    val t = d.num("clean_time")?.let { "$it min" }
    val a = d.num("clean_area")?.let { formatValue(d.statusSpecs["clean_area"], it) }
    return listOfNotNull(t, a).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun CheckGlyph(color: Color) = Canvas(Modifier.size(12.dp)) {
    val w = size.minDimension
    drawLine(color, Offset(w * 0.08f, w * 0.52f), Offset(w * 0.38f, w * 0.82f), w * 0.17f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.38f, w * 0.82f), Offset(w * 0.92f, w * 0.2f), w * 0.17f, StrokeCap.Round)
}

/** Carpeta: muestra en chiquito lo que tiene adentro. */
@Composable
fun FolderTile(f: Folder, byKey: Map<String, Item>, editing: Boolean, highlight: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val items = f.items.mapNotNull { byKey[it] }
    val sw = items.filter { it.switchable }
    val onN = sw.count { it.on }
    val tint = Looks.tint("f:${f.id}", null)
    Column(
        modifier
            .shadow(if (highlight) 22.dp else 10.dp, tileShape(), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(tileShape())
            .background(Brush.verticalGradient(listOf(C.CardTop, C.Card)))
            .let { m -> if (highlight) m.border(2.dp, C.Amber, tileShape()) else m.border(1.dp, C.Line, tileShape()) }
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            // Mini grilla 2x2 con los primeros equipos
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items.take(4).chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { it ->
                            Box(
                                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(if (it.on) tint.solid else C.Card2),
                                contentAlignment = Alignment.Center,
                            ) { Canvas(Modifier.size(16.dp)) { drawIcon(Looks.iconFor(it), if (it.on) Color.White else C.Sub) } }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (!editing && sw.isNotEmpty()) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(if (onN > 0) tint.solid else C.Card2)
                        .clickable { Undo.setAll(sw, onN == 0, if (onN == 0) "Prendí ${f.name}" else "Apagué ${f.name}") },
                    contentAlignment = Alignment.Center,
                ) { PowerGlyph(Modifier.size(14.dp), if (onN > 0) C.OnAccent else C.Sub) }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(f.name, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (sw.isEmpty()) "${items.size} equipo${if (items.size != 1) "s" else ""}"
            else if (onN == 0) "${items.size} equipos · apagados" else "$onN de ${sw.size} prendido${if (onN > 1) "s" else ""}",
            color = C.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------- Carpeta abierta ----------------

@Composable
fun FolderScreen(id: String) {
    Layout.load()
    val f = Layout.folders[id]
    if (f == null) { LaunchedEffect(Unit) { Nav.back() }; return }
    val all = allItems()
    val byKey = all.associateBy { it.key }
    val keys = f.items.filter { byKey.containsKey(it) }
    val items = keys.mapNotNull { byKey[it] }
    var editing by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var askDissolve by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    BackHandler(enabled = editing) { editing = false }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Header(f.name, if (editing) "Arrastrá para ordenar" else null, onBack = { Nav.back() }) {
            Text(if (editing) "Listo" else "Editar", color = if (editing) C.OnAccent else C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (editing) C.Amber else C.Card)
                    .clickable { editing = !editing }.padding(horizontal = 16.dp, vertical = 9.dp))
        }
        if (!editing) GroupHero(f.name, items, confirm = false) else Spacer(Modifier.height(14.dp))
        if (items.isEmpty()) Text("La carpeta está vacía.", color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(6.dp, 16.dp))
        ReorderGrid(
            keys = keys,
            editing = editing,
            onStartEdit = { editing = true },
            onMove = { a, b -> Layout.moveInFolder(id, a, b) },
            canMerge = { _, _ -> false },
            onMerge = { _, _ -> },
            onLongPress = { sheet = it },
        ) { k, _ ->
            val it = byKey[k]
            if (it != null) Box(Modifier.fillMaxSize()) {
                DeviceTile(it, false, false, false, Modifier.fillMaxSize()) { if (!editing) tapItem(it, ctx) }
                if (editing) Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).size(30.dp)
                        .shadow(6.dp, CircleShape).clip(CircleShape).background(C.Red).clickable { Layout.removeFromFolder(id, k) },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(12.dp)) {
                        val w = size.minDimension
                        drawLine(Color.White, Offset(0f, w / 2), Offset(w, w / 2), w * 0.18f, StrokeCap.Round)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        BigButton("+  Agregar equipos", Modifier.fillMaxWidth(), filled = false) { Nav.go(Screen.FolderAdd(id)) }
        if (editing) {
            Spacer(Modifier.height(10.dp))
            BigButton("Cambiar nombre", Modifier.fillMaxWidth(), filled = false) { rename = true }
            Text("Desarmar carpeta", color = C.Red, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50)).clickable { askDissolve = true }
                    .padding(horizontal = 8.dp, vertical = 10.dp))
        }
        Spacer(Modifier.height(80.dp))
    }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp)) { UndoBar(visible = !editing) }
    }
    sheet?.let { k -> QuickSheet(k, byKey) { sheet = null } }
    if (rename) NameDialog("Nombre de la carpeta", f.name, onDismiss = { rename = false }) { Layout.rename(id, it); rename = false }
    if (askDissolve) AlertDialog(
        onDismissRequest = { askDissolve = false },
        containerColor = C.Card,
        title = { Text("¿Desarmar \"${f.name}\"?", color = C.Text, fontWeight = FontWeight.SemiBold) },
        text = { Text("Los equipos vuelven a la pantalla principal. No se borra nada.", color = C.Sub) },
        confirmButton = { TextButton({ askDissolve = false; Layout.dissolve(id); Nav.back() }) { Text("Desarmar", color = C.Amber, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton({ askDissolve = false }) { Text("Cancelar", color = C.Sub) } },
    )
}

/** Elegir equipos para sumar a una carpeta. */
@Composable
fun FolderAddScreen(id: String) {
    Layout.load()
    val f = Layout.folders[id]
    if (f == null) { LaunchedEffect(Unit) { Nav.back() }; return }
    val all = allItems().filter { it.key !in f.items }
    val picked = remember { mutableStateListOf<String>() }
    val where = remember(Layout.folders.size) {
        Layout.folders.values.flatMap { fo -> fo.items.map { it to fo.name } }.toMap()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Header("Agregar a ${f.name}", onBack = { Nav.back() })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp)) {
            if (all.isEmpty()) item { Text("Ya están todos los equipos en esta carpeta.", color = C.Sub, modifier = Modifier.padding(6.dp)) }
            items(all, key = { it.key }) { item ->
                val on = item.key in picked
                val bg by animateColorAsState(if (on) C.Card2 else C.Card, label = "pick")
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(20.dp)).background(bg)
                        .clickable { if (on) picked.remove(item.key) else picked.add(item.key) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KindIcon(item.kind, on)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.label, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val extra = where[item.key]?.let { "En $it" }
                            ?: if (item.code != null && item.dev.powerCodes().size > 1) item.dev.name else kindPlural(item.kind)
                        Text(extra, color = C.Sub, fontSize = 13.sp, maxLines = 1)
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(if (on) C.Amber else Color.Transparent)
                            .border(1.5.dp, if (on) C.Amber else C.Line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (on) CheckGlyph(C.OnAccent) }
                }
            }
        }
        BigButton(
            if (picked.isEmpty()) "Elegí equipos" else "Agregar ${picked.size}",
            Modifier.fillMaxWidth().padding(bottom = 12.dp), filled = picked.isNotEmpty(),
        ) {
            if (picked.isEmpty()) return@BigButton
            Layout.addToFolder(id, picked.toList())
            Nav.back()
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text(title, color = C.Text) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Card2).padding(16.dp)) {
                    if (name.isEmpty()) Text("Ej: Cargadores", color = C.Sub, fontSize = 18.sp)
                    BasicTextField(
                        name, { name = it.take(24) }, singleLine = true,
                        textStyle = TextStyle(color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(C.Text), modifier = Modifier.fillMaxWidth(),
                    )
                }
                LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Cargadores", "Enchufes", "Luces", "Noche", "Living", "Cocina")) { s -> Chip(s, name == s) { name = s } }
                }
            }
        },
        confirmButton = { TextButton({ if (name.isNotBlank()) onDone(name.trim()) }) { Text("Listo", color = C.Text) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar", color = C.Sub) } },
    )
}


private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMoon(color: Color) {
    val w = size.minDimension
    val p = androidx.compose.ui.graphics.Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset(w / 2, w / 2), w * 0.42f))
    }
    val cut = androidx.compose.ui.graphics.Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.72f, w * 0.3f), w * 0.36f))
    }
    drawPath(androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, p, cut), color)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSun(color: Color) {
    val w = size.minDimension
    val c = Offset(w / 2, w / 2)
    drawCircle(color, w * 0.2f, c)
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val dx = kotlin.math.cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
        drawLine(color, c + Offset(dx, dy) * (w * 0.32f), c + Offset(dx, dy) * (w * 0.46f), w * 0.08f, StrokeCap.Round)
    }
}
