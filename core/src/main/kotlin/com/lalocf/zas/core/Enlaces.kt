package com.lalocf.zas.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong

/** Un enlace ya creado. [dueno] es lo que permite borrarlo; solo lo tiene este aparato. */
data class Enlace(val url: String, val id: String, val coleccion: Boolean, val dueno: String, val caduca: Long, val nombre: String, val bytes: Long, val clave: Boolean) {
    val vivo get() = caduca > System.currentTimeMillis()
    fun mapa() = mapOf("u" to url, "i" to id, "c" to coleccion, "d" to dueno, "f" to caduca, "n" to nombre, "b" to bytes, "p" to clave)
    companion object { fun de(o: Map<String, Any?>) = Enlace(o.s("u") ?: "", o.s("i") ?: "", o["c"] == true, o.s("d") ?: "", o.n("f"), o.s("n") ?: "", o.n("b"), o["p"] == true) }
}

/**
 * Enlaces para quien está lejos. Usa la API pública y gratuita de storage.to (https://storage.to/docs/api):
 * los archivos se suben ahí, se descargan desde su página y se borran solos al vencer.
 */
class Enlaces(private val visitante: String, private val base: String = "https://storage.to/api") {
    class Limite(val dias: Int, val clave: String?, val descargas: Int?)

    /** No acepta estos tipos de archivo; se dice antes de subir nada. */
    fun rechazados(l: List<Item>) = l.filter { it.c == "app" || it.n.substringAfterLast('.', "").lowercase() in NO }

    private fun pedir(m: String, ruta: String, dueno: String?, vararg p: Pair<String, Any?>): Map<String, Any?> {
        var ultimo: IOException? = null
        for (i in 0..2) {
            val c = URL(base + ruta).openConnection() as HttpURLConnection
            try {
                c.requestMethod = m; c.connectTimeout = 12_000; c.readTimeout = 40_000; c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("X-Visitor-Token", visitante); c.setRequestProperty("User-Agent", AGENTE); dueno?.let { c.setRequestProperty("X-Owner-Token", it) }
                if (m == "POST") { val b = Json.texto(mapOf(*p)).toByteArray(); c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.setFixedLengthStreamingMode(b.size); c.outputStream.use { it.write(b) } }
                val cod = c.responseCode; val t = (if (cod < 400) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
                val o = try { Json.objeto(t) } catch (_: IllegalArgumentException) { emptyMap() }
                if (cod < 400) return o
                if (cod == 429) { val e = c.getHeaderField("Retry-After")?.toLongOrNull() ?: 5; if (e > 20) throw Nodo.Avisado("Hoy ya se hicieron muchos enlaces desde esta red. Intenta más tarde"); Thread.sleep(e * 1000); continue }
                if (cod < 500) throw Nodo.Avisado("No se pudo crear el enlace: ${o.s("error") ?: "error $cod"}")
                ultimo = IOException("error $cod")
            } catch (e: Nodo.Avisado) { throw e } catch (e: IOException) { ultimo = e } finally { c.disconnect() }
            Thread.sleep(800L * (i + 1))
        }
        throw Nodo.Avisado("No se pudo crear el enlace. Revisa tu internet", ultimo)
    }

    private fun poner(url: String, f: Fuente, desde: Long, cuanto: Long, tipo: String?, cab: Map<*, *>?, suma: (Long) -> Unit, seguir: () -> Unit): String {
        var puesto = 0L; val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "PUT"; c.doOutput = true; c.connectTimeout = 15_000; c.readTimeout = 90_000; c.setFixedLengthStreamingMode(cuanto)
            if (tipo != null) c.setRequestProperty("Content-Type", tipo); cab?.forEach { (k, v) -> c.setRequestProperty(k.toString(), (v as? List<*>)?.firstOrNull()?.toString() ?: v.toString()) }
            f.abrir(desde).use { e -> c.outputStream.use { o -> val b = ByteArray(64 * 1024); while (puesto < cuanto) { seguir(); val k = e.read(b, 0, minOf(b.size.toLong(), cuanto - puesto).toInt()); if (k <= 0) throw Nodo.FuenteRota("${f.item.n.substringAfterLast('/')} cambió mientras se subía"); o.write(b, 0, k); puesto += k; suma(k.toLong()) } } }
            if (c.responseCode >= 300) throw IOException("al subir: ${c.responseCode}"); return c.getHeaderField("ETag") ?: ""
        } catch (e: IOException) { suma(-puesto); throw e } finally { c.disconnect() }
    }

    /** Sube todo. Los archivos grandes van en pedazos, cuatro a la vez, para llenar la conexión. */
    fun crear(fuentes: List<Fuente>, nombre: String, lim: Limite, t: Traspaso): Enlace {
        val cuenta = AtomicLong(); fun suma(n: Long) { t.hecho = cuenta.addAndGet(n); t.medir() }
        fun seguir() { if (t.cancelado) throw Alto(false); while (t.pausaMia && !t.cancelado) Thread.sleep(200) }
        val col = if (fuentes.size > 1) pedir("POST", "/collection", null, "expected_file_count" to fuentes.size) else null
        @Suppress("UNCHECKED_CAST") fun Map<String, Any?>.o(k: String) = this[k] as? Map<String, Any?> ?: throw IOException("respuesta rara de storage.to")
        var archivo: Map<String, Any?>? = null; var dueno = col?.s("owner_token") ?: ""
        val hilos = Executors.newFixedThreadPool(4)
        try {
            for (f in fuentes) {
                seguir(); val i = f.item; val n = i.n.replace('/', '-').takeLast(200); val tipo = i.m.ifEmpty { "application/octet-stream" }
                val ini = pedir("POST", "/upload/init", null, "filename" to n, "content_type" to tipo, "size" to i.s); val r2 = ini.s("r2_key") ?: throw IOException("sin llave")
                fun <T> insistir(x: (Int) -> T): T { var k = 0; while (true) try { return x(k) } catch (e: IOException) { if (e is Alto || e is Nodo.FuenteRota || ++k > 4) throw e; seguir(); Thread.sleep(900L * k) } }
                if (ini.s("type") == "multipart") {
                    val sub = ini.s("upload_id")!!; val tok = ini.s("owner_token"); val tam = ini.n("part_size"); val total = ini.n("total_parts").toInt()
                    if (tam <= 0 || total <= 0) throw IOException("pedazos raros")
                    val urls = java.util.concurrent.ConcurrentHashMap<Int, String>(); (ini["initial_urls"] as? Map<*, *>)?.forEach { (k, v) -> urls[k.toString().toInt()] = v.toString() }
                    fun url(k: Int, nueva: Boolean): String { if (!nueva) urls[k]?.let { return it }
                        synchronized(urls) { if (!nueva) urls[k]?.let { return it }; pedir("POST", "/upload/parts", tok, "upload_id" to sub, "part_numbers" to (k..minOf(total, k + 15)).toList()).objetos("part_urls").forEach { urls[it.n("partNumber").toInt()] = it.s("url")!! }; return urls[k] ?: throw IOException("sin dirección para el pedazo") } }
                    try {
                        val partes = (1..total).map { k -> hilos.submit(Callable { val a = (k - 1) * tam; val e = insistir { v -> seguir(); poner(url(k, v > 0), f, a, minOf(tam, i.s - a), null, null, ::suma, ::seguir) }; mapOf("partNumber" to k, "etag" to e) }) }
                            .map { try { it.get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e } }
                        pedir("POST", "/upload/complete-multipart", tok, "upload_id" to sub, "parts" to partes)
                    } catch (e: Throwable) { hilos.shutdownNow(); try { pedir("POST", "/upload/abort", tok, "upload_id" to sub) } catch (_: Exception) {}; throw e }
                } else insistir { poner(ini.s("upload_url")!!, f, 0, i.s, tipo, ini["headers"] as? Map<*, *>, ::suma, ::seguir) }
                val c = pedir("POST", "/upload/confirm", null, "filename" to n, "size" to i.s, "content_type" to tipo, "r2_key" to r2, "collection_id" to col?.o("collection")?.s("id")); archivo = c.o("file"); if (col == null) dueno = c.s("owner_token") ?: ""
            }
        } catch (e: Throwable) { if (col != null) try { pedir("DELETE", "/collection/${col.o("collection").s("id")}", dueno) } catch (_: Exception) {}; throw e } finally { hilos.shutdownNow() }
        val que = col?.o("collection") ?: archivo!!; val id = que.s("id")!!; val r = (if (col != null) "/collection/" else "/file/") + id
        if (col != null) pedir("POST", "$r/ready", dueno)
        try {
            // Primero la contraseña: el enlace no debe salir de aquí sin ella
            if (lim.clave != null) pedir("POST", "$r/password", dueno, "password" to lim.clave)
            pedir("POST", "$r/expiry", dueno, "days" to lim.dias); if (lim.descargas != null) pedir("POST", "$r/max-downloads", dueno, "max_downloads" to lim.descargas)
        } catch (e: Exception) { try { pedir("DELETE", r, dueno) } catch (_: Exception) {}; throw e }
        val url = que.s("url")!!; if (!url.startsWith("https://storage.to/")) throw IOException("dirección rara: $url")
        return Enlace(url, id, col != null, dueno, System.currentTimeMillis() + lim.dias * 86_400_000L, nombre, fuentes.sumOf { it.item.s }, lim.clave != null)
    }
    fun borrar(e: Enlace) { pedir("DELETE", (if (e.coleccion) "/collection/" else "/file/") + e.id, e.dueno) }

    companion object { const val AGENTE = "Zas/0.2 (+https://github.com/LaloCF2/Share)"; val NO = setOf("apk", "apks", "ipa", "exe", "scr", "com", "pif") }
}
