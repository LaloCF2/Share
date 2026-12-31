package com.lalocf.zas.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.concurrent.thread

/** Una oferta que espera respuesta de la persona. */
class Entrante(val traspaso: Traspaso, private val canal: Canal? = null) {
    internal val respuesta = CompletableFuture<Boolean>()
    @Volatile internal var hasta = System.currentTimeMillis() + PACIENCIA
    @Volatile internal var omitidos: Set<Int> = emptySet(); @Volatile internal var aparte = false
    internal val cola = java.util.concurrent.ConcurrentLinkedQueue<CompletableFuture<ByteArray>>()
    @Volatile internal var recortes: Map<Int, Set<Int>> = emptyMap()
    /** [omitir]: los que no se quieren. [aparte]: que quede en la bandeja con huella. [recortes]: de cada zip, lo de adentro que sí se quiere. */
    fun responder(si: Boolean, omitir: Set<Int> = emptySet(), aparte: Boolean = false, recortes: Map<Int, Set<Int>> = emptyMap()) = synchronized(this) { if (pendiente) { omitidos = omitir; this.aparte = aparte; this.recortes = recortes; respuesta.complete(si) } }
    fun esZip(i: Int) = (canal?.version ?: 0) >= 5 && traspaso.modo.borra == 0 && traspaso.items.getOrNull(i)?.let { !it.enOferta && it.n.endsWith(".zip", true) } == true
    /** Lo que trae un zip: nombre y peso de cada cosa, en el orden del zip. null si no se pudo saber. Espera la respuesta. */
    fun contenido(i: Int): List<Pair<String, Long>>? {
        if (!esZip(i)) return null; val b = pedir("t" to "zip", "i" to i) ?: return null
        return try { Json.objeto(String(b, Charsets.UTF_8)).objetos("l").map { (it.s("n") ?: "") to it.n("s") } } catch (_: Exception) { null }
    }
    val pendiente get() = !respuesta.isDone
    /** Se puede mirar antes de aceptar. Las que se borran solas no: se verían sin gastar su tiempo. */
    val puedeVer get() = (canal?.version ?: 0) >= 4 && traspaso.modo.borra == 0 && traspaso.items.any { it.c == "foto" || it.c == "video" }

    private fun pedir(vararg p: Pair<String, Any?>): ByteArray? {
        val f = CompletableFuture<ByteArray>()
        try { synchronized(this) { if (!pendiente || (canal?.version ?: 0) < 4) return null; hasta = System.currentTimeMillis() + PACIENCIA; cola.add(f); canal!!.json(*p) }; return f.get(40, TimeUnit.SECONDS).takeIf { it.isNotEmpty() } } catch (_: Exception) { return null }
    }
    /** Una foto (o un cuadro del video) de a lo más [lado] puntos. Espera la respuesta: no se llama desde la pantalla. */
    fun ver(i: Int, lado: Int) = if (!puedeVer) null else pedir("t" to "mini", "i" to i, "l" to lado)
    /** Un pedazo del archivo, para ir viendo un video sin bajarlo. */
    fun trozo(i: Int, desde: Long, n: Int) = if (!puedeVer) null else pedir("t" to "trozo", "i" to i, "a" to desde, "n" to n)
    private companion object { const val PACIENCIA = 170_000L }
}

/** Un aparato de confianza nos está buscando: hay que sonar hasta que alguien lo calle. */
class Timbre(val con: Persona) {
    internal val fin = CompletableFuture<Unit>()
    fun callar() { fin.complete(Unit) }
    val sonando get() = !fin.isDone
}

interface Oyente {
    /** Devuelve true si se acepta sola (aparato de confianza), false si se rechaza sola, null si hay que preguntar. */
    fun decidir(id: String): Boolean?
    fun oferta(e: Entrante)
    fun ofertaTerminada(e: Entrante) {}
    fun traspaso(t: Traspaso)
    /** Alguien que está en esta red y dijo su nombre. */
    fun conocido(p: Persona, ip: String, puerto: Int) {}
    /** Devuelve true si se va a sonar. */
    fun suena(t: Timbre): Boolean = false
    fun callo(t: Timbre) {}
    /** Llegaron mensajes. Devuelve false si no se le recibe nada a esa persona. */
    fun recados(p: Persona, l: List<Recado>): Boolean = false
    /** La carpeta que se comparte con ese aparato, o null si no se comparte ninguna. */
    fun carpeta(p: Persona): Carpeta? = null
    /** Como [decidir], pero sabiendo qué viene: un zip grande conviene preguntarlo aunque sea de confianza. */
    fun decidir(id: String, items: List<Item>): Boolean? = decidir(id)
    /** La identidad de quien saludó, para poder escribirle después aunque esté lejos. */
    fun llave(id: String, publica: ByteArray) {}
    /** Última oportunidad de cambiar lo que se manda, ya sabiendo por dónde va. */
    fun ajustar(t: Traspaso, via: String, fuentes: List<Fuente>): List<Fuente> = fuentes
    /** Piden abrir una sesión en vivo ("sala" o "camara"). Puede tardar lo que la persona tarde en contestar. */
    fun pidenVivo(p: Persona, pide: Map<String, Any?>): Boolean = false
    /** Ya se aceptó: hay que ponerle quién escucha. No debe quedarse esperando. */
    fun enVivo(v: Vivo, pide: Map<String, Any?>) {}
    /** La lista que se comparte con ese aparato, o null. */
    fun lista(p: Persona): Lista? = null
}

/** El motor: recibe y manda. No sabe nada de Android ni de pantallas. */
class Nodo(val yo: Llave, private val nombre: () -> String, private val tipo: String, val destino: Destino, private val oyente: Oyente) {
    private var servidor: ServerSocket? = null
    val puerto get() = servidor?.localPort ?: 0
    val web = Web(this)
    private val hilos = Executors.newCachedThreadPool { r -> Thread(r, "zas").apply { isDaemon = true } }
    private val aceptadas = ConcurrentHashMap<String, Traspaso>()
    private val puentes = ConcurrentHashMap<String, CompletableFuture<Canal>>()
    /** Dice si una dirección propia es la de la red directa, para saber por dónde va cada envío. */
    var esDirecta: (String) -> Boolean = { false }
    /** Cómo sacarle una vista en JPEG a algo que se manda. Lo sabe cada sistema. */
    var vista: (Fuente, Int) -> ByteArray? = { _, _ -> null }
    /** Donde queda lo que va con huella y lo que se borra solo. */
    var reserva: Reserva? = null
    private val mudanzas = ConcurrentHashMap.newKeySet<String>()

    fun encender() {
        if (servidor != null) return
        val s = ServerSocket(); s.reuseAddress = true; s.receiveBufferSize = 4 shl 20
        // Un puerto fijo ayuda a los cortafuegos; si está ocupado, sirve cualquiera
        for (p in intArrayOf(48900, 48901, 48902, 0)) try { s.bind(InetSocketAddress(p), 50); break } catch (e: IOException) { if (p == 0) throw e }
        servidor = s
        thread(name = "zas-puerta", isDaemon = true) {
            while (!s.isClosed) try { val c = s.accept(); hilos.execute { atender(c) } } catch (_: IOException) { if (!s.isClosed) Thread.sleep(200) }
        }
    }
    fun apagar() { try { servidor?.close() } catch (_: IOException) {}; servidor = null }

    private fun preparar(s: Socket) { s.tcpNoDelay = true; s.soTimeout = 15_000; try { s.sendBufferSize = 4 shl 20 } catch (_: Exception) {} }

    /** Lo que entra por un camino que no es la red (Bluetooth). */
    fun entrar(s: Tubo) { hilos.execute { atender(s) } }

    private fun atender(s: Socket) {
        try {
            preparar(s); val e = BufferedInputStream(s.getInputStream(), 128 * 1024)
            val m = ByteArray(4); DataInputStream(e).readFully(m)
            if (!m.contentEquals(Canal.MAGIA)) { if (s is Tubo) s.close() else s.use { web.atender(it, m, e) }; return }
            val c = Canal.servidor(s, e, yo); if (s !is Tubo && esDirecta(s.localAddress?.hostAddress ?: "")) c.via = "directa"; val h = saludar(c, null); presentar(c, h)
            h.s("tok")?.let { k -> val p = puentes.remove(k); if (p == null || !p.complete(c)) c.cerrar(); return }
            recibir(c, h, null)
        } catch (_: Exception) { try { s.close() } catch (_: IOException) {} }
    }

    private fun saludar(c: Canal, tok: String?): Map<String, Any?> {
        c.json("t" to "hola", "v" to 5, "n" to nombre(), "k" to tipo, "tok" to tok, "p" to puerto)
        val h = c.leerJson(); if (h.s("t") != "hola") throw IOException("no saludó"); c.version = h.n("v").toInt(); oyente.llave(c.idOtro, c.llaveOtro); return h
    }
    private fun persona(c: Canal, h: Map<String, Any?>) = Persona(c.idOtro, (h.s("n") ?: "").filter { it >= ' ' }.trim().take(40).ifEmpty { "Sin nombre" }, h.s("k") ?: "otro")

    /** Con que uno de los dos encuentre al otro basta: el saludo dice dónde contestar. */
    private fun presentar(c: Canal, h: Map<String, Any?>) {
        val ip = (c.socket.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: return; val p = h.n("p").toInt()
        if (c.via == "wifi" && p in 1..65535 && ':' !in ip) oyente.conocido(persona(c, h), ip, p)
    }

    // ------------------------------------------------------------ conectar

    private fun marcar(ips: List<String>, puerto: Int, fabrica: SocketFactory?, espera: Int): Socket {
        // Se prueban todas las direcciones a la vez y gana la primera que conteste
        // y se insiste: un teléfono con el Wi-Fi dormido, o que apenas abre la app, puede no contestar a la primera
        val gana = CompletableFuture<Socket>(); val veces = 1 + (espera - 1) / 1200; val faltan = java.util.concurrent.atomic.AtomicInteger(ips.size * veces)
        if (ips.isEmpty() || puerto !in 1..65535) throw IOException("sin dirección")
        for (ip in ips) for (k in 0 until veces) hilos.execute {
            if (k > 0) try { gana.get(k * 1200L, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
            if (gana.isDone) return@execute
            val s = fabrica?.createSocket() ?: Socket()
            try { s.receiveBufferSize = 4 shl 20; s.connect(InetSocketAddress(ip, puerto), espera - k * 1200); if (!gana.complete(s)) s.close() }
            catch (e: Exception) { try { s.close() } catch (_: IOException) {}; if (faltan.decrementAndGet() == 0) gana.completeExceptionally(IOException("no contesta")) }
        }
        return try { gana.get(espera + 500L, TimeUnit.MILLISECONDS) } catch (e: Exception) { gana.cancel(false); throw IOException("no contesta") }
    }

    fun alcanza(ips: List<String>, puerto: Int, fabrica: SocketFactory? = null) = try { marcar(ips, puerto, fabrica, 1500).close(); true } catch (_: IOException) { false }

    private fun conectar(ips: List<String>, puerto: Int, id: String?, fabrica: SocketFactory?, espera: Int = 4000): Canal {
        // Dos redes distintas pueden repetir la misma dirección: si contesta otro aparato, se prueban las que faltan
        val faltan = ips.distinct().toMutableList(); var ultimo = IOException("no contesta")
        while (faltan.isNotEmpty()) {
            val s = marcar(faltan, puerto, fabrica, espera); val ip = (s.remoteSocketAddress as InetSocketAddress).address.hostAddress
            try { preparar(s); val c = Canal.cliente(s, yo); if (id != null && c.idOtro != id) throw IOException("no es el aparato que se buscaba"); return c }
            catch (e: IOException) { s.close(); ultimo = e; if (!faltan.removeAll { it == ip }) break }
        }
        throw ultimo
    }

    /** Pregunta quién es (para el QR). */
    fun conocer(ips: List<String>, puerto: Int, id: String?): Persona {
        val c = conectar(ips, puerto, id, null)
        try { val h = saludar(c, null); return persona(c, h) } finally { c.cerrar() }
    }

    /** Toca la puerta de cada dirección de esta red. Sirve cuando el Wi-Fi no deja pasar los anuncios. */
    fun barrer(mia: String, hallado: (Persona, String, Int) -> Unit) {
        val base = mia.substringBeforeLast('.', "").ifEmpty { return }; val p = Executors.newFixedThreadPool(48) { r -> Thread(r, "zas-barre").apply { isDaemon = true } }
        for (i in 1..254) { val ip = "$base.$i"; if (ip != mia) p.execute { val hay = try { Socket().use { it.connect(InetSocketAddress(ip, 48900), 700) }; true } catch (_: IOException) { false }
            if (hay) try { hallado(conocer(listOf(ip), 48900, null), ip, 48900) } catch (_: IOException) {} } }
        p.shutdown(); try { p.awaitTermination(12, TimeUnit.SECONDS) } catch (_: InterruptedException) {}
    }

    /** Nos pidieron por Bluetooth que llamáramos nosotros: quizá de este lado sí se alcanza. */
    fun regresar(ips: List<String>, puerto: Int, id: String, tok: String) { val c = conectar(ips, puerto, id, null, 6000); recibir(c, saludar(c, tok), null) }

    /** Llama por un camino que no es la red. */
    fun porTubo(s: Tubo, id: String?): Canal {
        try { preparar(s); val c = Canal.cliente(s, yo); if (id != null && c.idOtro != id) throw IOException("no es el aparato que se buscaba"); saludar(c, null); return c } catch (e: IOException) { s.close(); throw e }
    }

    // ------------------------------------------------------------ sonar

    /** Hace sonar al otro. [cambio] recibe: sonando, no (no nos tiene confianza), viejo, listo (lo callaron), fallo. Devuelve cómo pararlo. */
    fun sonar(llamar: () -> Canal, cambio: (String) -> Unit): () -> Unit {
        var c: Canal? = null; var alto = false
        hilos.execute {
            try {
                val k = llamar(); c = k; if (alto) { k.cerrar(); return@execute }
                if (k.version < 3) { k.cerrar(); cambio("viejo"); return@execute }
                k.json("t" to "suena"); k.socket.soTimeout = 20_000
                if (k.leerJson().s("t") != "si") { k.cerrar(); cambio("no"); return@execute }
                cambio("sonando"); k.socket.soTimeout = 75_000; while (k.leerJson().s("t") != "calla") {}
                k.cerrar(); cambio("listo")
            } catch (e: Exception) { c?.cerrar(); cambio(if (alto) "listo" else "fallo") }
        }
        return { alto = true; hilos.execute { c?.let { try { it.json("t" to "calla") } catch (_: IOException) {}; Thread.sleep(150); it.cerrar() } } }
    }
    private fun timbrar(c: Canal, quien: Persona) {
        val t = Timbre(quien); if (!oyente.suena(t)) { c.json("t" to "no"); Thread.sleep(100); c.cerrar(); return }
        c.json("t" to "si"); c.socket.soTimeout = 0
        hilos.execute { try { while (c.leerJson().s("t") != "calla") {} } catch (_: IOException) {}; t.callar() }
        try { t.fin.get(60, TimeUnit.SECONDS) } catch (_: Exception) { t.callar() }
        oyente.callo(t); try { c.json("t" to "calla") } catch (_: IOException) {}; Thread.sleep(150); c.cerrar()
    }

    // ------------------------------------------------------------ platicar y carpeta

    /** Entrega mensajes. Devuelve si, no (no recibe de nosotros) o viejo. */
    fun platicar(c: Canal, l: List<Recado>): String = try {
        if (c.version < 4) "viejo" else { c.socket.soTimeout = 20_000; c.json("t" to "chat", "l" to l.map { mapOf("x" to it.x, "v" to it.texto, "d" to it.cuando) }); if (c.leerJson().s("t") == "si") "si" else "no" }
    } finally { c.cerrar() }
    private fun oir(c: Canal, p: Persona, o: Map<String, Any?>) {
        val l = o.objetos("l").take(200).mapNotNull { m -> val x = m.s("x")?.take(40); val v = m.s("v")?.take(20_000); if (x.isNullOrEmpty() || v.isNullOrBlank()) null else Recado(x, v, m.n("d")) }
        c.json("t" to if (l.isNotEmpty() && oyente.recados(p, l)) "si" else "no"); Thread.sleep(100); c.cerrar()
    }

    /** Empareja la carpeta con otro aparato: cada quien baja lo que le falta. Devuelve listo, no (el otro no la comparte con nosotros) o viejo. */
    fun emparejar(c: Canal, k: Carpeta): String = try {
        if (c.version < 4) "viejo" else {
            c.socket.soTimeout = 30_000; c.json("t" to "carpeta", "l" to k.mapa()); val r = c.leerJson()
            if (r.s("t") != "si") "no" else { traer(c, k, k.mezclar(r.objetos("l"))); darles(c, k); "listo" }
        }
    } finally { c.cerrar() }
    private fun compartirla(c: Canal, p: Persona, o: Map<String, Any?>) {
        val k = oyente.carpeta(p); if (k == null) { c.json("t" to "no"); Thread.sleep(100); c.cerrar(); return }
        c.socket.soTimeout = 30_000; val faltan = k.mezclar(o.objetos("l")); c.json("t" to "si", "l" to k.mapa()); darles(c, k); traer(c, k, faltan); c.cerrar()
    }
    private fun traer(c: Canal, k: Carpeta, l: List<Carpeta.Cosa>) {
        for (x in l) { if (x.s > destino.libre() - 200_000_000L) continue; k.recibir(x) { desde, sal ->
            c.json("t" to "trae", "id" to x.id, "a" to desde); var p = desde
            while (p < x.s) { val n = c.leer(); if (c.tipo != 'D') return@recibir false; if (p + n > x.s) throw IOException("datos de más"); sal.write(c.claro, 1, n); p += n }
            true } }
        c.json("t" to "ya")
    }
    private fun darles(c: Canal, k: Carpeta) {
        while (true) { val m = c.leerJson(); if (m.s("t") == "ya") return; if (m.s("t") != "trae") throw IOException("no se entiende")
            val x = k.buscar(m.s("id") ?: ""); val f = x?.let { k.archivo(it) }; var p = m.n("a"); if (x == null || f == null || f.length() != x.s || p !in 0 until x.s) { c.json("t" to "falta"); continue }
            f.inputStream().use { e -> e.channel.position(p); val b = ByteArray(c.bloque + 1); while (p < x.s) { val n = e.read(b, 1, minOf(c.bloque.toLong(), x.s - p).toInt()); if (n <= 0) throw IOException("cambió"); c.mandar('D', b, n); p += n } } }
    }

    // ------------------------------------------------------------ lista compartida y en vivo

    /** Junta la lista con la del otro. Devuelve listo, no (no la comparte con nosotros) o viejo. */
    fun emparejarLista(c: Canal, k: Lista): String = try {
        if (c.version < 5) "viejo" else {
            c.socket.soTimeout = 20_000; c.json("t" to "lista", "l" to k.mapa()); val r = c.leerJson()
            if (r.s("t") != "si") "no" else { k.mezclar(r.objetos("l")); "listo" }
        }
    } finally { c.cerrar() }
    private fun darLista(c: Canal, p: Persona, o: Map<String, Any?>) {
        val k = oyente.lista(p); if (k == null) c.json("t" to "no") else { k.mezclar(o.objetos("l")); c.json("t" to "si", "l" to k.mapa()) }
        Thread.sleep(150); c.cerrar()
    }

    /**
     * Abre una sesión en vivo sobre una conexión ya saludada. Espera a que el otro acepte.
     * Devuelve null si dijo que no. [preparar] pone quién escucha antes de que llegue lo primero.
     */
    fun abrirVivo(c: Canal, p: Persona, pide: Map<String, Any?>, preparar: (Vivo) -> Unit): Vivo? {
        try {
            if (c.version < 5) throw Avisado("${p.nombre} tiene una versión vieja de Zas")
            c.socket.soTimeout = 60_000; c.json(*(pide + ("t" to "vivo")).toList().toTypedArray())
            if (c.leerJson().s("t") != "si") { c.cerrar(); return null }
            val v = Vivo(c, p); preparar(v); hilos.execute { v.escuchar() }; return v
        } catch (e: IOException) { c.cerrar(); throw e }
    }
    private fun atenderVivo(c: Canal, p: Persona, o: Map<String, Any?>) {
        if (!oyente.pidenVivo(p, o)) { c.json("t" to "no"); Thread.sleep(150); c.cerrar(); return }
        c.json("t" to "si"); val v = Vivo(c, p); oyente.enVivo(v, o); v.escuchar()
    }

    // ------------------------------------------------------------ mandar

    /** Crea el envío; [llamar] abre la conexión (directa o por puente) y se vuelve a usar si se corta. */
    fun enviar(a: Persona, fuentes: List<Fuente>, mini: String?, llamar: (Traspaso) -> Canal) = enviar(a, fuentes, mini, Modo(), llamar)
    fun enviar(a: Persona, fuentes: List<Fuente>, mini: String?, modo: Modo, llamar: (Traspaso) -> Canal): Traspaso {
        val t = Traspaso(codigo(8), true, a, fuentes.map { it.item }, mini.takeIf { modo.borra == 0 }, modo); val md = modo; oyente.traspaso(t)
        hilos.execute {
            var intentos = 0; var llevaba = 0L; val cosas = fuentes.toMutableList(); val temporales = ArrayList<java.io.File>()
            try { while (true) try {
                val c = llamar(t); t.canal = c; t.via = c.via; t.cortado = false
                if (t.cancelado) { c.cerrar(); throw Alto(false) }
                if (t.inicio == 0L && md.mudanza == null) { val l = oyente.ajustar(t, c.via, cosas.toList()); if (l.size == cosas.size) { cosas.clear(); cosas.addAll(l); t.cambiar(l.map { it.item }) } }
                mandar(c, t, cosas, temporales); break
            } catch (e: Exception) {
                t.canal?.cerrar(); if (t.hecho > llevaba) { llevaba = t.hecho; intentos = 0 } // si avanzó algo, vale la pena seguir insistiendo
                val i = e as? IOException ?: IOException(e.message ?: e.toString())
                val seguir = t.estado == Estado.PASANDO && !t.cancelado && i !is Alto && i !is FuenteRota && (t.mejorando || intentos++ < 5)
                if (seguir) { t.velocidad = 0; t.cortado = true; t.causa = i.toString(); t.aBluetooth = t.via == "bluetooth" && !t.mejorando; oyente.traspaso(t); if (t.mejorando) t.mejorando = false else Thread.sleep(700L * intentos); continue }
                terminar(t, i); break
            } } finally { temporales.forEach { it.delete() } }
        }
        return t
    }
    /** Ya se puede ir por un camino más rápido: se cuelga y el mismo envío vuelve a llamar, sin perder lo que lleva. */
    fun mejorar(t: Traspaso) { if (t.estado == Estado.PASANDO && !t.cancelado && !t.pausado) { t.mejorando = true; t.canal?.cerrar() } }
    class FuenteRota(m: String) : IOException(m)
    class Rechazo(val por: String) : IOException(por)

    fun directo(ips: List<String>, puerto: Int, id: String?, fabrica: SocketFactory? = null, espera: Int = 4000): (Traspaso) -> Canal = { t ->
        val c = conectar(ips, puerto, id, fabrica, espera); val h = try { saludar(c, null) } catch (e: IOException) { c.cerrar(); throw e }
        t.con = persona(c, h); presentar(c, h); c
    }
    /** Conecta y saluda, sin un envío de por medio. */
    fun abrir(ips: List<String>, puerto: Int, id: String?, espera: Int = 4000): Canal { val c = conectar(ips, puerto, id, null, espera); try { saludar(c, null) } catch (e: IOException) { c.cerrar(); throw e }; return c }

    /** Prepara un token para que el otro aparato nos llame de regreso (cuando nosotros pusimos la red). */
    fun esperarLlamada(tok: String): CompletableFuture<Canal> = CompletableFuture<Canal>().also { puentes[tok] = it }
    fun olvidarLlamada(tok: String) { puentes.remove(tok)?.cancel(false) }

    private fun ofrecer(c: Canal, t: Traspaso) { val md = t.modo
        c.json("t" to "oferta", "x" to t.x, "items" to t.items.map { it.mapa() }, "mini" to t.mini, "borra" to md.borra.takeIf { it > 0 }, "ch" to md.chat.takeIf { it }, "mu" to md.mudanza) }
    /** Lo que contesta el otro, atendiendo antes lo que quiera ver de la oferta. */
    private fun respuesta(c: Canal, t: Traspaso, fuentes: List<Fuente>): Map<String, Any?> {
        var r = c.leerJson(); while (r.s("t") == "mini" || r.s("t") == "trozo" || r.s("t") == "zip") { ensenar(c, t, fuentes, r); r = c.leerJson() }; return r
    }
    /** Arma los zips que pidieron, solo con lo elegido, y deja la oferta al día. */
    private fun recortar(t: Traspaso, fuentes: MutableList<Fuente>, temporales: MutableList<java.io.File>, pide: List<Map<String, Any?>>) {
        for (m in pide.take(50)) {
            val i = m.n("i").toInt(); val f = fuentes.getOrNull(i) ?: continue; val cuales = (m["q"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet() ?: continue
            val canal = f.canal() ?: throw Avisado("No se pudo recortar ${f.item.n.substringAfterLast('/')}")
            canal.use { ch ->
                val quedan = Zip.entradas(ch).filterIndexed { k, _ -> k in cuales }; if (quedan.isEmpty()) throw Avisado("No se pudo recortar ${f.item.n.substringAfterLast('/')}")
                val z = java.io.File.createTempFile("zas-recorte", ".zip").also { temporales.add(it) }; z.outputStream().buffered(Canal.BLOQUE).use { Zip.recortar(ch, quedan, it) }
                fuentes[i] = FuenteArchivo(z, f.item.c, f.item.n, f.item.m)
            }
        }
        t.cambiar(fuentes.map { it.item })
    }

    private fun mandar(c: Canal, t: Traspaso, fuentes: MutableList<Fuente>, temporales: MutableList<java.io.File>) {
        t.pin = c.pin; if (t.estado == Estado.CONECTANDO) t.estado = Estado.ESPERANDO; oyente.traspaso(t)
        val md = t.modo; if (md.borra > 0 && c.version < 4) throw Avisado("${t.con.nombre} tiene una versión vieja de Zas y no se borraría. Que la actualice primero")
        ofrecer(c, t)
        c.socket.soTimeout = 180_000
        // Antes de contestar, el otro puede querer ver lo que se le ofrece
        var r = respuesta(c, t, fuentes)
        if (r.s("t") == "recorta") { recortar(t, fuentes, temporales, r.objetos("l")); oyente.traspaso(t); ofrecer(c, t); r = respuesta(c, t, fuentes) }
        if (r.s("t") == "no" && r.s("por") == "alto") throw Alto(true)
        if (r.s("t") == "no") throw Rechazo(r.s("por") ?: "rechazo")
        if (r.s("t") != "si") throw IOException("respuesta rara")
        val desde = (r["desde"] as? List<*>)?.map { (it as? Number)?.toLong() ?: 0L } ?: emptyList()
        t.omitidos = (r["no"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt()?.takeIf { i -> i in t.items.indices } }?.toSet() ?: emptySet(); t.fuera = t.omitidos.sumOf { t.items[it].s }
        t.estado = Estado.PASANDO; if (t.inicio == 0L) t.inicio = System.currentTimeMillis()
        t.hecho = t.items.indices.sumOf { i -> (desde.getOrNull(i) ?: 0L).coerceIn(0, t.items[i].s) }; oyente.traspaso(t)

        // Mientras se manda, alguien tiene que escuchar por si el otro cancela o avisa que ya acabó
        val fin = CompletableFuture<Boolean>(); c.socket.soTimeout = 0
        t.pausaOtro = false; if (t.pausaMia && c.version >= 2) c.json("t" to "pausa")
        // El Bluetooth se traga cientos de KB antes de mandarlos: solo cuenta lo que el otro dice que ya tiene, y nunca se adelanta de más
        val conAcuse = c.socket is Tubo && c.version >= 3; var enviados = t.hecho
        hilos.execute { try { while (true) { val m = c.leerJson(); if (m.s("t") == "listo") { fin.complete(true); break }; if (conAcuse && m.s("t") == "voy") { t.hecho = m.n("n").coerceIn(0, t.total); t.medir() } else pausas(t, m.s("t")) } } catch (e: IOException) { fin.completeExceptionally(e); c.cerrar() } }
        try {
            for ((i, f) in fuentes.withIndex()) {
                val it = f.item; if (it.enOferta) continue
                var p = (desde.getOrNull(i) ?: 0L).coerceIn(0, it.s); if (p == it.s && it.s > 0) continue
                t.actual = i
                // En un cambio de teléfono, una foto que ya no está no detiene a las demás
                val antes = if (md.mudanza != null && c.version >= 4) try { f.abrir(p) } catch (_: Exception) { c.json("t" to "item", "i" to i, "desde" to p, "falta" to true); t.hecho += it.s - p; enviados += it.s - p; continue } else null
                c.json("t" to "item", "i" to i, "desde" to p)
                val e = antes ?: try { f.abrir(p) } catch (e: Exception) { c.json("t" to "alto"); throw FuenteRota("No se pudo leer ${it.n.substringAfterLast('/')}") }
                Adelanto(e, it.s - p, c.bloque).use { lee ->
                    while (p < it.s) {
                        esperarPausa(c, t); val bloque = lee.toma(); val n = bloque.n
                        if (n < minOf(c.bloque.toLong(), it.s - p).toInt()) { c.json("t" to "alto"); throw FuenteRota("${it.n.substringAfterLast('/')} cambió mientras se mandaba") }
                        c.mandar('D', bloque.b, n); p += n; lee.devuelve(bloque)
                        if (conAcuse) { enviados += n; val v = t.hecho; val lim = System.nanoTime() + 15_000_000_000; while (enviados - t.hecho > VENTANA && !t.cancelado && !t.pausado) { if (c.cerrado) throw IOException("cerrado"); if (t.hecho == v && System.nanoTime() > lim) throw IOException("no avanza"); Thread.sleep(4) } }
                        else { t.hecho += n; t.medir() }
                        if (t.cancelado) { c.json("t" to "alto"); throw Alto(false) }
                    }
                }
                c.json("t" to "fin", "i" to i)
            }
            // Con una pausa del otro lado al final, "listo" puede tardar
            while (true) try { fin.get(120, TimeUnit.SECONDS); break } catch (e: java.util.concurrent.TimeoutException) { if (!t.pausado) throw IOException("no contestó") }
        } catch (e: Exception) {
            if (e is Alto || e is FuenteRota) throw e
            // Si el otro alcanzó a decir por qué, esa es la razón de verdad
            val real = try { fin.get(1500, TimeUnit.MILLISECONDS); return listo(c, t) } catch (x: java.util.concurrent.ExecutionException) { x.cause } catch (_: Exception) { e }
            throw (real as? IOException) ?: IOException(e.message)
        }
        listo(c, t)
    }

    /** Contesta siempre con un solo registro de datos; vacío si no se pudo. */
    private fun ensenar(c: Canal, t: Traspaso, l: List<Fuente>, m: Map<String, Any?>) {
        val f = l.getOrNull(m.n("i").toInt())?.takeIf { !it.item.enOferta && t.modo.borra == 0 }
        val b: ByteArray = try { if (f == null) null else if (m.s("t") == "zip") f.canal()?.use { ch -> val l = Zip.entradas(ch); if (l.isEmpty() || l.size > 4000) null else Json.texto(mapOf("l" to l.map { mapOf("n" to it.texto, "s" to it.tam) })).toByteArray().takeIf { it.size < 3_500_000 } } else if (m.s("t") == "mini") vista(f, m.n("l").toInt().coerceIn(64, 2000))?.takeIf { it.size < 3_000_000 } else {
            val a = m.n("a"); val n = minOf(m.n("n"), c.bloque.toLong(), f.item.s - a).toInt(); if (a < 0 || n <= 0) null else f.abrir(a).use { e -> val x = ByteArray(n); java.io.DataInputStream(e).readFully(x); x } } } catch (_: Exception) { null } ?: ByteArray(0)
        val x = ByteArray(b.size + 1); b.copyInto(x, 1); c.mandar('D', x, b.size)
    }

    private fun pausas(t: Traspaso, m: String?): Boolean = when (m) {
        "pausa" -> { t.pausaOtro = true; t.velocidad = 0; oyente.traspaso(t); true }
        "sigue" -> { t.pausaOtro = false; oyente.traspaso(t); true }
        "late" -> true
        else -> false
    }
    /** En pausa la conexión se queda abierta con un latido cada 5 segundos, para seguir al instante. */
    private fun esperarPausa(c: Canal, t: Traspaso) {
        var k = 0
        while (t.pausado && !t.cancelado) { if (k++ % 25 == 0) c.json("t" to "late"); Thread.sleep(200) }
    }
    fun pausar(t: Traspaso, si: Boolean) {
        if (t.estado != Estado.PASANDO || t.pausaMia == si) return
        t.pausaMia = si; t.velocidad = 0; oyente.traspaso(t); val c = t.canal ?: return
        if (c.version >= 2) hilos.execute { try { c.json("t" to if (si) "pausa" else "sigue") } catch (_: IOException) {} }
    }

    /** Algo que se manda a un lugar que no es otro Zas (Nimbo, un enlace) pero se ve igual que un envío. */
    fun encargo(a: Persona, items: List<Item>, mini: String?, trabajo: (Traspaso) -> Unit): Traspaso {
        val t = Traspaso(codigo(8), true, a, items, mini); t.encargo = true; oyente.traspaso(t)
        hilos.execute { try { t.estado = Estado.PASANDO; t.inicio = System.currentTimeMillis(); oyente.traspaso(t); trabajo(t); if (t.cancelado) throw Alto(false); t.hecho = t.total; t.estado = Estado.LISTO; t.fin = System.currentTimeMillis(); oyente.traspaso(t) }
            catch (e: Exception) { terminar(t, if (t.cancelado) Alto(false) else e as? Avisado ?: Avisado("No se pudo mandar a ${t.con.nombre}. Revisa tu conexión", e)) } }
        return t
    }
    /** Un error cuyo mensaje ya está escrito para la persona. */
    class Avisado(m: String, c: Throwable? = null) : IOException(m, c)

    private fun listo(c: Canal, t: Traspaso) { t.hecho = t.total; t.estado = Estado.LISTO; t.fin = System.currentTimeMillis(); oyente.traspaso(t); c.cerrar() }

    private fun terminar(t: Traspaso, e: IOException) {
        t.fin = System.currentTimeMillis(); t.causa = e.toString() + (e.cause?.let { " <- $it" } ?: "")
        t.estado = when { t.cancelado || e is Alto -> Estado.CANCELADO; e is Rechazo -> Estado.RECHAZADO; else -> Estado.ERROR }
        t.error = when {
            e is Alto && e.porElOtro && !t.cancelado -> "${t.con.nombre} lo canceló"
            t.cancelado -> "Lo cancelaste"
            e is Rechazo && e.por == "espacio" -> "${t.con.nombre} no tiene espacio"
            e is Rechazo -> "${t.con.nombre} no lo aceptó"
            e is FuenteRota || e is Avisado -> e.message
            t.inicio > 0 -> "Se cortó la conexión. Si lo mandan otra vez, sigue donde se quedó"
            e.message == "puente" || e is PuenteRoto -> e.message
            e is EOFException || e is java.net.SocketTimeoutException -> "${t.con.nombre} no contestó"
            else -> "No se pudo conectar con ${t.con.nombre}. Revisa que siga cerca y con la app abierta"
        }
        oyente.traspaso(t)
    }
    private companion object { const val VENTANA = 192_000L }
    class PuenteRoto(m: String) : IOException(m)

    fun cancelar(t: Traspaso) {
        if (!t.estado.vivo) return
        t.cancelado = true; val c = t.canal
        hilos.execute { if (c != null) { try { c.json("t" to "alto") } catch (_: IOException) {}; Thread.sleep(150); c.cerrar() } else if (t.envia && t.estado != Estado.PASANDO) terminar(t, Alto(false)) }
    }

    // ------------------------------------------------------------ recibir

    /** Nos unimos a la red del que manda y le hablamos nosotros; él manda por esta misma conexión. */
    fun unirse(ip: String, puerto: Int, id: String, tok: String, bytes: Long, fabrica: SocketFactory?) {
        var c: Canal? = null
        for (i in 1..5) try { c = conectar(listOf(ip), puerto, id, fabrica); break } catch (e: IOException) { if (i == 5) throw e; Thread.sleep(700) }
        c!!.via = "directa"; recibir(c, saludar(c, tok), bytes)
    }

    private val pases = ConcurrentHashMap<String, Long>()
    /** La persona ya dijo que sí por Bluetooth: la oferta de ese aparato, de ese tamaño, entra sin preguntar otra vez. */
    fun darPase(id: String, bytes: Long) { pases[id] = bytes }

    /** El que manda va a cambiar de camino algo que ya se está recibiendo: no hay que volver a preguntar. */
    fun cambiando(de: String, x: String): Boolean = aceptadas[de + x]?.takeIf { !it.cancelado && it.estado == Estado.PASANDO }?.also { it.cambiando = true } != null

    private fun recibir(c: Canal, h: Map<String, Any?>, pase: Long?) {
        var t: Traspaso? = null; var ent: Entrante? = null; var mio = false
        fun soltar() { if (mio) { mio = false; t?.uso?.release() } }
        try {
            c.socket.soTimeout = 60_000
            val o = c.leerJson(); when (o.s("t")) { "suena" -> { timbrar(c, persona(c, h)); return }; "chat" -> { oir(c, persona(c, h), o); return }; "carpeta" -> { compartirla(c, persona(c, h), o); return }; "lista" -> { darLista(c, persona(c, h), o); return }; "vivo" -> { atenderVivo(c, persona(c, h), o); return } }
            if (o.s("t") != "oferta") throw IOException("no ofreció nada")
            var items = o.objetos("items").map { Item.de(it) }
            if (items.isEmpty() || items.size > 20_000) throw IOException("oferta inválida")
            val quien = persona(c, h); val clave = quien.id + (o.s("x") ?: "")
            // Si aquí ya se canceló y el aviso se perdió en el camino, el otro vuelve a llamar solo: se le repite que no
            if (aceptadas[clave]?.cancelado == true) { c.json("t" to "no", "por" to "alto"); Thread.sleep(100); c.cerrar(); return }
            val previo = aceptadas[clave]?.takeIf { it.items == items && !it.cancelado }
            val tr = previo ?: Traspaso(o.s("x") ?: codigo(8), false, quien, items, o.s("mini")?.takeIf { it.length < 60_000 }, Modo(o.n("borra").coerceIn(0, 604_800).toInt(), o["ch"] == true, o.s("mu")?.take(40)))
            t = tr; val antes = tr.canal; tr.canal = c; tr.pin = c.pin; tr.via = c.via; tr.cambiando = false
            // Si volvió por otro camino, el anterior tiene que soltar el archivo antes de seguir
            if (antes != null && antes !== c) antes.cerrar(); if (!tr.uso.tryAcquire(10, TimeUnit.SECONDS)) throw IOException("ocupado"); mio = true; tr.cortado = false
            val conPase = (pase ?: pases.remove(quien.id)) == tr.total
            val mu = tr.modo.mudanza?.let { quien.id + it }
            val sola = if (previo != null || conPase || mu != null && mu in mudanzas) true else oyente.decidir(quien.id, items)
            if (sola == false) { c.json("t" to "no", "por" to "rechazo"); c.cerrar(); return }
            if (sola == null) {
                tr.estado = Estado.ESPERANDO; val e = Entrante(tr, c); ent = e; oyente.oferta(e)
                // Si el que manda se arrepiente mientras preguntamos, la pregunta se quita sola
                // y mientras tanto por aquí llegan las fotos que se piden para verlas antes
                c.socket.soTimeout = 45_000
                val vigia = hilos.submit { try { while (e.pendiente || e.cola.isNotEmpty()) if (c.hay(250)) { val n = c.leer(); if (c.tipo == 'D') e.cola.poll()?.complete(c.claro.copyOfRange(1, n + 1)) else if (Json.objeto(String(c.claro, 1, n)).s("t") == "alto") throw Alto(true) } } catch (x: Alto) { e.respuesta.completeExceptionally(x) } catch (_: Exception) { e.responder(false) } finally { while (true) (e.cola.poll() ?: break).complete(ByteArray(0)) } }
                val si = try { var r: Boolean? = null; while (r == null) r = try { e.respuesta.get(1, TimeUnit.SECONDS) } catch (_: java.util.concurrent.TimeoutException) { if (System.currentTimeMillis() > e.hasta) e.responder(false); null }; r } catch (x: java.util.concurrent.ExecutionException) { throw x.cause!! }
                ent = null; oyente.ofertaTerminada(e) // la pregunta se quita al contestar, no al terminar de pasar
                vigia.get(45, TimeUnit.SECONDS); tr.aparte = e.aparte; tr.omitidos = e.omitidos.filter { it in items.indices && !items[it].enOferta }.toSet(); tr.fuera = tr.omitidos.sumOf { items[it].s }
                if (!si) { c.json("t" to "no", "por" to "rechazo"); Thread.sleep(100); c.cerrar(); return }
                // Quiere solo una parte de algún zip: el que manda lo arma y vuelve a ofrecer
                val pide = e.recortes.filter { (i, q) -> i in items.indices && i !in tr.omitidos && q.isNotEmpty() }
                if (pide.isNotEmpty()) {
                    c.json("t" to "recorta", "l" to pide.map { mapOf("i" to it.key, "q" to it.value.sorted()) }); c.socket.soTimeout = 180_000
                    val n = c.leerJson(); if (n.s("t") != "oferta" || n.s("x") != o.s("x")) throw IOException("orden inesperado")
                    val nuevos = n.objetos("items").map { Item.de(it) }
                    // Solo pueden cambiar los zips que se pidieron, y solo para pesar menos
                    if (nuevos.size != items.size || nuevos.indices.any { val a = items[it]; val b = nuevos[it]; if (it in pide) a.n != b.n || b.s > a.s + 65_536 else a != b }) throw IOException("oferta inválida")
                    items = nuevos; tr.cambiar(nuevos); tr.fuera = tr.omitidos.sumOf { items[it].s }
                }
            }
            if (mu != null) mudanzas.add(mu)
            val rsv = reserva?.takeIf { tr.aparte || tr.modo.borra > 0 }; if (rsv == null && tr.modo.borra > 0) { c.json("t" to "no", "por" to "rechazo"); throw IOException("sin reserva") }
            val des: Destino = rsv ?: destino; fun guardar(x: Item) = if (rsv != null) rsv.guardar(quien.id, quien.nombre, x, tr.modo.borra) else des.terminar(quien.id, x).also { l -> if (mu != null) des.anotar(quien.id, x, l) }
            if (mu != null) items.forEachIndexed { i, x -> if (!x.enOferta && !tr.lugares.containsKey(i)) des.yaTengo(quien.id, x)?.let { tr.lugares[i] = it } }
            if (tr.total - tr.fuera > destino.libre() - 50_000_000L && tr.total > tr.fuera) { c.json("t" to "no", "por" to "espacio"); throw IOException("espacio") }
            aceptadas[clave] = tr; if (aceptadas.size > 60) aceptadas.keys.take(20).forEach { if (aceptadas[it]?.estado?.vivo != true) aceptadas.remove(it) }
            val desde = items.mapIndexed { i, x -> if (x.enOferta) 0L else if (tr.lugares.containsKey(i) || i in tr.omitidos) x.s else des.avance(quien.id, x).coerceIn(0, x.s) }
            tr.estado = Estado.PASANDO; if (tr.inicio == 0L) tr.inicio = System.currentTimeMillis()
            tr.error = null; tr.hecho = desde.sum(); oyente.traspaso(tr)
            c.json("t" to "si", "desde" to desde, "no" to tr.omitidos.sorted().takeIf { it.isNotEmpty() }); c.socket.soTimeout = if (c.socket is Tubo) 18_000 else 45_000; tr.pausaOtro = false; if (tr.pausaMia && c.version >= 2) c.json("t" to "pausa")
            fun mensaje(): Map<String, Any?> { while (true) { val m = c.leerJson(); if (!pausas(tr, m.s("t"))) return m } }

            for ((i, it) in items.withIndex()) {
                if (it.enOferta) { if (rsv != null && !tr.lugares.containsKey(i)) tr.lugares[i] = rsv.guardar(quien.id, quien.nombre, it, tr.modo.borra); continue }
                if (desde[i] == it.s && it.s > 0) { if (!tr.lugares.containsKey(i) && i !in tr.omitidos) tr.lugares[i] = guardar(it); continue }
                val acusa = c.socket is Tubo && c.version >= 3; var dicho = tr.hecho
                val m = mensaje(); if (m.s("t") != "item" || m.n("i") != i.toLong() || m.n("desde") != desde[i]) throw IOException("orden inesperado")
                if (m["falta"] == true) { tr.hecho += it.s - desde[i]; continue }
                tr.actual = i; var p = desde[i]
                Escritor(des.abrir(quien.id, it, p)).use { sal ->
                    while (p < it.s) {
                        val n = c.leer()
                        if (c.tipo != 'D') { val m = try { Json.objeto(String(c.claro, 1, n)).s("t") } catch (_: IllegalArgumentException) { null }; if (m == "alto") throw Alto(true); if (pausas(tr, m)) continue; throw IOException("se esperaban datos") }
                        if (p + n > it.s) throw IOException("datos de más")
                        sal.escribe(c.claro, 1, n); p += n; tr.hecho += n; tr.medir()
                        if (acusa && (tr.hecho - dicho >= 24_000 || p == it.s)) { dicho = tr.hecho; c.json("t" to "voy", "n" to dicho) }
                        if (tr.cancelado) throw Alto(false)
                    }
                }
                if (mensaje().s("t") != "fin") throw IOException("faltó el final")
                if (i !in tr.omitidos && !tr.lugares.containsKey(i)) tr.lugares[i] = guardar(it)
            }
            c.json("t" to "listo"); tr.hecho = tr.total; tr.estado = Estado.LISTO; tr.fin = System.currentTimeMillis(); oyente.traspaso(tr)
            // El que manda cierra; si no, cerramos nosotros
            c.socket.soTimeout = 3000; try { c.leer() } catch (_: IOException) {}
            c.cerrar()
        } catch (e: Exception) {
            c.cerrar(); soltar(); val tr = t
            // Un corte a medio camino se perdona unos segundos: el que manda vuelve a llamar solo
            if (tr != null && tr.estado == Estado.PASANDO && tr.canal === c && e is IOException && e !is Alto && !tr.cancelado && e.message?.contains("ENOSPC") != true) {
                tr.velocidad = 0; tr.cortado = true; tr.causa = e.toString(); oyente.traspaso(tr)
                var i = 0; while (i++ < if (tr.cambiando) 750 else if (c.socket is Tubo) 300 else 75) { if (tr.canal !== c || tr.estado != Estado.PASANDO) return; if (tr.cancelado) { terminar(tr, Alto(false)); return }; Thread.sleep(200) }
                if (tr.canal !== c || tr.estado != Estado.PASANDO) return; tr.cortado = false
            }
            if (tr != null && tr.estado != Estado.LISTO && tr.canal === c) {
                if (tr.inicio == 0L) { tr.estado = Estado.CANCELADO; tr.error = "${tr.con.nombre} lo canceló"; if (e.message == "espacio") { tr.estado = Estado.ERROR; tr.error = "No hay espacio: hacen falta ${peso(tr.total - tr.fuera)}"; oyente.traspaso(tr) } }
                else if (e.message?.contains("ENOSPC") == true) { terminar(tr, IOException()); tr.error = "Se acabó el espacio"; oyente.traspaso(tr) }
                else terminar(tr, e as? IOException ?: IOException(e.message))
            }
        } finally { soltar(); ent?.let { oyente.ofertaTerminada(it) } }
    }

    internal fun avisar(t: Traspaso) = oyente.traspaso(t)
    internal fun nombrePropio() = nombre()
}
