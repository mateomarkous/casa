package ar.mateo.casa

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.TextStyle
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
import java.util.Calendar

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

data class Group(val id: String, val name: String, val items: List<String>)

object Groups {
    val list = mutableStateListOf<Group>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val raw = Store.getString("groups") ?: return
        try {
            Json.parseToJsonElement(raw).jsonArray.forEach { e ->
                val o = e.jsonObject
                list += Group(o["id"]!!.jsonPrimitive.content, o["name"]!!.jsonPrimitive.content,
                    o["items"]!!.jsonArray.map { it.jsonPrimitive.content })
            }
        } catch (_: Exception) {}
    }

    private fun save() {
        Store.putString("groups", JsonArray(list.map {
            JsonObject(mapOf("id" to JsonPrimitive(it.id), "name" to JsonPrimitive(it.name),
                "items" to JsonArray(it.items.map { k -> JsonPrimitive(k) })))
        }).toString())
    }

    fun upsert(g: Group) {
        val i = list.indexOfFirst { it.id == g.id }
        if (i >= 0) list[i] = g else list += g
        save()
    }

    fun remove(id: String) { list.removeAll { it.id == id }; save() }
    fun get(id: String) = list.firstOrNull { it.id == id }
}

fun kindPlural(k: Kind) = when (k) {
    Kind.LIGHT -> "Luces"; Kind.PLUG -> "Enchufes"; Kind.SWITCH -> "Llaves"; Kind.VACUUM -> "Aspiradora"; Kind.OTHER -> "Otros"
}

/** Manda prender/apagar a varias teclas, juntando las de un mismo equipo en un solo envío. */
fun setItems(items: List<Item>, on: Boolean) {
    items.filter { it.switchable }.groupBy { it.dev.id }.forEach { (id, its) ->
        Casa.send(id, *its.map { it.code!! to on }.toTypedArray())
    }
}

// ---------------- Colores del modo claro de las tarjetas prendidas ----------------

private val OnTop = Color(0xFFFAFAFB)
private val OnBottom = Color(0xFFE4E4E9)
private val OnText = Color(0xFF0E0E10)
private val OnSub = Color(0xFF5E5E66)
private val VacTop = Color(0xFFE6ECFF)
private val VacBottom = Color(0xFFC9D5FF)
private val Ink = Color(0xFF0A0A0B)

// ---------------- Pantalla de inicio ----------------

@Composable
fun HomeDevices(onSettings: () -> Unit) {
    Groups.load()
    val loading by Casa.loading
    val all = allItems()
    var sel by rememberSaveable { mutableStateOf("all") }
    val kinds = all.map { it.kind }.distinct().sortedBy { it.ordinal }

    val (title, shown) = when {
        sel == "on" -> "Prendidos" to all.filter { it.on }
        sel.startsWith("k:") -> {
            val k = Kind.valueOf(sel.removePrefix("k:")); kindPlural(k) to all.filter { it.kind == k }
        }
        sel.startsWith("g:") -> {
            val g = Groups.get(sel.removePrefix("g:"))
            if (g == null) { sel = "all"; "Toda la casa" to all }
            else g.name to all.filter { it.key in g.items || it.dev.id in g.items }
        }
        else -> "Toda la casa" to all
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Greeting(all, loading, onSettings) }
        item { ErrorBanner() }
        item {
            LazyRow(
                Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Chip("Todo", sel == "all") { sel = "all" } }
                item { Chip("Prendidos", sel == "on", count = all.count { it.on }) { sel = "on" } }
                items(Groups.list, key = { it.id }) { g ->
                    Chip(g.name, sel == "g:${g.id}", onLong = { Nav.go(Screen.EditGroup(g.id)) }) { sel = "g:${g.id}" }
                }
                if (kinds.size > 1) items(kinds, key = { it.name }) { k ->
                    Chip(kindPlural(k), sel == "k:${k.name}") { sel = "k:${k.name}" }
                }
                item { AddChip { Nav.go(Screen.EditGroup(null)) } }
            }
        }
        item {
            val g = if (sel.startsWith("g:")) Groups.get(sel.removePrefix("g:")) else null
            GroupHero(title, shown, confirm = sel == "all", onEdit = g?.let { { Nav.go(Screen.EditGroup(it.id)) } })
        }
        if (shown.isEmpty()) item {
            Text(
                when {
                    loading -> "Cargando equipos…"
                    sel == "on" -> "No hay nada prendido."
                    sel.startsWith("g:") -> "Este grupo está vacío. Tocá Editar para sumar equipos."
                    else -> "No encontré equipos. Si recién agregaste uno en la app Tuya, esperá unos segundos."
                },
                color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 24.dp),
            )
        }
        shown.chunked(2).forEach { pair ->
            item(key = pair.joinToString { it.key }) {
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEach { Tile(it, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Greeting(all: List<Item>, loading: Boolean, onSettings: () -> Unit) {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val hello = when (h) { in 6..12 -> "Buen día"; in 13..19 -> "Buenas tardes"; else -> "Buenas noches" }
    val home = Casa.homes.firstOrNull()?.name?.trim(' ', '.')?.ifBlank { null } ?: "Mi casa"
    val onN = all.count { it.on }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(home.uppercase(), color = C.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
            Spacer(Modifier.height(6.dp))
            Text(hello, color = C.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Text(
                if (loading && all.isEmpty()) "Cargando…" else if (onN == 0) "Todo apagado" else "$onN prendido${if (onN > 1) "s" else ""} de ${all.size}",
                color = C.Sub, fontSize = 15.sp,
            )
        }
        Box(
            Modifier.size(46.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(C.Card).clickable(onClick = onSettings),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val w = size.minDimension
                drawLine(C.Text, Offset(w * 0.1f, w * 0.32f), Offset(w * 0.9f, w * 0.32f), w * 0.11f, StrokeCap.Round)
                drawLine(C.Text, Offset(w * 0.1f, w * 0.68f), Offset(w * 0.6f, w * 0.68f), w * 0.11f, StrokeCap.Round)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chip(text: String, selected: Boolean, count: Int? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) C.Text else C.Card, label = "chip")
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = if (selected) Ink else C.Text, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        if (count != null && count > 0) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(20.dp).clip(CircleShape).background(if (selected) Ink else C.Card2), contentAlignment = Alignment.Center) {
                Text("$count", color = if (selected) C.Text else C.Sub, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AddChip(onClick: () -> Unit) {
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(50)).border(1.dp, C.Line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlusGlyph(C.Sub)
        Spacer(Modifier.width(6.dp))
        Text("Grupo", color = C.Sub, fontSize = 14.sp)
    }
}

@Composable
private fun PlusGlyph(color: Color, s: Int = 12) = Canvas(Modifier.size(s.dp)) {
    val w = size.minDimension
    drawLine(color, Offset(w / 2, 0f), Offset(w / 2, w), w * 0.16f, StrokeCap.Round)
    drawLine(color, Offset(0f, w / 2), Offset(w, w / 2), w * 0.16f, StrokeCap.Round)
}

/** Tarjeta del grupo elegido, con prender/apagar todo lo del grupo. */
@Composable
private fun GroupHero(title: String, items: List<Item>, confirm: Boolean, onEdit: (() -> Unit)?) {
    val sw = items.filter { it.switchable }
    val onN = sw.count { it.on }
    var ask by remember { mutableStateOf<Boolean?>(null) }
    Column(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 18.dp)
            .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E1E22), Color(0xFF131315))))
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (sw.isEmpty()) "${items.size} equipo${if (items.size != 1) "s" else ""}"
                    else if (onN == 0) "Todo apagado" else "$onN de ${sw.size} prendido${if (onN > 1) "s" else ""}",
                    color = C.Sub, fontSize = 14.sp,
                )
            }
            if (onEdit != null) Text("Editar", color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(C.Card2).clickable(onClick = onEdit)
                    .padding(horizontal = 14.dp, vertical = 8.dp))
        }
        if (sw.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            // barra de progreso: cuánto del grupo está prendido
            val p by animateFloatAsState(onN.toFloat() / sw.size, label = "heroP")
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(C.Card2)) {
                Box(Modifier.fillMaxWidth(p).height(4.dp).clip(RoundedCornerShape(50)).background(C.Text))
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroButton("Apagar", false, Modifier.weight(1f)) { if (confirm) ask = false else setItems(sw, false) }
                HeroButton("Prender", true, Modifier.weight(1f)) { if (confirm) ask = true else setItems(sw, true) }
            }
        }
    }
    ask?.let { on ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(if (on) "¿Prender todo?" else "¿Apagar todo?") },
            text = { Text(if (on) "Se prenden todas las luces y enchufes de la casa." else "Se apagan todas las luces y enchufes de la casa.") },
            confirmButton = { androidx.compose.material3.TextButton({ ask = null; setItems(sw, on) }) { Text("Sí") } },
            dismissButton = { androidx.compose.material3.TextButton({ ask = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun HeroButton(text: String, light: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(52.dp).shadow(if (light) 12.dp else 0.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp)).background(if (light) C.Text else C.Card2).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        PowerGlyph(Modifier.size(15.dp), if (light) Ink else C.Text)
        Spacer(Modifier.width(8.dp))
        Text(text, color = if (light) Ink else C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Tarjeta de equipo: tocás y prende/apaga; mantenés apretado o tocás la flecha para ver todo. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(it: Item, modifier: Modifier) {
    val on = it.on
    val vac = it.kind == Kind.VACUUM
    val top by animateColorAsState(if (on) (if (vac) VacTop else OnTop) else Color(0xFF1C1C1F), label = "t1")
    val bottom by animateColorAsState(if (on) (if (vac) VacBottom else OnBottom) else C.Card, label = "t2")
    val txt = if (on) OnText else C.Text
    val sub = if (on) OnSub else C.Sub
    val open = { Nav.go(Screen.DeviceDetail(it.dev.id)) }
    Column(
        modifier.height(150.dp)
            .shadow(if (on) 20.dp else 12.dp, RoundedCornerShape(28.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .combinedClickable(
                onClick = { if (it.switchable) setItems(listOf(it), !on) else open() },
                onLongClick = open,
            )
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (on) Ink else C.Card2),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(22.dp)) { drawKind(it.kind, if (on) (if (vac) C.Teal else Color.White) else C.Sub) }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(if (on) Color(0x14000000) else Color(0x0FFFFFFF)).clickable(onClick = open),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(10.dp)) {
                    val w = size.minDimension
                    drawLine(sub, Offset(w * 0.3f, w * 0.05f), Offset(w * 0.75f, w * 0.5f), w * 0.18f, StrokeCap.Round)
                    drawLine(sub, Offset(w * 0.75f, w * 0.5f), Offset(w * 0.3f, w * 0.95f), w * 0.18f, StrokeCap.Round)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(it.label, color = txt, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = 19.sp)
        Text(it.status(), color = sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------- Editor de grupos ----------------

@Composable
fun GroupEditor(id: String?) {
    Groups.load()
    val existing = id?.let { Groups.get(it) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    val picked = remember { mutableStateListOf<String>().apply { existing?.items?.let { addAll(it) } } }
    var askDelete by remember { mutableStateOf(false) }
    val all = allItems()

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Header(if (existing == null) "Nuevo grupo" else "Editar grupo", onBack = { Nav.back() })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Box(
                    Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(20.dp)).background(C.Card)
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                ) {
                    if (name.isEmpty()) Text("Nombre del grupo", color = C.Sub, fontSize = 20.sp)
                    BasicTextField(
                        name, { name = it.take(24) }, singleLine = true,
                        textStyle = TextStyle(color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(C.Text), modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item {
                LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Cargadores", "Luces", "Noche", "Living", "Cocina", "Al salir")) { s ->
                        Chip(s, name == s) { name = s }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 26.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("EQUIPOS", color = C.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
                        modifier = Modifier.weight(1f))
                    Text("${picked.size} elegido${if (picked.size != 1) "s" else ""}", color = C.Sub, fontSize = 13.sp)
                }
            }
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
                        val extra = if (item.code != null && item.dev.powerCodes().size > 1) item.dev.name else (item.dev.room ?: kindPlural(item.kind))
                        Text(extra, color = C.Sub, fontSize = 13.sp, maxLines = 1)
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(if (on) C.Text else Color.Transparent)
                            .border(1.5.dp, if (on) C.Text else C.Line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) Canvas(Modifier.size(12.dp)) {
                            val w = size.minDimension
                            drawLine(Ink, Offset(w * 0.08f, w * 0.52f), Offset(w * 0.38f, w * 0.82f), w * 0.17f, StrokeCap.Round)
                            drawLine(Ink, Offset(w * 0.38f, w * 0.82f), Offset(w * 0.92f, w * 0.2f), w * 0.17f, StrokeCap.Round)
                        }
                    }
                }
            }
            if (existing != null) item {
                Text("Borrar grupo", color = C.Red, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50)).clickable { askDelete = true }
                        .padding(horizontal = 8.dp, vertical = 10.dp))
            }
        }
        val ok = name.isNotBlank() && picked.isNotEmpty()
        BigButton(
            if (ok) "Guardar" else if (name.isBlank()) "Ponele un nombre" else "Elegí al menos un equipo",
            Modifier.fillMaxWidth().padding(bottom = 12.dp), filled = ok,
        ) {
            if (!ok) return@BigButton
            Groups.upsert(Group(existing?.id ?: System.currentTimeMillis().toString(36), name.trim(), picked.toList()))
            Nav.back()
        }
    }
    if (askDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("¿Borrar \"${existing?.name}\"?") },
        text = { Text("Solo se borra el grupo. Los equipos quedan como están.") },
        confirmButton = { androidx.compose.material3.TextButton({ askDelete = false; existing?.let { Groups.remove(it.id) }; Nav.back() }) { Text("Borrar") } },
        dismissButton = { androidx.compose.material3.TextButton({ askDelete = false }) { Text("Cancelar") } },
    )
}
