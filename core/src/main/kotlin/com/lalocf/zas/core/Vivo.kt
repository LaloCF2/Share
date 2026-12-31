package com.lalocf.zas.core

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Una conexión que se queda abierta: walkie-talkie, grupo o cámara a distancia.
 * Los mensajes van en registros J; la voz y la imagen en registros D de [clase][quién][datos].
 */
class Vivo(private val c: Canal, val con: Persona) {
    private class Envio(val json: Array<out Pair<String, Any?>>?, val datos: ByteArray?)
    private val cola = LinkedBlockingDeque<Envio>()
    @Volatile var abierta = true; private set
    /** Con quién se habla, dentro de un grupo. 0 es quien lo abrió. */
    @Volatile var numero = 0
    var alMensaje: (Map<String, Any?>) -> Unit = {}
    var alDatos: (clase: Char, quien: Int, b: ByteArray, desde: Int, n: Int) -> Unit = { _, _, _, _, _ -> }
    var alCerrar: () -> Unit = {}
    val via get() = c.via

    private val sale = thread(name = "zas-vivo-sale", isDaemon = true) {
        try {
            while (abierta) {
                val x = cola.poll(5, TimeUnit.SECONDS)
                if (x == null) c.json("t" to "late") else if (x.json != null) c.json(*x.json) else x.datos?.let { c.mandar('D', it, it.size - 1) }
            }
        } catch (_: Exception) { cerrar() }
    }

    fun mandar(vararg p: Pair<String, Any?>) { if (abierta) cola.add(Envio(p, null)) }
    /** La voz que no alcanza a salir se tira: oírla tarde no sirve. */
    fun datos(clase: Char, quien: Int, b: ByteArray, desde: Int = 0, n: Int = b.size, tirable: Boolean = clase == 'a') {
        if (!abierta || tirable && cola.size > 60) return
        val x = ByteArray(n + 3); x[1] = clase.code.toByte(); x[2] = quien.toByte(); b.copyInto(x, 3, desde, desde + n); cola.add(Envio(null, x))
    }

    /** Se queda oyendo hasta que alguien cuelga. */
    internal fun escuchar() {
        try {
            c.socket.soTimeout = 30_000
            while (abierta) {
                val n = c.leer()
                if (c.tipo == 'D') { if (n >= 2) alDatos((c.claro[1].toInt() and 255).toChar(), c.claro[2].toInt() and 255, c.claro, 3, n - 2); continue }
                val m = Json.objeto(String(c.claro, 1, n, Charsets.UTF_8))
                when (m.s("t")) { "late" -> {}; "adios", "alto" -> break; else -> alMensaje(m) }
            }
        } catch (_: IOException) {} catch (_: IllegalArgumentException) {} finally { cerrar() }
    }

    fun cerrar() {
        if (!abierta) return; abierta = false; val avisa = alCerrar
        thread(isDaemon = true) { try { c.json("t" to "adios") } catch (_: IOException) {}; Thread.sleep(120); c.cerrar() }
        avisa()
    }
}

/**
 * Walkie-talkie y chat en grupo. Quien lo abre hace de centro: recibe de cada uno y lo reparte a los demás,
 * así no hace falta que todos se alcancen entre sí.
 */
class Sala(val mio: String, val soyCentro: Boolean) {
    private val gente = CopyOnWriteArrayList<Vivo>()
    private val nombres = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private var siguiente = 1
    @Volatile var abierta = true; private set
    var alDice: (de: String, texto: String) -> Unit = { _, _ -> }
    var alVoz: (de: String, b: ByteArray, desde: Int, n: Int) -> Unit = { _, _, _, _ -> }
    var alGente: (List<String>) -> Unit = {}
    var alCerrar: () -> Unit = {}

    /** Los demás que están, sin contarse uno mismo. */
    fun quienes(): List<String> = nombres.toSortedMap().filter { it.value != mio || soyCentro }.values.toList()
    fun nombre(n: Int) = nombres[n] ?: "Alguien"

    @Synchronized fun sumar(v: Vivo) {
        if (!abierta) { v.cerrar(); return }
        gente.add(v)
        if (soyCentro) { v.numero = siguiente++; nombres[v.numero] = v.con.nombre } else nombres[0] = v.con.nombre
        v.alMensaje = { m -> when (m.s("t")) {
            "dice" -> { val t = m.s("v")?.take(4000); if (!t.isNullOrBlank()) { val de = if (soyCentro) v.con.nombre else m.s("de")?.take(40) ?: v.con.nombre; alDice(de, t); if (soyCentro) otros(v) { it.mandar("t" to "dice", "de" to de, "v" to t) } } }
            "gente" -> if (!soyCentro) { nombres.clear(); m.objetos("l").take(30).forEach { nombres[it.n("n").toInt()] = it.s("v")?.take(40) ?: "Alguien" }; v.numero = m.n("tu").toInt(); nombres.remove(v.numero); alGente(nombres.toSortedMap().values.toList()) }
            else -> {}
        } }
        v.alDatos = { clase, quien, b, desde, n -> if (clase == 'a') { val de = if (soyCentro) v.numero else quien; alVoz(nombre(de), b, desde, n); if (soyCentro) otros(v) { it.datos('a', de, b, desde, n) } } }
        v.alCerrar = { salio(v) }
        if (soyCentro) avisarGente() else alGente(quienes())
    }
    private inline fun otros(menos: Vivo, f: (Vivo) -> Unit) { for (x in gente) if (x !== menos) f(x) }
    private fun avisarGente() {
        val l = listOf(mapOf("n" to 0, "v" to mio)) + nombres.toSortedMap().map { mapOf("n" to it.key, "v" to it.value) }
        gente.forEach { it.mandar("t" to "gente", "l" to l, "tu" to it.numero) }; alGente(quienes())
    }
    @Synchronized private fun salio(v: Vivo) {
        if (!gente.remove(v) || !abierta) return
        if (soyCentro) { nombres.remove(v.numero); avisarGente() } else cerrar()
    }
    fun dice(texto: String) { gente.forEach { it.mandar("t" to "dice", "de" to mio, "v" to texto) } }
    fun voz(b: ByteArray, n: Int = b.size) { gente.forEach { it.datos('a', it.numero.takeIf { _ -> !soyCentro } ?: 0, b, 0, n) } }
    val cuantos get() = gente.size
    fun cerrar() { if (!abierta) return; abierta = false; val l = gente.toList(); gente.clear(); l.forEach { it.cerrar() }; alCerrar() }
}

/** La voz viaja en µ-law: la mitad de lo que pesa sin comprimir y se entiende igual. */
object Voces {
    const val HZ = 16_000
    fun apretar(pcm: ShortArray, n: Int): ByteArray = ByteArray(n) { i ->
        var s = pcm[i].toInt(); val signo = if (s < 0) { s = -s; 0x80 } else 0
        s = minOf(s, 32635) + 132
        val e = 31 - Integer.numberOfLeadingZeros(s) - 7
        ((signo or (e shl 4) or ((s shr (e + 3)) and 15)).inv() and 255).toByte()
    }
    fun abrir(b: ByteArray, desde: Int, n: Int): ShortArray = ShortArray(n) { i ->
        val u = b[desde + i].toInt().inv() and 255
        val s = ((((u and 15) shl 3) + 132) shl ((u shr 4) and 7)) - 132
        (if (u and 0x80 != 0) -s else s).toShort()
    }
}
