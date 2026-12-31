package com.lalocf.zas.core

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch

/** Para archivos normales: lo usan las pruebas y el programa de computadora. */
class FuenteArchivo(val f: File, clase: String = "archivo", nombre: String = f.name, mime: String = "application/octet-stream") : Fuente {
    override val item = Item(nombre, f.length(), mime, f.lastModified(), clase)
    override fun abrir(desde: Long): InputStream = f.inputStream().also { it.channel.position(desde) }
    override fun canal() = f.inputStream().channel
}

class DestinoCarpeta(val dir: File) : Destino {
    internal fun media(de: String, i: Item) = File(dir, ".medias/" + hex(sha("$de|${i.n}|${i.s}|${i.d}".toByteArray()).copyOf(8)))
    override fun avance(de: String, item: Item) = media(de, item).length()
    override fun abrir(de: String, item: Item, desde: Long): OutputStream {
        val f = media(de, item); f.parentFile.mkdirs(); val r = RandomAccessFile(f, "rw"); r.setLength(desde); r.seek(desde)
        return object : OutputStream() { override fun write(b: Int) = r.write(b); override fun write(b: ByteArray, o: Int, n: Int) = r.write(b, o, n); override fun close() = r.close() }
    }
    override fun terminar(de: String, item: Item): String {
        var f = File(dir, item.n); var k = 1; f.parentFile.mkdirs()
        while (f.exists()) f = File(dir, item.n.substringBeforeLast('.', item.n) + " (${k++})" + item.n.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" })
        val m = media(de, item); if (!m.exists()) m.createNewFile(); if (!m.renameTo(f)) throw java.io.IOException("no se pudo guardar"); return f.path
    }
    override fun libre() = dir.apply { mkdirs() }.usableSpace
}

/**
 * Un Zas de línea de comandos. Sirve para probar las apps contra otro aparato de verdad:
 *   recibir <carpeta>            espera y acepta todo; imprime lo que llega
 *   album <nombre> <fotos>       abre un álbum entre varios
 *   enlace <días> <archivos>     crea un enlace de verdad y luego lo borra
 *   nimbo <contraseña> <archivos> guarda en el Nimbo de esta red
 *   sonar <ip:puerto> <segundos> hace sonar a otro aparato
 *   mandar <ip:puerto> <cosas>   manda archivos, o textos que empiecen con "texto:"
 *   borra <ip:puerto> <seg> <foto> manda algo que se borra solo
 *   chat <ip:puerto> <texto>     manda un mensaje
 *   carpeta <ip:puerto> [cosas]  empareja la carpeta de ZAS_CARPETA, después de meterle esas cosas
 */
object Compa {
    @JvmStatic fun main(a: Array<String>) {
        val dir = File(if (a.getOrNull(0) == "recibir") a[1] else System.getProperty("java.io.tmpdir") + "/zas-compa"); dir.mkdirs()
        val fin = CountDownLatch(1); var bien = false; val compartida = System.getenv("ZAS_CARPETA")?.let { Carpeta(File(it)) }
        val lista by lazy { val f = File(dir, "lista.json"); var l: Lista? = null; l = Lista(f) { println("LISTA ${l?.todo()?.joinToString("|") { it.t }}") }; l!! }
        val llave = System.getenv("ZAS_LLAVE")?.let(::File)?.let { f -> if (f.exists()) Llave.desde(f.readText()) else Llave.nueva().also { f.writeText(it.guardar()) } } ?: Llave.nueva()
        val n = Nodo(llave, { System.getenv("ZAS_NOMBRE") ?: "Compu de prueba" }, "pc", DestinoCarpeta(dir), object : Oyente {
            override fun decidir(id: String) = true
            override fun oferta(e: Entrante) = e.responder(true)
            override fun conocido(p: Persona, ip: String, puerto: Int) = println("CONOCIDO ${p.nombre} $ip:$puerto")
            override fun suena(t: Timbre): Boolean { println("SUENA por ${t.con.nombre}"); return true }
            override fun callo(t: Timbre) = println("CALLO")
            override fun recados(p: Persona, l: List<Recado>): Boolean { l.forEach { println("CHAT ${p.nombre}: ${it.texto}") }; return true }
            override fun carpeta(p: Persona) = compartida
            override fun lista(p: Persona) = lista
            override fun pidenVivo(p: Persona, pide: Map<String, Any?>): Boolean { println("VIVO ${pide["q"]} de ${p.nombre}"); return pide["q"] == "sala" }
            override fun enVivo(v: Vivo, pide: Map<String, Any?>) { val s = Sala(System.getenv("ZAS_NOMBRE") ?: "Compu de prueba", false); s.alDice = { de, t -> println("DICE $de: $t") }; s.sumar(v) }
            override fun traspaso(t: Traspaso) {
                println("${if (t.envia) "ENVIO" else "RECIBO"} ${t.estado} ${t.con.nombre}: ${resumen(t.items)} ${t.hecho}/${t.total} pin=${t.pin} ${t.error ?: ""} ${t.items.mapNotNull { it.v }.joinToString("|").take(300)}")
                if (t.envia && !t.estado.vivo) { bien = t.estado == Estado.LISTO; println("${peso(t.total * 1000 / maxOf(1, t.fin - t.inicio))}/s"); fin.countDown() }
            }
        })
        // enlace <dias> <archivos>: crea un enlace de verdad, lo revisa y lo borra
        if (a.getOrNull(0) == "enlace") { val l = a.drop(2).map { FuenteArchivo(File(it)) }; val e = Enlaces("prueba-" + codigo(8)); var x: Enlace? = null
            val t = n.encargo(Persona("enlace", "Enlace", "enlace"), l.map { it.item }, null) { x = e.crear(l, "Prueba", Enlaces.Limite(a[1].toInt(), if (l.size > 1) "clave1234" else null, 5), it) }
            fin.await(); println("ENLACE ${x?.url} caduca=${x?.let { java.util.Date(it.caduca) }} causa=${t.causa}"); val u = x ?: System.exit(1).let { return }
            fun cod() = (java.net.URL(u.url).openConnection() as java.net.HttpURLConnection).run { setRequestProperty("User-Agent", Enlaces.AGENTE); responseCode }
            println("página: ${cod()}"); e.borrar(u); Thread.sleep(1500); println("borrado, página: ${cod()}"); System.exit(0) }
        if (a.getOrNull(0) == "nimbo") { val nb = (Nimbo.buscar().firstOrNull() ?: Nimbo("127.0.0.1", 4849, "", "Nimbo", null)).entrar(a[1], "prueba"); println("NIMBO ${nb.nombre} ${nb.ip}:${nb.puerto}"); val l = a.drop(2).map { FuenteArchivo(File(it)) }; n.encargo(Persona("nimbo", nb.nombre, "nube"), l.map { it.item }, null) { nb.subir(l, it) }; fin.await(); System.exit(if (bien) 0 else 1) }
        n.encender(); println("ZAS puerto=${n.puerto} id=${n.yo.id}")
        if (a.getOrNull(0) == "album") { n.web.abrir(); n.web.album = Web.Album(a[1]); n.web.reabrir = { i, l -> FuenteArchivo(File(l), i.c, i.n, i.m) }; n.web.mini = { f -> (f as? FuenteArchivo)?.f?.readBytes() }
            n.web.ofrece = a.drop(2).map { FuenteArchivo(File(it), "foto", mime = "image/png") }; println("ALBUM ${n.web.enlace("127.0.0.1")}"); Thread.currentThread().join() }
        if (a.getOrNull(0) == "recibir") { Thread.currentThread().join() }
        val (ip, p) = a[1].split(":")
        if (a[0] == "sonar") { val x = CountDownLatch(1); var r = ""; val para = n.sonar({ n.abrir(listOf(ip), p.toInt(), null) }) { println("TIMBRE $it"); r = it; if (it != "sonando") x.countDown() }; x.await(a[2].toLong(), java.util.concurrent.TimeUnit.SECONDS); para(); Thread.sleep(600); System.exit(if (r in setOf("sonando", "listo")) 0 else 1) }
        if (a[0] == "chat") { println("CHAT ${n.platicar(n.abrir(listOf(ip), p.toInt(), null), listOf(Recado(codigo(6), a[2], System.currentTimeMillis())))}"); System.exit(0) }
        if (a[0] == "carpeta") { a.drop(2).forEach { compartida!!.meter(FuenteArchivo(File(it)), "Compu") }; println("CARPETA ${n.emparejar(n.abrir(listOf(ip), p.toInt(), null), compartida!!)} ${compartida.lista().map { it.n }}"); System.exit(0) }
        val borra = if (a[0] == "borra") a[2].toInt() else 0
        val f = a.drop(if (borra > 0) 3 else 2).map { if (it.startsWith("texto:")) FuenteTexto(Item(it.drop(6).take(60), 0, "text/plain", 0, if (it.drop(6).startsWith("http")) "enlace" else "texto", it.drop(6))) else FuenteArchivo(File(it), when (it.substringAfterLast('.')) { "png", "jpg" -> "foto"; "mp4" -> "video"; else -> "archivo" }, mime = when (it.substringAfterLast('.')) { "png" -> "image/png"; "jpg" -> "image/jpeg"; else -> "application/octet-stream" }) }
        n.vista = { x, _ -> (x as? FuenteArchivo)?.f?.takeIf { it.length() < 900_000 }?.readBytes() }
        n.enviar(Persona("", "", ""), f, null, Modo(borra), n.directo(listOf(ip), p.toInt(), null)); fin.await(); Thread.sleep(200); System.exit(if (bien) 0 else 1)
    }
}
