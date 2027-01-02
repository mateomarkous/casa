package ar.mateo.casa

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlin.concurrent.thread

// ---------------- Avisos al celular ----------------

object Watcher {
    private const val CHANNEL = "avisos"
    private val CLEANING = setOf("cleaning", "smart_clean", "wall_clean", "spot_clean", "goto_charge", "smart", "random", "spiral")
    private val DONE = setOf("charging", "charge_done", "standby", "fully_charged", "sleep")

    fun on(key: String, def: Boolean = true) = Store.getString("av_$key")?.let { it == "1" } ?: def
    fun set(key: String, v: Boolean) = Store.putString("av_$key", if (v) "1" else "0")
    var longHours: Int
        get() = Store.getString("av_long_h")?.toIntOrNull() ?: 5
        set(v) = Store.putString("av_long_h", v.toString())

    /**
     * Revisión de respaldo del cargador, cada 15 minutos. No despierta al celu (ELAPSED_REALTIME, sin WAKEUP): si está
     * dormido, espera a que se despierte por otra cosa. Mientras carga, el corte usa sus propias alarmas exactas.
     */
    fun arm(ctx: Context) {
        // "Apagar Casa" (rutina): no se programa nada hasta que la rutina "Celu enchufado" la despierte.
        if (PhoneCharge.sleeping) return
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 7001, Intent(ctx, WatchReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 15 * 60_000L,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES, pi)
        PhoneCharge.armJob(ctx)
    }

    /** Saca la revisión de cada 15 minutos (para "Apagar Casa"). */
    fun disarm(ctx: Context) {
        val pi = PendingIntent.getBroadcast(ctx, 7001, Intent(ctx, WatchReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(AlarmManager::class.java).cancel(pi)
    }

    /** Desde cuándo se la ve quieta afuera de la base. */
    private val quieta = mutableMapOf<String, Long>()

    @Synchronized
    fun check(ctx: Context, devices: List<Device>) {
        Store.init(ctx)
        Registro.estados(devices)
        val now = System.currentTimeMillis()
        for (d in devices) {
            if (!d.online) continue
            if (d.kind() == Kind.VACUUM) {
                val st = d.str("status") ?: continue
                val prev = Store.getString("av_st_${d.id}")
                // En limpieza larga Tuya la frena 5 segundos y la vuelve a prender. Esa pausa no es "se detuvo":
                // si venía limpiando, espero a verla quieta 20 segundos antes de avisar, anotarla o mandarla a la base.
                if (st in setOf("standby", "sleep") && prev in CLEANING) {
                    val t0 = quieta[d.id] ?: now.also { quieta[d.id] = it }
                    if (now - t0 < 20_000L) continue
                }
                quieta.remove(d.id)
                if (prev != null && prev in CLEANING && st in DONE)
                    VacHistory.add(d.id, d.num("clean_area") ?: 0L, d.num("clean_time") ?: 0L)
                // Quedó afuera con poca batería: la mando a cargar
                val bat = d.battery()
                val lbk = "av_lb_${d.id}"
                if (st in setOf("standby", "sleep") && bat != null && bat < 20 && Store.getString(lbk) != "1") {
                    Store.putString(lbk, "1")
                    if (on("lowbat")) {
                        val cmd = d.vacuumDockCmd()
                        val sent = cmd != null && Limpieza.aLaBaseBg(ctx, d, cmd)
                        notify(ctx, d.id.hashCode() + 1, "${d.name}: batería baja",
                            if (sent) "Tenía $bat% y estaba fuera de la base: la mandé a cargar." else "Tiene $bat% y está fuera de la base.")
                    }
                } else if (st in setOf("charging", "charge_done", "fully_charged") && Store.getString(lbk) == "1") Store.putString(lbk, "0")
                if (on("vac") && prev != null && prev in CLEANING && st in DONE)
                    when (st) {
                        "charging", "charge_done", "fully_charged" ->
                            notify(ctx, d.id.hashCode(), "${d.name} terminó de limpiar", "Ya está en la base cargando.")
                        else -> notify(ctx, d.id.hashCode(), "${d.name} se detuvo",
                            "Quedó en espera fuera de la base" + (d.battery()?.let { " ($it% de batería)" } ?: "") + ".")
                    }
                if (prev != st) Store.putString("av_st_${d.id}", st)
                // Mantenimiento
                d.consumables().forEach { c ->
                    val k = "av_m_${d.id}_${c.code}"
                    if (c.percent < 15 && Store.getString(k) != "1") {
                        if (on("maint")) notify(ctx, k.hashCode(), "${d.name}: cambiar ${c.name.lowercase()}",
                            "Le queda ${c.percent}% de vida útil.")
                        Store.putString(k, "1")
                    } else if (c.percent >= 50 && Store.getString(k) == "1") Store.putString(k, "0")
                }
                continue
            }
            // Prendido hace mucho
            val pcs = d.powerCodes()
            pcs.forEachIndexed { i, code ->
                val key = if (pcs.size > 1) "${d.id}#$code" else d.id
                val sinceK = "av_on_$key"
                if (d.bool(code) == true) {
                    val since = Store.getString(sinceK)?.toLongOrNull() ?: now.also { Store.putString(sinceK, it.toString()) }
                    val limit = longHours * 3600_000L
                    if (now - since >= limit && Store.getString("av_nt_$key") != since.toString()) {
                        val label = if (pcs.size > 1) d.switchName(code, i, pcs.size) else d.name
                        if (on("long")) notify(ctx, key.hashCode(), "$label sigue prendido",
                            "Lleva ${(now - since) / 3600_000L} h prendido. Tocá para abrir Casa.")
                        Store.putString("av_nt_$key", since.toString())
                    }
                } else if (Store.getString(sinceK) != null) {
                    Store.putString(sinceK, "")
                }
            }
        }
        try { PhoneCharge.check(ctx, devices) } catch (_: Throwable) {}
        try { Widgets.sync(ctx, devices) } catch (_: Throwable) {}
    }

    /** Equipos guardados con su estado recién pedido a la nube (para trabajos sin la app abierta). */
    fun fresh(ctx: Context): List<Device>? {
        Store.init(ctx)
        val cached = DeviceCache.read().filter { !it.id.startsWith(GHome.PREFIX) }
        if (cached.isEmpty()) return null
        val homes = cached.associate { it.id to it.homeId }
        val fresh = mutableMapOf<String, Device>()
        for (api in Casa.allApis(ctx)) {
            try { api.devicesById(cached.map { it.id }) { homes[it] ?: "" }.forEach { fresh[it.id] = it } } catch (_: Exception) {}
        }
        if (fresh.isEmpty()) return null
        return cached.mapNotNull { c -> fresh[c.id]?.let { f -> c.copy(status = f.status, online = f.online) } }.also { Registro.estados(it) }
    }

    fun notify(ctx: Context, id: Int, title: String, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Avisos", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(id, n) } catch (_: SecurityException) {}
    }
}

/** Se despierta cada 15 min, lee cómo están los equipos y avisa si hace falta. */
class WatchReceiver : BroadcastReceiver() {
    override fun onReceive(ctx0: Context, intent: Intent) {
        val ctx = ctx0.applicationContext
        val pr = goAsync()
        thread {
            try {
                Store.init(ctx)
                // Con la app cerrada Casa no consulta la nube salvo para el cargador del celu:
                // si el celu no está enchufado, esta revisión termina acá sin usar internet.
                PhoneCharge.quick(ctx, if (intent.action == PhoneCharge.ACTION) "" else "Revisión de respaldo")
            } catch (_: Throwable) {
            } finally { pr.finish() }
        }
    }
}

// ---------------- Atajos (mantener apretado el ícono) ----------------

object Shortcuts {
    fun update(ctx: Context, entries: List<Widgets.Entry>) {
        try {
            val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return
            val firsts = entries.take(1)
            val sig = "v6:" + firsts.joinToString { it.name }
            if (Store.getString("sc_sig") == sig && sm.dynamicShortcuts.isNotEmpty()) return
            fun mk(id: String, label: String, act: String, rank: Int) = ShortcutInfo.Builder(ctx, id)
                .setRank(rank)
                .setShortLabel(label.take(25))
                .setLongLabel(label)
                .setIcon(Icon.createWithResource(ctx, R.mipmap.ic_launcher))
                .setIntent(Intent(ctx, ShortcutActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("a", act)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                .build()
            val list = mutableListOf(mk("bye", "Me voy", "bye", 0), mk("off", "Apagar todo", "off", 1), mk("on", "Prender todo", "on", 2))
            // Para las rutinas de Samsung (rango alto: el menú del ícono muestra primero los otros).
            list += mk("chg", "Celu enchufado", "chg", 10)
            list += mk("unchg", "Celu desenchufado", "unchg", 11)
            list += mk("cut", "Apagar cargadores", "cut", 12)
            list += mk("sleep", "Apagar Casa", "sleep", 13)
            list += mk("on_chg", "Prender cargadores", "on_chg", 14)
            firsts.forEachIndexed { i, e -> list += mk("t$i", e.name, "t$i", 3 + i) }
            sm.dynamicShortcuts = list.take(sm.maxShortcutCountPerActivity.coerceAtLeast(4))
            Store.putString("sc_sig", sig)
        } catch (_: Throwable) {}
    }
}

/** Pantalla invisible: hace la acción del atajo y se cierra. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = applicationContext
        Store.init(ctx)
        val a = intent.getStringExtra("a") ?: run { finish(); return }
        // Anota que la acción llegó: si en una falla no figura, es que el celu no la ejecutó.
        val acciones = mapOf("chg" to "Celu enchufado", "unchg" to "Celu desenchufado", "cut" to "Apagar cargadores", "sleep" to "Apagar Casa",
            "on_chg" to "Prender cargadores", "bye" to "Me voy", "off" to "Apagar todo", "on" to "Prender todo")
        Registro.add(if (a in setOf("chg", "unchg", "cut", "sleep", "on_chg")) Registro.CARGADOR else Registro.CASA, "Llegó la acción: ${acciones[a] ?: "acceso directo"}")
        // Rutina de Samsung "al enchufar / al desenchufar": sin pantalla ni cartel, solo la vigilancia del cargador.
        if (a == "on_chg") {
            thread { try { PhoneCharge.turnOn(ctx) } catch (_: Throwable) {} }
            finish(); return
        }
        if (a == "sleep") {
            thread { try { PhoneCharge.sleep(ctx) } catch (_: Throwable) {} }
            finish(); return
        }
        if (a == "cut") {
            thread { try { PhoneCharge.cutNow(ctx) } catch (e: Throwable) { PhoneCharge.log("Rutina: cortar · error ${e.javaClass.simpleName}") } }
            finish(); return
        }
        if (a == "chg" || a == "unchg") {
            thread {
                if (a == "chg") try { PhoneCharge.wake(ctx) } catch (_: Throwable) {}
                try { PhoneCharge.quick(ctx, if (a == "chg") "Rutina: enchufado" else "Rutina: desenchufado") } catch (_: Throwable) {}
                if (a == "unchg") try { PhoneCharge.unplugged(ctx) } catch (_: Throwable) {}
                if (a == "chg") try { PhoneCharge.pluggedNotice(ctx) } catch (_: Throwable) {}
            }
            finish(); return
        }
        val all = Widgets.load(ctx, "widget_all").firstOrNull()
        val list = Widgets.load(ctx)
        val res: Pair<String?, (() -> String)?> = when {
            a == "bye" -> "Me voy: apagando todo…" to { if (meVoyBg(ctx)) "Listo: todo apagado y la aspiradora limpiando" else "Me voy: algo no respondió. Abrí Casa para revisar." }
            a == "off" && all != null -> "Apagando todo…" to { val f = Widgets.apply(ctx, all, false); if (f == 0) "Todo apagado" else "No pude apagar $f ${if (f == 1) "equipo" else "equipos"}. Probá de nuevo." }
            a == "on" && all != null -> "Prendiendo todo…" to { val f = Widgets.apply(ctx, all, true); if (f == 0) "Todo prendido" else "No pude prender $f ${if (f == 1) "equipo" else "equipos"}. Probá de nuevo." }
            a.startsWith("t") -> {
                val e = list.getOrNull(a.drop(1).toIntOrNull() ?: -1)
                if (e == null) null to null
                else e.name to { when (Widgets.toggle(ctx, e)) { true -> "${e.name}: prendido"; false -> "${e.name}: apagado"; null -> "No pude cambiar ${e.name}. Probá de nuevo." } }
            }
            else -> null to null
        }
        val label = res.first
        val job = res.second
        if (job == null) {
            Toast.makeText(ctx, "Abrí Casa una vez para que los atajos se actualicen", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        Toast.makeText(ctx, label, Toast.LENGTH_SHORT).show()
        Haptics.tick(ctx)
        thread {
            val r = try { job() } catch (_: Throwable) { "No se pudo, probá de nuevo" }
            runOnUiThread { Toast.makeText(ctx, r, Toast.LENGTH_SHORT).show(); Widgets.refreshAll(ctx) }
        }
        finish()
    }
}
