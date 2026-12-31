package com.lalocf.zas

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import com.lalocf.zas.ui.PantallaRecuadro

/**
 * El recuadro que sube desde abajo: al compartir desde cualquier app salen tus aparatos enlazados, y se ve el
 * avance sin tener que entrar a Zas. Al salir, el envío sigue.
 */
class Recuadro : ComponentActivity() {
    /** Lo que se va a mandar. Vacío cuando solo se está viendo un avance. */
    val cosas = mutableStateListOf<Fuente>()
    var leyendo by mutableStateOf(false)
    /** A quién se le está mandando. */
    var destino by mutableStateOf<String?>(null); private set
    var nombreDestino by mutableStateOf(""); private set
    var viendo by mutableStateOf(false); private set
    var antes: Set<Traspaso> = emptySet(); private set
    val vistos = HashSet<Traspaso>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(); if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        Zas.encender(); setContent { PantallaRecuadro(this) }; atender(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); atender(i) }
    override fun onStart() { super.onStart(); Zas.recuadro = true; Zas.principal.removeCallbacks(cerrarAlTerminar); Zas.enPantalla(true) }
    override fun onStop() { super.onStop(); Zas.recuadro = false; if (!isChangingConfigurations) { if (!Zas.alFrente) Zas.enPantalla(false); Zas.principal.postDelayed(cerrarAlTerminar, 3000) } }
    override fun onDestroy() { Zas.principal.removeCallbacks(cerrarAlTerminar); super.onDestroy() }
    // Escondido se queda vivo mientras haya algo pasando: con él se va el permiso de leer lo que te compartieron
    private val cerrarAlTerminar = object : Runnable { override fun run() { if (Zas.haySesion() || Zas.espera.any { it.va }) Zas.principal.postDelayed(this, 3000) else finish() } }

    @Suppress("DEPRECATION") private fun atender(i: Intent) {
        if (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE) { viendo = true; destino = null; cosas.clear(); return }
        val u = (if (i.action == Intent.ACTION_SEND) listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList<Uri>())
            .filter { it.authority != "com.lalocf.zas.archivos" && it.scheme == "content" }
        val t = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
        val para = i.getStringExtra("android.intent.extra.shortcut.ID")?.removePrefix("zas-")
        viendo = false; destino = null; cosas.clear(); leyendo = true
        // El servicio también se queda con el permiso de lectura, por si Android cierra esta ventana antes de terminar
        if (u.isNotEmpty()) try {
            val d = ClipData.newRawUri("", u[0]); for (x in u.drop(1)) d.addItem(ClipData.Item(x))
            startForegroundService(Intent(this, Servicio::class.java).apply { clipData = d }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {}
        Zas.fondo.execute {
            val l = u.mapNotNull { Cosas.deUri(this, it) } + (if (u.isEmpty() && !t.isNullOrEmpty()) listOf(Cosas.textoLargo(this, t)) else emptyList())
            Zas.principal.post {
                cosas.clear(); cosas.addAll(l); leyendo = false
                if (l.isEmpty()) { Zas.decir("No se pudo leer lo que compartiste"); android.widget.Toast.makeText(applicationContext, "Zas no pudo leer lo que compartiste", android.widget.Toast.LENGTH_SHORT).show(); finish() }
                else if (para != null) Atajos.quien(para)?.let { (n, k) -> mandar(para, n, k) }
            }
        }
    }

    fun mandar(id: String, nombre: String, tipo: String) {
        if (cosas.isEmpty()) return
        antes = Zas.traspasos.toSet(); destino = id.take(12); nombreDestino = nombre
        if (Zas.ajustes.vibrar) window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        Sonidos.envio()
        val e = Zas.equipos[id.take(12)]
        if (e != null) Zas.enviar(e, cosas.toList()) else Zas.mandarA(id, nombre, tipo, cosas.toList())
    }
    /** Los envíos que le tocan a este recuadro. */
    fun traspasos(): List<Traspaso> {
        val d = destino
        return if (d != null) Zas.traspasos.filter { it !in antes && it.envia && it.con.id.take(12) == d }.takeLast(1)
        else if (viendo) Zas.traspasos.filter { !it.modo.chat && it.modo.mudanza == null && (it.estado.vivo || it in vistos) }.takeLast(3)
        else emptyList()
    }
    /** Se quita de la pantalla; si algo va en camino, sigue. */
    fun salir() { if (Zas.haySesion() || Zas.espera.any { it.va } || destino != null && traspasos().isEmpty()) moveTaskToBack(true) else finish() }
    fun masOpciones() { Zas.bandeja.clear(); Zas.bandeja.addAll(cosas); Zas.pagina = 0; Zas.dentro = null; startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); moveTaskToBack(true) }

    companion object {
        fun ver(c: Context) = Intent(c, Recuadro::class.java).setAction("ver").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        /** Con este permiso el recuadro puede salir solo aunque estés en otra app. */
        fun puedeSalirSolo(c: Context) = Settings.canDrawOverlays(c)
        fun duerme(c: Context) = !c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
        @android.annotation.SuppressLint("BatteryLife") fun queNoDuerma(c: Context) = try { c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { Zas.decir("Búscalo en los ajustes de batería del teléfono") }
        fun pedirSalirSolo(c: Context) = try { c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { Zas.decir("Este teléfono no tiene ese permiso") }
    }
}

/** Al prender el teléfono o actualizar la app, Zas vuelve a quedar a la vista sin tener que abrirla. */
class Arranque : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Zas.encender() }
}
