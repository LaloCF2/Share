package com.lalocf.zas

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageInstaller
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import com.lalocf.zas.core.*
import java.io.File

/** Mantiene a Zas atento con la app cerrada. No busca nada: solo se deja encontrar, que casi no gasta. */
class Servicio : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        try { ServiceCompat.startForeground(this, 1, Avisos.fijo(this), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0) } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        vivo = true; Zas.encender(); return START_STICKY
    }
    override fun onDestroy() { vivo = false; super.onDestroy() }
    companion object {
        @Volatile var vivo = false
        fun encender(c: Context) { if (!vivo) try { c.startForegroundService(Intent(c, Servicio::class.java)) } catch (_: Exception) {} }
        fun apagar(c: Context) { if (vivo) c.stopService(Intent(c, Servicio::class.java)) }
    }
}

object Avisos {
    fun canales(c: Context) { val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("ofertas", "Cuando te quieren mandar algo", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel("llego", "Lo que llegó", NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel("mensajes", "Mensajes", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel("busca", "Cuando buscan este teléfono", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        m.createNotificationChannel(NotificationChannel("avance", "Avance de los envíos", NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel("fijo", "Listo para recibir", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) }) }
    fun abrir(c: Context, que: String = ""): PendingIntent = PendingIntent.getActivity(c, que.hashCode(), Intent(c, MainActivity::class.java).putExtra("ir", que).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun boton(c: Context, a: String) = PendingIntent.getBroadcast(c, a.hashCode(), Intent(c, Botones::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun base(c: Context, canal: String) = NotificationCompat.Builder(c, canal).setSmallIcon(R.drawable.ic_zas).setColor(0xFFD3224C.toInt())
    @SuppressLint("MissingPermission") private fun sale(c: Context, id: Int, n: Notification) = try { c.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: Exception) {}

    fun fijo(c: Context) = base(c, "fijo").setContentTitle("Listo para recibir").setContentText("Te ven: ${Zas.ajustes.ven.titulo.lowercase()}").setOngoing(true).setSilent(true).setContentIntent(abrir(c)).addAction(0, "Pasar lo copiado", PendingIntent.getActivity(c, 71, Intent(c, PasarCopiado::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).addAction(0, "Dejar de aparecer", boton(c, "nadie")).build()
    fun oferta(c: Context, titulo: String, texto: String, mini: String?) {
        val n = base(c, "ofertas").setContentTitle(titulo).setContentText(texto).setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_CALL).setContentIntent(abrir(c)).setTimeoutAfter(170_000).addAction(0, "Rechazar", boton(c, "no")).addAction(0, "Aceptar", boton(c, "si"))
        Miniaturas.deTexto(mini)?.let { n.setLargeIcon(it).setStyle(NotificationCompat.BigPictureStyle().bigPicture(it).bigLargeIcon(null as android.graphics.Bitmap?)) }; sale(c, 2, n.build())
    }
    fun enVivo(c: Context, n: String, que: String) = sale(c, 6, base(c, "ofertas").setContentTitle(if (que == "camara") "$n quiere ver tu cámara" else "$n te llama por walkie").setContentText("Toca para contestar").setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_CALL).setTimeoutAfter(55_000).setAutoCancel(true).setContentIntent(abrir(c)).build())
    fun buscan(c: Context, n: String) { if (!Zas.alFrente) sale(c, 5, base(c, "busca").setContentTitle("$n busca este teléfono").setContentText("Toca para que deje de sonar").setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_ALARM).setOngoing(true).setContentIntent(boton(c, "callar")).addAction(0, "Aquí está", boton(c, "callar")).build()) }
    fun mensaje(c: Context, p: Platica, t: String) = sale(c, 4000 + (p.id.hashCode() and 0xfff), base(c, "mensajes").setContentTitle(p.nombre).setContentText(t).setStyle(NotificationCompat.BigTextStyle().bigText(t.take(400))).setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(abrir(c, "chat:${p.id}")).build())
    fun quitarMensaje(c: Context, id: String) = c.getSystemService(NotificationManager::class.java).cancel(4000 + (id.hashCode() and 0xfff))
    fun quitarBuscan(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(5)
    fun simple(c: Context, t: String, d: String) = sale(c, 60 + (t.hashCode() and 0xff), base(c, "llego").setContentTitle(t).setContentText(d).setAutoCancel(true).setContentIntent(abrir(c)).build())
    fun quitarOferta(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(2)
    fun avance(c: Context, t: Traspaso) = sale(c, 3, base(c, "avance").setContentTitle((if (t.envia) "Mandando a " else "Recibiendo de ") + t.con.nombre).setContentText(resumen(t.items) + if (t.pausado) ", en pausa" else ", ${peso(t.velocidad)}/s").setProgress(100, (t.fraccion * 100).toInt(), false).setOngoing(true).setSilent(true).setContentIntent(PendingIntent.getActivity(c, 73, Recuadro.ver(c), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    fun sinAvance(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(3)
    fun llego(c: Context, t: Traspaso) { if (Zas.alFrente) return
        val i = t.items[0]; val txt = if (t.modo.borra > 0) "Se borra solo después de verlo" else if (t.aparte) "Quedó en la bandeja con huella" else if (i.enOferta && t.items.size == 1 && i.c != "wifi") i.v ?: "" else resumen(t.quedan)
        sale(c, 100 + (t.x.hashCode() and 0xfff), base(c, "llego").setContentTitle("Llegó de ${t.con.nombre}").setContentText(txt).setStyle(NotificationCompat.BigTextStyle().bigText(txt.take(400))).setAutoCancel(true).setContentIntent(abrir(c, if (t.modo.borra > 0) "" else "historial")).build()) }
}

class Botones : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { when (i.action) {
    "si", "no" -> { val s = i.action == "si"; Zas.pedido?.responder?.invoke(s) ?: Zas.entrante?.responder(s); Avisos.quitarOferta(c)
        // Entrar a la red directa necesita la app en pantalla: Android enseña una ventana para confirmar
        if (s && Zas.pedido != null) try { Avisos.abrir(c).send() } catch (_: Exception) {} }
    "callar" -> Zas.timbre?.callar()
    "nadie" -> { Zas.ajustes.ven = Ven.NADIE; Zas.refrescar() }
    "instalar" -> { val q = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1); if (q == PackageInstaller.STATUS_PENDING_USER_ACTION) @Suppress("DEPRECATION") i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } else Zas.decir(if (q == PackageInstaller.STATUS_SUCCESS) "App instalada" else "No se instaló") }
} } }

/** El botón de los ajustes rápidos: enciende y apaga el dejarse ver. */
class Mosaico : TileService() {
    override fun onStartListening() { qsTile?.run { val v = Zas.ajustes.ven; state = if (v == Ven.NADIE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE; if (Build.VERSION.SDK_INT >= 29) subtitle = v.titulo; updateTile() } }
    override fun onClick() { Zas.ajustes.ven = when (Zas.ajustes.ven) { Ven.NADIE -> Ven.TODOS; else -> Ven.NADIE }; Zas.encender(); onStartListening() }
    companion object { fun refrescar(c: Context) = try { requestListeningState(c, ComponentName(c, Mosaico::class.java)) } catch (_: Exception) {} }
}

/** Para pasar lo copiado con un toque desde los ajustes rápidos. */
class MosaicoCopiado : TileService() {
    override fun onStartListening() { qsTile?.run { state = Tile.STATE_INACTIVE; updateTile() } }
    @SuppressLint("StartActivityAndCollapseDeprecated") override fun onClick() { val i = Intent(this, PasarCopiado::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 72, i, PendingIntent.FLAG_IMMUTABLE)) else @Suppress("DEPRECATION") startActivityAndCollapse(i) }
}
/** Android solo deja leer lo copiado a la app que está al frente: esta ventana invisible se abre, lo lee y se va. */
class PasarCopiado : Activity() {
    private var ya = false
    override fun onCreate(b: android.os.Bundle?) { super.onCreate(b); Zas.encender(); Zas.enPantalla(true) }
    override fun onWindowFocusChanged(f: Boolean) { if (f && !ya) { ya = true; Zas.pasarCopiado(this); Zas.principal.postDelayed({ Zas.aviso?.let { t -> if (!Zas.alFrente) { android.widget.Toast.makeText(applicationContext, t, android.widget.Toast.LENGTH_SHORT).show(); Zas.aviso = null } } }, 5600); Zas.principal.postDelayed({ finish(); if (!Zas.alFrente) Zas.enPantalla(false) }, 700) } }
}

/** Qué se hace con cada cosa que llegó. */
object Acciones {
    fun mapa(c: Context, la: Double, lo: Double, n: String) { val v = "%.6f,%.6f".format(java.util.Locale.US, la, lo); ir(c, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$v?q=$v(${Uri.encode(n)})")), "No hay una app de mapas") }
    fun copiar(c: Context, t: String) { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Zas", t)); if (Build.VERSION.SDK_INT < 33) Zas.decir("Copiado") }
    fun uri(c: Context, l: String): Uri = if (l.startsWith("content:")) Uri.parse(l) else FileProvider.getUriForFile(c, "com.lalocf.zas.archivos", File(l))
    private fun ir(c: Context, i: Intent, falla: String) = try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { Zas.decir(falla) }

    fun abrir(c: Context, i: Item, lugar: String?) { if (lugar?.startsWith("aparte:") == true) { val x = Zas.reserva.buscar(lugar); if (x == null) Zas.decir("Ya se borró") else if (x.borra > 0) Zas.fugaz = x else Zas.dentro = Dentro.Aparte; return }
        when (i.c) {
        "enlace" -> { val u = Uri.parse(i.v ?: ""); if (u.scheme?.lowercase() in setOf("http", "https", "mailto", "tel")) ir(c, Intent(Intent.ACTION_VIEW, u), "Ninguna app abre este enlace") else copiar(c, i.v ?: "") }
        "lugar" -> i.v?.let { v -> if (Regex("-?[\\d.]+,-?[\\d.]+").matches(v)) ir(c, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$v?q=$v")), "No hay una app de mapas") }
        "texto" -> copiar(c, i.v ?: "")
        "wifi" -> guardarWifi(c, i)
        else -> { val u = lugar?.let { uri(c, it) } ?: return Zas.decir("Ya no está en el teléfono")
            if (i.n.endsWith(".apks", true)) instalarPartes(c, u) else ir(c, Intent(Intent.ACTION_VIEW).setDataAndType(u, if (i.c == "app") "application/vnd.android.package-archive" else if (i.c == "contacto") "text/x-vcard" else c.contentResolver.getType(u) ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Ninguna app abre este tipo de archivo") }
    } }
    fun aFunkVault(c: Context, i: Item, l: String) { val u = uri(c, l); ir(c, Intent(Intent.ACTION_SEND).setPackage("com.lalocf.funkvault").setType(if (i.n.endsWith(".rar", true)) "application/vnd.rar" else if (i.n.endsWith(".7z", true)) "application/x-7z-compressed" else "application/zip").putExtra(Intent.EXTRA_STREAM, u).apply { clipData = ClipData.newRawUri("", u) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "FunkVault no lo pudo abrir") }
    fun compartirTexto(c: Context, t: String) = ir(c, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null), "No se pudo compartir")
    fun compartir(c: Context, r: Registro) {
        if (r.lugares.values.any { it.startsWith("aparte:") }) return Zas.decir("Está en la bandeja con huella. Sácalo de ahí para compartirlo"); val u = ArrayList(r.lugares.values.map { uri(c, it) }); val t = r.items.mapNotNull { it.v }.joinToString("\n")
        val i = if (u.isEmpty()) Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t) else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ir(c, Intent.createChooser(i, null), "No se pudo compartir")
    }
    fun wifiDe(i: Item): Pair<String, String> = try { Json.objeto(i.v!!).let { (it.s("s") ?: i.n) to (it.s("p") ?: "") } } catch (_: Exception) { i.n to "" }
    private fun guardarWifi(c: Context, i: Item) { val (s, p) = wifiDe(i)
        if (Build.VERSION.SDK_INT >= 30 && (p.isEmpty() || p.length in 8..63)) { val g = android.net.wifi.WifiNetworkSuggestion.Builder().setSsid(s).apply { if (p.isNotEmpty()) setWpa2Passphrase(p) }.build()
            ir(c, Intent(android.provider.Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(android.provider.Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(g)), "No se pudo guardar la red") } else { copiar(c, p); Zas.decir("Contraseña copiada") } }
    private fun instalarPartes(c: Context, u: Uri) { Zas.decir("Preparando la app…"); Zas.fondo.execute { try {
        val pi = c.packageManager.packageInstaller; val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        pi.openSession(id).use { s -> java.util.zip.ZipInputStream(c.contentResolver.openInputStream(u)!!.buffered(1 shl 18)).use { z -> var k = 0; while (true) { val e = z.nextEntry ?: break; if (e.name.endsWith(".apk")) s.openWrite("p${k++}.apk", 0, -1).use { o -> z.copyTo(o, 1 shl 18); s.fsync(o) } } }
            s.commit(PendingIntent.getBroadcast(c, id, Intent(c, Botones::class.java).setAction("instalar"), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)).intentSender) }
    } catch (e: Exception) { Zas.decir("No se pudo instalar: ${e.message}") } } }
}
