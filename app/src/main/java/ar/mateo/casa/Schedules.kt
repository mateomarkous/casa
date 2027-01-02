package ar.mateo.casa

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.mutableStateListOf
import androidx.core.app.NotificationCompat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Calendar
import kotlin.concurrent.thread

/**
 * Horarios que dispara el celular: a la hora indicada la app le manda la orden a Tuya
 * (funciona estés donde estés, mientras el celu esté prendido y con internet).
 */
data class Schedule(
    val id: Long,
    val deviceId: String,
    val deviceName: String,
    val hour: Int,
    val minute: Int,
    val days: Int,            // bit 0 = lunes ... bit 6 = domingo; 0 = una sola vez
    val label: String,        // "Prender", "Apagar", "Limpiar"...
    val commands: List<Pair<String, JsonElement>>,
    val enabled: Boolean = true,
    val at: Long = 0,          // momento exacto (temporizadores de una sola vez)
    val temp: Boolean = false, // temporizador interno (no se muestra en la lista)
) {
    fun timeText() = "%02d:%02d".format(hour, minute)
    fun daysText(): String = when (days) {
        0 -> "Una vez"
        0b1111111 -> "Todos los días"
        0b0011111 -> "Lunes a viernes"
        0b1100000 -> "Fines de semana"
        else -> DAY_SHORT.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(" ")
    }

    fun toJson(): JsonObject = JsonObject(mapOf(
        "id" to JsonPrimitive(id), "deviceId" to JsonPrimitive(deviceId), "deviceName" to JsonPrimitive(deviceName),
        "hour" to JsonPrimitive(hour), "minute" to JsonPrimitive(minute), "days" to JsonPrimitive(days),
        "label" to JsonPrimitive(label), "enabled" to JsonPrimitive(enabled),
        "at" to JsonPrimitive(at), "temp" to JsonPrimitive(temp),
        "commands" to JsonArray(commands.map { (c, v) -> JsonObject(mapOf("code" to JsonPrimitive(c), "value" to v)) }),
    ))

    /** Próximo momento (ms) en que tiene que dispararse, o null si no hay. */
    fun next(now: Long = System.currentTimeMillis()): Long? {
        if (!enabled) return null
        if (at > 0) return at.takeIf { it > now - 60_000 }
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        repeat(8) {
            if (c.timeInMillis > now) {
                if (days == 0) return c.timeInMillis
                val idx = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 // lunes = 0
                if (days and (1 shl idx) != 0) return c.timeInMillis
            }
            c.add(Calendar.DAY_OF_MONTH, 1)
        }
        return null
    }

    companion object {
        val DAY_SHORT = listOf("Lu", "Ma", "Mi", "Ju", "Vi", "Sá", "Do")
        fun fromJson(o: JsonObject) = Schedule(
            id = o["id"]!!.jsonPrimitive.content.toLong(),
            deviceId = o["deviceId"]!!.jsonPrimitive.content,
            deviceName = o["deviceName"]!!.jsonPrimitive.content,
            hour = o["hour"]!!.jsonPrimitive.content.toInt(),
            minute = o["minute"]!!.jsonPrimitive.content.toInt(),
            days = o["days"]!!.jsonPrimitive.content.toInt(),
            label = o["label"]!!.jsonPrimitive.content,
            enabled = o["enabled"]?.jsonPrimitive?.content != "false",
            at = o["at"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            temp = o["temp"]?.jsonPrimitive?.content == "true",
            commands = o["commands"]!!.jsonArray.map { val c = it.jsonObject; c["code"]!!.jsonPrimitive.content to c["value"]!! },
        )
    }
}

object Schedules {
    val list = mutableStateListOf<Schedule>()
    private lateinit var app: Context
    private const val CHANNEL = "horarios"

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        Store.init(app)
        list.clear(); list.addAll(load(app))
    }

    private fun load(ctx: Context): List<Schedule> {
        Store.init(ctx)
        val raw = Store.getString("schedules") ?: return emptyList()
        return try { JsonFmt.parseToJsonElement(raw).jsonArray.map { Schedule.fromJson(it.jsonObject) } } catch (_: Exception) { emptyList() }
    }

    private fun save() { Store.putString("schedules", JsonArray(list.map { it.toJson() }).toString()) }

    fun upsert(s: Schedule) {
        val i = list.indexOfFirst { it.id == s.id }
        if (i >= 0) list[i] = s else list.add(s)
        list.sortWith(compareBy({ it.hour }, { it.minute }))
        save(); arm(app, s)
    }

    fun remove(s: Schedule) { list.removeAll { it.id == s.id }; save(); cancel(app, s) }

    fun setEnabled(s: Schedule, on: Boolean) = upsert(s.copy(enabled = on))

    fun forDevice(id: String) = list.filter { it.deviceId == id && !it.temp }
    fun visible() = list.filter { !it.temp }

    /** Temporizador de una sola vez (lo usa "prender por X tiempo" en equipos de Google Home). */
    fun addTemp(ctx: Context, deviceId: String, atMs: Long, turnOn: Boolean) {
        init(ctx)
        val name = Casa.devices[deviceId]?.name ?: "Equipo"
        val c = Calendar.getInstance().apply { timeInMillis = atMs }
        val s = Schedule(
            id = System.currentTimeMillis(), deviceId = deviceId, deviceName = name,
            hour = c.get(Calendar.HOUR_OF_DAY), minute = c.get(Calendar.MINUTE), days = 0,
            label = if (turnOn) "Prender" else "Apagar", commands = listOf(GHome.SWITCH to JsonPrimitive(turnOn)),
            at = atMs, temp = true,
        )
        Casa.main { upsert(s) }
    }

    fun removeTemp(ctx: Context, deviceId: String) {
        init(ctx)
        Casa.main { list.filter { it.temp && it.deviceId == deviceId }.forEach { remove(it) } }
    }

    /** Segundos que faltan para el temporizador interno del equipo (0 si no hay). */
    fun tempRemaining(deviceId: String): Long {
        val t = list.filter { it.temp && it.deviceId == deviceId && it.enabled }.minOfOrNull { it.at } ?: return 0
        return ((t - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
    }

    fun canExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    private fun pending(ctx: Context, s: Schedule): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction("ar.mateo.casa.FIRE").putExtra("id", s.id)
        return PendingIntent.getBroadcast(ctx, (s.id % Int.MAX_VALUE).toInt(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun arm(ctx: Context, s: Schedule) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, s)
        val at = s.next() ?: run { am.cancel(pi); return }
        val whenMs = maxOf(at, System.currentTimeMillis() + 1000)
        if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
    }

    private fun cancel(ctx: Context, s: Schedule) = ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, s))

    fun armAll(ctx: Context) { load(ctx).forEach { arm(ctx, it) } }

    /** Restaurar una copia: cambia los horarios fijos y deja los temporizadores de una vez que estén corriendo. */
    fun replaceFixed(ctx: Context, fixed: List<Schedule>) {
        init(ctx)
        val temps = list.filter { it.temp }
        list.filter { !it.temp }.forEach { cancel(app, it) }
        val ids = temps.map { it.id }.toSet()
        list.clear(); list.addAll(fixed.filter { it.id !in ids }.sortedWith(compareBy({ it.hour }, { it.minute }))); list.addAll(temps)
        save()
        list.forEach { arm(app, it) }
    }

    /** Ejecuta el horario (lo llama el AlarmReceiver). */
    fun fire(ctx: Context, id: Long, done: () -> Unit) {
        val all = load(ctx)
        val s = all.firstOrNull { it.id == id } ?: return done()
        thread {
            var err: String? = null
            if (s.deviceId.startsWith(GHome.PREFIX)) {
                for (attempt in 1..3) {
                    err = try {
                        kotlinx.coroutines.runBlocking { GHome.apply(ctx, s.deviceId, s.commands.map { it.first to it.second }, null) }
                        null
                    } catch (e: Throwable) { e.message ?: "Error de Google Home" }
                    if (err == null || attempt == 3) break
                    Thread.sleep(attempt * 2000L)
                }
            } else {
            val apis = Casa.allApis(ctx)
            val cmds = s.commands.map { it.first to it.second }
            // "Volver a la base" usa la escena de Tuya para que se quede (ver Limpieza)
            val baseHome = if (Limpieza.esOrdenBase(cmds)) DeviceCache.read().firstOrNull { it.id == s.deviceId }?.homeId else null
            if (apis.isEmpty()) err = "La app no tiene sesión de Tuya"
            else {
                for (attempt in 1..4) {
                    // prueba en cada cuenta (Tuya, Macroled...) hasta que una tenga el equipo
                    err = null
                    var ok = false
                    for (api in apis) {
                        try {
                            if (baseHome != null) Limpieza.aLaBase(api, s.deviceId, baseHome, cmds) else api.send(s.deviceId, cmds)
                            ok = true; break
                        }
                        catch (e: Exception) { err = Casa.friendly(e) }
                    }
                    if (ok) { err = null; break }
                    if (attempt == 4) break
                    Thread.sleep(attempt * 2000L)
                }
            }
            }
            // Si era de una sola vez, se apaga; si se repite, se programa el próximo.
            if (s.days == 0) {
                val upd = if (s.temp) all.filter { it.id != s.id } else all.map { if (it.id == s.id) it.copy(enabled = false) else it }
                Store.putString("schedules", JsonArray(upd.map { it.toJson() }).toString())
                Casa.main { if (::app.isInitialized) { list.clear(); list.addAll(upd) } }
            } else arm(ctx, s)
            notify(ctx, s, err)
            // Si el horario hizo arrancar la aspiradora, succión al máximo
            if (err == null && !s.deviceId.startsWith(GHome.PREFIX)) try {
                val d = DeviceCache.read().firstOrNull { it.id == s.deviceId }
                if (d != null && d.kind() == Kind.VACUUM && Limpieza.esArranque(d, s.commands)) {
                    Thread.sleep(Limpieza.POTENCIA_MS)
                    Limpieza.potenciaMaxBg(ctx, d)
                }
            } catch (_: Exception) {}
            done()
        }
    }

    private fun notify(ctx: Context, s: Schedule, err: String?) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Horarios", NotificationManager.IMPORTANCE_LOW))
        val title = if (err == null) "${s.deviceName}: ${s.label}" else "No se pudo: ${s.deviceName}"
        val text = if (err == null) "Horario de las ${s.timeText()}" else "${s.label} a las ${s.timeText()} — $err"
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true)
            .setPriority(if (err == null) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try { nm.notify((s.id % 100000).toInt(), n) } catch (_: SecurityException) {}
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", -1)
        if (id < 0) return
        val pr = goAsync()
        Schedules.fire(ctx.applicationContext, id) { pr.finish() }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Schedules.armAll(ctx.applicationContext)
        try { Store.init(ctx); Watcher.arm(ctx.applicationContext) } catch (_: Throwable) {}
        // Al actualizar Casa o reiniciar el celu, Android borra las alarmas. Si justo estaba cargando, hay que retomar
        // la vigilancia acá: si no, nadie corta el cargador hasta que se abra la app.
        val motivo = when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> "Casa actualizada"
            Intent.ACTION_BOOT_COMPLETED -> "Celu reiniciado"
            else -> return
        }
        val pr = goAsync()
        thread { try { PhoneCharge.quick(ctx.applicationContext, motivo) } catch (_: Throwable) {} finally { pr.finish() } }
    }
}
