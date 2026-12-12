package ar.mateo.casa

import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonPrimitive

@Composable
fun DeviceScreen(id: String) {
    val d = Casa.devices[id]
    if (d == null) { Nav.back(); return }
    val k = d.kind()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Header(d.name, listOfNotNull(d.room, if (d.online) null else "sin conexión").joinToString(" · ").ifBlank { null }, onBack = { Nav.back() })
        ErrorBanner()
        if (!d.online) {
            CardBox(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("El equipo no está conectado a internet. Revisá que esté enchufado y con Wi-Fi.", color = C.Sub)
            }
        }
        when (k) {
            Kind.VACUUM -> VacuumPanel(d)
            else -> PowerPanel(d)
        }
        // Horarios
        SectionLabel("Horarios")
        Schedules.forDevice(d.id).forEach { ScheduleRow(it, showDevice = false) }
        BigButton("+  Agregar horario", Modifier.fillMaxWidth(), filled = false) { Nav.go(Screen.EditSchedule(d.id, null)) }

        GenericPanel(d)
        Spacer(Modifier.height(30.dp))
    }
}

// ---------- Enchufes, luces, llaves ----------

@Composable
private fun PowerPanel(d: Device) {
    val pcs = d.powerCodes()
    var rename by remember { mutableStateOf<String?>(null) }
    if (pcs.isEmpty()) return
    if (pcs.size == 1) {
        val on = d.bool(pcs[0]) == true
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            PowerOrb(on, 240.dp, enabled = d.online) { Casa.send(d.id, pcs[0] to !on) }
        }
        Text(if (on) "Prendido" else "Apagado", color = if (on) C.Amber else C.Sub, fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    } else {
        // Teclas grandes, como la llave de pared.
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pcs.forEachIndexed { i, c ->
                SwitchKey(d, c, d.switchName(c, i, pcs.size), Modifier.weight(1f), onRename = { rename = c })
            }
        }
        // Prender / apagar todo, bien a mano.
        val anyOn = pcs.any { d.bool(it) == true }
        val allOn = pcs.all { d.bool(it) == true }
        Row(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundAction("ON", "Prender todo", allOn) { Casa.send(d.id, *pcs.map { it to true }.toTypedArray()) }
            RoundAction("OFF", "Apagar todo", !anyOn, accent = C.OffAccent) { Casa.send(d.id, *pcs.map { it to false }.toTypedArray()) }
        }
    }
    CountdownSection(d, pcs)
    rename?.let { code ->
        var txt by remember(code) { mutableStateOf(d.switchName(code, pcs.indexOf(code), pcs.size)) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("¿Qué prende esta tecla?") },
            text = { OutlinedTextField(txt, { txt = it }, singleLine = true, placeholder = { Text("Ej: Living, Entrada") }) },
            confirmButton = { TextButton({ Store.putString("name:${d.id}:$code", txt.trim()); rename = null; Casa.refreshOne(d.id) }) { Text("Guardar") } },
            dismissButton = { TextButton({ rename = null }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwitchKey(d: Device, code: String, name: String, modifier: Modifier, onRename: () -> Unit) {
    val on = d.bool(code) == true
    Column(
        modifier.height(230.dp).clip(RoundedCornerShape(28.dp))
            .background(if (on) C.Amber else C.Card)
            .combinedClickable(onClick = { if (d.online) Casa.send(d.id, code to !on) }, onLongClick = onRename)
            .padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            BulbGlyph(Modifier.size(34.dp), if (on) C.OnAccent else C.Sub)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onRename), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(15.dp)) { drawPencil(if (on) C.OnAccentSub else C.Sub) }
            }
        }
        Column {
            Text(name, color = if (on) C.OnAccent else C.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (on) "Prendida" else "Apagada", color = if (on) C.OnAccentSub else C.Sub, fontSize = 14.sp)
        }
    }
}

private fun DrawScope.drawPencil(color: Color) {
    val w = size.minDimension
    drawLine(color, Offset(w * 0.15f, w * 0.85f), Offset(w * 0.85f, w * 0.15f), w * 0.18f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.05f, w * 0.95f), Offset(w * 0.2f, w * 0.95f), w * 0.12f, StrokeCap.Round)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountdownSection(d: Device, pcs: List<String>) {
    val withCd = pcs.filter { d.countdownFor(it) != null }
    if (withCd.isEmpty()) return
    var sel by remember(d.id) { mutableIntStateOf(0) }
    val power = withCd[sel.coerceIn(0, withCd.lastIndex)]
    val cd = d.countdownFor(power)!!
    val remaining = d.num(cd) ?: 0
    val on = d.bool(power) == true
    var custom by remember { mutableStateOf(false) }
    SectionLabel("Temporizador")
    CardBox(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (withCd.size > 1) {
                Segmented(withCd.map { c -> c to d.switchName(c, pcs.indexOf(c), pcs.size) }, power, C.Amber) { v -> sel = withCd.indexOf(v) }
            }
            if (remaining > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((if (on) "Se apaga en " else "Se prende en ") + fmtDuration(remaining), color = C.Amber,
                        fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton({ Casa.send(d.id, cd to 0) }) { Text("Cancelar", color = C.Sub) }
                }
            } else {
                Text(if (on) "Apagar dentro de…" else "Prender durante…", color = C.Text, fontSize = 16.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15 to "15 min", 30 to "30 min", 60 to "1 h", 120 to "2 h", 240 to "4 h").forEach { (m, t) ->
                    Pill(t, false) { startCountdown(d, power, cd, m * 60L) }
                }
                Pill("Otro…", false) { custom = true }
            }
        }
    }
    if (custom) DurationDialog(onDismiss = { custom = false }) { secs -> custom = false; startCountdown(d, power, cd, secs) }
}

/** Si está apagado: lo prende y programa que se apague. Si está prendido: programa que se apague. */
private fun startCountdown(d: Device, power: String, cd: String, secs: Long) {
    val max = d.functions[cd]?.max ?: 86400
    val s = secs.coerceAtMost(max)
    if (d.bool(power) == true) Casa.send(d.id, cd to s) else Casa.send(d.id, power to true, cd to s)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DurationDialog(onDismiss: () -> Unit, onOk: (Long) -> Unit) {
    var h by remember { mutableIntStateOf(0) }
    var m by remember { mutableIntStateOf(30) }
    val minFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); try { minFocus.requestFocus() } catch (_: Exception) {} }
    fun ok() { if (h * 60 + m > 0) onOk((h * 3600 + m * 60).toLong()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text("¿Durante cuánto tiempo?", color = C.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Stepper("horas", h, 0..23) { h = it }
                    Text(":", color = C.Sub, fontSize = 36.sp, fontWeight = FontWeight.Light)
                    Stepper("minutos", m, 0..59, step = 5, focus = minFocus, onDone = { ok() }) { m = it }
                }
                Text("Tocá el número y escribilo, o elegí uno rápido:", color = C.Sub, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5 to "5 min", 10 to "10 min", 15 to "15 min", 30 to "30 min", 60 to "1 h", 120 to "2 h").forEach { (mins, t) ->
                        Pill(t, h * 60 + m == mins) { h = mins / 60; m = mins % 60 }
                    }
                }
            }
        },
        confirmButton = { TextButton({ ok() }) { Text("Listo", color = C.Amber, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar", color = C.Sub) } },
    )
}

/** Número que se puede escribir con el teclado o subir/bajar con las flechas. */
@Composable
fun Stepper(
    label: String, value: Int, range: IntRange, step: Int = 1,
    focus: androidx.compose.ui.focus.FocusRequester? = null, onDone: () -> Unit = {}, onChange: (Int) -> Unit,
) {
    var tf by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("%02d".format(value))) }
    var focused by remember { mutableStateOf(false) }
    // si cambia desde las flechas o los atajos, actualiza el texto
    LaunchedEffect(value) {
        if (tf.text.toIntOrNull() != value) tf = androidx.compose.ui.text.input.TextFieldValue("%02d".format(value),
            selection = if (focused) androidx.compose.ui.text.TextRange(0, 2) else androidx.compose.ui.text.TextRange(2))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton({ onChange(if (value + step > range.last) range.first else value + step) }) { Text("▲", fontSize = 18.sp, color = C.Amber) }
        Box(
            Modifier.width(92.dp).clip(RoundedCornerShape(18.dp)).background(if (focused) C.AmberDim else C.Card2)
                .border(if (focused) 2.dp else 0.dp, if (focused) C.Amber else Color.Transparent, RoundedCornerShape(18.dp))
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = tf,
                onValueChange = { nv ->
                    val digits = nv.text.filter { it.isDigit() }.takeLast(2)
                    val n = (digits.toIntOrNull() ?: 0).coerceIn(range.first, range.last)
                    tf = nv.copy(text = digits, selection = androidx.compose.ui.text.TextRange(digits.length))
                    onChange(n)
                },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = C.Text, fontSize = 40.sp, fontWeight = FontWeight.Light,
                    textAlign = TextAlign.Center),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(C.Amber),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.fillMaxWidth()
                    .let { if (focus != null) it.focusRequester(focus) else it }
                    .onFocusChanged { st ->
                        focused = st.isFocused
                        // al entrar, selecciona todo para escribir encima
                        if (st.isFocused) tf = tf.copy(selection = androidx.compose.ui.text.TextRange(0, tf.text.length))
                        else tf = androidx.compose.ui.text.input.TextFieldValue("%02d".format(value))
                    },
            )
        }
        Text(label, color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        TextButton({ onChange(if (value - step < range.first) range.last - (range.last % step) else value - step) }) { Text("▼", fontSize = 18.sp, color = C.Amber) }
    }
}

// ---------- Aspiradora ----------

@Composable
private fun VacuumPanel(d: Device) {
    val cleaning = d.vacuumCleaning()
    val bat = d.battery()
    val stLabel = d.str("status")?.let { label(it) } ?: if (cleaning) "Limpiando" else "En espera"
    val start = d.vacuumStartCode()
    val vctx = androidx.compose.ui.platform.LocalContext.current

    // Estado + batería
    val charging = d.str("status") == "charging"
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "vac")
    val spin by inf.animateFloat(0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)), label = "spin")
    val pulse by inf.animateFloat(0.15f, 0.6f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1300), androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        // Brillo que gira mientras limpia; halo que respira mientras carga
        if (cleaning || charging) Canvas(Modifier.size(236.dp)) {
            val sw = 4.dp.toPx()
            val dd = size.minDimension - sw
            val tl = Offset(sw / 2, sw / 2)
            val sz = androidx.compose.ui.geometry.Size(dd, dd)
            if (cleaning) rotate(spin) {
                drawArc(
                    androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color.Transparent, Color.Transparent, C.Teal.copy(alpha = 0.9f))),
                    0f, 360f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round),
                )
            } else drawArc(C.Teal.copy(alpha = pulse), 0f, 360f, false, tl, sz, style = Stroke(sw))
        }
        Ring((bat ?: 0) / 100f, 210.dp, C.Teal, stroke = 12.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(40.dp)) { drawKind(Kind.VACUUM, if (cleaning) C.Teal else C.Sub) }
                Text(stLabel, color = C.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 10.dp, start = 20.dp, end = 20.dp))
                if (bat != null) Text("$bat% de batería", color = C.Sub, fontSize = 14.sp)
                if (cleaning) {
                    val a = d.num("clean_area")?.let { formatValue(d.statusSpecs["clean_area"], it) }
                    val t = d.num("clean_time")?.let { "$it min" }
                    listOfNotNull(a, t).takeIf { it.isNotEmpty() }?.let {
                        Text(it.joinToString(" · "), color = C.Teal, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }

    // Errores que informa la aspiradora
    val faults = d.faults()
    if (faults.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(20.dp)).background(C.Red.copy(alpha = 0.12f)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Necesita ayuda", color = C.Red, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            faults.forEach { Text(it, color = C.Text, fontSize = 14.sp) }
        }
    }

    // Acciones principales
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val active = d.vacuumActive()
        if (start != null) BigButton(if (active) "Apagar" else "Limpiar", Modifier.weight(1f), accent = C.Teal) {
            // Apagar = frena donde está (limpiando o volviendo a la base). Limpiar = sigue o arranca.
            if (active) Casa.send(d.id, *d.vacuumStopCmds().toTypedArray()) else Limpieza.arrancar(vctx, d, null)
        }
        d.vacuumDockCmd()?.let { cmd -> BigButton("Volver a la base", Modifier.weight(1f), accent = C.Teal, filled = false) { Casa.send(d.id, cmd) } }
    }

    // Cuánto limpiar: por tiempo o hasta que pida cargar (y sigue si corta sola, con la app abierta)
    if (start != null) LongCleanCard(d)

    // Modos como tarjetas con ícono: tocar = limpiar en ese modo
    val modes = d.vacuumModes()
    if (modes.isNotEmpty()) {
        SectionLabel("Limpiar en modo")
        val cur = d.str("mode")
        modes.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { m ->
                    ModeCard(m, selected = cleaning && m == cur, Modifier.weight(1f)) {
                        if (start != null) Limpieza.arrancar(vctx, d, m) else Casa.send(d.id, "mode" to m)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    // Qué hace: aspirar, trapear o ambas
    JobPanel(d)

    // Control manual (plegado)
    d.functions["direction_control"]?.let { spec ->
        Expandable("Control manual", "Manejala vos con las flechas") { ManualPad(d, spec) }
    }

    // Mantenimiento
    val cons = d.consumables()
    val area = d.num("clean_area"); val time = d.num("clean_time")
    if (cons.isNotEmpty() || area != null || d.can("seek")) {
        Expandable("Mantenimiento", cons.minByOrNull { it.percent }?.let { "${it.name}: ${it.percent}% de vida" }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (area != null || time != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        area?.let { Stat("Última limpieza", formatValue(d.statusSpecs["clean_area"], it), Modifier.weight(1f)) }
                        time?.let { Stat("Duración", "$it min", Modifier.weight(1f)) }
                    }
                }
                cons.forEach { c -> ConsumableRow(d, c) }
                if (d.can("seek")) BigButton("Hacer sonar para encontrarla", Modifier.fillMaxWidth(), accent = C.Teal, filled = false) { Casa.send(d.id, "seek" to true) }
            }
        }
    }
    VacHistoryCard(d)
}

@Composable
private fun LongCleanCard(d: Device) {
    val ver by Limpieza.version
    val dur = remember(ver) { Limpieza.duracion }
    val activa = remember(ver, d.status) { Limpieza.activa(d.id) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SectionLabel("Cuánto limpiar")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Segmented(listOf("-1" to "Normal", "30" to "30 min", "45" to "45 min"), dur.toString(), C.Teal) { Limpieza.duracion = it.toInt() }
        Segmented(listOf("60" to "1 h", "90" to "1 h 30", "0" to "Hasta cargar"), dur.toString(), C.Teal) { Limpieza.duracion = it.toInt() }
    }
    val explica = when {
        dur < 0 -> "Limpia como siempre: corta cuando ella decide."
        dur == 0 -> "Al tocar Limpiar o un modo, sigue limpiando hasta que le quede 20% y vuelve a cargar."
        else -> "Al tocar Limpiar o un modo, limpia ${durTexto(dur)} y después vuelve a la base."
    }
    Text(
        if (dur < 0) explica else "$explica Si corta sola antes, la vuelvo a arrancar mientras tengas Casa abierta.",
        color = C.Sub, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp),
    )
    if (activa) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(C.TealDim).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Limpieza larga " + Limpieza.hastaTexto(), color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                val n = Limpieza.reintentos()
                Text(
                    if (n == 0) "Si corta sola, la vuelvo a arrancar." else "La volví a arrancar $n ${if (n == 1) "vez" else "veces"}.",
                    color = C.Sub, fontSize = 13.sp,
                )
            }
            Text("Terminar", color = C.Teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Limpieza.cerrar(ctx) }.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

private fun durTexto(min: Int) = when (min) { 60 -> "1 hora"; 90 -> "1 hora y media"; else -> "$min minutos" }

@Composable
private fun ModeCard(mode: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val desc = mapOf("smart" to "Recorre toda la casa", "auto" to "Recorre toda la casa", "wall_follow" to "Sigue paredes y bordes",
        "spiral" to "Una zona puntual", "random" to "Va y viene libremente", "zigzag" to "En líneas paralelas", "manual" to "Vos la manejás",
        "partial_bow" to "Una zona puntual", "single" to "Una zona puntual")[mode] ?: ""
    Column(
        modifier.height(118.dp).clip(RoundedCornerShape(22.dp)).background(if (selected) C.TealDim else C.Card)
            .border(1.dp, if (selected) C.Teal else Color.Transparent, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Canvas(Modifier.size(28.dp)) { drawMode(mode, if (selected) C.Teal else C.Text) }
        Column {
            Text(label(mode), color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (desc.isNotEmpty()) Text(desc, color = C.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun DrawScope.drawMode(mode: String, color: Color) {
    val w = size.minDimension
    val st = Stroke(w * 0.09f, cap = StrokeCap.Round)
    when (mode) {
        "wall_follow", "edge" -> {
            drawRoundRect(color, Offset(w * 0.08f, w * 0.08f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.84f),
                androidx.compose.ui.geometry.CornerRadius(w * 0.12f), style = Stroke(w * 0.07f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(w * 0.12f, w * 0.08f))))
            drawCircle(color, w * 0.1f, Offset(w * 0.2f, w * 0.5f))
        }
        "spiral", "partial_bow", "single", "point" -> {
            val p = Path(); var r = w * 0.04f; var a = 0.0
            p.moveTo(w / 2, w / 2)
            while (r < w * 0.46f) { a += 0.35; r += w * 0.012f; p.lineTo(w / 2 + (r * Math.cos(a)).toFloat(), w / 2 + (r * Math.sin(a)).toFloat()) }
            drawPath(p, color, style = st)
        }
        "random" -> {
            val p = Path().apply { moveTo(w * 0.1f, w * 0.75f); lineTo(w * 0.4f, w * 0.2f); lineTo(w * 0.6f, w * 0.85f); lineTo(w * 0.9f, w * 0.3f) }
            drawPath(p, color, style = st)
        }
        "zigzag" -> {
            val p = Path().apply { moveTo(w * 0.1f, w * 0.15f); lineTo(w * 0.9f, w * 0.15f); lineTo(w * 0.9f, w * 0.5f); lineTo(w * 0.1f, w * 0.5f); lineTo(w * 0.1f, w * 0.85f); lineTo(w * 0.9f, w * 0.85f) }
            drawPath(p, color, style = st)
        }
        else -> { // auto / smart
            drawKind(Kind.VACUUM, color)
        }
    }
}

@Composable
private fun Stat(title: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(C.Card2).padding(14.dp)) {
        Text(title, color = C.Sub, fontSize = 12.sp)
        Text(value, color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ConsumableRow(d: Device, c: Consumable) {
    var confirm by remember { mutableStateOf(false) }
    val color = when { c.percent < 15 -> C.Red; c.percent < 35 -> C.Amber; else -> C.Teal }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.name, color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text("${c.percent}%", color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (c.reset != null) {
                Spacer(Modifier.width(10.dp))
                Text("Ya lo cambié", color = C.Teal, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { confirm = true }
                    .background(C.TealDim).padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(C.Card2)) {
            Box(Modifier.fillMaxWidth(c.percent / 100f).height(8.dp).clip(RoundedCornerShape(50)).background(color))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("¿Cambiaste ${c.name.lowercase()}?") },
        text = { Text("La aspiradora vuelve a contar su vida útil desde 100%.") },
        confirmButton = { TextButton({ confirm = false; c.reset?.let { Casa.send(d.id, it to true) } }) { Text("Sí, reiniciar") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } },
    )
}

@Composable
private fun ManualPad(d: Device, spec: Spec) {
    val r = spec.range
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    val st = (d.str("status") ?: "").lowercase()
    val manualMode = d.functions["mode"]?.range?.firstOrNull { "manual" in it.lowercase() || "remote" in it.lowercase() }
    val alreadyManual = ready || "manual" in st || "remote" in st || st.startsWith("pause") || d.str("mode") == manualMode

    /** Deja la aspiradora quieta y lista para manejarla (si hace falta: arrancar y pausar). */
    suspend fun prepare() {
        if (alreadyManual) { ready = true; return }
        preparing = true
        if (manualMode != null) {
            Casa.send(d.id, "mode" to manualMode)
            kotlinx.coroutines.delay(1200)
        } else {
            d.vacuumStartCode()?.let { Casa.send(d.id, it to true) }
            kotlinx.coroutines.delay(1800)
            when {
                d.can("pause") -> Casa.send(d.id, "pause" to true)
                d.vacuumStartCode() != null -> Casa.send(d.id, d.vacuumStartCode()!! to false)
            }
            kotlinx.coroutines.delay(1000)
        }
        ready = true; preparing = false
    }

    fun go(v: String) { if (v in r) Casa.send(d.id, "direction_control" to v) }
    fun stop() {
        if ("stop" !in r) return
        Casa.send(d.id, "direction_control" to "stop")
        // otra vez un rato después, por si la orden de moverse llegó tarde
        scope.launch { kotlinx.coroutines.delay(450); if (!holding) Casa.send(d.id, "direction_control" to "stop") }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (preparing) "Preparando la aspiradora…" else "Mantené apretada una flecha para moverla. Al soltar, frena.",
            color = C.Sub, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 14.dp),
        )
        Box(Modifier.size(240.dp).clip(CircleShape).background(C.Card2), contentAlignment = Alignment.Center) {
            HoldButton("▲", Modifier.align(Alignment.TopCenter).padding(top = 10.dp)) { down ->
                if (down) { holding = true; scope.launch { prepare(); if (holding) { go("forward") } } } else { holding = false; stop() }
            }
            HoldButton("◀", Modifier.align(Alignment.CenterStart).padding(start = 10.dp)) { down ->
                if (down) { holding = true; scope.launch { prepare(); if (holding) { go("turn_left") } } } else { holding = false; stop() }
            }
            HoldButton("▶", Modifier.align(Alignment.CenterEnd).padding(end = 10.dp)) { down ->
                if (down) { holding = true; scope.launch { prepare(); if (holding) { go("turn_right") } } } else { holding = false; stop() }
            }
            HoldButton("▼", Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) { down ->
                if (down) { holding = true; scope.launch { prepare(); if (holding) { if ("backward" in r) go("backward") } } } else { holding = false; stop() }
            }
            Box(
                Modifier.size(78.dp).clip(CircleShape).background(C.Teal).clickable { stop() },
                contentAlignment = Alignment.Center,
            ) { Text("PARAR", color = C.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Botón que avisa cuando lo apretás (true) y cuando lo soltás (false). */
@Composable
private fun HoldButton(t: String, modifier: Modifier, onHold: (Boolean) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier.size(64.dp).clip(CircleShape).background(if (pressed) C.TealDim else Color.Transparent)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true; onHold(true)
                    tryAwaitRelease()
                    pressed = false; onHold(false)
                })
            },
        contentAlignment = Alignment.Center,
    ) { Text(t, color = if (pressed) C.Teal else C.Text, fontSize = 24.sp) }
}

// ---------- Resto de funciones (automático según el equipo) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenericPanel(d: Device) {
    val handled = d.handledCodes()
    val extra = d.functions.values.filter { it.code !in handled && it.type.lowercase() in setOf("boolean", "enum", "integer") }
    val readOnly = d.statusSpecs.values.filter { s ->
        s.code !in d.functions && s.code !in handled && s.type.equals("Integer", true) && d.num(s.code) != null
    }
    if (extra.isEmpty() && readOnly.isEmpty()) return
    Expandable("Ajustes del equipo", "Opciones avanzadas") {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            readOnly.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(codeLabel(s.code, s), color = C.Sub, modifier = Modifier.weight(1f))
                    Text(formatValue(s, d.num(s.code) ?: 0), color = C.Text, fontWeight = FontWeight.SemiBold)
                }
            }
            extra.forEach { s ->
                when (s.type.lowercase()) {
                    "boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(codeLabel(s.code, s), color = C.Text, modifier = Modifier.weight(1f))
                        ToggleSwitch(d.bool(s.code) == true, accentFor(d.kind())) { Casa.send(d.id, s.code to it) }
                    }
                    "enum" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(codeLabel(s.code, s), color = C.Text)
                        if (s.range.size <= 3) Segmented(s.range.map { it to enumLabel(s.code, it) }, d.str(s.code), accentFor(d.kind())) { Casa.send(d.id, s.code to it) }
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            s.range.forEach { v -> Pill(enumLabel(s.code, v), d.str(s.code) == v, accentFor(d.kind())) { Casa.send(d.id, s.code to v) } }
                        }
                    }
                    "integer" -> IntSlider(d, s)
                }
            }
        }
    }
}

@Composable
private fun IntSlider(d: Device, s: Spec) {
    val cur = (d.num(s.code) ?: s.min).coerceIn(s.min, s.max)
    var v by remember(cur) { mutableFloatStateOf(cur.toFloat()) }
    Column {
        Row {
            Text(codeLabel(s.code, s), color = C.Text, modifier = Modifier.weight(1f))
            Text(formatValue(s, v.toLong()), color = C.Sub)
        }
        val steps = (((s.max - s.min) / s.step) - 1).coerceIn(0, 100).toInt()
        Slider(
            value = v, onValueChange = { v = it }, valueRange = s.min.toFloat()..s.max.toFloat(),
            steps = if ((s.max - s.min) / s.step <= 100) steps else 0,
            onValueChangeFinished = {
                val snapped = s.min + ((v.toLong() - s.min) / s.step) * s.step
                Casa.send(d.id, s.code to JsonPrimitive(snapped))
            },
            colors = SliderDefaults.colors(thumbColor = accentFor(d.kind()), activeTrackColor = accentFor(d.kind())),
        )
    }
}


// ---------------- Aspirar / Trapear / Ambas ----------------

enum class Job(val title: String, val sub: String) {
    SWEEP("Aspirar", "Sin agua"), BOTH("Aspirar y trapear", "Con agua"), MOP("Trapear", "Solo mopa")
}

private val OFF_VALUES = setOf("closed", "close", "off", "none", "no", "0", "no_water", "stop", "shut")
private fun isOff(v: String?) = v != null && v.lowercase() in OFF_VALUES

/** Código propio del equipo para elegir aspirar/trapear, si lo tiene. */
private fun Device.jobCode(): String? {
    fun ok(c: String) = functions[c]?.takeIf { it.type.equals("Enum", true) }?.range
        ?.let { r -> r.mapNotNull { jobOf(it) }.distinct().size >= 2 } == true
    val pref = listOf("clean_mode", "work_mode", "mode_switch", "sweep_mop_mode", "sweep_mode", "clean_type", "mop_mode", "mode")
    return pref.firstOrNull { ok(it) } ?: functions.keys.firstOrNull { ok(it) }
}

private fun jobOf(value: String): Job? {
    val v = value.lowercase()
    return when {
        "both" in v || ("mop" in v && ("sweep" in v || "and" in v || "vac" in v || "suck" in v)) -> Job.BOTH
        "mop" in v || "wash" in v || "wet" in v -> Job.MOP
        "sweep" in v || "vac" in v || "suck" in v || "dust" in v -> Job.SWEEP
        else -> null
    }
}

private fun Device.waterOn() = functions["cistern"]?.range?.filterNot { isOff(it) } ?: emptyList()
private fun Device.suctionOn() = functions["suction"]?.range?.filterNot { isOff(it) } ?: emptyList()

fun Device.jobs(): List<Job> {
    jobCode()?.let { c -> return functions[c]!!.range.mapNotNull { jobOf(it) }.distinct().sortedBy { it.ordinal } }
    val cis = functions["cistern"]?.range ?: return emptyList()
    val out = mutableListOf<Job>()
    if (cis.any { isOff(it) }) out += Job.SWEEP
    if (waterOn().isNotEmpty()) out += Job.BOTH
    if (functions["suction"]?.range?.any { isOff(it) } == true && waterOn().isNotEmpty()) out += Job.MOP
    return out
}

fun Device.currentJob(): Job? {
    jobCode()?.let { c -> return str(c)?.let { jobOf(it) } }
    val w = str("cistern") ?: return null
    return when {
        isOff(w) -> Job.SWEEP
        isOff(str("suction")) -> Job.MOP
        else -> Job.BOTH
    }
}

fun Device.jobCommands(job: Job): Array<Pair<String, Any?>> {
    jobCode()?.let { c ->
        val v = functions[c]!!.range.firstOrNull { jobOf(it) == job } ?: return emptyArray()
        return arrayOf(c to v)
    }
    val cmds = mutableListOf<Pair<String, Any?>>()
    val water = waterOn(); val suc = suctionOn()
    val lastWater = Store.getString("water:$id")?.takeIf { it in water } ?: water.getOrNull(water.size / 2)
    val lastSuc = Store.getString("suction:$id")?.takeIf { it in suc } ?: suc.getOrNull(suc.size / 2)
    when (job) {
        Job.SWEEP -> {
            functions["cistern"]?.range?.firstOrNull { isOff(it) }?.let { cmds += "cistern" to it }
            if (isOff(str("suction")) && lastSuc != null) cmds += "suction" to lastSuc
        }
        Job.BOTH -> {
            if (lastWater != null) cmds += "cistern" to lastWater
            if (isOff(str("suction")) && lastSuc != null) cmds += "suction" to lastSuc
        }
        Job.MOP -> {
            if (lastWater != null) cmds += "cistern" to lastWater
            functions["suction"]?.range?.firstOrNull { isOff(it) }?.let { cmds += "suction" to it }
        }
    }
    return cmds.toTypedArray()
}

@Composable
private fun JobPanel(d: Device) {
    val jobs = d.jobs()
    val water = d.waterOn()
    val suc = d.suctionOn()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val job = d.currentJob()
    SectionLabel(if (jobs.size > 1) "Qué querés que haga" else "Preferencias")
    if (jobs.isEmpty() && water.isEmpty() && suc.isEmpty()) return
    if (jobs.size > 1) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            jobs.forEach { j ->
                val sel = j == job
                val bg by androidx.compose.animation.animateColorAsState(if (sel) C.Teal else C.Card, label = "job")
                Column(
                    Modifier.weight(1f).height(118.dp)
                        .shadow(if (sel) 16.dp else 8.dp, RoundedCornerShape(24.dp))
                        .clip(RoundedCornerShape(24.dp)).background(bg)
                        .clickable { Casa.send(d.id, *d.jobCommands(j)) }.padding(14.dp),
                ) {
                    Canvas(Modifier.size(30.dp)) { drawJob(j, if (sel) C.OnAccent else C.Teal) }
                    Spacer(Modifier.weight(1f))
                    Text(j.title, color = if (sel) C.OnAccent else C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        lineHeight = 17.sp, maxLines = 2)
                    Text(j.sub, color = if (sel) C.OnAccent.copy(alpha = 0.67f) else C.Sub, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
    val showSuction = suc.isNotEmpty() && job != Job.MOP
    val showWater = water.isNotEmpty() && job != Job.SWEEP && job != null
    if (showSuction || showWater || job == Job.SWEEP) {
        CardBox(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (showSuction) {
                    Text("Potencia de succión", color = C.Text, fontSize = 15.sp)
                    // La app Tuya tiene un 4.º nivel ("Max") que la nube no declara; la aspiradora lo reporta
                    // con otro nombre (ej. "fresh"). Lo recordamos y lo mostramos como "Máx".
                    val cur = d.str("suction")
                    cur?.takeIf { it !in suc && !isOff(it) }?.let { if (Store.getString("sucmax:${d.id}") != it) Store.putString("sucmax:${d.id}", it) }
                    val maxV = Store.getString("sucmax:${d.id}") ?: if ("strong" in suc) "fresh" else null
                    val sucOpts = (suc + listOfNotNull(maxV)).distinct()
                    Segmented(sucOpts.map { it to (if (it == maxV) "Máx" else label(it)) }, cur, C.Teal) {
                        Store.putString("suction:${d.id}", it); Casa.send(d.id, "suction" to it)
                    }
                }
                if (showWater) {
                    Text("Flujo de agua", color = C.Text, fontSize = 15.sp, modifier = Modifier.padding(top = if (showSuction) 6.dp else 0.dp))
                    Segmented(water.map { it to label(it) }, d.str("cistern")?.takeUnless { isOff(it) }, C.Teal) {
                        Store.putString("water:${d.id}", it); Casa.send(d.id, "cistern" to it)
                    }
                    Text("Acordate de poner el tanque con agua y la mopa.", color = C.Sub, fontSize = 13.sp)
                } else if (job == Job.SWEEP) {
                    Text("Sin agua: solo aspira. Podés sacar la mopa.", color = C.Sub, fontSize = 13.sp,
                        modifier = Modifier.padding(top = if (showSuction) 6.dp else 0.dp))
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawJob(j: Job, color: Color) {
    val w = size.minDimension
    val st = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.08f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    fun drop(cx: Float, cy: Float, r: Float) {
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(cx, cy - r * 1.6f)
            cubicTo(cx + r * 1.1f, cy - r * 0.2f, cx + r, cy + r, cx, cy + r)
            cubicTo(cx - r, cy + r, cx - r * 1.1f, cy - r * 0.2f, cx, cy - r * 1.6f)
            close()
        }
        drawPath(p, color, style = st)
    }
    fun swirl(cx: Float, cy: Float, r: Float) {
        drawCircle(color, r, androidx.compose.ui.geometry.Offset(cx, cy), style = st)
        drawCircle(color, r * 0.35f, androidx.compose.ui.geometry.Offset(cx, cy))
    }
    when (j) {
        Job.SWEEP -> swirl(w / 2, w / 2, w * 0.4f)
        Job.MOP -> drop(w / 2, w * 0.58f, w * 0.26f)
        Job.BOTH -> { swirl(w * 0.34f, w * 0.55f, w * 0.26f); drop(w * 0.76f, w * 0.52f, w * 0.15f) }
    }
}
