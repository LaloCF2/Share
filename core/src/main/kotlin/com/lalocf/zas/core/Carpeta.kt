package com.lalocf.zas.core

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * La carpeta que comparten varios aparatos. Cada cosa tiene su propio id y nunca se edita: agregar crea un id nuevo y quitar deja una marca.
 * Por eso dos aparatos nunca se pisan un archivo, aunque los dos agreguen uno con el mismo nombre sin estar conectados.
 */
class Carpeta(val dir: File, private val cambio: () -> Unit = {}) {
    /** [n]: nombre original. [a]: con qué nombre quedó aquí. [b]: se quitó para todos. [o]: se quitó solo de este aparato. */
    data class Cosa(val id: String, val n: String, val s: Long, val d: Long, val m: String, val c: String, val de: String, val t: Long, val b: Boolean = false, val a: String = "", val o: Boolean = false)
    private val l = LinkedHashMap<String, Cosa>(); private val indice = File(dir, ".zas.json"); private val bajando = HashSet<String>()
    init { dir.mkdirs(); try { Json.lista(indice.readText()).forEach { @Suppress("UNCHECKED_CAST") leer(it as Map<String, Any?>)?.let { x -> l[x.id] = x.copy(a = Item.limpiar((it.s("a") ?: "")).takeIf { _ -> !it.s("a").isNullOrEmpty() } ?: "", o = it["o"] == true) } } } catch (_: Exception) {} }

    private fun leer(o: Map<String, Any?>): Cosa? {
        val id = o.s("id")?.takeIf { Regex("[0-9a-f]{16}").matches(it) } ?: return null; val i = Item.de(o); if (i.enOferta) return null
        return Cosa(id, i.n.substringAfterLast('/'), i.s, i.d, i.m, i.c, (o.s("de") ?: "").filter { it >= ' ' }.take(40), o.n("t"), o["b"] == true)
    }
    private fun uno(x: Cosa) = mapOf("id" to x.id, "n" to x.n, "s" to x.s, "d" to x.d, "m" to x.m, "c" to x.c, "de" to x.de, "t" to x.t, "b" to x.b.takeIf { it })
    private fun guardar() { val f = File(dir, ".zas.tmp"); f.writeText(Json.texto(l.values.map { uno(it) + mapOf("a" to it.a, "o" to it.o.takeIf { o -> o }) })); f.renameTo(indice) }
    private fun libre(n: String): String { var f = n; var k = 1; while (File(dir, f).exists()) f = n.substringBeforeLast('.', n) + " (${k++})" + n.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }; return f }

    @Synchronized fun lista(): List<Cosa> = l.values.filter { !it.b && !it.o && it.a.isNotEmpty() }.sortedByDescending { it.t }
    @Synchronized fun buscar(id: String) = l[id]?.takeIf { !it.b && !it.o && it.a.isNotEmpty() }
    fun archivo(x: Cosa) = File(dir, x.a)
    @Synchronized internal fun mapa() = l.values.filter { it.b || !it.o && it.a.isNotEmpty() }.takeLast(8000).map { uno(it) }

    fun meter(f: Fuente, de: String): Cosa {
        val i = f.item; val id = codigo(8); val tmp = File(dir, ".$id.parte"); f.abrir(0).use { e -> tmp.outputStream().use { e.copyTo(it, 1 shl 18) } }
        return synchronized(this) { val n = i.n.substringAfterLast('/'); val a = libre(n); if (!tmp.renameTo(File(dir, a))) throw java.io.IOException("no se pudo guardar"); Cosa(id, n, File(dir, a).length(), i.d, i.m, i.c, de, System.currentTimeMillis(), a = a).also { l[id] = it; guardar() } }.also { cambio() }
    }
    /** Se quita de aquí y de todos los demás. */
    fun quitar(id: String) { synchronized(this) { val x = l[id] ?: return; if (x.a.isNotEmpty()) File(dir, x.a).delete(); l[id] = x.copy(b = true, a = "", t = System.currentTimeMillis()); guardar() }; cambio() }

    /** Aplica lo que el otro quitó y dice qué falta bajar. */
    internal fun mezclar(otros: List<Map<String, Any?>>): List<Cosa> {
        var hubo = false; val faltan = ArrayList<Cosa>()
        synchronized(this) { for (o in otros.take(10_000)) { val x = leer(o) ?: continue; val y = l[x.id]
            if (x.b) { if (y?.b != true) { if (y != null && y.a.isNotEmpty()) File(dir, y.a).delete(); l[x.id] = x; hubo = true } }
            else if (y == null) faltan.add(x) }
            if (hubo) guardar() }
        if (hubo) cambio(); return faltan
    }
    /** [trae] escribe lo que falta desde donde se quedó; devuelve false si el otro ya no lo tiene. */
    internal fun recibir(x: Cosa, trae: (Long, OutputStream) -> Boolean) {
        synchronized(this) { if (x.id in l || !bajando.add(x.id)) return }
        try {
            val tmp = File(dir, ".${x.id}.parte"); var p = tmp.length(); if (p > x.s) { tmp.delete(); p = 0 }
            if (p < x.s || x.s == 0L) { val hay = FileOutputStream(tmp, true).use { s -> if (x.s == 0L) true else trae(p, s) }; if (!hay) { tmp.delete(); return } }
            synchronized(this) { if (x.id in l) { tmp.delete(); return }; val a = libre(x.n); if (!tmp.renameTo(File(dir, a))) return; if (x.d > 0) File(dir, a).setLastModified(x.d); l[x.id] = x.copy(a = a); guardar() }
            cambio()
        } finally { synchronized(this) { bajando.remove(x.id) } }
    }
}

/** Lo que se guarda aparte: lo que lleva huella y lo que se borra solo después de verlo. Vive en la carpeta privada de la app. */
class Reserva(val dir: File, private val cambio: () -> Unit = {}) : Destino {
    /** [borra]: segundos que se puede ver; 0 si se queda. [abierta]: cuándo se abrió por primera vez. */
    data class Cosa(val id: String, val item: Item, val de: String, val cuando: Long, val borra: Int = 0, val abierta: Long = 0) {
        /** Si nadie la abre, se borra a los 3 días. */
        val vence get() = if (borra == 0) Long.MAX_VALUE else if (abierta > 0) abierta + borra * 1000L else cuando + 3 * 86_400_000L
    }
    private val l = LinkedHashMap<String, Cosa>(); private val indice = File(dir, "indice.json"); private val partes = DestinoCarpeta(dir)
    init { dir.mkdirs(); try { Json.lista(indice.readText()).forEach { @Suppress("UNCHECKED_CAST") val o = it as Map<String, Any?>; val id = o.s("id") ?: return@forEach; l[id] = Cosa(id, Item.de(o), o.s("de") ?: "", o.n("t"), o.n("b").toInt(), o.n("v")) } } catch (_: Exception) {}; limpiar() }
    private fun anotar() { val f = File(dir, "indice.tmp"); f.writeText(Json.texto(l.values.map { it.item.mapa() + mapOf("id" to it.id, "de" to it.de, "t" to it.cuando, "b" to it.borra, "v" to it.abierta) })); f.renameTo(indice) }

    override fun avance(de: String, item: Item) = partes.avance(de, item)
    override fun abrir(de: String, item: Item, desde: Long) = partes.abrir(de, item, desde)
    override fun libre() = partes.libre()
    override fun terminar(de: String, item: Item) = guardar(de, de, item, 0)
    /** Se llama cuando ya llegó completo. [quien] es su id y [de] su nombre. */
    internal fun guardar(quien: String, de: String, item: Item, borra: Int, copia: File? = null): String {
        val id = codigo(8); if (!item.enOferta) { val m = copia ?: partes.media(quien, item); if (!m.renameTo(File(dir, id))) if (item.s == 0L) File(dir, id).createNewFile() else throw java.io.IOException("no se pudo guardar") }
        synchronized(this) { l[id] = Cosa(id, item, de, System.currentTimeMillis(), borra); anotar() }; cambio(); return "aparte:$id"
    }
    /** Guarda aquí una copia de algo que ya estaba en el aparato. */
    fun meter(f: Fuente, de: String): String { if (f.item.enOferta) return guardar("", de, f.item, 0); val t = File(dir, "copia-" + codigo(4)); f.abrir(0).use { e -> t.outputStream().use { e.copyTo(it, 1 shl 18) } }; return guardar("", de, f.item.copy(s = t.length()), 0, t) }

    @Synchronized fun lista(): List<Cosa> = l.values.sortedByDescending { it.cuando }
    @Synchronized fun buscar(id: String) = l[id.removePrefix("aparte:")]
    fun archivo(x: Cosa) = File(dir, x.id)
    /** Empieza a correr su tiempo. */
    fun ver(x: Cosa): Cosa { val y = synchronized(this) { val a = l[x.id] ?: return x; if (a.borra == 0 || a.abierta > 0) return a; a.copy(abierta = System.currentTimeMillis()).also { l[x.id] = it; anotar() } }; cambio(); return y }
    fun quitar(x: Cosa) { synchronized(this) { File(dir, x.id).delete(); l.remove(x.id); anotar() }; cambio() }
    /** Borra lo que ya cumplió su tiempo. Devuelve cuándo toca volver a revisar. */
    fun limpiar(): Long { val t = System.currentTimeMillis(); val v = synchronized(this) { val v = l.values.filter { it.vence <= t }; for (x in v) { File(dir, x.id).delete(); l.remove(x.id) }; if (v.isNotEmpty()) anotar(); v }; if (v.isNotEmpty()) cambio(); return synchronized(this) { l.values.minOfOrNull { it.vence } ?: Long.MAX_VALUE } }
}
