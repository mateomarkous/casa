package ar.mateo.casa

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Tema: "system", "light" o "dark". */
object ThemeState {
    var mode by androidx.compose.runtime.mutableStateOf("system")
    var systemDark by androidx.compose.runtime.mutableStateOf(true)
    val dark: Boolean get() = when (mode) { "light" -> false; "dark" -> true; else -> systemDark }
    fun load() { mode = Store.getString("theme") ?: "system" }
    fun set(m: String) { mode = m; Store.putString("theme", m) }
}

object C {
    private val d get() = ThemeState.dark
    val Bg get() = if (d) Color(0xFF0A0A0B) else Color(0xFFF3F3F6)
    val Card get() = if (d) Color(0xFF151517) else Color(0xFFFFFFFF)
    val CardTop get() = if (d) Color(0xFF1B1B1E) else Color(0xFFFFFFFF)
    val Card2 get() = if (d) Color(0xFF202024) else Color(0xFFEDEDF1)
    val Line get() = if (d) Color(0xFF2A2A2F) else Color(0xFFDCDCE3)
    val Text get() = if (d) Color(0xFFF5F5F7) else Color(0xFF111114)
    val Sub get() = if (d) Color(0xFF8E8E96) else Color(0xFF6E6E78)
    /** Color de "prendido": blanco en oscuro, casi negro en claro. */
    val Amber get() = if (d) Color(0xFF4F86FF) else Color(0xFF2F6BFF)
    val AmberDim get() = if (d) Color(0x334F86FF) else Color(0x1F2F6BFF)
    val OnAccent get() = Color(0xFFFFFFFF)
    val OnAccentSub get() = Color(0xCCFFFFFF)
    val OffAccent get() = if (d) Color(0xFF3A3A40) else Color(0xFF6E6E78)
    val Teal get() = if (d) Color(0xFF8B7BFF) else Color(0xFF6A55F0)
    val TealDim get() = if (d) Color(0x338B7BFF) else Color(0x1F6A55F0)
    val Red get() = if (d) Color(0xFFFF6B6B) else Color(0xFFE5484D)
    val Bar get() = if (d) Color(0xFF18181B) else Color(0xFFFFFFFF)
    val Shadow get() = if (d) Color.Black else Color(0x55000000)
    // Tarjeta prendida: invertida respecto del fondo
    val InvTop get() = if (d) Color(0xFF5C8EFF) else Color(0xFF4A82FF)
    val InvBottom get() = if (d) Color(0xFF2D5DE8) else Color(0xFF2558E8)
    val InvText get() = Color(0xFFFFFFFF)
    val InvSub get() = Color(0xCCFFFFFF)
    val InvIconBg get() = Color(0x33FFFFFF)
    val InvIcon get() = Color.White
    val VacTop get() = Color(0xFF9282FF)
    val VacBottom get() = Color(0xFF5A45E6)
}

@Composable
fun CasaTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (!ThemeState.dark) androidx.compose.material3.lightColorScheme(
        primary = C.Amber, onPrimary = C.OnAccent, secondary = C.Teal,
        background = C.Bg, surface = C.Card, surfaceVariant = C.Card2, onSurface = C.Text, onSurfaceVariant = C.Sub,
        outline = C.Line, error = C.Red,
    ) else darkColorScheme(
        primary = C.Amber, onPrimary = C.OnAccent, secondary = C.Teal,
        background = C.Bg, surface = C.Card, surfaceVariant = C.Card2, onSurface = C.Text, onSurfaceVariant = C.Sub,
        outline = C.Line, error = C.Red,
    ),
    content = content,
)

fun accentFor(k: Kind) = if (k == Kind.VACUUM) C.Teal else C.Amber
fun accentDimFor(k: Kind) = if (k == Kind.VACUUM) C.TealDim else C.AmberDim

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier = modifier, color = C.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)

@Composable
fun SectionLabel(text: String) =
    Text(text.uppercase(), color = C.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 10.dp))

@Composable
fun CardBox(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        modifier
            .shadow(14.dp, RoundedCornerShape(24.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(C.CardTop, C.Card)))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(20.dp)
    ) { content() }
}

@Composable
fun Pill(text: String, selected: Boolean, accent: Color = C.Amber, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) accent else C.Card2, label = "pill")
    Box(
        modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) C.OnAccent else C.Text, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, accent: Color = C.Amber, filled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(54.dp)
            .shadow(if (filled) 8.dp else 4.dp, RoundedCornerShape(18.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(18.dp))
            .background(if (filled) accent else C.Card2)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (filled) C.OnAccent else C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/** Botón redondo grande de prender/apagar con brillo cuando está prendido. */
@Composable
fun PowerOrb(on: Boolean, size: Dp, accent: Color = C.Amber, enabled: Boolean = true, onClick: () -> Unit) {
    val glow by animateFloatAsState(if (on) 1f else 0f, label = "glow")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            if (glow > 0f) drawCircle(
                Brush.radialGradient(listOf(accent.copy(alpha = 0.35f * glow), Color.Transparent)),
                radius = this.size.minDimension / 2,
            )
        }
        Box(
            Modifier.size(size * 0.62f).clip(CircleShape)
                .background(if (on) accent else C.Card2)
                .border(1.dp, if (on) accent else C.Line, CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            PowerGlyph(Modifier.size(size * 0.22f), if (on) C.OnAccent else C.Sub)
        }
    }
}

@Composable
fun PowerGlyph(modifier: Modifier, color: Color) = Canvas(modifier) {
    val w = size.minDimension; val st = Stroke(w * 0.11f, cap = StrokeCap.Round)
    drawArc(color, -60f, 300f, false, Offset(w * 0.1f, w * 0.14f), Size(w * 0.8f, w * 0.8f), style = st)
    drawLine(color, Offset(w / 2, w * 0.02f), Offset(w / 2, w * 0.45f), st.width, StrokeCap.Round)
}

/** Ícono dibujado según el tipo de equipo. */
@Composable
fun KindIcon(kind: Kind, on: Boolean, size: Dp = 40.dp) {
    val accent = accentFor(kind)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(if (on) accentDimFor(kind) else C.Card2),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.55f)) { drawKind(kind, if (on) accent else C.Sub) }
    }
}

fun DrawScope.drawKind(kind: Kind, color: Color) {
    val w = size.minDimension
    val st = Stroke(w * 0.09f, cap = StrokeCap.Round)
    when (kind) {
        Kind.LIGHT -> {
            // lamparita: bulbo que se angosta hacia la rosca
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.38f, w * 0.72f)
                cubicTo(w * 0.38f, w * 0.6f, w * 0.18f, w * 0.56f, w * 0.18f, w * 0.36f)
                cubicTo(w * 0.18f, w * 0.18f, w * 0.32f, w * 0.05f, w * 0.5f, w * 0.05f)
                cubicTo(w * 0.68f, w * 0.05f, w * 0.82f, w * 0.18f, w * 0.82f, w * 0.36f)
                cubicTo(w * 0.82f, w * 0.56f, w * 0.62f, w * 0.6f, w * 0.62f, w * 0.72f)
                close()
            }
            drawPath(p, color, style = Stroke(st.width, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            drawLine(color, Offset(w * 0.41f, w * 0.92f), Offset(w * 0.59f, w * 0.92f), st.width, StrokeCap.Round)
        }
        Kind.PLUG -> {
            drawCircle(color, w * 0.45f, Offset(w / 2, w / 2), style = st)
            drawLine(color, Offset(w / 2, w * 0.25f), Offset(w / 2, w * 0.42f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w * 0.33f, w * 0.55f), Offset(w * 0.27f, w * 0.68f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w * 0.67f, w * 0.55f), Offset(w * 0.73f, w * 0.68f), st.width, StrokeCap.Round)
        }
        Kind.VACUUM -> {
            // robot visto desde arriba: disco, sensor y paragolpes
            drawCircle(color, w * 0.45f, Offset(w / 2, w / 2), style = st)
            drawArc(color, 200f, 140f, false, Offset(w * 0.18f, w * 0.18f), Size(w * 0.64f, w * 0.64f), style = st)
            drawCircle(color, w * 0.09f, Offset(w / 2, w * 0.56f))
        }
        Kind.SWITCH -> {
            drawRoundRect(color, Offset(w * 0.18f, w * 0.05f), Size(w * 0.64f, w * 0.9f), CornerRadius(w * 0.12f), style = st)
            drawLine(color, Offset(w / 2, w * 0.3f), Offset(w / 2, w * 0.5f), st.width, StrokeCap.Round)
        }
        Kind.OTHER -> {
            drawRoundRect(color, Offset(w * 0.1f, w * 0.1f), Size(w * 0.8f, w * 0.8f), CornerRadius(w * 0.2f), style = st)
            drawCircle(color, w * 0.1f, Offset(w / 2, w / 2))
        }
    }
}

@Composable
fun ToggleSwitch(on: Boolean, accent: Color = C.Amber, onChange: (Boolean) -> Unit) {
    val x by animateFloatAsState(if (on) 1f else 0f, label = "sw")
    Box(
        Modifier.width(52.dp).height(30.dp).clip(RoundedCornerShape(50))
            .background(if (on) accent else C.Card2).clickable { onChange(!on) }.padding(3.dp)
    ) {
        Box(Modifier.padding(start = (22 * x).dp).size(24.dp).clip(CircleShape).background(if (on) C.OnAccent else C.Sub))
    }
}

@Composable
fun Row2(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { left() }
        Box(Modifier.weight(1f)) { right() }
    }
}

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))

@Composable
fun Header(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(Modifier.size(44.dp).shadow(6.dp, CircleShape, ambientColor = C.Shadow, spotColor = C.Shadow).clip(CircleShape).background(C.Card).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.minDimension; val sw = w * 0.13f
                    drawLine(C.Text, Offset(w * 0.65f, w * 0.1f), Offset(w * 0.25f, w * 0.5f), sw, StrokeCap.Round)
                    drawLine(C.Text, Offset(w * 0.25f, w * 0.5f), Offset(w * 0.65f, w * 0.9f), sw, StrokeCap.Round)
                }
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = if (onBack != null) 22.sp else 28.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = C.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun IconCircle(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(44.dp).shadow(6.dp, CircleShape, ambientColor = C.Shadow, spotColor = C.Shadow).clip(CircleShape).background(C.Card).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}


/** Anillo de progreso (batería, vida útil). */
@Composable
fun Ring(progress: Float, size: Dp, color: Color, track: Color = C.Card2, stroke: Dp = 10.dp, content: @Composable () -> Unit) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), label = "ring")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val sw = stroke.toPx()
            val d = this.size.minDimension - sw
            drawArc(track, 0f, 360f, false, Offset(sw / 2, sw / 2), Size(d, d), style = Stroke(sw))
            drawArc(color, -90f, 360f * p, false, Offset(sw / 2, sw / 2), Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
        }
        content()
    }
}

/** Barra de opciones tipo "segmentos" (Suave | Normal | Fuerte). */
@Composable
fun Segmented(options: List<Pair<String, String>>, selected: String?, accent: Color, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Card2).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, text) ->
            val sel = value == selected
            val bg by animateColorAsState(if (sel) accent else Color.Transparent, label = "seg")
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(bg).clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = if (sel) C.OnAccent else C.Text, fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Tarjeta que se abre y cierra. */
@Composable
fun Expandable(title: String, subtitle: String? = null, startOpen: Boolean = false, content: @Composable () -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable(title) { androidx.compose.runtime.mutableStateOf(startOpen) }
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "chev")
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp)).background(C.Card)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) Text(subtitle, color = C.Sub, fontSize = 13.sp)
            }
            Canvas(Modifier.size(14.dp).graphicsLayer { rotationZ = rot }) {
                val w = size.minDimension
                drawLine(C.Sub, Offset(w * 0.1f, w * 0.3f), Offset(w / 2, w * 0.72f), w * 0.14f, StrokeCap.Round)
                drawLine(C.Sub, Offset(w / 2, w * 0.72f), Offset(w * 0.9f, w * 0.3f), w * 0.14f, StrokeCap.Round)
            }
        }
        androidx.compose.animation.AnimatedVisibility(open) {
            Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) { content() }
        }
    }
}

/** Botón redondo grande con texto, como los ON / OFF de la app Tuya. */
@Composable
fun RoundAction(text: String, label: String, filled: Boolean, accent: Color = C.Amber, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(if (filled) accent else C.Card2)
                .border(1.dp, if (filled) accent else C.Line, CircleShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(text, color = if (filled) C.OnAccent else C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        Text(label, color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Ícono de lamparita (para teclas prendidas). */
@Composable
fun BulbGlyph(modifier: Modifier, color: Color) = Canvas(modifier) { drawKind(Kind.LIGHT, color) }


/** Sección de Ajustes plegada: título, resumen y flechita; se abre al tocarla. */
@Composable
fun FoldCard(title: String, summary: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable("fold:" + title) { androidx.compose.runtime.mutableStateOf(false) }
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "fold")
    Column(
        modifier
            .shadow(14.dp, RoundedCornerShape(24.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(C.CardTop, C.Card)))
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontWeight = FontWeight.SemiBold)
                if (!summary.isNullOrBlank()) Text(summary, color = C.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            Canvas(Modifier.size(14.dp).graphicsLayer { rotationZ = rot }) {
                val w = size.minDimension
                drawLine(C.Sub, Offset(w * 0.1f, w * 0.3f), Offset(w / 2, w * 0.72f), w * 0.14f, StrokeCap.Round)
                drawLine(C.Sub, Offset(w / 2, w * 0.72f), Offset(w * 0.9f, w * 0.3f), w * 0.14f, StrokeCap.Round)
            }
        }
        androidx.compose.animation.AnimatedVisibility(open) {
            Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) { content() }
        }
    }
}

/** Íconos de la barra de abajo: 0 Inicio (casita), 1 Escenas (destellos), 2 Horarios (reloj). */
fun DrawScope.drawTabIcon(tab: Int, color: Color) {
    val w = size.minDimension
    val st = Stroke(w * 0.1f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    when (tab) {
        0 -> {
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.1f, w * 0.48f); lineTo(w * 0.5f, w * 0.1f); lineTo(w * 0.9f, w * 0.48f)
                moveTo(w * 0.22f, w * 0.38f); lineTo(w * 0.22f, w * 0.9f); lineTo(w * 0.78f, w * 0.9f); lineTo(w * 0.78f, w * 0.38f)
            }
            drawPath(p, color, style = st)
            drawLine(color, Offset(w * 0.5f, w * 0.66f), Offset(w * 0.5f, w * 0.9f), st.width, StrokeCap.Round)
        }
        1 -> {
            fun spark(cx: Float, cy: Float, r: Float) {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx, cy - r)
                    quadraticBezierTo(cx, cy, cx + r, cy); quadraticBezierTo(cx, cy, cx, cy + r)
                    quadraticBezierTo(cx, cy, cx - r, cy); quadraticBezierTo(cx, cy, cx, cy - r)
                    close()
                }
                drawPath(p, color)
            }
            spark(w * 0.42f, w * 0.56f, w * 0.38f)
            spark(w * 0.82f, w * 0.18f, w * 0.16f)
        }
        else -> {
            drawCircle(color, w * 0.42f, Offset(w / 2, w / 2), style = st)
            drawLine(color, Offset(w / 2, w / 2), Offset(w / 2, w * 0.26f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w / 2, w / 2), Offset(w * 0.68f, w * 0.6f), st.width, StrokeCap.Round)
        }
    }
}
