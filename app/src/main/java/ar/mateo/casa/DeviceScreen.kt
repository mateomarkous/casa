package ar.mateo.casa

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

@OptIn(ExperimentalFoundationApi::class)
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
        CountdownSection(d, pcs[0])
    } else {
        SectionLabel("Interruptores")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pcs.forEachIndexed { i, c ->
                val on = d.bool(c) == true
                Column(
                    Modifier.weight(1f).height(190.dp).clip(RoundedCornerShape(26.dp))
                        .background(if (on) C.AmberDim else C.Card)
                        .combinedClickable(onClick = { if (d.online) Casa.send(d.id, c to !on) }, onLongClick = { rename = c })
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) C.Amber else C.Card2), contentAlignment = Alignment.Center) {
                        PowerGlyph(Modifier.size(18.dp), if (on) Color(0xFF1A1300) else C.Sub)
                    }
                    Column {
                        Text(d.switchName(c, i, pcs.size), color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (on) "Prendido" else "Apagado", color = if (on) C.Amber else C.Sub, fontSize = 14.sp)
                    }
                }
            }
        }
        Text("Mantené apretado un interruptor para ponerle nombre.", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Prender todo", Modifier.weight(1f), filled = false) { Casa.send(d.id, *pcs.map { it to true }.toTypedArray()) }
            BigButton("Apagar todo", Modifier.weight(1f), filled = false) { Casa.send(d.id, *pcs.map { it to false }.toTypedArray()) }
        }
        pcs.forEachIndexed { i, c -> if (d.countdownFor(c) != null) CountdownSection(d, c, d.switchName(c, i, pcs.size)) }
    }
    rename?.let { code ->
        var txt by remember(code) { mutableStateOf(d.switchName(code, pcs.indexOf(code), pcs.size)) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Nombre del interruptor") },
            text = { OutlinedTextField(txt, { txt = it }, singleLine = true) },
            confirmButton = { TextButton({ Store.putString("name:${d.id}:$code", txt.trim()); rename = null; Casa.refreshOne(d.id) }) { Text("Guardar") } },
            dismissButton = { TextButton({ rename = null }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountdownSection(d: Device, power: String, title: String? = null) {
    val cd = d.countdownFor(power) ?: return
    val remaining = d.num(cd) ?: 0
    val on = d.bool(power) == true
    var custom by remember { mutableStateOf(false) }
    SectionLabel(if (title != null) "Temporizador · $title" else "Temporizador")
    CardBox(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

@Composable
fun DurationDialog(onDismiss: () -> Unit, onOk: (Long) -> Unit) {
    var h by remember { mutableIntStateOf(0) }
    var m by remember { mutableIntStateOf(30) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Durante cuánto tiempo?") },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stepper("horas", h, 0..23) { h = it }
                Stepper("minutos", m, 0..59, step = 5) { m = it }
            }
        },
        confirmButton = { TextButton({ if (h * 60 + m > 0) onOk((h * 3600 + m * 60).toLong()) }) { Text("Listo") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun Stepper(label: String, value: Int, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton({ onChange(if (value + step > range.last) range.first else value + step) }) { Text("▲", fontSize = 20.sp) }
        Text("%02d".format(value), fontSize = 40.sp, fontWeight = FontWeight.Light, color = C.Text)
        Text(label, color = C.Sub, fontSize = 13.sp)
        TextButton({ onChange(if (value - step < range.first) range.last - (range.last % step) else value - step) }) { Text("▼", fontSize = 20.sp) }
    }
}

// ---------- Aspiradora ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VacuumPanel(d: Device) {
    val cleaning = d.vacuumCleaning()
    val bat = d.battery()
    val stLabel = d.str("status")?.let { label(it) } ?: if (cleaning) "Limpiando" else "En espera"
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(220.dp).clip(CircleShape).background(if (cleaning) C.TealDim else C.Card), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stLabel, color = if (cleaning) C.Teal else C.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (bat != null) Text("Batería $bat%", color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
    val start = d.vacuumStartCode()
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (start != null) BigButton(if (cleaning) "Pausar" else "Limpiar", Modifier.weight(1f), accent = C.Teal) {
            if (cleaning && d.can("pause")) Casa.send(d.id, "pause" to true) else Casa.send(d.id, start to !cleaning)
        }
        d.vacuumDockCmd()?.let { cmd -> BigButton("A la base", Modifier.weight(1f), accent = C.Teal, filled = false) { Casa.send(d.id, cmd) } }
    }
    EnumSection(d, "mode", "Modo de limpieza", exclude = setOf("chargego"))
    EnumSection(d, "suction", "Potencia de succión")
    EnumSection(d, "cistern", "Flujo de agua")
    d.functions["direction_control"]?.let { spec -> ManualPad(d, spec) }
    if (d.can("seek")) {
        VSpace(12)
        BigButton("Hacer sonar (buscarla)", Modifier.fillMaxWidth(), filled = false) { Casa.send(d.id, "seek" to true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnumSection(d: Device, code: String, title: String, exclude: Set<String> = emptySet()) {
    val spec = d.functions[code] ?: return
    if (!spec.type.equals("Enum", true)) return
    val cur = d.str(code)
    val accent = accentFor(d.kind())
    SectionLabel(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        spec.range.filter { it !in exclude }.forEach { v -> Pill(label(v), v == cur, accent) { Casa.send(d.id, code to v) } }
    }
}

@Composable
private fun ManualPad(d: Device, spec: Spec) {
    val r = spec.range
    SectionLabel("Control manual")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fun cmd(v: String) { if (v in r) Casa.send(d.id, "direction_control" to v) }
        BigButton("▲", Modifier.size(90.dp, 54.dp), accent = C.Teal, filled = false) { cmd("forward") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("◀", Modifier.size(90.dp, 54.dp), accent = C.Teal, filled = false) { cmd("turn_left") }
            BigButton("■", Modifier.size(90.dp, 54.dp), accent = C.Teal) { cmd("stop") }
            BigButton("▶", Modifier.size(90.dp, 54.dp), accent = C.Teal, filled = false) { cmd("turn_right") }
        }
        if ("backward" in r) BigButton("▼", Modifier.size(90.dp, 54.dp), accent = C.Teal, filled = false) { cmd("backward") }
    }
}

// ---------- Resto de funciones (automático según el equipo) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenericPanel(d: Device) {
    val handled = d.handledCodes()
    val extra = d.functions.values.filter { it.code !in handled && it.type.lowercase() in setOf("boolean", "enum", "integer") }
    val readOnly = d.statusSpecs.values.filter { s ->
        s.code !in d.functions && s.type.equals("Integer", true) && d.num(s.code) != null &&
            s.code !in setOf("battery_percentage", "electricity_left", "residual_electricity")
    }
    if (extra.isEmpty() && readOnly.isEmpty()) return
    SectionLabel("Más opciones")
    CardBox(Modifier.fillMaxWidth()) {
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
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            s.range.forEach { v -> Pill(label(v), d.str(s.code) == v, accentFor(d.kind())) { Casa.send(d.id, s.code to v) } }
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
