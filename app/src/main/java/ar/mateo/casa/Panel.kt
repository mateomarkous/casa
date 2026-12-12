package ar.mateo.casa

import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.concurrent.thread

/**
 * Botones del panel desplegable (Ajustes rápidos). Cada uno se agrega desde el lápiz del panel.
 * Usan las listas que publica la pantalla de inicio ("qs_all", "widget_all") y mandan las órdenes sin abrir la app.
 */
abstract class CasaTileBase : TileService() {
    protected fun ui(block: () -> Unit) = android.os.Handler(android.os.Looper.getMainLooper()).post(block)

    protected fun toast(msg: String) = ui { try { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }

    protected fun paint(state: Int, label: String, sub: String?, icon: Int) {
        val t = qsTile ?: return
        t.state = state
        t.label = label
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = sub
        try { t.icon = Icon.createWithResource(this, icon) } catch (_: Throwable) {}
        t.updateTile()
    }

    override fun onStartListening() {
        Store.init(this)
        update()
    }

    abstract fun update()
}

/** Casa: si hay algo prendido apaga todo; si está todo apagado, prende todo. */
class CasaTile : CasaTileBase() {
    override fun update() {
        val e = Widgets.load(this, "widget_all").firstOrNull()
        val sub = e?.sub?.ifBlank { null } ?: if (e?.on == true) "Algo prendido" else "Todo apagado"
        paint(if (e?.on == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, "Casa", sub, R.drawable.ic_qs_home)
    }

    override fun onClick() {
        val all = Widgets.load(this, "widget_all")
        val e = all.firstOrNull() ?: run { toast("Abrí Casa una vez para cargar tus equipos"); return }
        val target = !e.on
        paint(if (target) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, "Casa", if (target) "Prendiendo todo…" else "Apagando todo…", R.drawable.ic_qs_home)
        val ctx = applicationContext
        thread {
            Widgets.setPending(e.key, target)
            val fallas = Widgets.apply(ctx, e, target)
            toast(when {
                fallas == 0 -> if (target) "Todo prendido" else "Todo apagado"
                fallas == 1 -> "No pude ${if (target) "prender" else "apagar"} 1 equipo. Probá de nuevo."
                else -> "No pude ${if (target) "prender" else "apagar"} $fallas equipos. Probá de nuevo."
            })
            Widgets.settle(ctx, e.key)
            ui { update() }
        }
    }
}

/** Me voy: apaga todo y arranca la aspiradora. */
class MeVoyTile : CasaTileBase() {
    override fun update() = paint(Tile.STATE_INACTIVE, "Me voy", "Apaga todo y limpia", R.drawable.ic_qs_bye)

    override fun onClick() {
        paint(Tile.STATE_ACTIVE, "Me voy", "En marcha…", R.drawable.ic_qs_bye)
        val ctx = applicationContext
        thread {
            toast(if (meVoyBg(ctx)) "Listo: todo apagado y la aspiradora limpiando" else "Me voy: algo no respondió. Abrí Casa para revisar.")
            Thread.sleep(2500)
            Watcher.fresh(ctx)?.let { Widgets.sync(ctx, it) }
            ui { update() }
        }
    }
}

/** Aspiradora: limpiar en Auto o apagarla donde está. */
class VacTile : CasaTileBase() {
    private fun entry(): Widgets.Entry? {
        Widgets.load(this, "qs_all").firstOrNull { it.vac }?.let { return it }
        val d = DeviceCache.read().firstOrNull { it.kind() == Kind.VACUUM } ?: return null
        return Widgets.Entry(d.name, "vacuum", "violet", d.vacuumActive(), listOf(Widgets.Target(d.id, Widgets.VAC, d.homeId)), vac = true, key = d.id)
    }

    override fun update() {
        val e = entry()
        if (e == null) { paint(Tile.STATE_UNAVAILABLE, "Aspiradora", "No encontrada", R.drawable.ic_qs_vac); return }
        paint(if (e.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, e.name, e.sub.ifBlank { if (e.on) "Limpiando" else "Apagada" }, R.drawable.ic_qs_vac)
    }

    override fun onClick() {
        val e = entry() ?: run { toast("Abrí Casa una vez para cargar tus equipos"); return }
        val target = !e.on
        paint(if (target) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, e.name, if (target) "Arrancando…" else "Apagando…", R.drawable.ic_qs_vac)
        val ctx = applicationContext
        thread {
            Widgets.setPending(e.key, target)
            if (!Widgets.set(ctx, e, target)) toast(Widgets.noPude(e, target))
            Widgets.settle(ctx, e.key)
            ui { update() }
        }
    }
}

/** Favoritos: cualquier elemento o carpeta del inicio, elegido en Ajustes. */
object PanelFavs {
    fun keys(): List<String> = (Store.getString("qs_favs") ?: "").split(",").filter { it.isNotBlank() }
    fun set(k: List<String>) = Store.putString("qs_favs", k.take(3).joinToString(","))
}

abstract class FavTile(private val n: Int) : CasaTileBase() {
    private fun entry(): Widgets.Entry? {
        val key = PanelFavs.keys().getOrNull(n) ?: return null
        return Widgets.load(this, "qs_all").firstOrNull { it.key == key }
    }

    override fun update() {
        val e = entry()
        if (e == null) { paint(Tile.STATE_INACTIVE, "Favorito ${n + 1}", "Elegilo en Casa → Ajustes", R.drawable.ic_qs_star); return }
        paint(if (e.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, e.name, e.sub.ifBlank { if (e.on) "Prendido" else "Apagado" },
            if (e.vac) R.drawable.ic_qs_vac else R.drawable.ic_qs_bulb)
    }

    override fun onClick() {
        val e = entry() ?: run { toast("Elegí tus favoritos en Casa → Ajustes → Botones del panel"); return }
        val target = !e.on
        paint(if (target) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, e.name, if (target) "Prendiendo…" else "Apagando…",
            if (e.vac) R.drawable.ic_qs_vac else R.drawable.ic_qs_bulb)
        val ctx = applicationContext
        thread {
            Widgets.setPending(e.key, target)
            if (!Widgets.set(ctx, e, target)) toast(Widgets.noPude(e, target))
            Widgets.settle(ctx, e.key)
            ui { update() }
        }
    }
}

class Fav1Tile : FavTile(0)
class Fav2Tile : FavTile(1)
class Fav3Tile : FavTile(2)

// ---------------- Ajustes: botones del panel ----------------

@Composable
fun PanelCard() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val entries = remember(tick) { Widgets.load(ctx, "qs_all") }
    val favs = remember(tick) { PanelFavs.keys() }
    FoldCard("Botones del panel", when (favs.size) { 0 -> "Sin favoritos"; 1 -> "1 favorito"; else -> "${favs.size} favoritos" }, Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Bajá el panel del celular, tocá el lápiz y arrastrá los botones de Casa que quieras: Me voy, Apagar todo, Aspiradora y Favorito 1, 2 y 3.",
                color = C.Sub, fontSize = 13.sp,
            )
            Text("Favoritos (hasta 3, en el orden que los elijas)", color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (entries.isEmpty()) Text("Abrí el inicio de Casa una vez para que aparezcan tus equipos.", color = C.Sub, fontSize = 13.sp)
            entries.forEach { e ->
                val idx = favs.indexOf(e.key)
                val sel = idx >= 0
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) C.Amber.copy(alpha = 0.12f) else C.Card2)
                        .clickable {
                            PanelFavs.set(if (sel) favs - e.key else if (favs.size < 3) favs + e.key else favs)
                            tick++
                            Widgets.refreshTiles(ctx)
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(e.name, color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(if (sel) C.Amber else C.Card),
                        contentAlignment = Alignment.Center,
                    ) { if (sel) Text("${idx + 1}", color = C.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
