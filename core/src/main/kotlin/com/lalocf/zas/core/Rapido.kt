package com.lalocf.zas.core

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.concurrent.thread

/**
 * Lee por adelantado en otro hilo: mientras un bloque se cifra y sale por la red, el siguiente ya se está leyendo.
 * Cada bloque trae libre el primer byte, para el tipo de registro.
 */
internal class Adelanto(private val en: InputStream, private val falta: Long, private val tam: Int) : Closeable {
    class Bloque(val b: ByteArray, val n: Int)
    private val llenos = ArrayBlockingQueue<Bloque>(3); private val libres = ArrayBlockingQueue<ByteArray>(5)
    @Volatile private var alto = false
    private val hilo = thread(name = "zas-lee", isDaemon = true) {
        var queda = falta
        try {
            while (queda > 0 && !alto) {
                val b = libres.poll() ?: ByteArray(tam + 1); val quiero = minOf(tam.toLong(), queda).toInt(); var n = 0
                while (n < quiero) { val k = try { en.read(b, 1 + n, quiero - n) } catch (_: IOException) { -1 }; if (k <= 0) break; n += k }
                queda -= n; if (!pon(Bloque(b, n)) || n < quiero) break
            }
        } catch (_: Exception) { pon(Bloque(ByteArray(1), 0)) }
    }
    private fun pon(x: Bloque): Boolean { while (!alto) try { if (llenos.offer(x, 100, TimeUnit.MILLISECONDS)) return true } catch (_: InterruptedException) { return false }; return false }
    /** El siguiente bloque. Uno con menos de lo pedido significa que el archivo cambió. */
    fun toma(): Bloque { while (true) { llenos.poll(100, TimeUnit.MILLISECONDS)?.let { return it }; if (!hilo.isAlive && llenos.isEmpty()) return Bloque(ByteArray(1), 0) } }
    fun devuelve(x: Bloque) { if (x.b.size > 1) libres.offer(x.b) }
    override fun close() { alto = true; llenos.clear(); try { hilo.join(2000) } catch (_: InterruptedException) {}; try { en.close() } catch (_: IOException) {} }
}

/**
 * Escribe al disco en otro hilo, para que la red no se quede esperando a la memoria del teléfono.
 * Al cerrar termina de escribir todo lo que le dieron: lo que quede a medias sirve para continuar.
 */
internal class Escritor(private val sal: OutputStream) : Closeable {
    private class Bloque(val b: ByteArray, val n: Int)
    private val cola = ArrayBlockingQueue<Bloque>(6); private val libres = ArrayBlockingQueue<ByteArray>(8)
    @Volatile private var falla: Exception? = null; @Volatile private var fin = false
    private val hilo = thread(name = "zas-escribe", isDaemon = true) {
        while (true) {
            val x = cola.poll(50, TimeUnit.MILLISECONDS) ?: if (fin && cola.isEmpty()) break else continue
            if (falla == null) try { sal.write(x.b, 0, x.n) } catch (e: Exception) { falla = e }
            libres.offer(x.b)
        }
    }
    private fun revisa() { falla?.let { throw it as? IOException ?: IOException(it.message, it) } }
    fun escribe(b: ByteArray, desde: Int, n: Int) {
        revisa(); var x = libres.poll(); if (x == null || x.size < n) x = ByteArray(maxOf(n, 8192)); System.arraycopy(b, desde, x, 0, n); cola.put(Bloque(x, n))
    }
    override fun close() { fin = true; try { hilo.join() } catch (_: InterruptedException) {}; try { sal.close() } catch (e: IOException) { if (falla == null) falla = e }; revisa() }
}

/** DEFLATE sin encabezados, el mismo que entiende el iPhone. Solo se usa por Bluetooth, donde cada byte cuenta. */
internal object Aprieta {
    /** null si no vale la pena: fotos, videos y zips ya vienen apretados. */
    fun apretar(b: ByteArray, desde: Int, n: Int): ByteArray? {
        val d = Deflater(1, true)
        try {
            d.setInput(b, desde, n); d.finish(); val tope = n - n / 10; val o = ByteArray(tope + 1)
            var m = 0; while (!d.finished() && m <= tope) m += d.deflate(o, m, o.size - m)
            return if (d.finished() && m <= tope) o.copyOf(m) else null
        } finally { d.end() }
    }
    fun soltar(b: ByteArray, desde: Int, n: Int, tope: Int): ByteArray {
        val i = Inflater(true)
        try {
            val e = ByteArray(n + 1); System.arraycopy(b, desde, e, 0, n); i.setInput(e)
            val o = ByteArrayOutputStream(n * 3); val t = ByteArray(8192)
            while (!i.finished()) { val k = i.inflate(t); if (k <= 0) { if (!i.finished()) throw IOException("datos apretados incompletos"); break }; o.write(t, 0, k); if (o.size() > tope) throw IOException("datos de más") }
            return o.toByteArray()
        } catch (x: java.util.zip.DataFormatException) { throw IOException("datos apretados dañados") } finally { i.end() }
    }
}
