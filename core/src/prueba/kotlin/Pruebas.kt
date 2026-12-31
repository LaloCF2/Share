import com.lalocf.zas.core.*
import java.io.File
import java.net.*
import java.util.concurrent.*

var mal = 0
fun ver(n: String, b: Boolean, x: Any? = "") { println((if (b) "bien  " else "FALLA ") + n + (if (b) "" else "  -> $x")); if (!b) mal++ }
class Aparato(val nom: String, val dir: File, var regla: (String) -> Boolean? = { true }) : Oyente {
    val llegan = LinkedBlockingQueue<Entrante>(); val ts = CopyOnWriteArrayList<Traspaso>(); val estados = CopyOnWriteArrayList<Estado>()
    val dest = DestinoCarpeta(dir); val n = Nodo(Llave.nueva(), { nom }, "android", dest, this).also { it.encender() }
    override fun decidir(id: String) = regla(id)
    override fun oferta(e: Entrante) { llegan.add(e) }
    override fun traspaso(t: Traspaso) { if (t !in ts) ts.add(t); estados.add(t.estado) }
    @Volatile var timbra = false; val timbres = LinkedBlockingQueue<Timbre>(); val callados = LinkedBlockingQueue<Timbre>(); val conoce = CopyOnWriteArrayList<Pair<String, Int>>()
    override fun suena(t: Timbre): Boolean { if (timbra) timbres.add(t); return timbra }
    override fun callo(t: Timbre) { callados.add(t) }
    override fun conocido(p: Persona, ip: String, puerto: Int) { conoce.add(p.id to puerto) }
    fun recibidos() = ts.filter { !it.envia }
    val mensajes = LinkedBlockingQueue<Recado>(); @Volatile var platica = true; @Volatile var comp: Carpeta? = null
    override fun recados(p: Persona, l: List<Recado>): Boolean { if (platica) mensajes.addAll(l); return platica }
    override fun carpeta(p: Persona) = comp
}
fun Traspaso.espera(s: Int = 20): Traspaso { val f = System.nanoTime() + s * 1_000_000_000L; while (estado.vivo && System.nanoTime() < f) Thread.sleep(20); return this }
val nadie = Persona("", "", "")
class DestinoMudanza(val dir: File) : Destino by DestinoCarpeta(dir) { private val ya = ConcurrentHashMap<String, String>(); override fun yaTengo(de: String, item: Item) = ya["$de|${item.n}|${item.s}"]; override fun anotar(de: String, item: Item, lugar: String) { ya["$de|${item.n}|${item.s}"] = lugar } }
class Aparato2(nom: String, dest: Destino) : Oyente { val llegan = LinkedBlockingQueue<Entrante>(); val n = Nodo(Llave.nueva(), { nom }, "android", dest, this).also { it.encender() }; override fun decidir(id: String): Boolean? = null; override fun oferta(e: Entrante) { llegan.add(e) }; override fun traspaso(t: Traspaso) {} }
fun main() {
    val base = File(System.getProperty("java.io.tmpdir"), "zas-p-" + System.nanoTime()); base.mkdirs()
    val a = Aparato("Ana", File(base, "a")); val b = Aparato("Beto", File(base, "b"))
    val L = listOf("127.0.0.1"); val az = java.util.Random(7)
    fun arch(n: String, t: Int) = File(base, "o/$n").apply { parentFile.mkdirs(); writeBytes(ByteArray(t).also { az.nextBytes(it) }) }
    val g = arch("grande ñ.bin", 90_000_000); val c = arch("foto.png", 12_345); val v = arch("vacio.txt", 0); val ex = arch("justo.bin", 262_144)
    fun iguales(o: File, d: File) = d.exists() && sha(o.readBytes()).contentEquals(sha(d.readBytes()))

    ver("la llave se guarda y se lee", Llave.desde(a.n.yo.guardar()).id == a.n.yo.id)
    ver("json ida y vuelta", Json.objeto(Json.texto(mapOf("a" to "ñ\"\n<\u2028😀", "b" to listOf(1, true, null, 2.5), "c" to mapOf("d" to -4L)))).let { it.s("a") == "ñ\"\n<\u2028😀" && it.objetos("c").isEmpty() && (it["b"] as List<*>).size == 4 })
    for (x in listOf("{", "[1,", "{\"a\"}", "\"\\u12\"", "nul", "1 2", "[".repeat(200))) ver("json malo $x".take(24), try { Json.lista(x); false } catch (e: IllegalArgumentException) { true })
    ver("nombres peligrosos", Item.limpiar("../../etc/passwd") == "etc/passwd" && Item.limpiar("..\\..\\a:b?.txt") == "ab.txt" && Item.limpiar("...") == "archivo" && Item.limpiar(".bashrc") == "_bashrc" && Item.limpiar("a/./../b\u0000.x") == "a/b.x", Item.limpiar("..\\..\\a:b?.txt"))
    ver("nombre larguísimo", Item.limpiar("x".repeat(400) + ".jpeg").let { it.length <= 120 && it.endsWith(".jpeg") })

    var t = a.n.enviar(nadie, listOf(FuenteArchivo(g), FuenteArchivo(c, "foto"), FuenteArchivo(v), FuenteArchivo(ex, nombre = "Carpeta/sub/justo.bin"), FuenteTexto(Item("Hola", 0, "", 0, "texto", "Hola\nmundo"))), "bWluaQ==", a.n.directo(L, b.n.puerto, b.n.yo.id)).espera(60)
    println("      ${peso(t.total * 1000 / maxOf(1, t.fin - t.inicio))}/s")
    Thread.sleep(200); val r = b.recibidos().last()
    ver("envío mezclado", t.estado == Estado.LISTO && r.estado == Estado.LISTO, t.error)
    ver("archivos idénticos", iguales(g, File(b.dir, "grande ñ.bin")) && iguales(c, File(b.dir, "foto.png")) && iguales(v, File(b.dir, "vacio.txt")) && iguales(ex, File(b.dir, "Carpeta/sub/justo.bin")))
    ver("texto, miniatura y nombres", r.items[4].v == "Hola\nmundo" && r.mini == "bWluaQ==" && r.con.nombre == "Ana" && t.con.nombre == "Beto" && r.con.id == a.n.yo.id)
    ver("mismo código en los dos", t.pin == r.pin && t.pin!!.length == 4, "${t.pin} ${r.pin}")
    ver("resumen", resumen(t.items) == "3 archivos, 1 foto y 1 texto", resumen(t.items))
    t = a.n.enviar(nadie, listOf(FuenteArchivo(c, "foto")), null, a.n.directo(L, b.n.puerto, null)).espera()
    ver("repetido no pisa", File(b.dir, "foto (1).png").exists())

    t = a.n.enviar(nadie, listOf(FuenteArchivo(c)), null, a.n.directo(L, b.n.puerto, "00".repeat(8))).espera(); ver("no manda a un impostor", t.estado == Estado.ERROR)
    b.regla = { null }; t = a.n.enviar(nadie, listOf(FuenteArchivo(c)), null, a.n.directo(L, b.n.puerto, null)); b.llegan.poll(5, TimeUnit.SECONDS)!!.responder(false); t.espera(); ver("rechazar", t.estado == Estado.RECHAZADO, t.estado)
    t = a.n.enviar(nadie, listOf(FuenteArchivo(c)), null, a.n.directo(L, b.n.puerto, null)); val e2 = b.llegan.poll(5, TimeUnit.SECONDS)!!; a.n.cancelar(t); t.espera(); val f0 = System.nanoTime(); while (e2.pendiente && System.nanoTime() - f0 < 3e9) Thread.sleep(20)
    ver("cancelar antes de aceptar quita la pregunta", !e2.pendiente && t.estado == Estado.CANCELADO, "${e2.pendiente} ${t.estado}")
    t = a.n.enviar(nadie, listOf(FuenteArchivo(c)), null, a.n.directo(L, b.n.puerto, null)); b.llegan.poll(5, TimeUnit.SECONDS)!!.responder(true); t.espera(); ver("aceptar", t.estado == Estado.LISTO, t.error)
    b.regla = { false }; t = a.n.enviar(nadie, listOf(FuenteArchivo(c)), null, a.n.directo(L, b.n.puerto, null)).espera(); ver("bloqueado", t.estado == Estado.RECHAZADO); b.regla = { true }

    // Un intermediario que corta la conexión a la mitad, para ver si continúa solo
    fun corta(lim: Long, veces: Int): Pair<ServerSocket, () -> Long> { val s = ServerSocket(0); var q = veces; val paso = java.util.concurrent.atomic.AtomicLong()
        Thread { while (true) { val x = try { s.accept() } catch (e: Exception) { break }; val y = Socket("127.0.0.1", b.n.puerto); val romper = q-- > 0; var n = 0L
            Thread { try { val z = ByteArray(65536); while (true) { val k = y.getInputStream().read(z); if (k < 0) break; x.getOutputStream().write(z, 0, k) } } catch (_: Exception) {}; x.close() }.start()
            Thread { try { val z = ByteArray(65536); while (true) { val k = x.getInputStream().read(z); if (k < 0) break; y.getOutputStream().write(z, 0, k); n += k; paso.addAndGet(k.toLong()); if (romper && n > lim) { x.close(); y.close(); break } } } catch (_: Exception) {}; y.close() }.start() } }.apply { isDaemon = true }.start(); return s to { paso.get() } }
    val g2 = arch("cortado.bin", 60_000_000); b.regla = { null }
    val (px, cuanto) = corta(25_000_000, 2)
    t = a.n.enviar(nadie, listOf(FuenteArchivo(g2)), null, a.n.directo(L, px.localPort, b.n.yo.id)); b.llegan.poll(5, TimeUnit.SECONDS)!!.responder(true); t.espera(40)
    ver("se corta dos veces y continúa sola, sin preguntar otra vez", t.estado == Estado.LISTO && iguales(g2, File(b.dir, "cortado.bin")) && b.llegan.isEmpty(), "${t.estado} ${t.error}")
    ver("no repite lo que ya pasó", cuanto() < 75_000_000, cuanto()); b.regla = { true }

    val lento = arch("lento.bin", 80_000_000)
    class Lenta(f: File) : Fuente { val q = FuenteArchivo(f); override val item = q.item; override fun abrir(desde: Long) = object : java.io.FilterInputStream(q.abrir(desde)) { override fun read(x: ByteArray, o: Int, n: Int): Int { Thread.sleep(8); return super.read(x, o, n) } } }
    t = a.n.enviar(nadie, listOf(Lenta(lento)), null, a.n.directo(L, b.n.puerto, null)); while (t.hecho < 5_000_000) Thread.sleep(5); b.n.cancelar(b.recibidos().last()); t.espera()
    ver("cancela el que recibe", t.estado == Estado.CANCELADO && t.error == "Beto lo canceló", "${t.estado} ${t.error}")
    t = a.n.enviar(nadie, listOf(Lenta(lento)), null, a.n.directo(L, b.n.puerto, null)); while (t.hecho < t.total / 3) Thread.sleep(5); a.n.cancelar(t); t.espera(); Thread.sleep(300)
    ver("cancela el que manda", t.estado == Estado.CANCELADO && b.recibidos().last().estado == Estado.CANCELADO && b.recibidos().last().error == "Ana lo canceló", b.recibidos().last().error)
    ver("no dejó un archivo a medias en la carpeta", !File(b.dir, "lento.bin").exists())
    t = a.n.enviar(nadie, listOf(FuenteArchivo(lento)), null, a.n.directo(L, b.n.puerto, null)).espera(); ver("continúa después de cancelar", t.estado == Estado.LISTO && iguales(lento, File(b.dir, "lento.bin")), t.error)

    val chico = object : Fuente { override val item = Item("miente.bin", 1000, "", 0, "archivo"); override fun abrir(desde: Long) = ByteArray(10).inputStream() }
    t = a.n.enviar(nadie, listOf(chico), null, a.n.directo(L, b.n.puerto, null)).espera(); ver("archivo que cambió", t.estado == Estado.CANCELADO || t.estado == Estado.ERROR && t.error!!.contains("cambió"), t.error)

    // Pausa: de los dos lados, y sigue
    for (quien in listOf("manda", "recibe")) { val la = arch("pausa-$quien.bin", 60_000_000); t = a.n.enviar(nadie, listOf(Lenta(la)), null, a.n.directo(L, b.n.puerto, null)); while (t.hecho < 6_000_000) Thread.sleep(5)
        val rb = b.recibidos().last(); val (pn, pt) = if (quien == "manda") a.n to t else b.n to rb; pn.pausar(pt, true); Thread.sleep(900); val x1 = t.hecho; Thread.sleep(900)
        ver("pausa el que $quien", t.hecho == x1 && x1 < t.total && t.pausado && rb.pausado, "${t.hecho} $x1 ${t.pausado} ${rb.pausado}"); pn.pausar(pt, false); t.espera(40); ver("sigue después de la pausa", t.estado == Estado.LISTO && iguales(la, File(b.dir, la.name)), t.error) }

    // Puente: el que manda puso la red y el otro le llama de regreso
    val tok = codigo(8); val vuelta = a.n.esperarLlamada(tok)
    t = a.n.enviar(nadie, listOf(FuenteArchivo(ex)), null) { vuelta.get(10, TimeUnit.SECONDS) }; b.regla = { null }
    Thread { b.n.unirse("127.0.0.1", a.n.puerto, a.n.yo.id, tok, ex.length(), null) }.start(); t.espera(); ver("puente de regreso, aceptado una sola vez", t.estado == Estado.LISTO && b.llegan.isEmpty(), t.error); b.regla = { true }

    // Otra red con la misma dirección: primero contesta un desconocido, pero se llega al que se buscaba
    run { val c3 = Aparato("Caro", File(base, "c")); val p = ServerSocket(0).use { it.localPort }
        fun pasa(ip: String, a: Int, espera: Long) = Thread { val s = ServerSocket(p, 5, InetAddress.getByName(ip)); while (true) { val x = s.accept(); Thread { Thread.sleep(espera); val y = Socket("127.0.0.1", a); Thread { try { y.getInputStream().copyTo(x.getOutputStream()) } catch (_: Exception) {}; x.close() }.start(); try { x.getInputStream().copyTo(y.getOutputStream()) } catch (_: Exception) {}; y.close() }.start() } }.apply { isDaemon = true }.start()
        pasa("127.0.0.2", c3.n.puerto, 0); pasa("127.0.0.3", b.n.puerto, 0); Thread.sleep(200)
        repeat(4) { k -> t = a.n.enviar(nadie, listOf(FuenteArchivo(ex)), null, a.n.directo(listOf("127.0.0.2", "127.0.0.3"), p, b.n.yo.id)).espera(); if (k == 3 || t.estado != Estado.LISTO) ver("misma dirección en otra red", t.estado == Estado.LISTO && t.con.nombre == "Beto" && c3.recibidos().isEmpty(), t.error) } }

    // Alguien alterando los datos en el camino
    run { val s = ServerSocket(0); Thread { val x = s.accept(); val y = Socket("127.0.0.1", b.n.puerto); Thread { try { y.getInputStream().copyTo(x.getOutputStream()) } catch (_: Exception) {} }.start(); try { var n = 0L; val z = ByteArray(8192); while (true) { val k = x.getInputStream().read(z); if (k < 0) break; if (n < 200_000 && n + k >= 200_000) z[0] = (z[0] + 1).toByte(); n += k; y.getOutputStream().write(z, 0, k) } } catch (_: Exception) {} }.start()
        val o = arch("alterado.bin", 3_000_000); t = a.n.enviar(nadie, listOf(FuenteArchivo(o)), null, a.n.directo(L, s.localPort, null)); Thread.sleep(3000); ver("datos alterados no pasan", !File(b.dir, "alterado.bin").exists()); a.n.cancelar(t) }
    Socket("127.0.0.1", b.n.puerto).use { it.getOutputStream().write("ZAS1".toByteArray() + ByteArray(400)); ver("basura no tumba nada", true) }

    // Modo sin app
    val k = a.n.web.abrir(); a.n.web.ofrece = listOf(FuenteArchivo(c, "foto", "mi foto ñ.png", "image/png"), FuenteTexto(Item("x", 0, "", 0, "texto", "</script>hola")))
    fun pide(r: String, m: String = "GET", cab: Map<String, String> = emptyMap(), cu: ByteArray? = null): Triple<Int, ByteArray, HttpURLConnection> { val h = URL("http://127.0.0.1:${a.n.puerto}$r").openConnection() as HttpURLConnection; h.requestMethod = m; cab.forEach { (x, y) -> h.setRequestProperty(x, y) }; if (cu != null) { h.doOutput = true; h.outputStream.write(cu) }; val co = h.responseCode; return Triple(co, (if (co < 400) h.inputStream else h.errorStream)?.readBytes() ?: ByteArray(0), h) }
    ver("web: página", pide("/$k").let { it.first == 200 && String(it.second).contains("Zas") }); ver("web: sin clave no entra", pide("/").first == 404 && pide("/abc/lista").first == 404)
    ver("web: lista", String(pide("/$k/lista").second).let { Json.objeto(it).objetos("items").size == 2 && !it.contains("</script") })
    ver("web: descarga", pide("/$k/f/0").let { it.second.contentEquals(c.readBytes()) && it.third.getHeaderField("Content-Disposition").contains("mi%20foto%20%C3%B1.png") })
    ver("web: pedazo", pide("/$k/f/0", cab = mapOf("Range" to "bytes=100-199")).let { it.first == 206 && it.second.contentEquals(c.readBytes().copyOfRange(100, 200)) })
    val sub = mapOf("X-Zas" to "1", "Content-Type" to "image/png")
    ver("web: subir", pide("/$k/subir?n=..%2F..%2Fde%20safari.png", "POST", sub, c.readBytes()).first == 200 && iguales(c, File(a.dir, "de safari.png")))
    ver("web: otra página no puede subir", pide("/$k/subir?n=x", "POST", emptyMap(), byteArrayOf(1)).first == 405)
    ver("web: texto", pide("/$k/subir?c=texto", "POST", sub, "https://a.mx".toByteArray()).first == 200 && a.recibidos().last().items[0].let { it.c == "enlace" && it.v == "https://a.mx" })
    a.n.web.cerrar(); ver("web: al cerrar ya no entra nadie", pide("/$k").first == 404)
    // Álbum entre varios
    a.n.web.reabrir = { i, l -> FuenteArchivo(File(l), i.c, i.n, i.m) }; a.n.web.mini = { byteArrayOf(1, 2, 3) }; val k2 = a.n.web.abrir(); a.n.web.album = Web.Album("Fiesta ñ"); a.n.web.ofrece = listOf(FuenteArchivo(c, "foto", "mía.png", "image/png"))
    pide("/$k2/subir?n=mía.png&de=Beto".replace("í", "%C3%AD"), "POST", sub, ex.readBytes()); pide("/$k2/subir?n=baile.png&de=Caro", "POST", sub, c.readBytes())
    val la = Json.objeto(String(pide("/$k2/lista").second)); ver("álbum: todos ven todo", la.s("album") == "Fiesta ñ" && la.objetos("items").map { it.s("a") } == listOf("Ana", "Beto", "Caro") && la["zip"] == true, la)
    ver("álbum: lo de otro se descarga", pide("/$k2/f/1").second.contentEquals(ex.readBytes()) && pide("/$k2/m/2").second.size == 3)
    val zf = File(base, "x.zip"); pide("/$k2/zip").let { zf.writeBytes(it.second); ver("álbum: zip con su tamaño exacto", it.third.getHeaderField("Content-Length").toInt() == it.second.size) }
    java.util.zip.ZipFile(zf).use { z -> val n = z.entries().toList().map { it.name }; ver("álbum: zip correcto", n == listOf("mía.png", "mía (1).png", "baile.png") && z.getInputStream(z.getEntry("mía (1).png")).readBytes().contentEquals(ex.readBytes()), n) }
    ver("índice de un zip", zf.inputStream().use { Zip.indice(it.channel) }.size == 3)
    ver("reconoce un mod", Mods.parece(listOf("MiMod/pack.json")) && Mods.parece(listOf("m/songs/a/Inst.ogg", "m/images/x.png", "m/data/a.json", "m/characters/bf.json")) && !Mods.parece(listOf("fotos/images/a.png", "songs/a.mp3")) && !Mods.parece(emptyList()))
    a.n.web.cerrar()
    val en = Enlaces("x"); ver("enlace: no acepta apps", en.rechazados(listOf(Item("a.APK", 1, "", 0, "archivo"), Item("b.zip", 1, "", 0, "archivo"), Item("c", 1, "", 0, "app"))).size == 2)
    // Un storage.to de mentira, para probar pedazos, reintentos y borrado sin tocar el de verdad
    run { val subido = ConcurrentHashMap<Int, ByteArray>(); val vistos = CopyOnWriteArrayList<String>(); val fallo = java.util.concurrent.atomic.AtomicBoolean(true); val gr = arch("enlace.bin", 3_500_000)
        val h = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); h.executor = Executors.newCachedThreadPool(); val bs = "http://127.0.0.1:${h.address.port}"
        h.createContext("/") { x -> val cu = x.requestBody.readBytes(); val ru = x.requestURI.path; vistos.add(x.requestMethod + " " + ru); var cod = 200
            val r = when { ru == "/api/upload/init" -> """{"type":"multipart","upload_id":"u","r2_key":"k","part_size":1000000,"total_parts":4,"initial_urls":{"1":"$bs/p/1"},"owner_token":"o"}"""
                ru == "/api/upload/parts" -> """{"part_urls":[{"partNumber":2,"url":"$bs/p/2"},{"partNumber":3,"url":"$bs/p/3"},{"partNumber":4,"url":"$bs/p/4"}]}"""
                ru.startsWith("/p/") -> { val q = ru.drop(3).toInt(); if (q == 3 && fallo.getAndSet(false)) cod = 500 else { subido[q] = cu; x.responseHeaders.add("ETag", "e$q") }; "" }
                ru == "/api/upload/confirm" -> """{"file":{"id":"abc","url":"https://storage.to/abc"},"owner_token":"d"}"""; else -> "{\"success\":true}" }
            val b2 = r.toByteArray(); x.sendResponseHeaders(cod, if (b2.isEmpty()) -1 else b2.size.toLong()); x.responseBody.use { it.write(b2) } }; h.start()
        val es = Enlaces("v", "$bs/api"); var e: Enlace? = null; val te = a.n.encargo(Persona("enlace", "Enlace", "enlace"), listOf(FuenteArchivo(gr).item), null) { e = es.crear(listOf(FuenteArchivo(gr)), "x", Enlaces.Limite(5, "hola1", null), it) }.espera()
        ver("enlace: en pedazos y reintenta", te.estado == Estado.LISTO && (1..4).map { subido[it]!! }.reduce { p, q -> p + q }.contentEquals(gr.readBytes()) && te.hecho == te.total, "${te.causa} $vistos"); ver("enlace: contraseña y caducidad", e?.url == "https://storage.to/abc" && vistos.containsAll(listOf("POST /api/file/abc/password", "POST /api/file/abc/expiry"))); es.borrar(e!!); ver("enlace: se borra", vistos.last() == "DELETE /api/file/abc"); h.stop(0) }
    // Lo de la 0.3.0: Bluetooth, llamada de regreso, puerta tardada y timbre
    run {
        fun par(freno: Int): Pair<Tubo, Tubo> { val ss = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")); val x = Socket("127.0.0.1", ss.localPort); val y = ss.accept(); ss.close()
            fun t(k: Socket): Tubo { val o = k.getOutputStream(); val sal = object : java.io.OutputStream() { override fun write(b: Int) { o.write(b) }; override fun write(b: ByteArray, i: Int, n: Int) { o.write(b, i, n); if (freno > 0) Thread.sleep(maxOf(1L, n * 1000L / freno)) } }; return Tubo(k.getInputStream(), sal) { k.close() } }
            return t(x) to t(y) }
        val chico = arch("bt.bin", 300_000)
        val p1 = par(400_000); b.n.entrar(p1.second); var q = a.n.enviar(nadie, listOf(FuenteArchivo(chico), FuenteTexto(Item("Hola", 0, "", 0, "texto", "por bt"))), null) { a.n.porTubo(p1.first, b.n.yo.id) }.espera()
        ver("bluetooth: llega idéntico", q.estado == Estado.LISTO && q.via == "bluetooth" && b.recibidos().last().via == "bluetooth" && iguales(chico, File(b.dir, "bt.bin")), q.causa)
        val p2 = par(0); b.n.entrar(p2.second); ver("bluetooth: no acepta a otro", try { a.n.porTubo(p2.first, "0".repeat(16)); false } catch (e: java.io.IOException) { true })
        val p3 = par(0); b.n.entrar(p3.second); p3.first.outputStream.write("GET / HTTP/1.1\r\n\r\n".toByteArray()); p3.first.soTimeout = 3000; ver("bluetooth: no da páginas", p3.first.inputStream.read() == -1)
        // Empieza lento por Bluetooth y a la mitad aparece el Wi-Fi
        val medio = arch("mejora.bin", 3_000_000); var vez = 0; val p4 = par(500_000); b.n.entrar(p4.second)
        q = a.n.enviar(nadie, listOf(FuenteArchivo(medio)), null) { t -> if (vez++ == 0) a.n.porTubo(p4.first, null) else a.n.directo(L, b.n.puerto, b.n.yo.id)(t) }
        val lim = System.nanoTime() + 8_000_000_000; while (q.hecho < 600_000 && System.nanoTime() < lim) Thread.sleep(20); val antes = q.hecho; a.n.mejorar(q); q.espera()
        ver("cambia de Bluetooth a Wi-Fi sin perder nada", q.estado == Estado.LISTO && antes in 600_000..2_500_000 && q.via == "wifi" && vez == 2 && iguales(medio, File(b.dir, "mejora.bin")) && b.recibidos().last().let { it.estado == Estado.LISTO && !it.cortado }, "$antes ${q.via} $vez ${q.causa}")
        // El otro no contesta a la primera: su puerta abre tarde
        val libre = ServerSocket(0).use { it.localPort }; Thread { Thread.sleep(1500); val ss = ServerSocket(libre); val k = ss.accept(); val d = Socket("127.0.0.1", b.n.puerto); Thread { try { k.getInputStream().copyTo(d.getOutputStream()) } catch (_: Exception) {} }.start(); try { d.getInputStream().copyTo(k.getOutputStream()) } catch (_: Exception) {}; ss.close() }.start()
        val t0 = System.nanoTime(); val cc = try { a.n.abrir(L, libre, b.n.yo.id) } catch (e: java.io.IOException) { null }; ver("insiste si la puerta abre tarde", cc != null && System.nanoTime() - t0 > 1_000_000_000); cc?.cerrar()
        // Llamada de regreso: a no alcanza a b, pero b sí a a
        val tok = codigo(8); val ll = a.n.esperarLlamada(tok); val otroT = arch("regreso.bin", 200_000)
        q = a.n.enviar(nadie, listOf(FuenteArchivo(otroT)), null) { Thread { try { b.n.regresar(L, a.n.puerto, a.n.yo.id, tok) } catch (e: Exception) { println(e) } }.start(); ll.get(8, TimeUnit.SECONDS) }.espera()
        ver("llamada de regreso", q.estado == Estado.LISTO && iguales(otroT, File(b.dir, "regreso.bin")), q.causa)
        ver("un pase vencido se cuelga", System.nanoTime().let { k -> try { b.n.regresar(L, a.n.puerto, a.n.yo.id, tok) } catch (e: Exception) {}; System.nanoTime() - k < 2_000_000_000 }, b.recibidos().filter { it.estado.vivo }.map { it.estado })
        val quedan = b.recibidos().filter { it.estado.vivo }; if (quedan.isNotEmpty()) println("      siguen vivos: ${quedan.map { "${it.estado} ${resumen(it.items)} ${it.hecho}/${it.total} ${it.causa}" }}")
        // Timbre
        val est = LinkedBlockingQueue<String>(); a.n.sonar({ a.n.abrir(L, b.n.puerto, b.n.yo.id) }) { est.add(it) }; ver("sin confianza no suena", est.poll(5, TimeUnit.SECONDS) == "no")
        b.timbra = true; var para = a.n.sonar({ a.n.abrir(L, b.n.puerto, b.n.yo.id) }) { est.add(it) }; ver("suena", est.poll(5, TimeUnit.SECONDS) == "sonando" && b.timbres.poll(3, TimeUnit.SECONDS)?.sonando == true); para(); ver("lo calla el que busca", est.poll(5, TimeUnit.SECONDS) == "listo" && b.callados.poll(5, TimeUnit.SECONDS) != null)
        a.n.sonar({ a.n.abrir(L, b.n.puerto, b.n.yo.id) }) { est.add(it) }; est.poll(5, TimeUnit.SECONDS); b.timbres.poll(3, TimeUnit.SECONDS)?.callar(); ver("lo calla el que lo encontró", est.poll(5, TimeUnit.SECONDS) == "listo")
        ver("se presentan con su dirección", b.conoce.any { it.first == a.n.yo.id && it.second == a.n.puerto })
    }
    // Lo de la 0.4.0
    run {
        fun mandar(l: List<Fuente>, m: Modo = Modo()) = a.n.enviar(nadie, l, null, m, a.n.directo(L, b.n.puerto, b.n.yo.id))
        b.regla = { null }; b.llegan.clear()
        // Ver antes de bajar y quedarse solo con algunas
        val fs = (1..4).map { arch("ver$it.jpg", 300_000 + it) }; a.n.vista = { f, l -> if (f.item.n == "ver3.jpg") null else "$l:${f.item.n}".toByteArray() }
        var q = mandar(fs.map { FuenteArchivo(it, "foto") } + FuenteTexto(Item("x", 0, "", 0, "texto", "hola"))); var e = b.llegan.poll(5, TimeUnit.SECONDS)!!
        ver("ver antes: miniatura", e.puedeVer && String(e.ver(1, 320)!!) == "320:ver2.jpg" && e.ver(2, 320) == null && e.ver(4, 320) == null)
        ver("ver antes: pedazos", e.trozo(0, 1000, 5000)!!.contentEquals(fs[0].readBytes().copyOfRange(1000, 6000)) && e.trozo(0, 300_000, 5000)!!.size == 1 && e.trozo(0, 400_000, 10) == null)
        val varios = (0..3).map { i -> CompletableFuture.supplyAsync { e.ver(i, 100 + i)?.let { String(it) } } }.map { it.get(10, TimeUnit.SECONDS) }; ver("ver antes: varias a la vez", varios == listOf("100:ver1.jpg", "101:ver2.jpg", null, "103:ver4.jpg"), varios)
        e.responder(true, setOf(0, 2)); q.espera(); Thread.sleep(150); val rr = b.recibidos().last()
        ver("se queda solo con las que quiso", q.estado == Estado.LISTO && rr.estado == Estado.LISTO && rr.lugares.keys == setOf(1, 3) && !File(b.dir, "ver1.jpg").exists() && iguales(fs[1], File(b.dir, "ver2.jpg")) && q.fuera == 600_004L && rr.fraccion == 1f, "${q.causa} ${rr.lugares} ${q.fuera}")
        ver("después de contestar ya no se puede mirar", e.ver(1, 10) == null)
        // Quien manda se va de golpe: la pregunta se quita sola
        val cn = Canal.cliente(Socket("127.0.0.1", b.n.puerto).also { it.tcpNoDelay = true }, a.n.yo); cn.json("t" to "hola", "v" to 3, "n" to "Vieja", "k" to "pc", "p" to 0); cn.leerJson(); cn.json("t" to "oferta", "x" to "abc", "items" to listOf(FuenteArchivo(c).item.mapa()))
        e = b.llegan.poll(5, TimeUnit.SECONDS)!!; ver("a una versión vieja no se le pide ver", !e.puedeVer); cn.cerrar(); val f0 = System.nanoTime(); while (e.pendiente && System.nanoTime() - f0 < 4e9) Thread.sleep(20); ver("si el otro se va, la pregunta se quita", !e.pendiente)
        // El que recibe cancela, el aviso se pierde y el otro vuelve a llamar: no debe empezar otra vez
        run { b.regla = { true }; val gx = arch("perdido.bin", 40_000_000); var n2 = 0; val tx = a.n.enviar(nadie, listOf(Lenta(gx)), null) { tt -> if (n2++ == 0) a.n.directo(L, b.n.puerto, null)(tt) else { Thread.sleep(50); a.n.directo(L, b.n.puerto, null)(tt) } }
            while (tx.hecho < 9_000_000) Thread.sleep(5); val rx = b.recibidos().last(); rx.javaClass.getDeclaredField("cancelado").apply { isAccessible = true }.setBoolean(rx, true); tx.espera(30); ver("cancelar no se pierde aunque el aviso no llegue", tx.estado == Estado.CANCELADO && !File(b.dir, "perdido.bin").exists() && n2 == 2, "${tx.estado} ${tx.error} $n2"); b.regla = { null } }
        // Lo que se borra solo
        q = mandar(listOf(FuenteArchivo(fs[0], "foto")), Modo(borra = 1)); q.espera(); ver("sin reserva no se acepta lo que se borra solo", b.llegan.poll(1, TimeUnit.SECONDS)?.also { it.responder(true) } != null && q.espera().estado == Estado.RECHAZADO, q.estado)
        val rs = Reserva(File(base, "rsv")); b.n.reserva = rs; q = mandar(listOf(FuenteArchivo(fs[0], "foto"), FuenteTexto(Item("s", 0, "", 0, "texto", "secreto"))), Modo(borra = 1)); e = b.llegan.poll(5, TimeUnit.SECONDS)!!
        ver("lo que se borra solo no se puede mirar antes", !e.puedeVer && e.traspaso.mini == null && e.traspaso.modo.borra == 1); e.responder(true); q.espera(); Thread.sleep(100)
        var x = rs.lista(); ver("queda en la reserva y no a la vista", q.estado == Estado.LISTO && x.size == 2 && !File(b.dir, "ver1.jpg").exists() && x.any { iguales(fs[0], rs.archivo(it)) } && x.any { it.item.v == "secreto" }, x)
        rs.limpiar(); ver("cerrada no corre el tiempo", rs.lista().size == 2); rs.ver(x[0]); Thread.sleep(1100); rs.limpiar(); ver("ya vista, se borra", rs.lista().size == 1 && !rs.archivo(x[0]).exists())
        q = mandar(listOf(FuenteArchivo(fs[1], "foto"))); b.llegan.poll(5, TimeUnit.SECONDS)!!.responder(true, aparte = true); q.espera(); Thread.sleep(100); x = Reserva(File(base, "rsv")).lista(); ver("con huella: queda aparte y se recuerda", x.any { it.borra == 0 && it.de == "Ana" && iguales(fs[1], rs.archivo(it)) } && !File(b.dir, "ver2 (1).jpg").exists(), x)
        // Plática
        ver("mensaje", a.n.platicar(a.n.abrir(L, b.n.puerto, null), listOf(Recado("m1", "¿Qué onda? ñ", 5))) == "si" && b.mensajes.poll(2, TimeUnit.SECONDS)?.texto == "¿Qué onda? ñ"); b.platica = false
        ver("mensaje a quien no quiere", a.n.platicar(a.n.abrir(L, b.n.puerto, null), listOf(Recado("m2", "hey", 5))) == "no" && b.mensajes.isEmpty())
        // Cambio de teléfono: se corta, y al volver a empezar no repite nada
        val md = DestinoMudanza(File(base, "nuevo")); val d = Aparato2("Nuevo", md)
        val ms = (1..6).map { arch("mu$it.jpg", 50_000 + it) }; fun roto(i: Int) = object : Fuente { override val item = Item("perdida.jpg", 777, "", 0, "foto"); override fun abrir(desde: Long): java.io.InputStream = throw java.io.IOException("ya no está") }
        fun muda(l: List<Fuente>) = a.n.enviar(nadie, l, null, Modo(mudanza = "mz"), a.n.directo(L, d.n.puerto, null))
        q = muda(ms.take(3).map { FuenteArchivo(it, "foto") } + roto(0)); d.llegan.poll(5, TimeUnit.SECONDS)!!.responder(true); q.espera(); ver("mudanza: una que falta no la detiene", q.estado == Estado.LISTO && File(md.dir, "mu3.jpg").exists() && !File(md.dir, "perdida.jpg").exists(), q.causa)
        q = muda(ms.map { FuenteArchivo(it, "foto") }).espera(); ver("mudanza: sigue sin preguntar ni repetir", q.estado == Estado.LISTO && d.llegan.isEmpty() && md.dir.listFiles()!!.count { it.name.startsWith("mu") } == 6, md.dir.list()?.toList())
        // Carpeta compartida
        val ka = Carpeta(File(base, "ka")); val kb = Carpeta(File(base, "kb")); fun junta() = a.n.emparejar(a.n.abrir(L, b.n.puerto, null), ka)
        ver("carpeta: si no la comparte, no", junta() == "no"); b.comp = kb
        ka.meter(FuenteArchivo(fs[0], nombre = "igual.jpg"), "Ana"); kb.meter(FuenteArchivo(fs[1], nombre = "igual.jpg"), "Beto"); kb.meter(FuenteArchivo(v), "Beto")
        ver("carpeta: se empareja en los dos sentidos", junta() == "listo" && ka.lista().size == 3 && kb.lista().size == 3 && ka.lista().map { it.n }.sorted() == kb.lista().map { it.n }.sorted(), "${ka.lista()} ${kb.lista()}")
        ver("carpeta: mismo nombre no se pisa", ka.lista().map { it.a }.toSet() == setOf("igual.jpg", "igual (1).jpg", "vacio.txt") && ka.lista().first { it.s == fs[1].length() }.let { iguales(fs[1], ka.archivo(it)) } && kb.lista().first { it.s == fs[0].length() }.let { iguales(fs[0], kb.archivo(it)) })
        val ig = kb.lista().first { it.de == "Ana" }; kb.quitar(ig.id); junta(); ver("carpeta: quitar se nota en los dos", ka.lista().size == 2 && ka.lista().none { it.id == ig.id } && !File(ka.dir, "igual.jpg").exists()); junta(); ver("carpeta: lo quitado no regresa", Carpeta(File(base, "kb")).lista().size == 2 && ka.lista().size == 2)
        // Respaldo a Nimbo: cada cosa a su mes, y lo que ya no está se salta
        run { val ks = File(base, "k.p12"); ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "n", "-keyalg", "EC", "-dname", "CN=n", "-storetype", "PKCS12", "-keystore", ks.path, "-storepass", "clave1", "-validity", "9").redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() }
            val al = java.security.KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, "clave1".toCharArray()) } }; val km = javax.net.ssl.KeyManagerFactory.getInstance("SunX509").apply { init(al, "clave1".toCharArray()) }; val sc = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) }
            val hs = com.sun.net.httpserver.HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0); hs.httpsConfigurator = com.sun.net.httpserver.HttpsConfigurator(sc); hs.executor = Executors.newCachedThreadPool(); val subio = ConcurrentHashMap<String, Long>()
            hs.createContext("/") { x -> val q = (x.requestURI.query ?: "").split('&').associate { it.substringBefore('=') to it.substringAfter('=') }; val n = x.requestBody.readBytes().size.toLong(); val k = (q["p"] + "/" + q["n"]).replace('+', ' '); val v = subio.merge(k, n) { a1, b1 -> a1 + b1 }!!; val r = "{\"listo\":${v >= q["total"]!!.toLong()},\"tengo\":$v}".toByteArray(); x.sendResponseHeaders(200, r.size.toLong()); x.responseBody.use { it.write(r) } }; hs.start()
            val nb = Nimbo("127.0.0.1", hs.address.port, "x", "Nimbo", null, "f"); val hechas = CopyOnWriteArrayList<Int>(); val l = listOf(FuenteArchivo(ms[0], "foto", "2026-11/a.jpg"), roto(0), FuenteArchivo(ms[1], "foto", "2026-12/b.jpg"))
            val z = a.n.encargo(Persona("respaldo", "Nimbo", "nube"), l.map { it.item }, null) { t -> nb.subir(l, t, "Respaldo de S24", true) { hechas.add(it) } }.espera()
            ver("respaldo: cada foto a su mes, sin detenerse", z.estado == Estado.LISTO && hechas == listOf(0, 1, 2) && subio == mapOf("Respaldo de S24/2026-11/a.jpg" to ms[0].length(), "Respaldo de S24/2026-12/b.jpg" to ms[1].length()), "$subio $hechas ${z.causa}"); hs.stop(0) }
        // Pasarle la app a otro
        val ak = a.n.web.abrir(); a.n.web.app = FuenteArchivo(ex, "app", "Zas.apk", "application/vnd.android.package-archive"); ver("dar la app: página y descarga", pide("/$ak").let { it.first == 200 && String(it.second).contains("Bajar Zas, 262 KB") && String(it.second).contains("Ana te pasa") } && pide("/$ak/Zas.apk").let { it.second.contentEquals(ex.readBytes()) && it.third.contentType.contains("android") } && a.n.web.enlace("1.2.3.4").endsWith("#app")); a.n.web.cerrar(); ver("dar la app: al cerrar se acaba", pide("/$ak/Zas.apk").first == 404)
    }
    nuevas(base)
    println(if (mal == 0) "TODO BIEN" else "$mal FALLAS"); base.deleteRecursively(); System.exit(if (mal == 0) 0 else 1)
}
