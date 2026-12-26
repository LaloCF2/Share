package com.lalocf.zas

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Las fotos y videos del teléfono, tal como están: con su ubicación y sin achicar. */
object Galeria {
    class Una(val f: Fuente, val id: Long, val agregada: Long)
    fun permisos(): Array<String> = when { Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION); Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION); else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE) }
    fun puede(c: Context) = if (Build.VERSION.SDK_INT >= 33) tiene(c, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO) else tiene(c, Manifest.permission.READ_EXTERNAL_STORAGE)

    private class Foto(val c: Context, val uri: Uri, override val item: Item) : Fuente {
        private val q by lazy { val u = if (Build.VERSION.SDK_INT >= 29 && tiene(c, Manifest.permission.ACCESS_MEDIA_LOCATION)) MediaStore.setRequireOriginal(uri) else uri; FuenteUri(c, u, item) }
        override fun abrir(desde: Long): java.io.InputStream { val s = c.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1; if (s != item.s) throw IOException("cambió"); return q.abrir(desde) }
    }
    /** Las que se agregaron después de ([seg], [id]), de la más vieja a la más nueva. */
    fun desde(c: Context, seg: Long, id: Long, soloCamara: Boolean, tope: Int = Int.MAX_VALUE): List<Una> {
        val l = ArrayList<Una>(); val nuevo = Build.VERSION.SDK_INT >= 29; val ruta = if (nuevo) "relative_path" else "_data"
        val sel = "media_type IN (1,3) AND (date_added > ? OR (date_added = ? AND _id > ?))" + (if (nuevo) " AND is_pending = 0" else "") + (if (soloCamara) " AND $ruta LIKE ?" else "")
        val arg = arrayOf("$seg", "$seg", "$id") + (if (soloCamara) arrayOf(if (nuevo) "DCIM/%" else "%/DCIM/%") else emptyArray())
        try { c.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf("_id", "_display_name", "_size", "mime_type", "date_added", "date_modified", "media_type") + (if (nuevo) arrayOf("datetaken") else emptyArray()), sel, arg, "date_added, _id")?.use { q ->
            while (q.moveToNext() && l.size < tope) { val video = q.getInt(6) == 3; val k = q.getLong(0); val s = q.getLong(2); if (s <= 0) continue; val d = (if (nuevo) q.getLong(7) else 0L).takeIf { it > 0 } ?: (q.getLong(5) * 1000)
                val u = ContentUris.withAppendedId(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, k)
                l.add(Una(Foto(c, u, Item(Item.limpiar((q.getString(1) ?: "$k").replace('/', ' ')), s, q.getString(3) ?: "", d, if (video) "video" else "foto")), k, q.getLong(4))) } } } catch (_: Exception) {}
        return l
    }
    /** Todos los contactos en un solo archivo, que cualquier teléfono sabe abrir. */
    fun contactos(c: Context): Fuente? = try {
        val k = ArrayList<String>(); c.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null)?.use { q -> while (q.moveToNext()) q.getString(0)?.let(k::add) }
        if (k.isEmpty()) null else { val f = File(File(c.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }, "Contactos.vcf")
            f.outputStream().buffered().use { o -> for (g in k.chunked(80)) c.contentResolver.openInputStream(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(g.joinToString(":"))))?.use { it.copyTo(o) } }
            if (f.length() == 0L) null else FuenteArchivo(f, "contacto", "Contactos.vcf", "text/x-vcard") }
    } catch (_: Exception) { null }
}

/** Guarda solas las fotos nuevas en Nimbo cuando el teléfono llega a su Wi-Fi. */
object Respaldo {
    var va by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var total by mutableIntStateOf(0); private set
    var ultima by mutableLongStateOf(0L); private set
    private val p by lazy { Zas.ctx.getSharedPreferences("respaldo", Context.MODE_PRIVATE) }
    fun cargar() { total = p.getInt("total", 0); ultima = p.getLong("ultima", 0) }

    /** [todas]: también las que ya estaban; si no, solo las de hoy en adelante. */
    fun encender(c: Context, todas: Boolean) { if (!p.contains("seg") || todas) p.edit().putLong("seg", if (todas) 0 else System.currentTimeMillis() / 1000).putLong("id", 0).apply(); Zas.ajustes.respaldo = true; error = null; programar(c); quiza() }
    fun apagar(c: Context) { Zas.ajustes.respaldo = false; c.getSystemService(JobScheduler::class.java).cancel(7); alto = true }
    fun programar(c: Context) { if (!Zas.ajustes.respaldo) return; val j = c.getSystemService(JobScheduler::class.java); if (j.getPendingJob(7) != null) return
        try { j.schedule(JobInfo.Builder(7, ComponentName(c, TrabajoRespaldo::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPeriodic(20 * 60_000L).setPersisted(true).build()) } catch (_: Exception) {} }

    @Volatile internal var alto = false; private var probado = 0L
    /** Con la app abierta, en cuanto aparece Nimbo. */
    fun quiza() { val n = Zas.nimbo ?: return; if (!Zas.ajustes.respaldo || va || "nimbo" !in Zas.equipos || System.currentTimeMillis() - probado < 60_000) return; probado = System.currentTimeMillis(); Zas.fondo.execute { correr(n) } }

    private val uno = java.util.concurrent.locks.ReentrantLock()
    fun correr(n: Nimbo) {
        if (!uno.tryLock()) return; alto = false
        try {
            val c = Zas.ctx; if (!Galeria.puede(c)) { error = "Falta el permiso para ver todas tus fotos"; return }
            val mes = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US)
            while (!alto) {
                val l = Galeria.desde(c, p.getLong("seg", 0), p.getLong("id", 0), !Zas.ajustes.respaldoTodo, 40); if (l.isEmpty()) { error = null; ultima = System.currentTimeMillis(); p.edit().putLong("ultima", ultima).apply(); break }
                Zas.principal.post { va = true }
                val f = l.map { u -> object : Fuente { override val item = u.f.item.copy(n = mes.format(java.util.Date(u.f.item.d)) + "/" + u.f.item.n); override fun abrir(desde: Long) = u.f.abrir(desde) } }
                val t = Zas.nodo.encargo(Persona("respaldo", n.nombre, "nube"), f.map { it.item }, null) { t -> n.subir(f, t, "Respaldo de " + Item.limpiar(Zas.ajustes.nombre.replace('/', ' ')), true) { i -> total++; p.edit().putLong("seg", l[i].agregada).putLong("id", l[i].id).putInt("total", total).apply() } }
                while (t.estado.vivo) { if (alto) Zas.nodo.cancelar(t); Thread.sleep(300) }
                if (t.estado != Estado.LISTO) { error = if (t.estado == Estado.CANCELADO) null else t.error; break }
            }
        } finally { Zas.principal.post { va = false }; uno.unlock() }
    }
}
class TrabajoRespaldo : JobService() {
    override fun onStartJob(j: JobParameters): Boolean { val n = Zas.nimbo ?: return false; if (!Zas.ajustes.respaldo) return false
        Zas.fondo.execute { try { Nimbo.buscar(2500).firstOrNull { it.id == n.id }?.let { x -> val m = n.con(x.ip, x.puerto); Zas.principal.post { Zas.nimbo = m }; Respaldo.correr(m) } } catch (_: Exception) {}; jobFinished(j, false) }; return true }
    override fun onStopJob(j: JobParameters): Boolean { Respaldo.alto = true; return true }
}

/** Pasar todo a un teléfono nuevo. Va por partes; el otro recuerda lo que ya tiene, así que se puede cortar y seguir otro día. */
object Mudanza {
    class Plan(val mu: String, val id: String, val nombre: String, val tipo: String, val fotos: Boolean, val contactos: Boolean, val carpetas: List<String>)
    var plan by mutableStateOf<Plan?>(null); private set
    var va by mutableStateOf(false); private set
    var parada by mutableStateOf<String?>(null); private set
    var termino by mutableStateOf(false); private set
    var total by mutableLongStateOf(0L); private set
    var cosas by mutableIntStateOf(0); private set
    var listas by mutableIntStateOf(0); private set
    private var base = 0L; @Volatile private var actual: Traspaso? = null; @Volatile private var alto = false
    val hecho get() = base + (actual?.hecho ?: 0L)
    val velocidad get() = actual?.velocidad ?: 0L
    private val p by lazy { Zas.ctx.getSharedPreferences("mudanza", Context.MODE_PRIVATE) }

    fun cargar() { try { p.getString("plan", null)?.let { val o = Json.objeto(it); plan = Plan(o.s("mu")!!, o.s("i")!!, o.s("n") ?: "", o.s("k") ?: "", o["f"] == true, o["c"] == true, o.textos("d")); parada = "Se quedó a medias" } } catch (_: Exception) {} }
    private fun guardar() { val x = plan; p.edit().putString("plan", x?.let { Json.texto(mapOf("mu" to it.mu, "i" to it.id, "n" to it.nombre, "k" to it.tipo, "f" to it.fotos, "c" to it.contactos, "d" to it.carpetas)) }).apply() }
    fun empezar(e: Equipo, fotos: Boolean, contactos: Boolean, carpetas: List<String>) { plan = Plan(codigo(8), e.id, e.nombre, e.tipo, fotos, contactos, carpetas); guardar(); seguir() }
    fun olvidar() { alto = true; actual?.let { Zas.nodo.cancelar(it) }; plan = null; parada = null; termino = false; guardar() }
    fun parar() { alto = true; actual?.let { Zas.nodo.cancelar(it) } }

    fun seguir() {
        val x = plan ?: return; if (va) return; va = true; parada = null; termino = false; alto = false; base = 0; total = 0; listas = 0; cosas = 0
        Servicio.encender(Zas.ctx)
        Zas.fondo.execute { val falla = try { correr(x) } catch (e: Exception) { Zas.anota("mudanza: $e"); "Algo falló: ${e.message}" }; Zas.principal.post { va = false; actual = null; if (plan === x) { if (falla == null) { termino = true; plan = null; guardar(); if (!Zas.alFrente) Avisos.simple(Zas.ctx, "Listo, todo pasó a ${x.nombre}", "$cosas cosas") } else { parada = falla; if (!Zas.alFrente) Avisos.simple(Zas.ctx, "La mudanza se detuvo", falla) } }; Zas.refrescar() } }
    }
    private fun correr(x: Plan): String? {
        val c = Zas.ctx; val lotes = ArrayList<List<Fuente>>()
        if (x.contactos) Galeria.contactos(c)?.let { lotes.add(listOf(it)) }
        if (x.fotos) lotes.addAll(Galeria.desde(c, 0, 0, false).reversed().map { it.f }.chunked(150))
        for (u in x.carpetas) lotes.addAll(Cosas.carpeta(c, Uri.parse(u)).chunked(300))
        if (lotes.isEmpty()) return "No se encontró nada que pasar"
        total = lotes.sumOf { l -> l.sumOf { it.item.s } }; cosas = lotes.sumOf { it.size }
        for (l in lotes) {
            var vez = 0
            while (true) {
                if (alto) return "Lo pausaste"
                var e: Equipo? = null; for (i in 0 until 40) { e = Zas.equipos[x.id.take(12)]; if (e != null || alto) break; Thread.sleep(500) }
                val q = e ?: return "${x.nombre} ya no está cerca. Abre Zas en los dos y sigue"
                val fin = CountDownLatch(1); var t: Traspaso? = null; Zas.enviar(q, l, Modo(mudanza = x.mu), alEmpezar = { actual = it }) { t = it; fin.countDown() }; fin.await()
                val r = t!!; if (r.estado == Estado.LISTO) break
                if (r.estado == Estado.RECHAZADO) return r.error; if (r.estado == Estado.CANCELADO) return if (alto) "Lo pausaste" else r.error
                if (r.causa?.contains("FuenteRota") == true || ++vez > 6) return r.error ?: "Se cortó la conexión"
                Thread.sleep(3000L * vez)
            }
            actual = null; base += l.sumOf { it.item.s }; listas += l.size
        }
        return null
    }
}
/** Lo que ya llegó de cada teléfono en una mudanza. Se agrega un renglón por cosa, sin reescribir todo. */
class Tengo(c: Context) {
    private val f = File(c.filesDir, "tengo.txt"); private val m by lazy { val h = HashMap<String, String>(); try { f.forEachLine { l -> val i = l.indexOf('\t'); if (i > 0) h[l.substring(0, i)] = l.substring(i + 1) } } catch (_: IOException) {}; h }
    @Synchronized fun hay(k: String) = m[k]
    @Synchronized fun pon(k: String, l: String) { m[k] = l; try { f.appendText("$k\t$l\n") } catch (_: IOException) {} }
}
