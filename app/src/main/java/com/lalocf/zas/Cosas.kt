package com.lalocf.zas

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import com.lalocf.zas.core.*
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Algo que está en otra app (galería, archivos…) y se lee desde ahí, sin copiarlo. */
class FuenteUri(private val c: Context, val uri: Uri, override val item: Item) : Fuente {
    override fun canal(): java.nio.channels.FileChannel? = try { c.contentResolver.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it).channel } } catch (_: Exception) { null }
    override fun abrir(desde: Long): InputStream {
        try { c.contentResolver.openFileDescriptor(uri, "r")?.let { val e = ParcelFileDescriptor.AutoCloseInputStream(it); if (desde > 0) e.channel.position(desde); return e } } catch (_: Exception) {}
        val e = c.contentResolver.openInputStream(uri) ?: throw IOException("no abre"); var q = desde
        while (q > 0) { val n = e.skip(q); if (n <= 0) throw IOException("no salta"); q -= n }; return e
    }
}

object Cosas {
    private fun cache(c: Context) = File(c.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }
    private fun mime(n: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(n.substringAfterLast('.', "").lowercase())
    fun clase(m: String, n: String) = when { m.startsWith("image/") -> "foto"; m.startsWith("video/") -> "video"; m.contains("vcard") || n.endsWith(".vcf", true) -> "contacto"; n.endsWith(".apk", true) || n.endsWith(".apks", true) -> "app"; else -> "archivo" }

    /** Puede tardar si el archivo está en la nube: se llama fuera de la pantalla. */
    fun deUri(c: Context, u: Uri, nombre: String? = null): Fuente? = try {
        // Con esto se puede volver a mandar otro día; no todas las apps lo permiten
        try { c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        var n = nombre; var s = -1L
        if (u.scheme == "content") try { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { q -> if (q.moveToFirst()) { if (n == null) n = q.getString(0); if (!q.isNull(1)) s = q.getLong(1) } } } catch (_: Exception) {}
        val m = c.contentResolver.getType(u) ?: mime(n ?: u.path ?: "") ?: "application/octet-stream"
        var nom = n ?: u.lastPathSegment?.substringAfterLast('/') ?: "archivo"
        if (!nom.contains('.')) MimeTypeMap.getSingleton().getExtensionFromMimeType(m)?.let { nom += ".$it" }
        val real = try { c.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } ?: -1 } catch (_: Exception) { -1L }
        if (real >= 0) s = real
        if (real < 0) { // No se sabe cuánto pesa hasta bajarlo
            val f = File(cache(c), nom.substringAfterLast('/')); c.contentResolver.openInputStream(u)!!.use { e -> f.outputStream().use { e.copyTo(it, 256 * 1024) } }
            FuenteArchivo(f, clase(m, nom), nom, m)
        } else FuenteUri(c, u, Item(Item.limpiar(nom), s, m, 0, clase(m, nom)))
    } catch (_: Exception) { null }

    fun direccion(f: Fuente): String = when (f) { is FuenteUri -> f.uri.toString(); is FuenteArchivo -> f.f.path; else -> "" }
    fun reabrir(c: Context, i: Item, d: String): Fuente? { if (i.enOferta) return FuenteTexto(i); if (d.isEmpty()) return null
        return try { val f = if (d.startsWith("content:")) FuenteUri(c, Uri.parse(d), i) else object : Fuente { override val item = i; override fun abrir(desde: Long) = File(d).inputStream().also { it.channel.position(desde) } }; f.abrir(0).close(); f } catch (_: Exception) { null } }
    /** Un texto o un enlace que va a un lugar donde solo caben archivos. */
    fun comoArchivo(c: Context, i: Item): Fuente { val f = File(cache(c), if (i.c == "enlace") "Enlace.txt" else if (i.c == "lugar") "Ubicación.txt" else if (i.c == "wifi") "Wi-Fi.txt" else "Texto.txt"); f.writeText(if (i.c == "wifi") Acciones.wifiDe(i).let { "Red: ${it.first}\nContraseña: ${it.second}" } else i.v ?: ""); return FuenteArchivo(f, mime = "text/plain") }
    fun hayFunkVault(c: Context) = try { c.packageManager.getPackageInfo("com.lalocf.funkvault", 0); true } catch (_: Exception) { false }
    /** Un zip se revisa por dentro; un .rar o .7z no se puede abrir aquí, así que se le deja a FunkVault. */
    fun esMod(c: Context, i: Item, l: String): Boolean { if (!hayFunkVault(c)) return false; if (!i.n.endsWith(".zip", true)) return true
        return try { if (l.startsWith("content:")) c.contentResolver.openFileDescriptor(Uri.parse(l), "r")!!.use { d -> java.io.FileInputStream(d.fileDescriptor).use { Mods.parece(Zip.indice(it.channel)) } } else File(l).inputStream().use { Mods.parece(Zip.indice(it.channel)) } } catch (_: Exception) { false } }

    fun carpeta(c: Context, arbol: Uri): List<Fuente> {
        val l = ArrayList<Fuente>(); val raiz = DocumentsContract.getTreeDocumentId(arbol)
        fun hijos(id: String, ruta: String, hondo: Int) {
            if (hondo > 11 || l.size > 5000) return
            c.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(arbol, id), arrayOf("document_id", "_display_name", "mime_type", "_size", "last_modified"), null, null, null)?.use { q ->
                while (q.moveToNext()) { val n = q.getString(1) ?: continue; val m = q.getString(2) ?: ""
                    if (m == DocumentsContract.Document.MIME_TYPE_DIR) hijos(q.getString(0), "$ruta/$n", hondo + 1)
                    // Dentro de una carpeta todo viaja como archivo, para que llegue con el mismo orden
                    else l.add(FuenteUri(c, DocumentsContract.buildDocumentUriUsingTree(arbol, q.getString(0)), Item(Item.limpiar("$ruta/$n"), q.getLong(3), m, q.getLong(4), "archivo"))) }
            }
        }
        val nombre = c.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(arbol, raiz), arrayOf("_display_name"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Carpeta"
        try { hijos(raiz, nombre, 0) } catch (_: Exception) {}; return l
    }

    fun contacto(c: Context, u: Uri): Fuente? = try {
        c.contentResolver.query(u, arrayOf(ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { q ->
            if (!q.moveToFirst()) null else {
                val n = q.getString(1) ?: "Contacto"; val f = File(cache(c), Item.limpiar(n.replace('/', ' ')) + ".vcf")
                c.contentResolver.openInputStream(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, q.getString(0)))!!.use { e -> f.outputStream().use { e.copyTo(it) } }
                FuenteArchivo(f, "contacto", f.name, "text/x-vcard")
            }
        }
    } catch (_: Exception) { null }

    fun texto(t: String): Fuente {
        val v = t.trim(); val enlace = Regex("(?i)https?://\\S+").matches(v) || Regex("(?i)(www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(com|mx|org|net|io|gg|tv|app|dev)(/\\S*)?").matches(v)
        return FuenteTexto(Item(v.take(60).replace('\n', ' '), 0, "text/plain", 0, if (enlace) "enlace" else "texto", if (enlace && !v.contains("://")) "https://$v" else v))
    }
    fun textoLargo(c: Context, t: String): Fuente { if (t.length < 60_000) return texto(t); val f = File(cache(c), "Texto.txt"); f.writeText(t); return FuenteArchivo(f, "archivo", mime = "text/plain") }
    fun wifi(red: String, clave: String): Fuente = FuenteTexto(Item(red, 0, "", 0, "wifi", Json.texto(mapOf("s" to red, "p" to clave))))
    fun lugar(la: Double, lo: Double): Fuente = FuenteTexto(Item("Ubicación", 0, "", 0, "lugar", "%.6f,%.6f".format(java.util.Locale.US, la, lo)))

    class AppInfo(val nombre: String, val paquete: String, val bytes: Long, val rutas: List<String>)
    fun apps(c: Context): List<AppInfo> {
        val pm = c.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
            .mapNotNull { a -> val r = listOfNotNull(a.sourceDir) + (a.splitSourceDirs ?: emptyArray()); if (r.isEmpty()) null else AppInfo(a.loadLabel(pm).toString(), a.packageName, r.sumOf { File(it).length() }, r) }.sortedBy { it.nombre.lowercase() }
    }
    /** Una app partida en pedazos (casi todas las de Play Store) viaja junta en un .apks, que Zas sabe instalar. */
    fun app(c: Context, a: AppInfo): Fuente {
        val n = Item.limpiar(a.nombre.replace('/', ' ')); if (a.rutas.size == 1) return FuenteArchivo(File(a.rutas[0]), "app", "$n.apk", "application/vnd.android.package-archive")
        val f = File(cache(c), "$n.apks")
        java.util.zip.ZipOutputStream(f.outputStream().buffered(1 shl 18)).use { z -> z.setLevel(0); for (r in a.rutas) { val x = File(r); z.putNextEntry(java.util.zip.ZipEntry(x.name)); x.inputStream().use { it.copyTo(z, 1 shl 18) }; z.closeEntry() } }
        return FuenteArchivo(f, "app", "$n.apks")
    }
}

object Miniaturas {
    private val memoria = object : android.util.LruCache<String, Bitmap>(80) {}
    fun de(c: Context, f: Fuente, lado: Int = 256): Bitmap? = (f as? FuenteUri)?.let { de(c, it.uri, f.item.c, lado) } ?: (f as? FuenteArchivo)?.takeIf { it.item.c == "foto" }?.let { achicar({ it.f.inputStream() }, lado) }
    fun de(c: Context, u: Uri, clase: String, lado: Int = 256): Bitmap? {
        val k = "$u@$lado"; memoria.get(k)?.let { return it }
        val b = (try { if (Build.VERSION.SDK_INT >= 29 && u.scheme == "content") c.contentResolver.loadThumbnail(u, android.util.Size(lado, lado), null) else null } catch (_: Exception) { null })
            ?: (if (clase == "foto") achicar({ c.contentResolver.openInputStream(u)!! }, lado) else null) ?: (if (clase == "video") try { android.media.MediaMetadataRetriever().run { setDataSource(c, u); getFrameAtTime(1_000_000).also { release() } } } catch (_: Exception) { null } else null)
        if (b != null && lado <= 400) memoria.put(k, b); return b
    }
    fun jpeg(c: Context, f: Fuente, lado: Int): ByteArray? = de(c, f, lado)?.let { b -> val e = lado.toFloat() / maxOf(b.width, b.height, lado); val p = if (e < 1f) Bitmap.createScaledBitmap(b, maxOf(1, (b.width * e).toInt()), maxOf(1, (b.height * e).toInt()), true) else b; java.io.ByteArrayOutputStream().also { p.compress(Bitmap.CompressFormat.JPEG, if (lado > 500) 84 else 74, it) }.toByteArray() }
    private fun achicar(abre: () -> InputStream, lado: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; abre().use { BitmapFactory.decodeStream(it, null, o) }
        o.inSampleSize = maxOf(1, minOf(o.outWidth, o.outHeight) / lado); o.inJustDecodeBounds = false; abre().use { BitmapFactory.decodeStream(it, null, o) }
    } catch (_: Exception) { null }
    fun enTexto(c: Context, f: Fuente): String? = try {
        de(c, f, 320)?.let { b -> val e = 320f / maxOf(b.width, b.height, 320); val p = Bitmap.createScaledBitmap(b, maxOf(1, (b.width * e).toInt()), maxOf(1, (b.height * e).toInt()), true); val o = java.io.ByteArrayOutputStream(); p.compress(Bitmap.CompressFormat.JPEG, 72, o); Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP).takeIf { it.length < 60_000 } }
    } catch (_: Exception) { null }
    fun deTexto(t: String?): Bitmap? = try { t?.let { val b = Base64.decode(it, Base64.DEFAULT); val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth > 1200 || o.outHeight > 1200) null else BitmapFactory.decodeByteArray(b, 0, b.size) } } catch (_: Exception) { null }
}

/** Guarda lo recibido: fotos y videos en la galería, lo demás en Descargas/Zas. */
class Guardado(private val c: Context) : Destino {
    private val p = c.getSharedPreferences("medias", Context.MODE_PRIVATE)
    @Suppress("DEPRECATION") private val viejo by lazy { DestinoCarpeta(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zas")) }
    private val moderno = Build.VERSION.SDK_INT >= 29
    private fun clave(de: String, i: Item) = hex(sha("$de|${i.n}|${i.s}|${i.d}".toByteArray()).copyOf(10))

    private fun previo(k: String): Uri? = p.getString(k, null)?.let(Uri::parse)
    override fun avance(de: String, item: Item): Long {
        if (!moderno) return viejo.avance(de, item)
        val k = clave(de, item); val u = previo(k) ?: return 0
        return try { c.contentResolver.openFileDescriptor(u, "r")!!.use { it.statSize } } catch (_: Exception) { p.edit().remove(k).apply(); 0 }
    }
    override fun abrir(de: String, item: Item, desde: Long): OutputStream {
        if (!moderno) return viejo.abrir(de, item, desde)
        val k = clave(de, item); val u = (if (desde > 0) previo(k) else null) ?: crear(item).also { p.edit().putString(k, it.toString()).apply() }
        val d = c.contentResolver.openFileDescriptor(u, "rw") ?: throw IOException("no se pudo guardar"); val f = FileOutputStream(d.fileDescriptor); f.channel.truncate(desde); f.channel.position(desde)
        return object : OutputStream() { override fun write(b: Int) = f.write(b); override fun write(b: ByteArray, o: Int, n: Int) = f.write(b, o, n); override fun close() { f.close(); d.close() } }
    }
    @SuppressLint("InlinedApi") private fun crear(i: Item): Uri {
        val r = c.contentResolver; val sub = i.n.substringBeforeLast('/', ""); val nom = i.n.substringAfterLast('/')
        val g = Zas.ajustes.galeria && sub.isEmpty(); val ext = MimeTypeMap.getSingleton().getMimeTypeFromExtension(nom.substringAfterLast('.', "").lowercase())
        fun meter(col: Uri, carpeta: String, m: String?) = r.insert(col, ContentValues().apply { put("_display_name", nom); if (m != null) put("mime_type", m); put("relative_path", carpeta); put("is_pending", 1); if (i.d > 0 && col != MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)) put("datetaken", i.d); put("date_expires", System.currentTimeMillis() / 1000 + 7 * 86400) })
        val v = MediaStore.VOLUME_EXTERNAL_PRIMARY
        try { if (g && ext?.startsWith("image/") == true) meter(MediaStore.Images.Media.getContentUri(v), "Pictures/Zas", ext)?.let { return it }
            if (g && ext?.startsWith("video/") == true) meter(MediaStore.Video.Media.getContentUri(v), "Movies/Zas", ext)?.let { return it } } catch (_: Exception) {}
        return meter(MediaStore.Downloads.getContentUri(v), "Download/Zas" + (if (sub.isEmpty()) "" else "/$sub"), ext ?: "application/octet-stream") ?: throw IOException("no se pudo guardar")
    }
    override fun terminar(de: String, item: Item): String {
        if (!moderno) return viejo.terminar(de, item).also { android.media.MediaScannerConnection.scanFile(c, arrayOf(it), null, null) }
        val k = clave(de, item); val u = previo(k) ?: throw IOException("no se pudo guardar")
        c.contentResolver.update(u, ContentValues().apply { put("is_pending", 0); putNull("date_expires") }, null, null); p.edit().remove(k).apply(); return u.toString()
    }
    private val tengo = Tengo(c)
    override fun yaTengo(de: String, item: Item) = tengo.hay(clave(de, item))
    override fun anotar(de: String, item: Item, lugar: String) = tengo.pon(clave(de, item), lugar)
    @Suppress("DEPRECATION") override fun libre() = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
}
