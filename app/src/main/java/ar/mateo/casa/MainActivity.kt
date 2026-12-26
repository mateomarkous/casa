package ar.mateo.casa

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class Screen {
    data object Home : Screen()
    data class DeviceDetail(val id: String) : Screen()
    data class EditSchedule(val deviceId: String, val existing: Schedule?) : Screen()
    data object Settings : Screen()
    data object AddAccount : Screen()
    data class Folder(val id: String) : Screen()
    data class FolderAdd(val id: String) : Screen()
}

object Nav {
    val stack = mutableListOf<Screen>()
    val current = mutableStateOf<Screen>(Screen.Home)
    var forward = true
    fun go(s: Screen) { forward = true; stack += current.value; current.value = s }
    fun back(): Boolean { if (stack.isEmpty()) return false; forward = false; current.value = stack.removeAt(stack.lastIndex); return true }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Casa.init(this)
        Limpieza.limpiarRestos(this)
        ThemeState.load()
        GHome.register(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
            val sys = androidx.compose.foundation.isSystemInDarkTheme()
            if (ThemeState.systemDark != sys) ThemeState.systemDark = sys
            val dark = ThemeState.dark
            androidx.compose.runtime.SideEffect {
                val bg = C.Bg.toArgb()
                window.statusBarColor = bg; window.navigationBarColor = bg
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
            CasaTheme { AppRoot() }
        }
    }

    override fun onStart() {
        super.onStart()
        if (Casa.loggedIn.value) Casa.refresh(full = Casa.devices.isEmpty())
        Schedules.armAll(this)
        try { Watcher.arm(this) } catch (_: Throwable) {}
        AppVisible.on.value = true
    }

    override fun onStop() {
        // Con la app en segundo plano deja de consultar la nube cada 8 s (ahorra batería).
        AppVisible.on.value = false
        super.onStop()
    }
}

/** Si la pantalla de Casa está a la vista. */
object AppVisible { val on = androidx.compose.runtime.mutableStateOf(false) }

@Composable
fun AppRoot() {
    val logged by Casa.loggedIn
    Box(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding().navigationBarsPadding()) {
        if (!logged) { LoginScreen(); return@Box }
        val screen by Nav.current
        BackHandler(enabled = Nav.stack.isNotEmpty()) { Nav.back() }
        AnimatedContent(
            targetState = screen,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val dir = if (Nav.forward) 1 else -1
                (slideInHorizontally(tween(280)) { w -> dir * w / 5 } + fadeIn(tween(280))) togetherWith fadeOut(tween(160))
            },
            label = "nav",
        ) { s ->
            when (s) {
                Screen.Home -> HomeScreen()
                is Screen.DeviceDetail -> DeviceScreen(s.id)
                is Screen.EditSchedule -> ScheduleEditor(s.deviceId, s.existing)
                Screen.Settings -> SettingsScreen()
                Screen.AddAccount -> LoginScreen(adding = true)
                is Screen.Folder -> FolderScreen(s.id)
                is Screen.FolderAdd -> FolderAddScreen(s.id)
            }
        }
        // Actualiza el estado cada 8 s mientras la app está abierta.
        val ctx = LocalContext.current
        // Solo mientras se ve la app: al minimizarla el ciclo se corta solo.
        val visible by AppVisible.on
        LaunchedEffect(visible) { if (visible) while (true) { PhoneCharge.read(ctx); delay(8000); Casa.refresh() } }
    }
}

// ---------------- Inicio ----------------

@Composable
fun HomeScreen() {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            when (tab) {
                0 -> HomeDevices { Nav.go(Screen.Settings) }
                1 -> ScenesTab()
                else -> SchedulesTab()
            }
        }
        BottomBar(tab) { tab = it }
    }
}

@Composable
private fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
            .shadow(24.dp, RoundedCornerShape(30.dp), ambientColor = C.Shadow, spotColor = C.Shadow)
            .clip(RoundedCornerShape(30.dp)).background(C.Bar).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf("Inicio", "Escenas", "Horarios").forEachIndexed { i, t ->
            val sel = i == tab
            val bg by androidx.compose.animation.animateColorAsState(if (sel) C.Amber else Color.Transparent, label = "tab")
            val fg = if (sel) C.OnAccent else C.Sub
            Column(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(24.dp)).background(bg).clickable { onTab(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Canvas(Modifier.size(20.dp)) { drawTabIcon(i, fg) }
                Spacer(Modifier.height(3.dp))
                Text(t, color = fg, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SettingsButton() = IconCircle({ Nav.go(Screen.Settings) }) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.minDimension
        for (y in listOf(0.2f, 0.5f, 0.8f)) drawLine(C.Text, Offset(w * 0.1f, w * y), Offset(w * 0.9f, w * y), w * 0.1f, StrokeCap.Round)
    }
}

@Composable
fun ErrorBanner() {
    val e by Casa.error
    e?.let {
        Text(it, color = C.Red, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp)).background(Color(0x22FF6B6B)).padding(12.dp))
    }
}

@Composable
fun DevicesTab() {
    val loading by Casa.loading
    val homeName = Casa.homes.firstOrNull()?.name?.trim(' ', '.')?.ifBlank { null } ?: "Mi casa"
    val devs = Casa.order.mapNotNull { Casa.devices[it] }
    val byRoom = devs.groupBy { it.room ?: "Sin habitación" }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header(homeName, if (loading) "Cargando…" else "${devs.size} equipos") { SettingsButton() } }
        item { ErrorBanner() }
        if (devs.any { it.powerCodes().isNotEmpty() }) item { QuickAll(devs) }
        if (!loading && devs.isEmpty()) item {
            CardBox(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                Text("No encontré equipos en tu cuenta Tuya. Si recién agregaste algo, esperá unos segundos y volvé a abrir la app.", color = C.Sub)
            }
        }
        byRoom.forEach { (room, list) ->
            item { SectionLabel(room) }
            list.chunked(2).forEach { pair ->
                item {
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { d -> DeviceCard(d, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

/** Prender / apagar todo lo de la casa (luces, llaves y enchufes; no la aspiradora). */
@Composable
fun QuickAll(devs: List<Device>) {
    val switchable = devs.filter { it.online && it.powerCodes().isNotEmpty() }
    val onCount = switchable.sumOf { d -> d.powerCodes().count { d.bool(it) == true } }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QuickCard("Apagar todo", if (onCount == 0) "Ya está todo apagado" else "$onCount prendido" + (if (onCount > 1) "s" else ""),
            highlight = false, Modifier.weight(1f)) {
            switchable.forEach { d -> Casa.send(d.id, *d.powerCodes().map { it to false }.toTypedArray()) }
        }
        QuickCard("Prender todo", "Luces y enchufes", highlight = true, Modifier.weight(1f)) {
            switchable.forEach { d -> Casa.send(d.id, *d.powerCodes().map { it to true }.toTypedArray()) }
        }
    }
}

@Composable
private fun QuickCard(title: String, sub: String, highlight: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    Row(
        modifier.clip(RoundedCornerShape(22.dp)).background(if (highlight) C.AmberDim else C.Card)
            .clickable { ask = true }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(if (highlight) C.Amber else C.Card2), contentAlignment = Alignment.Center) {
            PowerGlyph(Modifier.size(15.dp), if (highlight) C.OnAccent else C.Text)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(sub, color = C.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(title + "?") },
        text = { Text(if (highlight) "Se prenden todas las luces, llaves y enchufes de la casa." else "Se apagan todas las luces, llaves y enchufes de la casa.") },
        confirmButton = { androidx.compose.material3.TextButton({ ask = false; onClick() }) { Text("Sí") } },
        dismissButton = { androidx.compose.material3.TextButton({ ask = false }) { Text("Cancelar") } },
    )
}

@Composable
fun DeviceCard(d: Device, modifier: Modifier) {
    val k = d.kind()
    val on = if (k == Kind.VACUUM) d.vacuumCleaning() else d.isOn()
    val accent = accentFor(k)
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(if (on) Color(0xFF232326).takeIf { k != Kind.VACUUM } ?: Color(0xFF1B1E2A) else C.Card)
            .clickable { Nav.go(Screen.DeviceDetail(d.id)) }.padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            KindIcon(k, on)
            Spacer(Modifier.weight(1f))
            val pcs = d.powerCodes()
            if (pcs.isNotEmpty() && d.online) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(if (on) accent else C.Card2)
                        .clickable { Casa.send(d.id, *pcs.map { it to !on }.toTypedArray()) },
                    contentAlignment = Alignment.Center,
                ) { PowerGlyph(Modifier.size(16.dp), if (on) C.OnAccent else C.Sub) }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(d.name, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(d.statusLine(), color = if (on) accent else C.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ScenesTab() {
    val ctx = LocalContext.current
    var running by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header("Escenas", "Las que armaste en la app Tuya") { SettingsButton() } }
        item { ErrorBanner() }
        if (Casa.scenes.isEmpty()) item {
            CardBox(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text("No hay escenas de \"tocar para ejecutar\" en tu cuenta. Las automatizaciones con horario las podés armar en la pestaña Horarios.", color = C.Sub)
            }
        }
        items(Casa.scenes, key = { it.id }) { s ->
            CardBox(Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = {
                running = s.id
                Casa.runScene(s) { err ->
                    running = null
                    android.widget.Toast.makeText(ctx, err ?: "Listo: ${s.name}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(C.AmberDim), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(16.dp)) {
                            val w = size.minDimension
                            val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.2f, 0f); lineTo(w, w / 2); lineTo(w * 0.2f, w); close() }
                            drawPath(p, C.Amber)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(s.name, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(if (running == s.id) "…" else "Ejecutar", color = C.Amber, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
fun SchedulesTab() {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header("Horarios", "Los dispara tu celular") { SettingsButton() } }
        item { ExactAlarmHint() }
        if (Schedules.visible().isEmpty()) item {
            CardBox(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text("Todavía no hay horarios. Entrá a un equipo y tocá \"Agregar horario\".", color = C.Sub)
            }
        }
        items(Schedules.visible(), key = { it.id }) { s -> ScheduleRow(s, showDevice = true) }
    }
}

@Composable
fun ScheduleRow(s: Schedule, showDevice: Boolean) {
    CardBox(Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = { Nav.go(Screen.EditSchedule(s.deviceId, s)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.timeText(), color = if (s.enabled) C.Text else C.Sub, fontSize = 30.sp, fontWeight = FontWeight.Light)
                Text(
                    (if (showDevice) "${s.deviceName} · " else "") + "${s.label} · ${s.daysText()}",
                    color = C.Sub, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            ToggleSwitch(s.enabled) { Schedules.setEnabled(s, it) }
        }
    }
}

@Composable
fun ExactAlarmHint() {
    val ctx = LocalContext.current
    val pm = ctx.getSystemService(PowerManager::class.java)
    var tick by remember { mutableIntStateOf(0) }
    val exact = remember(tick) { Schedules.canExact(ctx) }
    val battery = remember(tick) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    if (exact && battery) return
    CardBox(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Para que los horarios se cumplan a horario", color = C.Text, fontWeight = FontWeight.SemiBold)
            Text("Samsung a veces duerme las apps. Dale estos permisos una sola vez:", color = C.Sub, fontSize = 14.sp)
            if (!exact) BigButton("Permitir alarmas exactas", Modifier.fillMaxWidth()) {
                if (Build.VERSION.SDK_INT >= 31) ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName)))
                tick++
            }
            if (!battery) BigButton("Sin límite de batería", Modifier.fillMaxWidth(), filled = exact) {
                @Suppress("BatteryLife")
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
                tick++
            }
        }
    }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
}

// ---------------- Ajustes ----------------

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Header("Ajustes", onBack = { Nav.back() })
        CardBox(Modifier.fillMaxWidth(), onClick = { HomeUi.editing = true; Nav.back() }) {
            Column {
                Text("Ordenar el inicio", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Mover tarjetas y armar carpetas", color = C.Sub, fontSize = 13.sp)
            }
        }
        FoldCard("Apariencia", when (ThemeState.mode) { "light" -> "Claro"; "dark" -> "Oscuro"; else -> "Automático" }, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Segmented(listOf("system" to "Automático", "light" to "Claro", "dark" to "Oscuro"), ThemeState.mode, C.Amber) { ThemeState.set(it) }
                Text("Automático sigue el modo del celular.", color = C.Sub, fontSize = 13.sp)
            }
        }
        AvisosCard()
        ChargerCard()
        PanelCard()
        RespaldoCard()
        ExactAlarmHint()
        val nCuentas = Casa.accounts.size
        FoldCard("Cuentas conectadas", (if (nCuentas == 1) "1 cuenta" else "$nCuentas cuentas") + " · ${Casa.devices.size} equipos", Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Casa.accounts.forEach { slot ->
                    val n = Casa.devices.values.count { it.account == slot }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Store.label(slot), color = C.Text, fontSize = 15.sp)
                            Text("$n equipos", color = C.Sub, fontSize = 13.sp)
                        }
                        if (slot != 0) Text("Quitar", color = C.Red, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Casa.removeAccount(slot) }.padding(8.dp))
                    }
                }
                BigButton("+  Sumar cuenta Macroled", Modifier.fillMaxWidth(), filled = false) { Nav.go(Screen.AddAccount) }
            }
        }
        GoogleHomeCard()
        FoldCard("Equipo nuevo", "Cómo sumar uno", Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Agregalo en la app Tuya (+ → Agregar dispositivo). Aparece acá solo la próxima vez que abras la app.", color = C.Sub, fontSize = 14.sp)
                BigButton("Actualizar ahora", Modifier.fillMaxWidth(), filled = false) { Casa.refresh(full = true); Nav.back() }
            }
        }
        FoldCard("Ayudar a mejorar la app", "Enviar diagnóstico", Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Manda la lista técnica de funciones de tus equipos (sin contraseñas ni claves) para sumar lo que falte.", color = C.Sub, fontSize = 14.sp)
                BigButton("Enviar diagnóstico", Modifier.fillMaxWidth(), filled = false) {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, Casa.diagnostic()), "Enviar diagnóstico"))
                }
            }
        }
        BigButton("Cerrar todas las sesiones", Modifier.fillMaxWidth(), accent = C.Red) { Casa.logout(); Nav.stack.clear(); Nav.current.value = Screen.Home }
        Text("Casa v${BuildConfig.VERSION_NAME}", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

@Suppress("unused")
private val unusedStroke = Stroke(1f)


@Composable
fun GoogleHomeCard() {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val n = Casa.devices.values.count { it.id.startsWith(GHome.PREFIX) }
    FoldCard("Google Home", if (GHome.enabled) "Conectado · $n equipos" else "Sin conectar", Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (GHome.enabled) "Conectado · $n equipos (por ejemplo tus enchufes Macroled). Los temporizadores y horarios de estos equipos los dispara Casa."
                else "Suma los equipos que tenés en Google Home, como los enchufes Macroled, sin tocar cómo están configurados.",
                color = C.Sub, fontSize = 14.sp,
            )
            msg?.let { Text(it, color = C.Red, fontSize = 13.sp) }
            BigButton(if (working) "Abriendo Google…" else if (GHome.enabled) "Volver a dar permiso" else "Conectar Google Home", Modifier.fillMaxWidth(), filled = !GHome.enabled) {
                if (working) return@BigButton
                working = true; msg = null
                scope.launch {
                    val err = GHome.requestAccess(ctx)
                    working = false
                    msg = err
                    if (err == null) Casa.refresh(full = true)
                }
            }
        }
    }
}


@Composable
fun AvisosCard() {
    var tick by remember { mutableIntStateOf(0) }
    val avisosOn = remember(tick) { listOf("vac", "long", "maint", "lowbat").count { Watcher.on(it) } }
    FoldCard("Avisos", if (avisosOn == 0) "Todos apagados" else "$avisosOn de 4 prendidos", Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Solo funcionan mientras usás Casa. Con la app cerrada no consulta nada, salvo para cortar el cargador del celu al 100%.", color = C.Sub, fontSize = 13.sp)
            listOf(
                Triple("vac", "La aspiradora terminó", "Cuando vuelve a la base"),
                Triple("long", "Algo quedó prendido", "Si un equipo lleva mucho tiempo prendido"),
                Triple("maint", "Mantenimiento", "Cepillos o filtro por cambiar"),
                Triple("lowbat", "Aspiradora sin batería", "Si queda afuera con poca batería, la mando a cargar"),
            ).forEach { (k, t, sub) ->
                val v = remember(tick) { Watcher.on(k) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t, color = C.Text, fontSize = 15.sp)
                        Text(sub, color = C.Sub, fontSize = 13.sp)
                    }
                    ToggleSwitch(v) { Watcher.set(k, it); tick++ }
                }
            }
            if (remember(tick) { Watcher.on("long") }) {
                Text("Avisarme después de", color = C.Sub, fontSize = 13.sp)
                Segmented(listOf("2" to "2 h", "3" to "3 h", "5" to "5 h", "8" to "8 h"), remember(tick) { Watcher.longHours.toString() }, C.Amber) {
                    Watcher.longHours = it.toInt(); tick++
                }
            }
        }
    }
}
