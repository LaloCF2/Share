package com.lalocf.zas.core

import java.io.IOException
import java.io.OutputStream
import java.util.zip.CRC32

/** Un zip sin comprimir que se arma al vuelo, sin guardar nada. Se sabe cuánto va a pesar antes de empezar. */
object Zip {
    private class Parte(val f: Fuente, val n: ByteArray) { var en = 0L; var crc = 0L }
    private fun nombres(l: List<Fuente>): List<Parte> {
        val ya = HashSet<String>()
        return l.map { f -> var n = f.item.n; var k = 1; while (!ya.add(n.lowercase())) { val p = f.item.n; val c = p.substringAfterLast('/'); val e = c.substringAfterLast('.', ""); n = p.removeSuffix(if (e.isEmpty()) "" else ".$e") + " (${k++})" + if (e.isEmpty()) "" else ".$e" }; Parte(f, n.toByteArray()) }
    }
    /** -1 si no cabe en un zip normal (4 GB). */
    fun peso(l: List<Fuente>): Long { val p = nombres(l); val t = p.sumOf { 30L + it.n.size + it.f.item.s + 16 + 46 + it.n.size } + 22; return if (t > 0xFFFF0000L || p.size > 65000) -1 else t }

    fun escribir(l: List<Fuente>, o: OutputStream, avance: (Int) -> Unit = {}) {
        var van = 0L; fun pon(b: ByteArray, n: Int = b.size) { o.write(b, 0, n); van += n }
        fun num(vararg p: Pair<Long, Int>): ByteArray { val r = ByteArray(p.sumOf { it.second }); var i = 0; for ((v, n) in p) for (k in 0 until n) r[i++] = (v ushr (8 * k)).toByte(); return r }
        val hoy = java.util.Calendar.getInstance(); val hora = (hoy[11] shl 11 or (hoy[12] shl 5) or (hoy[13] / 2)).toLong(); val dia = ((hoy[1] - 1980) shl 9 or ((hoy[2] + 1) shl 5) or hoy[5]).toLong()
        val p = nombres(l); val b = ByteArray(Canal.BLOQUE)
        for (x in p) {
            x.en = van; pon(num(0x04034b50L to 4, 20L to 2, 0x0808L to 2, 0L to 2, hora to 2, dia to 2, 0L to 4, 0L to 4, 0L to 4, x.n.size.toLong() to 2, 0L to 2)); pon(x.n)
            val c = CRC32(); var q = x.f.item.s
            if (q > 0) x.f.abrir(0).use { e -> while (q > 0) { val k = e.read(b, 0, minOf(q, b.size.toLong()).toInt()); if (k <= 0) throw IOException("${x.f.item.n} cambió"); c.update(b, 0, k); pon(b, k); q -= k; avance(k) } }
            x.crc = c.value; pon(num(0x08074b50L to 4, x.crc to 4, x.f.item.s to 4, x.f.item.s to 4))
        }
        val ini = van
        for (x in p) { pon(num(0x02014b50L to 4, 20L to 2, 20L to 2, 0x0808L to 2, 0L to 2, hora to 2, dia to 2, x.crc to 4, x.f.item.s to 4, x.f.item.s to 4, x.n.size.toLong() to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 4, x.en to 4)); pon(x.n) }
        val fin = van; pon(num(0x06054b50L to 4, 0L to 4, p.size.toLong() to 2, p.size.toLong() to 2, fin - ini to 4, ini to 4, 0L to 2)); o.flush()
    }

    /** Una cosa de adentro de un zip: lo necesario para copiarla tal cual a otro. */
    class Entrada(val nombre: ByteArray, val comprimido: Long, val tam: Long, val metodo: Int, val crc: Long, val en: Long, val banderas: Int, val hora: Int, val dia: Int) {
        val texto get() = String(nombre, Charsets.UTF_8)
    }
    private fun lee(c: java.nio.channels.FileChannel, en: Long, k: Int) = java.nio.ByteBuffer.allocate(k).order(java.nio.ByteOrder.LITTLE_ENDIAN).also { b -> var p = en; while (b.hasRemaining()) { val r = c.read(b, p); if (r < 0) break; p += r }; b.flip() }

    /** El índice completo, o vacío si no se entiende o es de los de más de 4 GB. */
    fun entradas(c: java.nio.channels.FileChannel, tope: Int = 6000): List<Entrada> = try {
        val t = c.size(); val n = minOf(t, 65_557L).toInt(); val cola = lee(c, t - n, n); var i = n - 22; while (i >= 0 && cola.getInt(i) != 0x06054b50) i--
        val cuantas = if (i < 0) 0 else cola.getShort(i + 10).toInt() and 0xFFFF
        val inicio = if (i < 0) 0L else cola.getInt(i + 16).toLong() and 0xFFFFFFFFL
        if (i < 0 || cuantas == 0xFFFF || inicio == 0xFFFFFFFFL || cuantas > tope) emptyList() else {
            val largo = (cola.getInt(i + 12).toLong() and 0xFFFFFFFFL).coerceAtMost(8_000_000L).toInt(); val b = lee(c, inicio, largo); val r = ArrayList<Entrada>(cuantas); var p = 0
            fun u2(o: Int) = b.getShort(o).toInt() and 0xFFFF
            fun u4(o: Int) = b.getInt(o).toLong() and 0xFFFFFFFFL
            while (p + 46 <= b.limit() && r.size < cuantas && b.getInt(p) == 0x02014b50) {
                val a = u2(p + 28); if (p + 46 + a > b.limit()) break
                r.add(Entrada(b.array().copyOfRange(p + 46, p + 46 + a), u4(p + 20), u4(p + 24), u2(p + 10), u4(p + 16), u4(p + 42), u2(p + 8), u2(p + 12), u2(p + 14))); p += 46 + a + u2(p + 30) + u2(p + 32)
            }
            if (r.size == cuantas) r else emptyList()
        }
    } catch (_: Exception) { emptyList() }

    /** Un zip nuevo solo con [quedan]. Los datos se copian como están: no se vuelve a comprimir nada. */
    fun recortar(c: java.nio.channels.FileChannel, quedan: List<Entrada>, o: OutputStream) {
        var van = 0L; fun pon(b: ByteArray, n: Int = b.size) { o.write(b, 0, n); van += n }
        fun num(vararg p: Pair<Long, Int>): ByteArray { val r = ByteArray(p.sumOf { it.second }); var i = 0; for ((v, n) in p) for (k in 0 until n) r[i++] = (v ushr (8 * k)).toByte(); return r }
        val nuevas = ArrayList<Pair<Entrada, Long>>(); val trozo = ByteArray(Canal.BLOQUE)
        for (e in quedan) {
            val cab = lee(c, e.en, 30); if (cab.limit() < 30 || cab.getInt(0) != 0x04034b50) throw IOException("el zip está dañado")
            var p = e.en + 30 + (cab.getShort(26).toInt() and 0xFFFF) + (cab.getShort(28).toInt() and 0xFFFF); var queda = e.comprimido
            nuevas.add(e to van); val f = (e.banderas and 8.inv()).toLong()
            pon(num(0x04034b50L to 4, 20L to 2, f to 2, e.metodo.toLong() to 2, e.hora.toLong() to 2, e.dia.toLong() to 2, e.crc to 4, e.comprimido to 4, e.tam to 4, e.nombre.size.toLong() to 2, 0L to 2)); pon(e.nombre)
            while (queda > 0) { val b = java.nio.ByteBuffer.wrap(trozo, 0, minOf(queda, trozo.size.toLong()).toInt()); val k = c.read(b, p); if (k <= 0) throw IOException("el zip cambió"); pon(trozo, k); p += k; queda -= k }
        }
        val ini = van
        for ((e, en) in nuevas) { val f = (e.banderas and 8.inv()).toLong(); pon(num(0x02014b50L to 4, 20L to 2, 20L to 2, f to 2, e.metodo.toLong() to 2, e.hora.toLong() to 2, e.dia.toLong() to 2, e.crc to 4, e.comprimido to 4, e.tam to 4, e.nombre.size.toLong() to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 4, en to 4)); pon(e.nombre) }
        val fin = van; pon(num(0x06054b50L to 4, 0L to 4, nuevas.size.toLong() to 2, nuevas.size.toLong() to 2, fin - ini to 4, ini to 4, 0L to 2)); o.flush()
    }

    /** Los nombres de adentro de un zip, leyendo solo el índice del final. */
    fun indice(c: java.nio.channels.FileChannel, tope: Int = 4000): List<String> = try {
        val t = c.size(); val n = minOf(t, 65_557L).toInt()
        fun lee(en: Long, k: Int) = java.nio.ByteBuffer.allocate(k).order(java.nio.ByteOrder.LITTLE_ENDIAN).also { b -> var p = en; while (b.hasRemaining()) { val r = c.read(b, p); if (r < 0) break; p += r }; b.flip() }
        val cola = lee(t - n, n); var i = n - 22; while (i >= 0 && cola.getInt(i) != 0x06054b50) i--
        if (i < 0) emptyList() else {
            val largo = (cola.getInt(i + 12).toLong() and 0xFFFFFFFFL).coerceAtMost(8_000_000L).toInt(); val b = lee(cola.getInt(i + 16).toLong() and 0xFFFFFFFFL, largo); val r = ArrayList<String>(); var p = 0
            while (p + 46 <= b.limit() && r.size < tope && b.getInt(p) == 0x02014b50) { val a = b.getShort(p + 28).toInt() and 0xFFFF; val e = b.getShort(p + 30).toInt() and 0xFFFF; val m = b.getShort(p + 32).toInt() and 0xFFFF; if (p + 46 + a > b.limit()) break; r.add(String(b.array(), p + 46, a)); p += 46 + a + e + m }; r
        }
    } catch (_: Exception) { emptyList() }
}

/** Reconoce un mod de Friday Night Funkin' por lo que trae adentro. */
object Mods {
    fun comprimido(n: String) = n.substringAfterLast('.', "").lowercase() in setOf("zip", "rar", "7z")
    fun parece(nombres: List<String>): Boolean {
        val l = nombres.map { it.replace('\\', '/').lowercase() }
        if (l.any { it.substringAfterLast('/') in setOf("pack.json", "_polymod_meta.json", "polymod_meta.json") }) return true
        val c = HashSet<String>(); for (n in l) n.split('/').dropLast(1).forEach { c.add(it) }
        val claves = setOf("songs", "characters", "stages", "weeks", "scripts", "custom_events", "custom_notetypes", "images", "sounds", "music", "shaders", "fonts", "videos")
        return ("songs" in c || "characters" in c || "weeks" in c || "stages" in c) && c.count { it in claves } >= 3
    }
}
