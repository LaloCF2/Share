package com.lalocf.zas.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Una conexión que no es de red (Bluetooth) vestida de Socket: así el motor no nota la diferencia. */
class Tubo(private val ent: InputStream, private val sal: OutputStream, private val alCerrar: () -> Unit) : Socket() {
    private val cola = LinkedBlockingQueue<ByteArray>(64); private val fin = ByteArray(0)
    @Volatile private var ya = false; @Volatile private var limite = 0
    private val lee = object : InputStream() {
        private var act = ByteArray(0); private var p = 0
        private fun hay(): Boolean {
            if (p < act.size) return true
            val x = (if (limite == 0) cola.take() else cola.poll(limite.toLong(), TimeUnit.MILLISECONDS)) ?: throw SocketTimeoutException("no contestó")
            if (x === fin) { cola.offer(fin); return false }
            act = x; p = 0; return true
        }
        override fun read(): Int = if (hay()) act[p++].toInt() and 255 else -1
        override fun read(b: ByteArray, o: Int, n: Int): Int { if (n == 0) return 0; if (!hay()) return -1; val k = minOf(n, act.size - p); System.arraycopy(act, p, b, o, k); p += k; return k }
        // Si el otro ya colgó también "hay algo": leerlo da el final
        override fun available(): Int = act.size - p + (cola.peek()?.let { maxOf(1, it.size) } ?: 0)
    }
    init {
        thread(name = "zas-tubo", isDaemon = true) {
            fun pon(x: ByteArray) { while (!ya) if (cola.offer(x, 300, TimeUnit.MILLISECONDS)) return }
            val b = ByteArray(16 * 1024)
            try { while (!ya) { val n = ent.read(b); if (n < 0) break; if (n > 0) pon(b.copyOf(n)) } } catch (_: IOException) {}
            pon(fin)
        }
    }
    override fun getInputStream(): InputStream = lee
    override fun getOutputStream(): OutputStream = sal
    override fun setSoTimeout(ms: Int) { limite = ms }
    override fun getSoTimeout() = limite
    override fun setTcpNoDelay(si: Boolean) {}
    override fun setSendBufferSize(n: Int) {}
    override fun setReceiveBufferSize(n: Int) {}
    override fun isClosed() = ya
    @Synchronized override fun close() { if (ya) return; ya = true; if (!cola.offer(fin)) { cola.clear(); cola.offer(fin) }; try { alCerrar() } catch (_: Exception) {} }
}
