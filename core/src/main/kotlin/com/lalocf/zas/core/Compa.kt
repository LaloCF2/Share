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
}

class DestinoCarpeta(val dir: File) : Destino {
    private fun medias(de: String, i: Item) = File(dir, ".medias/" + hex(sha("$de|${i.n}|${i.s}|${i.d}".toByteArray()).copyOf(8)))
    override fun avance(de: String, item: Item) = medias(de, item).length()
    override fun abrir(de: String, item: Item, desde: Long): OutputStream {
        val f = medias(de, item); f.parentFile.mkdirs(); val r = RandomAccessFile(f, "rw"); r.setLength(desde); r.seek(desde)
        return object : OutputStream() { override fun write(b: Int) = r.write(b); override fun write(b: ByteArray, o: Int, n: Int) = r.write(b, o, n); override fun close() = r.close() }
    }
    override fun terminar(de: String, item: Item): String {
        var f = File(dir, item.n); var k = 1; f.parentFile.mkdirs()
        while (f.exists()) f = File(dir, item.n.substringBeforeLast('.', item.n) + " (${k++})" + item.n.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" })
        val m = medias(de, item); if (!m.exists()) m.createNewFile(); if (!m.renameTo(f)) throw java.io.IOException("no se pudo guardar"); return f.path
    }
    override fun libre() = dir.apply { mkdirs() }.usableSpace
}

/**
 * Un Zas de línea de comandos. Sirve para probar las apps contra otro aparato de verdad:
 *   recibir <carpeta>            espera y acepta todo; imprime lo que llega
 *   mandar <ip:puerto> <cosas>   manda archivos, o textos que empiecen con "texto:"
 */
object Compa {
    @JvmStatic fun main(a: Array<String>) {
        val dir = File(if (a.getOrNull(0) == "recibir") a[1] else System.getProperty("java.io.tmpdir") + "/zas-compa"); dir.mkdirs()
        val fin = CountDownLatch(1); var bien = false
        val n = Nodo(Llave.nueva(), { System.getenv("ZAS_NOMBRE") ?: "Compu de prueba" }, "pc", DestinoCarpeta(dir), object : Oyente {
            override fun decidir(id: String) = true
            override fun oferta(e: Entrante) = e.responder(true)
            override fun traspaso(t: Traspaso) {
                println("${if (t.envia) "ENVIO" else "RECIBO"} ${t.estado} ${t.con.nombre}: ${resumen(t.items)} ${t.hecho}/${t.total} pin=${t.pin} ${t.error ?: ""} ${t.items.mapNotNull { it.v }.joinToString("|").take(300)}")
                if (t.envia && !t.estado.vivo) { bien = t.estado == Estado.LISTO; println("${peso(t.total * 1000 / maxOf(1, t.fin - t.inicio))}/s"); fin.countDown() }
            }
        })
        n.encender(); println("ZAS puerto=${n.puerto} id=${n.yo.id}")
        if (a.getOrNull(0) == "recibir") { Thread.currentThread().join() }
        val (ip, p) = a[1].split(":")
        val f = a.drop(2).map { if (it.startsWith("texto:")) FuenteTexto(Item(it.drop(6).take(60), 0, "text/plain", 0, if (it.drop(6).startsWith("http")) "enlace" else "texto", it.drop(6))) else FuenteArchivo(File(it), when (it.substringAfterLast('.')) { "png", "jpg" -> "foto"; "mp4" -> "video"; else -> "archivo" }, mime = when (it.substringAfterLast('.')) { "png" -> "image/png"; "jpg" -> "image/jpeg"; else -> "application/octet-stream" }) }
        n.enviar(Persona("", "", ""), f, null, n.directo(listOf(ip), p.toInt(), null)); fin.await(); Thread.sleep(200); System.exit(if (bien) 0 else 1)
    }
}
