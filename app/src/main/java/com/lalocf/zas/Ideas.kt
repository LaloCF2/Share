package com.lalocf.zas

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import java.io.File

// ---------------------------------------------------------------- mensajes a distancia

/**
 * Mensajes para alguien que está lejos. Lo que no se puede entregar de cerca se deja cifrado en el buzón;
 * el otro lo recoge cuando agarra internet y contesta que ya lo tiene.
 */
object Lejos {
    /** De cada quien se guarda la identidad con la que saludó en persona: sin ella no se le puede cifrar nada. */
    private val llaves = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val cuando = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val buzon by lazy { Buzon(Zas.ajustes.llave) }
    private fun p(c: Context) = c.getSharedPreferences("lejos", Context.MODE_PRIVATE)
    @Volatile private var leyendo = false

    fun cargar(c: Context) { for ((k, v) in p(c).all) if (k.startsWith("k:") && v is String) try { llaves[k.drop(2)] = Base64.decode(v, Base64.NO_WRAP) } catch (_: Exception) {} }
    fun guardarLlave(id: String, k: ByteArray) {
        if (llaves[id]?.contentEquals(k) == true) return
        llaves[id] = k.copyOf(); p(Zas.ctx).edit().putString("k:$id", Base64.encodeToString(k, Base64.NO_WRAP)).apply()
    }
    fun puede(id: String) = Zas.ajustes.lejos && llaves.containsKey(id)

    /** Deja en el buzón lo pendiente de [pl]. Se vuelve a dejar cada 11 horas: el buzón lo olvida a las 12. */
    fun dejar(pl: Platica) {
        val k = llaves[pl.id] ?: return; if (!Zas.ajustes.lejos) return
        val t = System.currentTimeMillis()
        val l = pl.l.filter { it.mio && it.texto != null && (it.estado == 0 || it.estado == 4) && t - (cuando[it.x] ?: p(Zas.ctx).getLong("d:${it.x}", 0)) > 11 * 3_600_000L && it.texto.toByteArray().size <= Buzon.TOPE }.take(10)
        if (l.isEmpty()) return
        l.forEach { cuando[it.x] = t }
        Zas.fondo.execute {
            for (m in l) try {
                buzon.mandar(k, mapOf("t" to "m", "x" to m.x, "v" to m.texto, "d" to m.cuando, "n" to Zas.ajustes.nombre.take(40)))
                p(Zas.ctx).edit().putLong("d:${m.x}", t).apply()
                Zas.principal.post { if (m.estado == 0) { m.estado = 4; Platicas.guardar() } }
            } catch (e: Exception) { cuando.remove(m.x); Zas.anota("buzón: ${e.message}") }
        }
    }

    private var ultima = 0L
    /** Recoge lo que dejaron. [ya]: sin esperar a que toque. */
    fun revisar(ya: Boolean = false, fin: () -> Unit = {}) {
        val t = System.currentTimeMillis()
        if (!Zas.ajustes.lejos || leyendo || !ya && t - ultima < 180_000) return fin()
        val ids = Platicas.todas.keys.filter { llaves.containsKey(it) && it !in Zas.ajustes.bloqueados } + Zas.ajustes.confianza.keys.filter { llaves.containsKey(it) }
        val contactos = ids.distinct().mapNotNull { llaves[it] }
        if (contactos.isEmpty()) return fin()
        leyendo = true; ultima = t
        Platicas.todas.values.toList().forEach { dejar(it) }
        Zas.fondo.execute {
            try {
                val (l, hasta) = buzon.leer(contactos, p(Zas.ctx).getLong("desde", 0))
                val acuses = HashMap<String, ArrayList<String>>()
                for ((id, o) in l) when (o.s("t")) {
                    "m" -> {
                        val x = o.s("x")?.take(40) ?: continue; val v = o.s("v")?.take(4000) ?: continue
                        val nombre = Platicas.todas[id]?.nombre ?: Zas.ajustes.confianza[id] ?: o.s("n")?.take(40) ?: "Alguien"
                        Platicas.llegan(Persona(id, nombre, Platicas.todas[id]?.tipo ?: Zas.conocidos[id]?.second ?: "otro"), listOf(Recado(x, v, o.n("d"))))
                        acuses.getOrPut(id) { ArrayList() }.add(x)
                    }
                    "a" -> { val xs = o.textos("x").toSet(); Zas.principal.post { Platicas.todas[id]?.let { pl -> pl.l.filter { it.mio && it.x in xs }.forEach { it.estado = 1 }; Platicas.guardar() } } }
                }
                for ((id, xs) in acuses) llaves[id]?.let { k -> try { buzon.mandar(k, mapOf("t" to "a", "x" to xs.take(50))) } catch (_: Exception) {} }
                p(Zas.ctx).edit().putLong("desde", hasta).apply()
            } catch (e: Exception) { Zas.anota("buzón: ${e.message}") }
            leyendo = false; fin()
        }
    }
}

// ---------------------------------------------------------------- fotos ligeras

object Ligeras {
    private const val LADO = 2048
    /** Una copia más chica de la foto, o la misma si no vale la pena. */
    fun achicar(c: Context, f: Fuente): Fuente {
        val it = f.item
        if (it.c != "foto" || it.s < 700_000 || it.n.endsWith(".gif", true)) return f
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; f.abrir(0).use { e -> BitmapFactory.decodeStream(e, null, o) }
            if (o.outWidth <= 0) return f
            var m = 1; while (maxOf(o.outWidth, o.outHeight) / (m * 2) >= LADO) m *= 2
            var b = f.abrir(0).use { e -> BitmapFactory.decodeStream(e, null, BitmapFactory.Options().apply { inSampleSize = m }) } ?: return f
            val giro = try { f.abrir(0).use { e -> when (ExifInterface(e).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f } } } catch (_: Exception) { 0f }
            val k = minOf(1f, LADO.toFloat() / maxOf(b.width, b.height))
            if (k < 1f || giro != 0f) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(k, k); postRotate(giro) }, true)
            val d = File(c.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }
            val nombre = it.n.substringAfterLast('/').substringBeforeLast('.') + ".jpg"; val x = File(d, nombre)
            x.outputStream().use { s -> b.compress(Bitmap.CompressFormat.JPEG, 82, s) }
            if (x.length() >= it.s * 8 / 10) f else FuenteArchivo(x, "foto", it.n.substringBeforeLast('.') + ".jpg", "image/jpeg")
        } catch (_: Exception) { f } catch (_: OutOfMemoryError) { f }
    }
}

// ---------------------------------------------------------------- lo último

class Reciente(val uri: Uri, val titulo: String, val video: Boolean)

/** Lo último que entró a la galería, listo para mandarse de un toque. */
object Recientes {
    val l = mutableStateListOf<Reciente>()
    var descarga by mutableStateOf<File?>(null)
    /** Solo con acceso a todos los archivos se pueden ver las descargas que hicieron otras apps. */
    val puedeDescargas get() = Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()
    fun pedirDescargas(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val f = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        try { c.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${c.packageName}")).addFlags(f)) }
        catch (_: Exception) { try { c.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(f)) } catch (_: Exception) { Zas.decir("Este teléfono no tiene ese permiso") } }
    }
    fun fuente(f: File): Fuente {
        val m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
        return FuenteArchivo(f, Cosas.clase(m, f.name), f.name, m)
    }
    private fun ultimaDescarga() = if (!puedeDescargas) null else try {
        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS).listFiles()?.filter { it.isFile && it.length() > 0 && !it.name.startsWith(".") && !it.name.endsWith(".crdownload") && !it.name.endsWith(".part") }?.maxByOrNull { it.lastModified() }
    } catch (_: Exception) { null }
    fun permisos() = if (Build.VERSION.SDK_INT >= 33) arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO) else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    fun hayPermiso(c: Context) = permisos().any { c.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED } ||
        Build.VERSION.SDK_INT >= 34 && c.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun buscar(c: Context) = Zas.fondo.execute {
        val d = ultimaDescarga(); Zas.principal.post { descarga = d }
        if (!hayPermiso(c)) return@execute
        fun ultimo(base: Uri, filtro: String?, args: Array<String>?, titulo: String, video: Boolean): Reciente? = try {
            c.contentResolver.query(base, arrayOf(MediaStore.MediaColumns._ID), filtro, args, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { q ->
                if (q.moveToFirst()) Reciente(ContentUris.withAppendedId(base, q.getLong(0)), titulo, video) else null }
        } catch (_: Exception) { null }
        val fotos = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val donde = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val r = listOfNotNull(
            ultimo(fotos, "$donde LIKE ?", arrayOf("%creenshot%"), "Última captura", false),
            ultimo(fotos, "$donde LIKE ? AND $donde NOT LIKE ?", arrayOf("%DCIM%", "%creenshot%"), "Última foto", false),
            ultimo(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, null, "Último video", true),
        )
        Zas.principal.post { l.clear(); l.addAll(r) }
    }
}

// ---------------------------------------------------------------- mandar y liberar

/** Borrar del teléfono lo que ya llegó completo al otro. Siempre pregunta antes. */
object Liberar {
    class Pide(val nombre: String, val cosas: List<Fuente>)
    var pide by mutableStateOf<Pide?>(null)
    /** La pantalla pone cómo pedirle a Android la confirmación de borrar fotos. */
    var confirmar: ((PendingIntent) -> Unit)? = null

    private fun deGaleria(c: Context, f: FuenteUri): Uri? {
        val u = f.uri
        if (u.authority == MediaStore.AUTHORITY && !u.path.orEmpty().contains("picker")) return u
        if (DocumentsContract.isDocumentUri(c, u) && u.authority == "com.android.providers.media.documents") {
            val (clase, id) = DocumentsContract.getDocumentId(u).split(':').let { (it.getOrNull(0) ?: "") to it.getOrNull(1)?.toLongOrNull() }
            if (id != null) return ContentUris.withAppendedId(if (clase == "video") MediaStore.Video.Media.EXTERNAL_CONTENT_URI else if (clase == "image") MediaStore.Images.Media.EXTERNAL_CONTENT_URI else return null, id)
        }
        // El selector de fotos da direcciones que no se pueden borrar: se busca la misma por nombre y peso
        val base = if (f.item.c == "video") MediaStore.Video.Media.EXTERNAL_CONTENT_URI else if (f.item.c == "foto") MediaStore.Images.Media.EXTERNAL_CONTENT_URI else return null
        return try {
            c.contentResolver.query(base, arrayOf(MediaStore.MediaColumns._ID), MediaStore.MediaColumns.SIZE + "=?", arrayOf(f.item.s.toString()), null)?.use { q ->
                if (q.count == 1 && q.moveToFirst()) ContentUris.withAppendedId(base, q.getLong(0)) else null }
        } catch (_: Exception) { null }
    }

    fun borrar(c: Context, cosas: List<Fuente>) = Zas.fondo.execute {
        var borradas = 0; val galeria = ArrayList<Uri>(); var no = 0
        for (f in cosas) {
            if (f !is FuenteUri) { if (f is FuenteArchivo && f.f.path.startsWith("/storage/") && f.f.delete()) borradas++ else if (!f.item.enOferta) no++; continue }
            val doc = try { DocumentsContract.isDocumentUri(c, f.uri) && f.uri.authority != "com.android.providers.media.documents" && DocumentsContract.deleteDocument(c.contentResolver, f.uri) } catch (_: Exception) { false }
            if (doc) { borradas++; continue }
            val g = deGaleria(c, f); if (g != null) galeria.add(g) else no++
        }
        if (galeria.isNotEmpty()) {
            val pedir = confirmar
            if (Build.VERSION.SDK_INT >= 30 && pedir != null) { val p = MediaStore.createDeleteRequest(c.contentResolver, galeria); Zas.principal.post { pedir(p) } }
            else for (u in galeria) try { if (c.contentResolver.delete(u, null, null) > 0) borradas++ else no++ } catch (_: Exception) { no++ }
        }
        if (no > 0) Zas.decir(if (no == 1) "Una cosa no se pudo borrar: Android no deja desde aquí" else "$no cosas no se pudieron borrar: Android no deja desde aquí")
        else if (borradas > 0) Zas.decir("Listo, se borró de este teléfono")
    }
}

// ---------------------------------------------------------------- lista compartida

/** La lista (mandado, pendientes) se junta sola con los aparatos de confianza cuando se ven. */
object ListaZas {
    var n by mutableIntStateOf(0)
    lateinit var lista: Lista; private set
    private val cuando = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val va = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun cargar(c: Context) { lista = Lista(File(c.filesDir, "lista.json")) { Zas.principal.post { n++ } } }
    fun cambiada() { cuando.clear(); sincronizar() }
    fun sincronizar() {
        if (!::lista.isInitialized || lista.mapa().isEmpty() && n == 0) return
        for (e in Zas.equipos.values.toList()) {
            if (e.id !in Zas.ajustes.confianza || e.tipo == "nube" || System.currentTimeMillis() - (cuando[e.id] ?: 0) < 120_000 || !va.add(e.id)) continue
            cuando[e.id] = System.currentTimeMillis()
            Zas.fondo.execute { try { Zas.nodo.emparejarLista(Zas.canal(e), lista) } catch (x: Exception) { Zas.anota("lista con ${e.nombre}: ${x.message}") } finally { va.remove(e.id) } }
        }
    }
}
