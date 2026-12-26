package com.lalocf.zas.core

import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * El modo sin app: una página que solo existe mientras la persona la tiene abierta.
 * Hace falta la clave que va en el QR; sin ella el teléfono no contesta nada.
 */
class Web(private val nodo: Nodo) {
    @Volatile var clave: String? = null; private set
    @Volatile var ofrece: List<Fuente> = emptyList()
    @Volatile var visitas = 0; private set

    /** El álbum entre varios: lo que sube cada quien se ofrece a todos los demás. */
    class Aporte(val f: Fuente, val de: String)
    class Album(val nombre: String) { val cosas = java.util.concurrent.CopyOnWriteArrayList<Aporte>() }
    @Volatile var album: Album? = null
    /** La propia app, para dársela a alguien que no la tiene. */
    @Volatile var app: Fuente? = null
    /** Cómo volver a abrir algo que ya se guardó, y cómo sacarle una miniatura. Lo sabe cada sistema. */
    var reabrir: (Item, String) -> Fuente? = { _, _ -> null }
    var mini: (Fuente) -> ByteArray? = { null }
    private fun todo(): List<Aporte> = ofrece.map { Aporte(it, nodo.nombrePropio()) } + (album?.cosas ?: emptyList())

    fun abrir(): String { clave = codigo(5); visitas = 0; return clave!! }
    fun cerrar() { clave = null; ofrece = emptyList(); album = null; app = null }

    /** El mismo QR sirve para la cámara normal (abre la página) y para la app (se reconocen). */
    fun enlace(ip: String) = "http://$ip:${nodo.puerto}/${clave ?: ""}#" + if (app != null) "app" else if (album != null) "album" else nodo.yo.id

    private class Pet(val metodo: String, val ruta: String, val query: Map<String, String>, val cab: Map<String, String>, val cuerpo: InputStream)

    internal fun atender(s: Socket, ya: ByteArray, e: InputStream) {
        val pide = leer(ya, e) ?: return
        val o = s.getOutputStream().buffered(64 * 1024)
        fun cab(cod: String, tipo: String, largo: Long, vararg mas: String) {
            o.write(("HTTP/1.1 $cod\r\nContent-Type: $tipo\r\nContent-Length: $largo\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n" + mas.joinToString("") { "$it\r\n" } + "\r\n").toByteArray())
        }
        fun texto(cod: String, t: String, tipo: String = "text/plain; charset=utf-8", vararg mas: String) { val b = t.toByteArray(); cab(cod, tipo, b.size.toLong(), *mas); if (pide.metodo != "HEAD") o.write(b); o.flush() }

        val partes = pide.ruta.trim('/').split('/'); val k = clave
        if (k == null || !java.security.MessageDigest.isEqual(partes[0].toByteArray(), k.toByteArray())) {
            Thread.sleep(300)
            texto("404 Not Found", "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Zas</title><body style='font:18px system-ui;margin:3em auto;max-width:26em;padding:0 1.5em'><p>Esta página ya se cerró. Pide que abran otra vez <b>Sin app</b> en Zas y escanea el QR nuevo.", "text/html; charset=utf-8"); return
        }
        val lista = todo()
        when (partes.getOrNull(1) ?: "") {
            "" -> if (app != null && !pide.ruta.endsWith("/")) { texto("302 Found", "", "text/plain", "Location: /$k/") } else if (app != null) { visitas++; texto("200 OK", paginaApp.replace("{peso}", peso(app!!.item.s)).replace("{de}", nodo.nombrePropio().replace(Regex("[&<>\"']"), "")), "text/html; charset=utf-8", "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'") } else { visitas++; texto("200 OK", pagina, "text/html; charset=utf-8", "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:") }
            "lista" -> texto("200 OK", Json.texto(mapOf("de" to nodo.nombrePropio(), "album" to album?.nombre, "zip" to (Zip.peso(lista.map { it.f }.filter { !it.item.enOferta }) > 0), "items" to lista.map { it.f.item.mapa() + ("a" to it.de) })), "application/json; charset=utf-8")
            "f", "Zas.apk" -> {
                val f = if (partes[1] == "Zas.apk") app else partes.getOrNull(2)?.toIntOrNull()?.let { lista.getOrNull(it) }?.f
                if (f == null || f.item.enOferta) { texto("404 Not Found", "No está"); return }
                val total = f.item.s; var a = 0L; var z = total - 1; var parcial = false
                Regex("bytes=(\\d*)-(\\d*)").matchEntire(pide.cab["range"] ?: "")?.let { m ->
                    val (x, y) = m.destructured
                    if (x.isEmpty() && y.isNotEmpty()) a = maxOf(0, total - y.toLong()) else if (x.isNotEmpty()) { a = x.toLong(); if (y.isNotEmpty()) z = minOf(z, y.toLong()) }
                    parcial = x.isNotEmpty() || y.isNotEmpty()
                    if (a > z) { texto("416 Range Not Satisfiable", "", "text/plain", "Content-Range: bytes */$total"); return }
                }
                val n = URLEncoder.encode(f.item.n.substringAfterLast('/'), "UTF-8").replace("+", "%20")
                val mas = mutableListOf("Accept-Ranges: bytes", "Content-Disposition: attachment; filename*=UTF-8''$n")
                if (parcial) mas += "Content-Range: bytes $a-$z/$total"
                cab(if (parcial) "206 Partial Content" else "200 OK", if (Regex("[\\w.+-]+/[\\w.+-]+").matches(f.item.m)) f.item.m else "application/octet-stream", z - a + 1, *mas.toTypedArray())
                if (pide.metodo != "HEAD") {
                    val seg = a == 0L; val t = if (seg) Traspaso(codigo(8), true, NAVEGADOR, listOf(f.item)).also { it.estado = Estado.PASANDO; it.inicio = System.currentTimeMillis(); it.hecho = a; nodo.avisar(it) } else null
                    s.soTimeout = 0
                    try {
                        f.abrir(a).use { en -> val b = ByteArray(Canal.BLOQUE); var q = z - a + 1; while (q > 0) { if (clave != k || t?.cancelado == true) throw IOException("cerrado"); val r = en.read(b, 0, minOf(q, b.size.toLong()).toInt()); if (r < 0) throw IOException("corto"); o.write(b, 0, r); q -= r; t?.let { it.hecho += r; it.medir() } } }
                        o.flush(); t?.let { it.estado = Estado.LISTO }
                    } catch (x: IOException) { t?.let { it.estado = if (it.cancelado) Estado.CANCELADO else Estado.ERROR; it.error = "La descarga se cortó" }; s.close() }
                    t?.let { it.fin = System.currentTimeMillis(); nodo.avisar(it) }
                }
                o.flush()
            }
            "m" -> { val b = partes.getOrNull(2)?.toIntOrNull()?.let { lista.getOrNull(it) }?.f?.takeIf { it.item.c == "foto" || it.item.c == "video" }?.let { try { mini(it) } catch (_: Exception) { null } }
                if (b == null) { texto("404 Not Found", "No hay"); return }; cab("200 OK", "image/jpeg", b.size.toLong()); if (pide.metodo != "HEAD") o.write(b); o.flush() }
            "zip" -> {
                val l = lista.map { it.f }.filter { !it.item.enOferta }; val n = Zip.peso(l); if (n < 0 || l.isEmpty()) { texto("404 Not Found", "Descarga uno por uno"); return }
                cab("200 OK", "application/zip", n, "Content-Disposition: attachment; filename*=UTF-8''" + URLEncoder.encode(Item.limpiar(album?.nombre ?: "Zas").replace('/', ' '), "UTF-8").replace("+", "%20") + ".zip"); if (pide.metodo == "HEAD") { o.flush(); return }
                val t = Traspaso(codigo(8), true, NAVEGADOR, l.map { it.item }); t.estado = Estado.PASANDO; t.inicio = System.currentTimeMillis(); nodo.avisar(t); s.soTimeout = 0
                val k0 = k; try { Zip.escribir(l, o) { k -> if (k0 != clave || t.cancelado) throw IOException("cerrado"); t.hecho += k; t.medir() }; t.estado = Estado.LISTO } catch (x: IOException) { t.estado = if (t.cancelado) Estado.CANCELADO else Estado.ERROR; t.error = "La descarga se cortó"; s.close() }
                t.fin = System.currentTimeMillis(); nodo.avisar(t)
            }
            // Una página de otro sitio no puede mandar esta cabecera sin permiso, y aquí no se le da
            "subir" -> {
                if (pide.metodo != "POST" || pide.cab["x-zas"] != "1") { texto("405 Method Not Allowed", "No"); return }
                val largo = pide.cab["content-length"]?.toLongOrNull() ?: run { texto("411 Length Required", "No"); return }
                val m = pide.cab["content-type"] ?: ""; val enOferta = pide.query["c"] == "texto"
                val clase = if (enOferta) "texto" else if (m.startsWith("image/")) "foto" else if (m.startsWith("video/")) "video" else "archivo"
                if (enOferta) {
                    if (largo > 200_000) { texto("413 Payload Too Large", "Muy largo"); return }
                    val b = ByteArray(largo.toInt()); java.io.DataInputStream(pide.cuerpo).readFully(b); val v = String(b, Charsets.UTF_8).trim()
                    val c = if (Regex("https?://\\S+").matches(v)) "enlace" else "texto"
                    val t = Traspaso(codigo(8), false, NAVEGADOR, listOf(Item(v.take(60), 0, "text/plain", 0, c, v))); t.inicio = System.currentTimeMillis(); t.estado = Estado.LISTO; t.fin = t.inicio; nodo.avisar(t)
                    texto("200 OK", "ok"); return
                }
                val it = Item(Item.limpiar(pide.query["n"] ?: "archivo"), largo, m.take(120), pide.query["d"]?.toLongOrNull() ?: 0, clase)
                val autor = (pide.query["de"] ?: "").filter { x -> x >= ' ' }.trim().take(30); val t = Traspaso(codigo(8), false, if (autor.isEmpty()) NAVEGADOR else Persona("web", autor, "web"), listOf(it))
                if (album?.let { it.cosas.size >= 3000 } == true) { texto("507 Insufficient Storage", "Lleno"); return }
                if (largo > nodo.destino.libre() - 50_000_000L) { texto("507 Insufficient Storage", "No hay espacio"); return }
                t.inicio = System.currentTimeMillis(); t.estado = Estado.PASANDO; t.canal = null; nodo.avisar(t); s.soTimeout = 45_000
                try {
                    // Cada subida empieza de cero: el navegador no sabe continuar
                    nodo.destino.abrir("web", it, 0).use { sal -> val b = ByteArray(Canal.BLOQUE); while (t.hecho < largo) { if (t.cancelado || clave != k) throw Alto(false); val r = pide.cuerpo.read(b, 0, minOf(b.size.toLong(), largo - t.hecho).toInt()); if (r < 0) throw IOException("corto"); sal.write(b, 0, r); t.hecho += r; t.medir() } }
                    val lug = nodo.destino.terminar("web", it); t.lugares[0] = lug; album?.let { a -> reabrir(it, lug)?.let { f -> a.cosas.add(Aporte(f, autor.ifEmpty { "Alguien" })) } }; t.estado = Estado.LISTO; texto("200 OK", "ok")
                } catch (x: IOException) { t.estado = if (x is Alto) Estado.CANCELADO else Estado.ERROR; t.error = if (x is Alto) "Lo cancelaste" else "La subida se cortó"; s.close() }
                t.fin = System.currentTimeMillis(); nodo.avisar(t)
            }
            else -> texto("404 Not Found", "No está")
        }
    }

    private fun leer(ya: ByteArray, e: InputStream): Pet? {
        val b = java.io.ByteArrayOutputStream(); b.write(ya); var fin = 0
        while (fin < 4) { val c = e.read(); if (c < 0 || b.size() > 16_000) return null; b.write(c); fin = if ((fin % 2 == 0 && c == 13) || (fin % 2 == 1 && c == 10)) fin + 1 else if (c == 13) 1 else 0 }
        val l = String(b.toByteArray(), Charsets.ISO_8859_1).split("\r\n"); val p = l[0].split(' '); if (p.size < 3 || p[0] !in setOf("GET", "HEAD", "POST")) return null
        val dec = { s: String -> try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { "" } }
        val q = p[1].substringAfter('?', "").split('&').filter { it.contains('=') }.associate { dec(it.substringBefore('=')) to dec(it.substringAfter('=')) }
        return Pet(p[0], p[1].substringBefore('?'), q, l.drop(1).filter { it.contains(':') }.associate { it.substringBefore(':').lowercase().trim() to it.substringAfter(':').trim() }, e)
    }

    companion object {
        val NAVEGADOR = Persona("web", "Navegador", "web")
        val paginaApp: String by lazy { Web::class.java.getResourceAsStream("/zas-app.html")!!.readBytes().toString(Charsets.UTF_8) }
        val pagina: String by lazy { Web::class.java.getResourceAsStream("/zas-web.html")!!.readBytes().toString(Charsets.UTF_8) }
    }
}
