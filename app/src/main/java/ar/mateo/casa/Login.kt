package ar.mateo.casa

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import java.io.File

fun qrBitmap(text: String, px: Int = 800): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q, EncodeHintType.MARGIN to 2))
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    for (y in 0 until px) for (x in 0 until px) bmp.setPixel(x, y, if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
    return bmp
}

private fun saveToGallery(ctx: Context, bmp: Bitmap): Boolean = try {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "QR-Casa-${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Casa")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    ctx.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    true
} catch (_: Exception) { false }

private fun shareImage(ctx: Context, bmp: Bitmap) {
    val f = File(ctx.cacheDir, "qr.png")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Enviar QR"))
}

@Composable
fun LoginScreen(adding: Boolean = false) {
    val ctx = LocalContext.current
    val appName = if (adding) "Macroled" else "Tuya"
    var code by remember { mutableStateOf(if (adding) "" else Store.lastUserCode) }
    var qr by remember { mutableStateOf<Pair<String, String>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    // Mientras se muestra el QR, consulta cada 2 s si ya se escaneó.
    LaunchedEffect(qr) {
        val q = qr ?: return@LaunchedEffect
        val started = System.currentTimeMillis()
        while (System.currentTimeMillis() - started < 5 * 60_000) {
            delay(2000)
            var s: Session? = null
            val done = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try { s = TuyaLogin.result(q.second, code); true } catch (_: Exception) { false }
            }
            if (done && s != null) {
                if (adding) { Casa.addAccount(s!!, appName); Nav.back() } else Casa.onLogin(s!!)
                return@LaunchedEffect
            }
        }
        qr = null; err = "El QR venció. Generá uno nuevo."
    }

    Column(
        Modifier.fillMaxSize().background(C.Bg).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (adding) Header("Sumar cuenta $appName", onBack = { Nav.back() }) else VSpace(24)
        if (!adding) Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(C.AmberDim), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(34.dp)) { drawKind(Kind.LIGHT, C.Amber) }
        }
        val vencida = !adding && Casa.sessionExpired.value
        if (!adding) Title(if (vencida) "Volvé a conectar Tuya" else "Conectá tu casa")
        val q = qr
        if (q == null) {
            Text(when {
                adding -> "Así Casa también muestra los equipos de tu app Macroled, sin tocar nada de cómo están configurados."
                vencida -> "Se venció la conexión con tu cuenta de Tuya. Generá el QR y escanealo de nuevo. Tus otras cuentas, carpetas, horarios y colores siguen guardados."
                else -> "Se hace una sola vez. La app usa tu cuenta de la app Tuya para ver y manejar tus equipos."
            }, color = C.Sub, fontSize = 15.sp)
            CardBox(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("1. Buscá tu código de usuario", color = C.Text, fontWeight = FontWeight.SemiBold)
                    Text("En la app $appName: Yo / Perfil → ⚙️ Configuración → Cuenta y seguridad → Código de usuario. Copialo.",
                        color = C.Sub, fontSize = 14.sp)
                }
            }
            OutlinedTextField(
                value = code, onValueChange = { code = it.trim() }, singleLine = true,
                label = { Text("Código de usuario") }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            )
            err?.let { Text(it, color = C.Red, fontSize = 14.sp) }
            BigButton(if (working) "Generando…" else "Continuar", Modifier.fillMaxWidth()) {
                if (code.isBlank() || working) return@BigButton
                working = true; err = null
                Casa.exec {
                    val r = try { Result.success(TuyaLogin.requestQr(code)) } catch (e: Exception) { Result.failure(e) }
                    Casa.main {
                        working = false
                        r.onSuccess { if (!adding) Store.lastUserCode = code; qr = it }
                         .onFailure { err = "No se pudo: " + (it.message ?: "revisá el código") }
                    }
                }
            }
        } else {
            val bmp = remember(q.first) { qrBitmap(q.first) }
            CardBox(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("2. Escaneá este QR con la app $appName", color = C.Text, fontWeight = FontWeight.SemiBold)
                    Text("Como estás en el mismo celular: tocá \"Guardar QR\". Después, en la app $appName tocá + (arriba a la derecha) → Escanear → ícono de galería, elegí la imagen y confirmá.",
                        color = C.Sub, fontSize = 14.sp)
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(bmp.asImageBitmap(), "QR", Modifier.size(260.dp).clip(RoundedCornerShape(16.dp)).background(Color.White))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("Guardar QR", Modifier.weight(1f)) {
                    val ok = saveToGallery(ctx, bmp)
                    Toast.makeText(ctx, if (ok) "Guardado en la galería (carpeta Casa)" else "No se pudo guardar", Toast.LENGTH_SHORT).show()
                }
                BigButton("Enviar", Modifier.weight(1f), filled = false) { shareImage(ctx, bmp) }
            }
            Text("Esperando que confirmes en la app $appName… Si la app te da error, esa marca no permite este acceso.", color = C.Sub, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            BigButton("Volver", Modifier.fillMaxWidth(), filled = false) { qr = null }
        }
    }
}
