import com.lalocf.zas.core.*
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.*
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private class Nuevo(val nom: String, val dir: File) : Oyente {
    val llegan = LinkedBlockingQueue<Entrante>(); val ts = CopyOnWriteArrayList<Traspaso>(); val llaves = ConcurrentHashMap<String, ByteArray>()
    @Volatile var regla: Boolean? = true; @Volatile var lista: Lista? = null; @Volatile var entra = true; @Volatile var ligera: File? = null
    val sala = Sala(nom, false); val vivos = LinkedBlockingQueue<Vivo>(); val datos = LinkedBlockingQueue<Pair<Char, ByteArray>>(); val dicho = LinkedBlockingQueue<String>(); val voces = LinkedBlockingQueue<Pair<String, ByteArray>>()
    val n = Nodo(Llave.nueva(), { nom }, "android", DestinoCarpeta(dir), this).also { it.encender() }
    override fun decidir(id: String) = regla
    override fun oferta(e: Entrante) { llegan.add(e) }
    override fun traspaso(t: Traspaso) { if (t !in ts) ts.add(t) }
    override fun llave(id: String, publica: ByteArray) { llaves[id] = publica }
    override fun lista(p: Persona) = lista
    override fun ajustar(t: Traspaso, via: String, fuentes: List<Fuente>): List<Fuente> = ligera?.let { l -> fuentes.map { FuenteArchivo(l, "foto", it.item.n) } } ?: fuentes
    override fun pidenVivo(p: Persona, pide: Map<String, Any?>) = entra
    override fun enVivo(v: Vivo, pide: Map<String, Any?>) {
        if (pide.s("q") == "sala") { sala.alDice = { de, t -> dicho.add("$de: $t") }; sala.alVoz = { de, b, d, n -> voces.add(de to b.copyOfRange(d, d + n)) }; sala.sumar(v) }
        else { v.alDatos = { c, _, b, d, n -> datos.add(c to b.copyOfRange(d, d + n)) }; vivos.add(v) }
    }
}

private fun par(): Pair<Tubo, Tubo> {
    val ss = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")); val x = Socket("127.0.0.1", ss.localPort); val y = ss.accept(); ss.close()
    fun t(k: Socket) = Tubo(k.getInputStream(), k.getOutputStream()) { k.close() }
    return t(x) to t(y)
}

fun nuevas(base: File) {
    val L = listOf("127.0.0.1"); val az = java.util.Random(11)
    val a = Nuevo("Ana", File(base, "na")); val b = Nuevo("Beto", File(base, "nb")); val c = Nuevo("Caro", File(base, "nc"))
    fun arch(n: String, d: ByteArray) = File(base, "no/$n").apply { parentFile.mkdirs(); writeBytes(d) }
    fun azar(n: Int) = ByteArray(n).also { az.nextBytes(it) }
    fun canal(q: Nuevo) = a.n.abrir(L, q.n.puerto, q.n.yo.id)

    // Zip: ver lo de adentro y bajar solo una parte
    val uno = azar(700_000); val dos = "hola mundo ".repeat(40_000).toByteArray(); val tres = azar(900_000)
    val z = File(base, "no/Mod.zip").apply { parentFile.mkdirs(); ZipOutputStream(outputStream()).use { o -> for ((n, d) in listOf("Mod/pack.json" to dos, "Mod/images/uno.bin" to uno, "Mod/songs/tres ñ.bin" to tres)) { o.putNextEntry(ZipEntry(n)); o.write(d); o.closeEntry() } } }
    b.regla = null
    var t = a.n.enviar(nadie, listOf(FuenteArchivo(z)), null, a.n.directo(L, b.n.puerto, null)); var e = b.llegan.poll(5, TimeUnit.SECONDS)!!
    val dentro = e.contenido(0)
    ver("zip: se ve lo que trae antes de bajarlo", dentro?.map { it.first } == listOf("Mod/pack.json", "Mod/images/uno.bin", "Mod/songs/tres ñ.bin") && dentro[1].second == 700_000L, dentro)
    e.responder(true, recortes = mapOf(0 to setOf(0, 2))); t.espera(30); Thread.sleep(200)
    val llego = File(b.dir, "Mod.zip")
    ver("zip: llega solo lo elegido", t.estado == Estado.LISTO && llego.exists() && ZipFile(llego).use { f -> f.entries().toList().map { it.name } == listOf("Mod/pack.json", "Mod/songs/tres ñ.bin") && sha(f.getInputStream(f.getEntry("Mod/songs/tres ñ.bin")).readBytes()).contentEquals(sha(tres)) && String(f.getInputStream(f.getEntry("Mod/pack.json")).readBytes()) == String(dos) }, "${t.estado} ${t.error} ${llego.length()}")
    ver("zip: el peso se actualiza en los dos", t.total == llego.length() && b.ts.last().total == llego.length() && t.total < z.length(), "${t.total} ${z.length()}")
    b.regla = true

    // Fotos ligeras: se cambia lo que se manda justo antes de ofrecerlo
    val grande = arch("foto.jpg", azar(500_000)); a.ligera = arch("chica.jpg", azar(40_000))
    t = a.n.enviar(nadie, listOf(FuenteArchivo(grande, "foto")), null, a.n.directo(L, b.n.puerto, null)).espera(); Thread.sleep(200); a.ligera = null
    ver("fotos ligeras: llega la versión chica", t.estado == Estado.LISTO && t.total == 40_000L && File(b.dir, "foto.jpg").length() == 40_000L, "${t.estado} ${t.total}")

    // Por Bluetooth lo que se puede apretar viaja apretado y llega igual
    val texto = arch("hoja.xml", "<SubTexture name=\"bf idle\" x=\"10\" y=\"20\"/>\n".repeat(30_000).toByteArray()); val duro = arch("duro.bin", azar(300_000))
    var salio = 0L; val p = par()
    val contado = Tubo(p.first.getInputStream(), object : java.io.OutputStream() { val o = p.first.getOutputStream(); override fun write(b: Int) { o.write(b) }; override fun write(x: ByteArray, i: Int, n: Int) { salio += n; o.write(x, i, n) } }) { p.first.close() }
    b.n.entrar(p.second); t = a.n.enviar(nadie, listOf(FuenteArchivo(texto), FuenteArchivo(duro)), null) { a.n.porTubo(contado, b.n.yo.id) }.espera(60); Thread.sleep(200)
    ver("bluetooth: apretado llega idéntico", t.estado == Estado.LISTO && sha(File(b.dir, "hoja.xml").readBytes()).contentEquals(sha(texto.readBytes())) && sha(File(b.dir, "duro.bin").readBytes()).contentEquals(sha(duro.readBytes())), "${t.estado} ${t.error}")
    ver("bluetooth: el texto pesa mucho menos en el aire", salio < 500_000, "$salio de ${texto.length() + duro.length()}")
    ver("se guarda la llave del otro para escribirle de lejos", b.llaves[a.n.yo.id] != null && a.llaves[b.n.yo.id] != null)

    // Walkie y grupo: Ana al centro, Beto y Caro
    val centro = Sala("Ana", true); val oido = LinkedBlockingQueue<String>(); val suena = LinkedBlockingQueue<String>(); var gente = emptyList<String>()
    centro.alDice = { de, x -> oido.add("$de: $x") }; centro.alVoz = { de, _, _, _ -> suena.add(de) }; centro.alGente = { gente = it }
    for (q in listOf(b, c)) a.n.abrirVivo(canal(q), Persona(q.n.yo.id, q.nom, "android"), mapOf("q" to "sala")) { centro.sumar(it) }
    Thread.sleep(500)
    ver("grupo: todos se ven", gente == listOf("Beto", "Caro") && b.sala.quienes() == listOf("Ana", "Caro") && c.sala.quienes() == listOf("Ana", "Beto"), "$gente ${b.sala.quienes()} ${c.sala.quienes()}")
    b.sala.dice("qué onda")
    ver("grupo: lo de uno le llega a todos", oido.poll(3, TimeUnit.SECONDS) == "Beto: qué onda" && c.dicho.poll(3, TimeUnit.SECONDS) == "Beto: qué onda" && b.dicho.isEmpty())
    val pcm = ShortArray(640) { (Math.sin(it * 0.3) * 12000).toInt().toShort() }; val apretado = Voces.apretar(pcm, pcm.size)
    ver("voz: se entiende igual después de apretarla", Voces.abrir(apretado, 0, apretado.size).indices.all { Math.abs(Voces.abrir(apretado, 0, apretado.size)[it] - pcm[it]) < 700 })
    c.sala.voz(apretado)
    val vb = b.voces.poll(3, TimeUnit.SECONDS)
    ver("walkie: la voz pasa por el centro", suena.poll(3, TimeUnit.SECONDS) == "Caro" && vb?.first == "Caro" && vb.second.contentEquals(apretado), vb?.first)
    centro.voz(apretado); ver("walkie: la del centro llega a todos", b.voces.poll(3, TimeUnit.SECONDS)?.first == "Ana" && c.voces.poll(3, TimeUnit.SECONDS) != null)
    c.sala.cerrar(); Thread.sleep(600)
    ver("grupo: al salir uno, los demás siguen", gente == listOf("Beto") && b.sala.abierta && b.sala.quienes() == listOf("Ana"), "$gente ${b.sala.quienes()}")
    centro.cerrar(); Thread.sleep(600); ver("grupo: si el que lo abrió cuelga, se acaba", !b.sala.abierta)

    // Cámara: datos en los dos sentidos
    val veo = LinkedBlockingQueue<Pair<Char, ByteArray>>()
    val v = a.n.abrirVivo(canal(b), Persona(b.n.yo.id, "Beto", "android"), mapOf("q" to "camara")) { x -> x.alDatos = { k, _, d, i, n -> veo.add(k to d.copyOfRange(i, i + n)) } }!!
    val suya = b.vivos.poll(3, TimeUnit.SECONDS)!!; val cuadro = azar(60_000); suya.datos('f', 0, cuadro)
    ver("cámara: el cuadro llega entero", veo.poll(3, TimeUnit.SECONDS)?.let { it.first == 'f' && it.second.contentEquals(cuadro) } == true)
    var colgo = false; suya.alCerrar = { colgo = true }; v.cerrar(); Thread.sleep(600); ver("cámara: colgar avisa al otro", colgo && !suya.abierta)
    b.entra = false; ver("en vivo: si no quiere, no entra", a.n.abrirVivo(canal(b), nadie, mapOf("q" to "camara")) {} == null); b.entra = true

    // Lista compartida
    val la = Lista(File(base, "la.json")); val lb = Lista(File(base, "lb.json")); la.agregar("Leche"); lb.agregar("Tortillas"); b.lista = lb
    ver("lista: se juntan las dos", a.n.emparejarLista(canal(b), la) == "listo" && la.todo().map { it.t }.toSet() == setOf("Leche", "Tortillas") && lb.todo().size == 2)
    lb.marcar(lb.todo().first { it.t == "Leche" }.x, true); Thread.sleep(5); la.quitar(la.todo().first { it.t == "Tortillas" }.x); a.n.emparejarLista(canal(b), la)
    ver("lista: gana el cambio más nuevo", la.todo().map { it.t to it.hecho } == listOf("Leche" to true) && lb.todo().map { it.t to it.hecho } == listOf("Leche" to true), "${la.todo()} ${lb.todo()}")
    ver("lista: se guarda", Lista(File(base, "la.json")).todo().size == 1)
    b.lista = null; ver("lista: si no la comparte, no", a.n.emparejarLista(canal(b), la) == "no")

    // Mensajes que esperan, con un buzón de mentira que se porta como ntfy
    val guardado = CopyOnWriteArrayList<Triple<String, Long, String>>()
    val s = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    s.createContext("/") { x ->
        val ruta = x.requestURI.path.trim('/')
        val r = if (x.requestMethod == "POST") { guardado.add(Triple(ruta, System.currentTimeMillis() / 1000, x.requestBody.readBytes().toString(Charsets.UTF_8))); "{}" }
        else { val temas = ruta.removeSuffix("/json").split(","); val desde = x.requestURI.query.substringAfter("since=").toLongOrNull() ?: 0
            guardado.filter { it.first in temas && it.second >= desde }.joinToString("") { Json.texto(mapOf("event" to "message", "topic" to it.first, "time" to it.second, "message" to it.third)) + "\n" } }
        val y = r.toByteArray(); x.sendResponseHeaders(200, if (y.isEmpty()) -1 else y.size.toLong()); x.responseBody.use { it.write(y) }
    }
    s.start(); val url = "http://127.0.0.1:${s.address.port}"
    val k1 = Llave.nueva(); val k2 = Llave.nueva(); val k3 = Llave.nueva(); val b1 = Buzon(k1, url); val b2 = Buzon(k2, url); val b3 = Buzon(k3, url)
    b1.mandar(k2.pub, mapOf("t" to "m", "x" to "1", "v" to "ya llegué ñ"))
    val (r, hasta) = b2.leer(listOf(k1.pub), 0)
    ver("de lejos: el recado llega cifrado al otro", r.size == 1 && r[0].first == k1.id && r[0].second.s("v") == "ya llegué ñ" && hasta > 0, r)
    ver("de lejos: el buzón no ve el texto", guardado.none { "llegu" in it.third })
    ver("de lejos: otro no lo puede abrir", b3.leer(listOf(k1.pub), 0).first.isEmpty() && b3.abrir(k1.pub, k3.id, guardado[0].third) == null)
    ver("de lejos: un recado alterado se descarta", b2.abrir(k1.pub, k2.id, guardado[0].third.reversed()) == null)
    s.stop(0)
    listOf(a, b, c).forEach { it.n.apagar() }

    val br = com.lalocf.zas.core.Brujula()
    for (g in 0 until 90 step 10) br.anota(g.toFloat(), -60)
    ver("brújula: con un pedazo de vuelta no señala", br.hacia() == null)
    for (vuelta in 0..1) for (g in 0 until 360 step 10) { val d = Math.toRadians((g - 120).toDouble()); br.anota(g.toFloat(), (-70 + 9 * Math.cos(d)).toInt()) }
    val h = br.hacia()
    ver("brújula: señala donde llega más fuerte", h != null && kotlin.math.abs(h - 120f) < 25f)
    val plana = com.lalocf.zas.core.Brujula(); for (g in 0 until 360 step 10) plana.anota(g.toFloat(), -70 + g % 2)
    ver("brújula: señal pareja no señala", plana.hacia() == null)
    val med = com.lalocf.zas.core.Mediana(); med.llega(0, -60); med.llega(100, -60); ver("mediana: un brinco no cuenta", med.llega(200, -95) == -60f)
}
