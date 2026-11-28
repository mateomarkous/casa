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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

object C {
    val Bg = Color(0xFF0E1014)
    val Card = Color(0xFF181B21)
    val Card2 = Color(0xFF22262E)
    val Line = Color(0xFF2C313A)
    val Text = Color(0xFFF2F3F5)
    val Sub = Color(0xFF8B92A0)
    val Amber = Color(0xFFFFB547)
    val AmberDim = Color(0x33FFB547)
    val Teal = Color(0xFF4FD1C5)
    val TealDim = Color(0x334FD1C5)
    val Red = Color(0xFFFF6B6B)
}

@Composable
fun CasaTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = C.Amber, onPrimary = Color(0xFF231600), secondary = C.Teal,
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
            .clip(RoundedCornerShape(22.dp))
            .background(C.Card)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(16.dp)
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
        Text(text, color = if (selected) Color(0xFF1A1300) else C.Text, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, accent: Color = C.Amber, filled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(54.dp).clip(RoundedCornerShape(18.dp))
            .background(if (filled) accent else C.Card2)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (filled) Color(0xFF1A1300) else C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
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
            PowerGlyph(Modifier.size(size * 0.22f), if (on) Color(0xFF1A1300) else C.Sub)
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
            drawCircle(color, w * 0.3f, Offset(w / 2, w * 0.4f), style = st)
            drawLine(color, Offset(w * 0.38f, w * 0.82f), Offset(w * 0.62f, w * 0.82f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w * 0.42f, w * 0.97f), Offset(w * 0.58f, w * 0.97f), st.width, StrokeCap.Round)
        }
        Kind.PLUG -> {
            drawCircle(color, w * 0.45f, Offset(w / 2, w / 2), style = st)
            drawLine(color, Offset(w / 2, w * 0.25f), Offset(w / 2, w * 0.42f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w * 0.33f, w * 0.55f), Offset(w * 0.27f, w * 0.68f), st.width, StrokeCap.Round)
            drawLine(color, Offset(w * 0.67f, w * 0.55f), Offset(w * 0.73f, w * 0.68f), st.width, StrokeCap.Round)
        }
        Kind.VACUUM -> {
            drawCircle(color, w * 0.45f, Offset(w / 2, w / 2), style = st)
            drawCircle(color, w * 0.12f, Offset(w / 2, w * 0.36f))
            drawLine(color, Offset(w * 0.28f, w * 0.66f), Offset(w * 0.72f, w * 0.66f), st.width, StrokeCap.Round)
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
        Box(Modifier.padding(start = (22 * x).dp).size(24.dp).clip(CircleShape).background(if (on) Color(0xFF1A1300) else C.Sub))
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
            Box(Modifier.size(44.dp).clip(CircleShape).background(C.Card).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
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
    Box(Modifier.size(44.dp).clip(CircleShape).background(C.Card).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}
