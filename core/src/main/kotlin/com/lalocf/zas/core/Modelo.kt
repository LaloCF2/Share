package com.lalocf.zas.core

import java.io.InputStream
import java.io.OutputStream

/** Clases de cosas: foto, video, archivo, app, contacto van como archivo; texto, enlace, lugar y wifi viajan dentro de la oferta. */
data class Item(val n: String, val s: Long, val m: String, val d: Long, val c: String, val v: String? = null) {
    val enOferta get() = c in setOf("texto", "enlace", "lugar", "wifi")
    fun mapa() = mapOf("n" to n, "s" to s, "m" to m, "d" to d, "c" to c, "v" to v)

    companion object {
        fun de(o: Map<String, Any?>) = Item(
            limpiar(o.s("n") ?: "archivo"), o.n("s").coerceAtLeast(0), (o.s("m") ?: "").take(120), o.n("d"),
            o.s("c")?.takeIf { it in setOf("foto", "video", "archivo", "app", "contacto", "texto", "enlace", "lugar", "wifi") } ?: "archivo", o.s("v"),
        ).let { if (it.enOferta) it.copy(s = 0) else it.copy(v = null) }

        /** Un nombre que llega de afuera nunca puede salirse de la carpeta de recibidos. */
        fun limpiar(n: String): String {
            val p = n.split('/', '\\').map { x -> x.filter { it >= ' ' && it !in ":*?\"<>|\u007f" }.trim().trimEnd('.').let { y -> recortar(y) } }
                .filter { it.isNotEmpty() && it != "." && it != ".." }.map { if (it.startsWith(".")) "_" + it.drop(1) else it }
            return p.takeLast(12).joinToString("/").ifEmpty { "archivo" }
        }
        private fun recortar(s: String): String {
            if (s.length <= 120) return s
            val e = s.substringAfterLast('.', "").take(12); return s.take(100) + if (e.isEmpty()) "" else ".$e"
        }
    }
}

/** Algo listo para mandarse. */
interface Fuente {
    val item: Item; fun abrir(desde: Long): InputStream
    /** Para mirar adentro de un zip sin leerlo completo. null si no se puede saltar de un lado a otro. */
    fun canal(): java.nio.channels.FileChannel? = null
}
class FuenteTexto(override val item: Item) : Fuente { override fun abrir(desde: Long) = ByteArray(0).inputStream() }

/** Dónde caen las cosas recibidas. Recuerda lo que quedó a medias para poder continuar. */
interface Destino {
    fun avance(de: String, item: Item): Long
    fun abrir(de: String, item: Item, desde: Long): OutputStream
    /** Devuelve dónde quedó (una dirección que la app sabe abrir). */
    fun terminar(de: String, item: Item): String
    fun libre(): Long
    /** En un cambio de teléfono: dónde quedó algo que ya había pasado otro día, o null. */
    fun yaTengo(de: String, item: Item): String? = null
    fun anotar(de: String, item: Item, lugar: String) {}
}

enum class Estado { CONECTANDO, ESPERANDO, PASANDO, LISTO, RECHAZADO, CANCELADO, ERROR;
    val vivo get() = this == CONECTANDO || this == ESPERANDO || this == PASANDO }

data class Persona(val id: String, val nombre: String, val tipo: String)

/** Lo especial de un envío. [borra]: segundos que se puede ver antes de borrarse solo. [chat]: va en la plática. [mudanza]: a qué cambio de teléfono pertenece. */
class Modo(val borra: Int = 0, val chat: Boolean = false, val mudanza: String? = null)
/** Un mensaje de la plática. */
class Recado(val x: String, val texto: String, val cuando: Long)

class Traspaso(val x: String, val envia: Boolean, @Volatile var con: Persona, items: List<Item>, val mini: String? = null, val modo: Modo = Modo()) {
    @Volatile var items = items; private set
    @Volatile var total = items.sumOf { it.s }; private set
    /** Antes de que empiece a pasar, lo ofrecido puede cambiar: fotos más ligeras o un zip recortado. */
    internal fun cambiar(l: List<Item>) { items = l; total = l.sumOf { it.s } }
    @Volatile var hecho = 0L
    @Volatile var actual = 0
    @Volatile var estado = Estado.CONECTANDO
    @Volatile var error: String? = null
    /** La causa técnica, para el registro. */
    @Volatile var causa: String? = null
    @Volatile var pin: String? = null
    @Volatile var velocidad = 0L
    @Volatile var inicio = 0L
    @Volatile var fin = 0L
    /** Dónde quedó cada cosa recibida, en el mismo orden que [items]. */
    val lugares = java.util.concurrent.ConcurrentHashMap<Int, String>()
    @Volatile internal var canal: Canal? = null
    @Volatile var cancelado = false; internal set
    /** Cualquiera de los dos puede pausar; sigue cuando los dos quieren. */
    @Volatile var pausaMia = false; internal set
    @Volatile var pausaOtro = false; internal set
    val pausado get() = estado == Estado.PASANDO && (pausaMia || pausaOtro)
    @Volatile var encargo = false; internal set
    /** Lo que quien recibe no quiso, y cuánto pesa. */
    @Volatile var omitidos: Set<Int> = emptySet(); internal set
    @Volatile var fuera = 0L; internal set
    /** Lo que de verdad pasa, sin lo que no se quiso. */
    val quedan get() = if (omitidos.isEmpty()) items else items.filterIndexed { i, _ -> i !in omitidos }
    /** Se guarda aparte, con huella. */
    @Volatile var aparte = false; internal set
    /** Por dónde va: "wifi", "directa" o "bluetooth". */
    @Volatile var via = ""; internal set
    /** Se cortó y se está volviendo a conectar solo. */
    @Volatile var cortado = false; internal set
    @Volatile internal var mejorando = false
    /** El que manda está cambiando de camino (por ejemplo, armando la red directa): se le espera más. */
    @Volatile internal var cambiando = false
    /** Iba por Bluetooth y se cortó: se vuelve directo a él, sin gastar tiempo buscando otra vez por el Wi-Fi. */
    @Volatile var aBluetooth = false; internal set
    internal val uso = java.util.concurrent.Semaphore(1)
    val sabePausar get() = estado == Estado.PASANDO && (encargo || (canal?.version ?: 0) >= 2)
    private var marcaT = 0L; private var marcaN = 0L
    val fraccion get() = if (estado == Estado.LISTO) 1f else if (total - fuera <= 0L) 0f else ((hecho - fuera).toDouble() / (total - fuera)).toFloat().coerceIn(0f, 1f)
    val faltan get() = if (velocidad > 0) (total - hecho) / velocidad else -1

    internal fun medir() {
        val t = System.nanoTime() / 1_000_000
        if (marcaT == 0L || hecho < marcaN) { marcaT = t; marcaN = hecho; return }
        val dt = t - marcaT; if (dt < 400) return
        val v = (hecho - marcaN) * 1000 / dt; velocidad = if (velocidad == 0L) v else (velocidad * 6 + v * 4) / 10
        marcaT = t; marcaN = hecho
    }
}

fun peso(b: Long): String {
    if (b < 1000) return "$b B"
    var v = b.toDouble(); var i = -1; val u = listOf("KB", "MB", "GB", "TB")
    while (v >= 1000 && i < 3) { v /= 1000; i++ }
    return (if (v < 10 && i > 0) String.format(java.util.Locale.US, "%.1f", v) else Math.round(v).toString()) + " " + u[i]
}

fun resumen(l: List<Item>): String {
    if (l.isEmpty()) return "Nada"
    if (l.size == 1) return when (l[0].c) { "texto" -> "Texto"; "enlace" -> "Enlace"; "wifi" -> "Red Wi-Fi ${l[0].n}"; "lugar" -> "Ubicación"; else -> l[0].n.substringAfterLast('/') }
    val uno = mapOf("foto" to ("foto" to "fotos"), "video" to ("video" to "videos"), "app" to ("app" to "apps"), "contacto" to ("contacto" to "contactos"),
        "texto" to ("texto" to "textos"), "enlace" to ("enlace" to "enlaces"), "lugar" to ("ubicación" to "ubicaciones"), "wifi" to ("red Wi-Fi" to "redes Wi-Fi"), "archivo" to ("archivo" to "archivos"))
    val g = l.groupBy { it.c }.entries.sortedByDescending { it.value.size }
    if (g.size > 3) return "${l.size} cosas"
    val p = g.map { (c, v) -> uno.getValue(c).let { "${v.size} ${if (v.size == 1) it.first else it.second}" } }
    return if (p.size == 1) p[0] else p.dropLast(1).joinToString(", ") + " y " + p.last()
}
