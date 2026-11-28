package ar.mateo.casa

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Una acción posible para un horario. */
data class Action(val label: String, val commands: List<Pair<String, JsonElement>>)

private fun j(v: Any) = TuyaApi.toJson(v)

fun Device.scheduleActions(): List<Action> {
    val out = mutableListOf<Action>()
    if (kind() == Kind.VACUUM) {
        vacuumStartCode()?.let { out += Action("Limpiar", listOf(it to j(true))) }
        jobs().forEach { jb ->
            vacuumStartCode()?.let { st ->
                out += Action(jb.title, jobCommands(jb).mapNotNull { (k, v) -> v?.let { k to j(it) } } + (st to j(true)))
            }
        }
        vacuumModes().forEach { m ->
            vacuumStartCode()?.let { st -> out += Action("Limpiar en modo ${label(m)}", listOf("mode" to j(m), st to j(true))) }
        }
        vacuumDockCmd()?.let { out += Action("Volver a la base", listOf(it.first to j(it.second))) }
        return out
    }
    val pcs = powerCodes()
    pcs.forEachIndexed { i, c ->
        val n = if (pcs.size > 1) " " + switchName(c, i, pcs.size) else ""
        out += Action("Prender$n", listOf(c to j(true)))
        out += Action("Apagar$n", listOf(c to j(false)))
    }
    if (pcs.size > 1) {
        out += Action("Prender todo", pcs.map { it to j(true) })
        out += Action("Apagar todo", pcs.map { it to j(false) })
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleEditor(deviceId: String, existing: Schedule?) {
    val d = Casa.devices[deviceId]
    val name = d?.name ?: existing?.deviceName ?: "Equipo"
    val actions = remember(d) { d?.scheduleActions() ?: emptyList() }
    val tp = rememberTimePickerState(existing?.hour ?: 7, existing?.minute ?: 0, is24Hour = true)
    var days by remember { mutableIntStateOf(existing?.days ?: 0b1111111) }
    var actionIdx by remember {
        mutableIntStateOf(existing?.let { e -> actions.indexOfFirst { it.label == e.label || e.label.startsWith(it.label + " por ") }.takeIf { it >= 0 } } ?: 0)
    }
    // "Prender durante" opcional (usa la cuenta atrás del propio equipo).
    var forMinutes by remember { mutableIntStateOf(existing?.commands?.firstOrNull { it.first.startsWith("countdown") }?.second?.let { (it as? JsonPrimitive)?.asLongOrNull()?.div(60)?.toInt() } ?: 0) }
    var askDuration by remember { mutableStateOf(false) }
    val accent = d?.let { accentFor(it.kind()) } ?: C.Amber

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Header(if (existing == null) "Nuevo horario" else "Editar horario", name, onBack = { Nav.back() })

        SectionLabel("Hora")
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TimeInput(tp, colors = TimePickerDefaults.colors(
                timeSelectorSelectedContainerColor = accent.copy(alpha = 0.25f),
                timeSelectorSelectedContentColor = C.Text,
                timeSelectorUnselectedContainerColor = C.Card,
                timeSelectorUnselectedContentColor = C.Text,
            ))
        }

        SectionLabel("Días")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Schedule.DAY_SHORT.forEachIndexed { i, t ->
                val sel = days and (1 shl i) != 0
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(if (sel) accent else C.Card)
                        .clickable { days = days xor (1 shl i) },
                    contentAlignment = Alignment.Center,
                ) { Text(t, color = if (sel) Color(0xFF0A0A0B) else C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Todos", days == 0b1111111, accent) { days = 0b1111111 }
            Pill("Lun a vie", days == 0b0011111, accent) { days = 0b0011111 }
            Pill("Finde", days == 0b1100000, accent) { days = 0b1100000 }
            Pill("Una vez", days == 0, accent) { days = 0 }
        }

        SectionLabel("Qué hacer")
        if (actions.isEmpty()) Text("Este equipo no tiene acciones para programar.", color = C.Sub)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEachIndexed { i, a -> Pill(a.label, i == actionIdx, accent) { actionIdx = i } }
        }

        val chosen = actions.getOrNull(actionIdx)
        val turnsOn = chosen?.commands?.singleOrNull()?.let { it.second == j(true) && d?.kind() != Kind.VACUUM } == true
        val cdCode = chosen?.commands?.singleOrNull()?.first?.let { d?.countdownFor(it) }
        if (turnsOn && cdCode != null) {
            SectionLabel("Durante")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Sin límite", forMinutes == 0, accent) { forMinutes = 0 }
                listOf(15, 30, 60, 120).forEach { m -> Pill(if (m < 60) "$m min" else "${m / 60} h", forMinutes == m, accent) { forMinutes = m } }
                val customSel = forMinutes !in listOf(0, 15, 30, 60, 120)
                Pill(if (customSel) fmtDuration(forMinutes * 60L) else "Otro…", customSel, accent) { askDuration = true }
            }
        }

        Spacer(Modifier.height(28.dp))
        BigButton("Guardar", Modifier.fillMaxWidth(), accent = accent) {
            val a = chosen ?: return@BigButton
            val cmds = a.commands.toMutableList()
            if (turnsOn && cdCode != null && forMinutes > 0) cmds += cdCode to j(forMinutes * 60L)
            val label = if (turnsOn && cdCode != null && forMinutes > 0) "${a.label} por ${fmtDuration(forMinutes * 60L)}" else a.label
            Schedules.upsert(Schedule(
                id = existing?.id ?: System.currentTimeMillis(), deviceId = deviceId, deviceName = name,
                hour = tp.hour, minute = tp.minute, days = days, label = label, commands = cmds, enabled = true,
            ))
            Nav.back()
        }
        if (existing != null) {
            Spacer(Modifier.height(12.dp))
            BigButton("Borrar horario", Modifier.fillMaxWidth(), accent = C.Red, filled = false) { Schedules.remove(existing); Nav.back() }
        }
        Text("Lo dispara tu celular a la hora indicada: tiene que estar prendido y con internet (en cualquier lugar).",
            color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 30.dp))
    }
    if (askDuration) DurationDialog(onDismiss = { askDuration = false }) { s -> askDuration = false; forMinutes = (s / 60).toInt() }
}
