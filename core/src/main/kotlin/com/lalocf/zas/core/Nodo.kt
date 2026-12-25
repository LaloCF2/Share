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
class Entrante(val traspaso: Traspaso) {
    internal val respuesta = CompletableFuture<Boolean>()
    fun responder(si: Boolean) { respuesta.complete(si) }
    val pendiente get() = !respuesta.isDone
}

interface Oyente {
    /** Devuelve true si se acepta sola (aparato de confianza), false si se rechaza sola, null si hay que preguntar. */
    fun decidir(id: String): Boolean?
    fun oferta(e: Entrante)
    fun ofertaTerminada(e: Entrante) {}
    fun traspaso(t: Traspaso)
}

/** El motor: recibe y manda. No sabe nada de Android ni de pantallas. */
class Nodo(val yo: Llave, private val nombre: () -> String, private val tipo: String, val destino: Destino, private val oyente: Oyente) {
    private var servidor: ServerSocket? = null
    val puerto get() = servidor?.localPort ?: 0
    val web = Web(this)
    private val hilos = Executors.newCachedThreadPool { r -> Thread(r, "zas").apply { isDaemon = true } }
    private val aceptadas = ConcurrentHashMap<String, Traspaso>()
    private val puentes = ConcurrentHashMap<String, CompletableFuture<Canal>>()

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

    private fun atender(s: Socket) {
        try {
            preparar(s); val e = BufferedInputStream(s.getInputStream(), 128 * 1024)
            val m = ByteArray(4); DataInputStream(e).readFully(m)
            if (!m.contentEquals(Canal.MAGIA)) { s.use { web.atender(it, m, e) }; return }
            val c = Canal.servidor(s, e, yo); val h = saludar(c, null)
            val p = h.s("tok")?.let { puentes.remove(it) }
            if (p != null) { if (!p.complete(c)) c.cerrar(); return }
            recibir(c, h, null)
        } catch (_: Exception) { try { s.close() } catch (_: IOException) {} }
    }

    private fun saludar(c: Canal, tok: String?): Map<String, Any?> {
        c.json("t" to "hola", "v" to 2, "n" to nombre(), "k" to tipo, "tok" to tok)
        val h = c.leerJson(); if (h.s("t") != "hola") throw IOException("no saludó"); c.version = h.n("v").toInt(); return h
    }
    private fun persona(c: Canal, h: Map<String, Any?>) = Persona(c.idOtro, (h.s("n") ?: "").filter { it >= ' ' }.trim().take(40).ifEmpty { "Sin nombre" }, h.s("k") ?: "otro")

    // ------------------------------------------------------------ conectar

    private fun marcar(ips: List<String>, puerto: Int, fabrica: SocketFactory?, espera: Int): Socket {
        // Se prueban todas las direcciones a la vez y gana la primera que conteste
        val gana = CompletableFuture<Socket>(); val faltan = java.util.concurrent.atomic.AtomicInteger(ips.size)
        if (ips.isEmpty()) throw IOException("sin dirección")
        for (ip in ips) hilos.execute {
            val s = fabrica?.createSocket() ?: Socket()
            try { s.receiveBufferSize = 4 shl 20; s.connect(InetSocketAddress(ip, puerto), espera); if (!gana.complete(s)) s.close() }
            catch (e: Exception) { try { s.close() } catch (_: IOException) {}; if (faltan.decrementAndGet() == 0) gana.completeExceptionally(IOException("no contesta")) }
        }
        return try { gana.get(espera + 500L, TimeUnit.MILLISECONDS) } catch (e: Exception) { gana.cancel(false); throw IOException("no contesta") }
    }

    fun alcanza(ips: List<String>, puerto: Int, fabrica: SocketFactory? = null) = try { marcar(ips, puerto, fabrica, 1500).close(); true } catch (_: IOException) { false }

    private fun conectar(ips: List<String>, puerto: Int, id: String?, fabrica: SocketFactory?): Canal {
        // Dos redes distintas pueden repetir la misma dirección: si contesta otro aparato, se prueban las que faltan
        val faltan = ips.distinct().toMutableList(); var ultimo = IOException("no contesta")
        while (faltan.isNotEmpty()) {
            val s = marcar(faltan, puerto, fabrica, 4000); val ip = (s.remoteSocketAddress as InetSocketAddress).address.hostAddress
            try { preparar(s); val c = Canal.cliente(s, yo); if (id != null && c.idOtro != id) throw IOException("no es el aparato que se buscaba"); return c }
            catch (e: IOException) { s.close(); ultimo = e; if (!faltan.removeAll { it == ip }) break }
        }
        throw ultimo
    }

    /** Pregunta quién es (para el QR). */
    fun conocer(ips: List<String>, puerto: Int, id: String?): Persona {
        val c = conectar(ips, puerto, id, null)
        try { return persona(c, saludar(c, null)) } finally { c.cerrar() }
    }

    // ------------------------------------------------------------ mandar

    /** Crea el envío; [llamar] abre la conexión (directa o por puente) y se vuelve a usar si se corta. */
    fun enviar(a: Persona, fuentes: List<Fuente>, mini: String?, llamar: (Traspaso) -> Canal): Traspaso {
        val t = Traspaso(codigo(8), true, a, fuentes.map { it.item }, mini); oyente.traspaso(t)
        hilos.execute {
            var intentos = 0
            while (true) try {
                val c = llamar(t); t.canal = c
                if (t.cancelado) { c.cerrar(); throw Alto(false) }
                mandar(c, t, fuentes); break
            } catch (e: Exception) {
                t.canal?.cerrar()
                val i = e as? IOException ?: IOException(e.message ?: e.toString())
                val seguir = t.estado == Estado.PASANDO && !t.cancelado && i !is Alto && i !is FuenteRota && intentos++ < 5
                if (seguir) { t.velocidad = 0; oyente.traspaso(t); Thread.sleep(700L * intentos); continue }
                terminar(t, i); break
            }
        }
        return t
    }
    class FuenteRota(m: String) : IOException(m)
    class Rechazo(val por: String) : IOException(por)

    fun directo(ips: List<String>, puerto: Int, id: String?, fabrica: SocketFactory? = null): (Traspaso) -> Canal = { t ->
        val c = conectar(ips, puerto, id, fabrica); val h = try { saludar(c, null) } catch (e: IOException) { c.cerrar(); throw e }
        t.con = persona(c, h); c
    }

    /** Prepara un token para que el otro aparato nos llame de regreso (cuando nosotros pusimos la red). */
    fun esperarLlamada(tok: String): CompletableFuture<Canal> = CompletableFuture<Canal>().also { puentes[tok] = it }
    fun olvidarLlamada(tok: String) { puentes.remove(tok)?.cancel(false) }

    private fun mandar(c: Canal, t: Traspaso, fuentes: List<Fuente>) {
        t.pin = c.pin; if (t.estado == Estado.CONECTANDO) t.estado = Estado.ESPERANDO; oyente.traspaso(t)
        c.json("t" to "oferta", "x" to t.x, "items" to t.items.map { it.mapa() }, "mini" to t.mini)
        c.socket.soTimeout = 180_000
        val r = c.leerJson()
        if (r.s("t") == "no") throw Rechazo(r.s("por") ?: "rechazo")
        if (r.s("t") != "si") throw IOException("respuesta rara")
        val desde = (r["desde"] as? List<*>)?.map { (it as? Number)?.toLong() ?: 0L } ?: emptyList()
        t.estado = Estado.PASANDO; if (t.inicio == 0L) t.inicio = System.currentTimeMillis()
        t.hecho = t.items.indices.sumOf { i -> (desde.getOrNull(i) ?: 0L).coerceIn(0, t.items[i].s) }; oyente.traspaso(t)

        // Mientras se manda, alguien tiene que escuchar por si el otro cancela o avisa que ya acabó
        val fin = CompletableFuture<Boolean>(); c.socket.soTimeout = 0
        t.pausaOtro = false; if (t.pausaMia && c.version >= 2) c.json("t" to "pausa")
        hilos.execute { try { while (true) { val m = c.leerJson(); if (m.s("t") == "listo") { fin.complete(true); break }; pausas(t, m.s("t")) } } catch (e: IOException) { fin.completeExceptionally(e); c.cerrar() } }
        try {
            val b = ByteArray(Canal.BLOQUE + 1)
            for ((i, f) in fuentes.withIndex()) {
                val it = f.item; if (it.enOferta) continue
                var p = (desde.getOrNull(i) ?: 0L).coerceIn(0, it.s); if (p == it.s && it.s > 0) continue
                t.actual = i; c.json("t" to "item", "i" to i, "desde" to p)
                val e = try { f.abrir(p) } catch (e: Exception) { c.json("t" to "alto"); throw FuenteRota("No se pudo leer ${it.n.substringAfterLast('/')}") }
                e.use { en ->
                    while (p < it.s) {
                        esperarPausa(c, t); var n = 0; val quiero = minOf(Canal.BLOQUE.toLong(), it.s - p).toInt()
                        while (n < quiero) { val k = try { en.read(b, 1 + n, quiero - n) } catch (x: IOException) { -1 }; if (k <= 0) break; n += k }
                        if (n < quiero) { c.json("t" to "alto"); throw FuenteRota("${it.n.substringAfterLast('/')} cambió mientras se mandaba") }
                        c.mandar('D', b, n); p += n; t.hecho += n; t.medir()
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
        recibir(c!!, saludar(c, tok), bytes)
    }

    private val pases = ConcurrentHashMap<String, Long>()
    /** La persona ya dijo que sí por Bluetooth: la oferta de ese aparato, de ese tamaño, entra sin preguntar otra vez. */
    fun darPase(id: String, bytes: Long) { pases[id] = bytes }

    private fun recibir(c: Canal, h: Map<String, Any?>, pase: Long?) {
        var t: Traspaso? = null; var ent: Entrante? = null
        try {
            c.socket.soTimeout = 60_000
            val o = c.leerJson(); if (o.s("t") != "oferta") throw IOException("no ofreció nada")
            val items = o.objetos("items").map { Item.de(it) }
            if (items.isEmpty() || items.size > 20_000) throw IOException("oferta inválida")
            val quien = persona(c, h); val clave = quien.id + (o.s("x") ?: "")
            val previo = aceptadas[clave]?.takeIf { it.items == items && !it.cancelado }
            val tr = previo ?: Traspaso(o.s("x") ?: codigo(8), false, quien, items, o.s("mini")?.takeIf { it.length < 60_000 })
            t = tr; tr.canal = c; tr.pin = c.pin
            val conPase = (pase ?: pases.remove(quien.id)) == tr.total
            val sola = if (previo != null || conPase) true else oyente.decidir(quien.id)
            if (sola == false) { c.json("t" to "no", "por" to "rechazo"); c.cerrar(); return }
            if (sola == null) {
                tr.estado = Estado.ESPERANDO; val e = Entrante(tr); ent = e; oyente.oferta(e)
                // Si el que manda se arrepiente mientras preguntamos, la pregunta se quita sola
                c.socket.soTimeout = 0
                val vigia = hilos.submit { try { c.socket.getInputStream().let { while (e.pendiente) { if (c.socket.isClosed) break; if (it.available() > 0) { c.leerJson(); break }; Thread.sleep(250) } } } catch (x: Alto) { e.respuesta.completeExceptionally(x) } catch (_: Exception) { if (e.pendiente) e.respuesta.complete(false) } }
                val si = try { e.respuesta.get(170, TimeUnit.SECONDS) } catch (x: java.util.concurrent.ExecutionException) { throw x.cause!! } catch (x: java.util.concurrent.TimeoutException) { e.respuesta.complete(false); false }
                ent = null; oyente.ofertaTerminada(e) // la pregunta se quita al contestar, no al terminar de pasar
                vigia.get(2, TimeUnit.SECONDS)
                if (!si) { c.json("t" to "no", "por" to "rechazo"); Thread.sleep(100); c.cerrar(); return }
            }
            if (tr.total > destino.libre() - 50_000_000L && tr.total > 0) { c.json("t" to "no", "por" to "espacio"); throw IOException("espacio") }
            aceptadas[clave] = tr; if (aceptadas.size > 60) aceptadas.keys.take(20).forEach { if (aceptadas[it]?.estado?.vivo != true) aceptadas.remove(it) }
            val desde = items.mapIndexed { i, x -> if (x.enOferta) 0L else if (tr.lugares.containsKey(i)) x.s else destino.avance(quien.id, x).coerceIn(0, x.s) }
            tr.estado = Estado.PASANDO; if (tr.inicio == 0L) tr.inicio = System.currentTimeMillis()
            tr.error = null; tr.hecho = desde.sum(); oyente.traspaso(tr)
            c.json("t" to "si", "desde" to desde); c.socket.soTimeout = 45_000; tr.pausaOtro = false; if (tr.pausaMia && c.version >= 2) c.json("t" to "pausa")
            fun mensaje(): Map<String, Any?> { while (true) { val m = c.leerJson(); if (!pausas(tr, m.s("t"))) return m } }

            for ((i, it) in items.withIndex()) {
                if (it.enOferta) continue
                if (desde[i] == it.s && it.s > 0) { if (!tr.lugares.containsKey(i)) tr.lugares[i] = destino.terminar(quien.id, it); continue }
                val m = mensaje(); if (m.s("t") != "item" || m.n("i") != i.toLong() || m.n("desde") != desde[i]) throw IOException("orden inesperado")
                tr.actual = i; var p = desde[i]
                destino.abrir(quien.id, it, p).use { sal ->
                    while (p < it.s) {
                        val n = c.leer()
                        if (c.tipo != 'D') { val m = try { Json.objeto(String(c.claro, 1, n)).s("t") } catch (_: IllegalArgumentException) { null }; if (m == "alto") throw Alto(true); if (pausas(tr, m)) continue; throw IOException("se esperaban datos") }
                        if (p + n > it.s) throw IOException("datos de más")
                        sal.write(c.claro, 1, n); p += n; tr.hecho += n; tr.medir()
                        if (tr.cancelado) throw Alto(false)
                    }
                }
                if (mensaje().s("t") != "fin") throw IOException("faltó el final")
                tr.lugares[i] = destino.terminar(quien.id, it)
            }
            c.json("t" to "listo"); tr.hecho = tr.total; tr.estado = Estado.LISTO; tr.fin = System.currentTimeMillis(); oyente.traspaso(tr)
            // El que manda cierra; si no, cerramos nosotros
            c.socket.soTimeout = 3000; try { c.leer() } catch (_: IOException) {}
            c.cerrar()
        } catch (e: Exception) {
            c.cerrar(); val tr = t
            if (tr != null && tr.estado != Estado.LISTO && tr.canal === c) {
                if (tr.inicio == 0L) { tr.estado = Estado.CANCELADO; tr.error = "${tr.con.nombre} lo canceló"; if (e.message == "espacio") { tr.estado = Estado.ERROR; tr.error = "No hay espacio: hacen falta ${peso(tr.total)}"; oyente.traspaso(tr) } }
                else if (e.message?.contains("ENOSPC") == true) { terminar(tr, IOException()); tr.error = "Se acabó el espacio"; oyente.traspaso(tr) }
                else terminar(tr, e as? IOException ?: IOException(e.message))
            }
        } finally { ent?.let { oyente.ofertaTerminada(it) } }
    }

    internal fun avisar(t: Traspaso) = oyente.traspaso(t)
    internal fun nombrePropio() = nombre()
}
