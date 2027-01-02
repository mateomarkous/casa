package ar.mateo.casa

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

// ---------------- Órdenes en segundo plano ----------------

object Bg {
    /** Manda una orden sin pantalla, probando cada cuenta hasta que una la acepte. */
    fun send(ctx: Context, deviceId: String, cmds: List<Pair<String, Any?>>): Boolean {
        for (a in Casa.allApis(ctx)) {
            try { a.send(deviceId, cmds); return true } catch (_: Exception) {}
        }
        return false
    }
}

/** Órdenes para que la aspiradora arranque en su limpieza automática. */
fun Device.autoStartCmds(): List<Pair<String, Any?>>? {
    val start = vacuumStartCode() ?: return null
    val auto = functions["mode"]?.range?.firstOrNull { it == "smart" || it == "auto" }
    return if (auto != null) listOf("mode" to auto, start to true) else listOf(start to true)
}

// ---------------- Cargador del celu: se corta al 100% ----------------

object PhoneCharge {
    val level = mutableIntStateOf(-1)
    val plugged = mutableStateOf(false)

    var enabled: Boolean
        get() = Store.getString("pc_on") != "0"
        set(v) = Store.putString("pc_on", if (v) "1" else "0")

    /** Teclas (dev#code) que cargan el celu. Por defecto, las que se llaman "cargador" o "cel". */
    fun keys(devices: Collection<Device>): Set<String> {
        Store.getString("pc_keys")?.let { s -> return s.split(",").filter { it.isNotBlank() }.toSet() }
        return devices.filter { d -> d.name.lowercase().let { "cargador" in it || "cel" in it } }
            .flatMap { d -> d.powerCodes().map { "${d.id}#$it" } }.toSet()
    }

    fun setKeys(k: Set<String>) = Store.putString("pc_keys", k.joinToString(","))

    /** Porcentaje al que corta (80, 85, 90 o 100). Por defecto 100, como siempre. */
    var target: Int
        get() = Store.getString("pc_target")?.toIntOrNull()?.takeIf { it in 50..100 } ?: 100
        set(v) = Store.putString("pc_target", v.toString())

    /** Lee la batería del teléfono (sin permisos). */
    fun read(ctx: Context): Pair<Int, Boolean>? {
        val i = try { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Throwable) { null } ?: return null
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
        if (lvl < 0) return null
        val pct = lvl * 100 / scale
        val pl = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        level.intValue = pct
        plugged.value = pl
        return pct to pl
    }

    /** Si el celu llegó al 100% enchufado, apaga los cargadores prendidos. */
    fun check(ctx: Context, devices: List<Device>) {
        if (!enabled) return
        val (pct, pl) = read(ctx) ?: return
        // Se "arma" mientras el celu carga por debajo del 100%; corta una sola vez al llegar.
        // Así, si después prendés el enchufe a mano con el celu ya lleno, no lo vuelve a cortar.
        val tg = target
        if (pl && pct < tg) { Store.putString("pc_armed", "1"); showCharging(ctx, pct, tg); schedule(ctx); return }
        // Desenchufado: queda armado para la próxima carga (aunque la próxima vez recién lo vea en 100%).
        if (!pl) { Store.putString("pc_armed", "1"); hideCharging(ctx); armJob(ctx); return }
        if (Store.getString("pc_armed") != "1") { hideCharging(ctx); return }
        val now = System.currentTimeMillis()
        val ks = keys(devices)
        val toCut = devices.filter { it.online }.mapNotNull { d ->
            d.powerCodes().filter { "${d.id}#$it" in ks && d.bool(it) == true }.takeIf { it.isNotEmpty() }?.let { d to it }
        }
        if (toCut.isEmpty()) {
            Store.putString("pc_armed", "0"); hideCharging(ctx)
            notCharging(ctx, devices, pct, "")
            return
        }
        val names = toCut.filter { (d, codes) -> Bg.send(ctx, d.id, codes.map { it to false }) }.map { it.first.name }
        if (names.isEmpty()) { log("$tg%: Tuya no respondió, reintento"); schedule(ctx, 30_000L); return }
        log("$pct%: apagué ${names.joinToString(" y ")}")
        hideCharging(ctx)
        Store.putString("pc_last", now.toString())
        Store.putString("pc_armed", "0")
        Watcher.notify(ctx, 7300, "Celu cargado al $pct%", "La rutina no los apagó: apagué ${names.joinToString(" y ")} (respaldo de Casa).")
    }

    const val ACTION = "ar.mateo.casa.PC_CHECK"

    private fun pi(ctx: Context) = PendingIntent.getBroadcast(ctx, 7002, Intent(ctx, WatchReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Cuánto esperar hasta la próxima mirada: más seguido cuando está por llenarse. */
    private fun nextDelay(ctx: Context): Long {
        val pct = level.intValue
        // Cerca del final mira cada 10 s (el celu está enchufado: sin modo ahorro, y no usa internet).
        val tg = target
        if (pct >= tg - 3) return 10_000L
        // Según lo que falta (40 s por punto, más rápido de lo que carga el celu), para llegar a esos últimos 3 puntos
        // sin pasarse. No se usa el tiempo que estima Android: el 01/01/2027 dijo de más y Casa miró 2 minutos tarde.
        return ((tg - 3 - pct) * 40_000L).coerceIn(20_000L, if (tg >= 100) 10 * 60_000L else 5 * 60_000L)
    }

    /** Mientras carga, vuelve a mirar (aunque la app esté cerrada). Alarma exacta para que Samsung no la atrase. */
    fun schedule(ctx: Context, delayMs: Long = nextDelay(ctx)) {
        if (sleeping) return
        try {
            val am = ctx.getSystemService(AlarmManager::class.java)
            val at = SystemClock.elapsedRealtime() + delayMs
            if (Schedules.canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(ctx))
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(ctx))
        } catch (_: Throwable) {}
    }

    private const val JOB = 7003

    /** Deja anotado en Android que despierte a Casa la próxima vez que el celu empiece a cargar. */
    /** Cuando al llegar al tope no hay ningún enchufe de cargador prendido: ¿otro cargador o enchufe sin conexión? */
    private fun notCharging(ctx: Context, devices: List<Device>, pct: Int, from: String) {
        val ks = keys(devices)
        val chargers = devices.filter { d -> d.powerCodes().any { "${d.id}#$it" in ks } }
        val off = chargers.filter { !it.online }
        if (off.isNotEmpty()) {
            log("$from$pct%: ${off.joinToString(" y ") { it.name }} sin conexión")
            Watcher.notify(ctx, 7300, "Celu cargado al $pct%", "No pude ver ${off.joinToString(" y ") { it.name }} (sin conexión). Si estás en ese enchufe, desenchufá el celu.")
        } else {
            log("$from$pct%: cargando con otro cargador")
            Watcher.notify(ctx, 7300, "Celu al $pct%: estás en otro cargador", "Los enchufes de Casa están apagados. Desenchufá el celu.")
        }
    }

    val sleeping get() = Store.getString("pc_sleep") == "1"

    /**
     * Rutina "Apagar Casa": saca todo lo que la despierta en segundo plano (alarmas del cargador,
     * revisión de 15 minutos y el aviso de carga). Los horarios de los equipos siguen igual.
     * Si todavía falta cortar los cargadores, espera 6 s a la acción "Apagar cargadores" de la rutina. Si no aparece
     * (a veces Samsung no la ejecuta) y el celu ya llegó al tope, los corta esta misma acción.
     */
    fun sleep(ctx: Context) {
        var waited = 0
        while (Store.getString("pc_armed") == "1" && read(ctx)?.second == true && waited < 6) { Thread.sleep(1000); waited++ }
        val (pct, pl) = read(ctx) ?: (-1 to false)
        if (Store.getString("pc_armed") == "1" && pl && pct >= target) {
            log("Rutina: faltaba cortar, corto ahora")
            cutNow(ctx)
        }
        if (Store.getString("pc_armed") == "1" && read(ctx)?.second == true) {
            log("Rutina: no apagué Casa (falta cortar los cargadores)"); return
        }
        Store.putString("pc_sleep", "1")
        cancel(ctx)
        Watcher.disarm(ctx)
        try { ctx.getSystemService(android.app.job.JobScheduler::class.java).cancel(JOB) } catch (_: Throwable) {}
        hideCharging(ctx)
        log("Rutina: Casa apagada")
    }

    /** Rutina "Celu enchufado": vuelve a encender la vigilancia. */
    fun wake(ctx: Context) {
        if (!sleeping) return
        Store.putString("pc_sleep", "0")
        Store.putString("pc_armed", "1")
        log("Rutina: Casa despierta")
        try { Watcher.arm(ctx) } catch (_: Throwable) {}
    }

    fun armJob(ctx: Context) {
        if (sleeping) return
        try {
            val js = ctx.getSystemService(android.app.job.JobScheduler::class.java)
            if (js.getPendingJob(JOB) != null) return
            // Si ya está cargando no hace falta: la vigilancia ya está andando (y así abrir la app
            // no dispara un "Detecté carga" falso). Se vuelve a anotar en cuanto se ve desenchufado.
            if (read(ctx)?.second == true) return
            js.schedule(android.app.job.JobInfo.Builder(JOB, android.content.ComponentName(ctx, ChargeJob::class.java))
                .setRequiresCharging(true).setPersisted(true).build())
        } catch (_: Throwable) {}
    }

    private const val NOTIF = 7301
    private const val CH_CHG = "carga"

    /** Notificación "Celu cargando": suena/vibra al aparecer y después solo se actualiza en silencio. */
    fun showCharging(ctx: Context, pct: Int, tg: Int) {
        // Ya no se muestra "Celu cargando" (pedido de Mateo): solo se limpia si quedó de una versión anterior.
        hideCharging(ctx)
        if (pct >= 0) return
        try {
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26)
                nm.createNotificationChannel(android.app.NotificationChannel(CH_CHG, "Celu cargando", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = androidx.core.app.NotificationCompat.Builder(ctx, CH_CHG)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Celu cargando · $pct%")
                .setContentText("Corto el cargador al $tg%")
                .setProgress(100, pct, false)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(open)
                .build()
            nm.notify(NOTIF, n)
        } catch (_: Throwable) {}
    }

    fun hideCharging(ctx: Context) {
        try { ctx.getSystemService(android.app.NotificationManager::class.java).cancel(NOTIF) } catch (_: Throwable) {}
    }

    /** Registro corto de lo que hizo (se ve en Ajustes) para entender si algo falla. */
    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale("es")).format(java.util.Date())
        val old = (Store.getString("pc_log") ?: "").split("\n").filter { it.isNotBlank() }
        Store.putString("pc_log", (listOf("$t  $msg") + old).take(15).joinToString("\n"))
        val falla = listOf("sin conexión", "no respondió", "no apagué Casa", "faltaba cortar", "error").any { it in msg }
        Registro.add(Registro.CARGADOR, msg, falla)
    }
    fun logLines(): List<String> = (Store.getString("pc_log") ?: "").split("\n").filter { it.isNotBlank() }

    fun cancel(ctx: Context) {
        try { ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx)) } catch (_: Throwable) {}
    }

    /**
     * Mirada liviana con la app cerrada: solo lee la batería del celu (sin internet).
     * Recién al llegar al 100% consulta la nube y corta el enchufe.
     */
    fun quick(ctx: Context, from: String = "") {
        if (!enabled) return
        if (sleeping && !from.startsWith("Rutina")) return
        val (pct, pl) = read(ctx) ?: return
        if (from.isNotEmpty()) log("$from · $pct%" + if (pl) " · enchufado" else " · desenchufado")
        else {
            // Revisiones periódicas: anota solo cuando cambia algo (sube el % o se desenchufa).
            val mark = if (pl) "c$pct" else "d"
            if (Store.getString("pc_mark") != mark) {
                Store.putString("pc_mark", mark)
                log(if (pl) "Cargando · $pct%" else "Desenchufado · $pct%")
            }
        }
        if (!pl) { Store.putString("pc_armed", "1"); hideCharging(ctx); cancel(ctx); armJob(ctx); return }
        val tg = target
        if (pct < tg) { Store.putString("pc_armed", "1"); showCharging(ctx, pct, tg); schedule(ctx); return }
        if (Store.getString("pc_armed") != "1") { hideCharging(ctx); if (from.isNotEmpty()) log("$tg%: ya había cortado en esta carga"); return }
        val devs = Watcher.fresh(ctx) ?: run { log("$tg%: sin conexión con Tuya, reintento"); schedule(ctx, 30_000L); return }
        check(ctx, devs)
        try { Widgets.sync(ctx, devs) } catch (_: Throwable) {}
    }

    /** Rutina "Celu enchufado": aviso corto "Cargando" que se borra solo a los 30 s. No queda nada andando. */
    fun pluggedNotice(ctx: Context) {
        val (pct, pl) = read(ctx) ?: return
        val tg = target
        if (!pl || pct >= tg) return
        try {
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26)
                nm.createNotificationChannel(android.app.NotificationChannel(CH_CHG, "Celu cargando", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = androidx.core.app.NotificationCompat.Builder(ctx, CH_CHG)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Cargando · $pct%")
                .setContentText("Corto el cargador al $tg%")
                .setAutoCancel(true)
                .setTimeoutAfter(30_000L)
                .setContentIntent(open)
                .build()
            nm.notify(NOTIF, n)
        } catch (_: Throwable) {}
    }

    /** Rutina de Samsung "Sin carga en curso": avisa que se cortó la carga (salvo que recién la haya cortado Casa). */
    fun unplugged(ctx: Context) {
        val pct = read(ctx)?.first ?: return
        val last = Store.getString("pc_last")?.toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - last < 3 * 60_000L) return
        Watcher.notify(ctx, 7302, "Se cortó la carga · $pct%", "El celu dejó de cargar.")
    }

    /**
     * Rutina "batería baja": prende los enchufes del cargador que estén apagados.
     * Nunca prende si el celu ya está en el porcentaje de corte o más (así no se pisa con "Apagar cargadores").
     */
    fun turnOn(ctx: Context) {
        val pct = read(ctx)?.first ?: -1
        val tg = target
        if (pct >= tg) { log("Rutina: prender · $pct% · no prendo, ya está en $tg% o más"); return }
        val devs = Watcher.fresh(ctx) ?: run {
            log("Rutina: prender · sin conexión con Tuya")
            Watcher.notify(ctx, 7300, "No pude prender los cargadores", "Sin conexión con Tuya.")
            return
        }
        val ks = keys(devs)
        val toOn = devs.filter { it.online }.mapNotNull { d ->
            d.powerCodes().filter { "${d.id}#$it" in ks && d.bool(it) == false }.takeIf { it.isNotEmpty() }?.let { d to it }
        }
        if (toOn.isEmpty()) { log("Rutina: prender · $pct% · ya estaban prendidos"); return }
        val names = toOn.filter { (d, codes) -> Bg.send(ctx, d.id, codes.map { it to true }) }.map { it.first.name }
        if (names.isEmpty()) {
            log("Rutina: prender · Tuya no respondió")
            Watcher.notify(ctx, 7300, "No pude prender los cargadores", "Tuya no respondió.")
            return
        }
        Store.putString("pc_armed", "1")
        log("Rutina: $pct% · prendí ${names.joinToString(" y ")}")
        Watcher.notify(ctx, 7300, "Batería al $pct%", "Prendí ${names.joinToString(" y ")}. Corto al $tg%.")
        try { Widgets.sync(ctx, Watcher.fresh(ctx) ?: devs) } catch (_: Throwable) {}
    }

    /** Rutina de Samsung "batería al X%": apaga ya los enchufes del cargador, sin mirar el porcentaje. */
    fun cutNow(ctx: Context) {
        val pct = read(ctx)?.first ?: -1
        val devs = Watcher.fresh(ctx) ?: run {
            log("Rutina: cortar · sin conexión con Tuya")
            Store.putString("pc_armed", "1"); schedule(ctx, 30_000L)
            Watcher.notify(ctx, 7300, "No pude apagar los cargadores", "Sin conexión con Tuya. Reintento en 30 s.")
            return
        }
        val ks = keys(devs)
        val toCut = devs.filter { it.online }.mapNotNull { d ->
            d.powerCodes().filter { "${d.id}#$it" in ks && d.bool(it) == true }.takeIf { it.isNotEmpty() }?.let { d to it }
        }
        cancel(ctx)
        hideCharging(ctx)
        Store.putString("pc_armed", "0")
        if (toCut.isEmpty()) {
            if (read(ctx)?.second == true) notCharging(ctx, devs, pct, "Rutina: ")
            else log("Rutina: cortar · $pct% · ya estaban apagados")
            return
        }
        val names = toCut.filter { (d, codes) -> Bg.send(ctx, d.id, codes.map { it to false }) }.map { it.first.name }
        if (names.isEmpty()) {
            log("Rutina: cortar · Tuya no respondió")
            Store.putString("pc_armed", "1"); schedule(ctx, 30_000L)
            Watcher.notify(ctx, 7300, "No pude apagar los cargadores", "Tuya no respondió. Reintento en 30 s.")
            return
        }
        log("Rutina: $pct% · apagué ${names.joinToString(" y ")}")
        Store.putString("pc_last", System.currentTimeMillis().toString())
        Watcher.notify(ctx, 7300, "Celu cargado al $pct%", "Apagué ${names.joinToString(" y ")}.")
        try { Widgets.sync(ctx, Watcher.fresh(ctx) ?: devs) } catch (_: Throwable) {}
    }
}

/**
 * Android despierta este trabajo apenas el celu empieza a cargar (JobScheduler con "requiere carga").
 * Android no deja que las apps escuchen "enchufado" desde el manifiesto, por eso se usa esto.
 */
class ChargeJob : android.app.job.JobService() {
    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        val ctx = applicationContext
        kotlin.concurrent.thread {
            try { Store.init(ctx); PhoneCharge.quick(ctx, "Detecté carga") } catch (_: Throwable) {}
            jobFinished(params, false)
        }
        return true
    }
    override fun onStopJob(params: android.app.job.JobParameters) = false
}

// ---------------- Historial de limpiezas ----------------

object VacHistory {
    data class Run(val ts: Long, val area: Long, val min: Long)

    fun list(id: String): List<Run> = (Store.getString("vh_$id") ?: "").split(";").mapNotNull { r ->
        val p = r.split(",")
        if (p.size < 3) null else Run(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toLongOrNull() ?: 0, p[2].toLongOrNull() ?: 0)
    }

    fun add(id: String, area: Long, min: Long) {
        if (area <= 0 && min <= 0) return
        val l = listOf(Run(System.currentTimeMillis(), area, min)) + list(id)
        Store.putString("vh_$id", l.take(60).joinToString(";") { "${it.ts},${it.area},${it.min}" })
    }
}

private fun dayLabel(ts: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = ts }
    val today = Calendar.getInstance()
    val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    val day = when {
        same(c, today) -> "Hoy"
        same(c, y) -> "Ayer"
        else -> "%02d/%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1)
    }
    return "$day %02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

@Composable
fun VacHistoryCard(d: Device) {
    val runs = remember(d.str("status")) { VacHistory.list(d.id) }
    val spec = d.statusSpecs["clean_area"]
    val weekAgo = System.currentTimeMillis() - 7 * 86_400_000L
    val week = runs.filter { it.ts >= weekAgo }
    val summary = if (runs.isEmpty()) "Todavía no hay limpiezas guardadas"
    else "Esta semana: ${week.size} limpieza${if (week.size != 1) "s" else ""} · ${formatValue(spec, week.sumOf { it.area })}"
    Expandable("Historial", summary) {
        if (runs.isEmpty()) {
            Text("Cada vez que termine de limpiar la anoto acá, con los m² y los minutos.", color = C.Sub, fontSize = 14.sp)
        } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(
                    "Limpiezas" to "${week.size}",
                    "Superficie" to formatValue(spec, week.sumOf { it.area }),
                    "Tiempo" to "${week.sumOf { it.min }} min",
                ).forEach { (t, v) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(C.Card2).padding(12.dp)) {
                        Text(t, color = C.Sub, fontSize = 12.sp)
                        Text(v, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            runs.take(10).forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(C.Teal))
                    Spacer(Modifier.size(10.dp))
                    Text(dayLabel(r.ts), color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("${formatValue(spec, r.area)} · ${r.min} min", color = C.Sub, fontSize = 14.sp)
                }
            }
        }
    }
}

// ---------------- "Me voy" ----------------

/** Apaga todo y arranca la aspiradora en automático. */
fun meVoy() {
    Registro.add(Registro.CASA, "Tocaste: Me voy")
    val sw = allItems().filter { it.switchable && it.kind != Kind.VACUUM }
    val wereOn = sw.filter { it.on }
    setItems(sw, false)
    val started = Casa.devices.values.filter { it.kind() == Kind.VACUUM && it.online && !it.vacuumCleaning() }
    // Siempre en limpieza larga (si ya estaba limpiando, pasa a larga)
    Casa.devices.values.filter { it.kind() == Kind.VACUUM && it.online }.forEach { d ->
        Casa.larga(d.id) { err -> if (err != null) Casa.error.value = err }
    }
    // Deshacer: vuelvo a prender lo que estaba prendido y mando la aspiradora a la base.
    if (wereOn.isNotEmpty() || started.isNotEmpty()) Undo.offer("Me voy: apagué todo") {
        setItems(wereOn, true)
        started.forEach { d -> d.vacuumDockCmd()?.let { Casa.dock(d.id) } ?: d.vacuumStartCode()?.let { Casa.send(d.id, it to false) } }
    }
}

/** Lo mismo pero desde el atajo, sin la app abierta. Devuelve false si algún equipo no aceptó la orden. */
fun meVoyBg(ctx: Context): Boolean {
    Store.init(ctx)
    Registro.add(Registro.CASA, "Me voy, con la app cerrada")
    var ok = true
    val all = Widgets.load(ctx, "widget_all").firstOrNull()
    if (all != null && Widgets.apply(ctx, all, false) > 0) ok = false
    val vacs = DeviceCache.read().filter { it.kind() == Kind.VACUUM }
    if (vacs.isEmpty()) return ok
    val fresh = Watcher.fresh(ctx)
    vacs.forEach { c ->
        val d = fresh?.firstOrNull { it.id == c.id }?.let { f -> c.copy(status = f.status) } ?: c
        d.autoStartCmds()?.let { if (!Limpieza.arrancarBg(ctx, d, it) || !Limpieza.activarLargaBg(ctx, d)) ok = false }
    }
    return ok
}

// ---------------- Ajustes del cargador ----------------

@Composable
fun ChargerCard() {
    var tick by remember { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val items = allItems().filter { it.code != null && it.kind != Kind.VACUUM }
    val keys = remember(tick, items.size) { PhoneCharge.keys(Casa.devices.values) }
    val on = remember(tick) { PhoneCharge.enabled }
    val lvl by PhoneCharge.level
    remember { PhoneCharge.read(ctx) }
    val tgResumen = remember(tick) { PhoneCharge.target }
    val resumen = if (on) "Prendido · al $tgResumen% · ${keys.size} " + (if (keys.size == 1) "enchufe" else "enchufes") else "Apagado"
    FoldCard("Cargador del celu", resumen, Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val tg = remember(tick) { PhoneCharge.target }
                    Text("Cortar el cargador al $tg%", color = C.Text, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Cuando el celu llega al $tg%, apago estos enchufes" + if (lvl >= 0) " (ahora: $lvl%)." else ".",
                        color = C.Sub, fontSize = 13.sp,
                    )
                }
                ToggleSwitch(on) { PhoneCharge.enabled = it; tick++ }
            }
            if (on) {
                Text("Cortar al", color = C.Sub, fontSize = 13.sp)
                Segmented(listOf("80" to "80%", "85" to "85%", "90" to "90%", "100" to "100%"), remember(tick) { PhoneCharge.target.toString() }, C.Amber) {
                    PhoneCharge.target = it.toInt(); tick++
                }
                Text("100% = carga completa. 80–85% cuida más la batería a largo plazo.", color = C.Sub, fontSize = 12.sp)
            }
            val lines = remember(tick, lvl) { PhoneCharge.logLines() }
            if (on && lines.isNotEmpty()) Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Card2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Últimos movimientos", color = C.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                lines.forEach { Text(it, color = C.Sub, fontSize = 12.sp) }
            }
            if (on) items.forEach { it ->
                val sel = it.key in keys
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) C.Amber.copy(alpha = 0.12f) else C.Card2)
                        .clickable { PhoneCharge.setKeys(if (sel) keys - it.key else keys + it.key); tick++ }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it.label, color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(if (sel) C.Amber else C.Card),
                        contentAlignment = Alignment.Center,
                    ) { if (sel) Text("✓", color = C.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

// ---------------- Carga elegante ----------------

@Composable
fun ShimmerTiles() {
    val inf = rememberInfiniteTransition(label = "shim")
    val x by inf.animateFloat(-600f, 1400f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
    val brush = Brush.linearGradient(
        listOf(C.Card, C.Card2, C.Card),
        start = Offset(x, 0f), end = Offset(x + 500f, 300f),
    )
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(3) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) { Box(Modifier.weight(1f).height(150.dp).clip(RoundedCornerShape(28.dp)).background(brush)) }
            }
        }
    }
}
