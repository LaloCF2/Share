package com.lalocf.zas

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

class App : Application() { override fun onCreate() { super.onCreate(); Zas.preparar(this) } }

/** Un aparato cercano. La clave es el principio de su id, que es lo único que cabe en el anuncio de Bluetooth. */
data class Equipo(
    val id: String, val nombre: String, val tipo: String, val ips: List<String> = emptyList(), val puerto: Int = 0,
    val ble: android.bluetooth.BluetoothDevice? = null, val porRed: Boolean = false, val porQr: Boolean = false, val visto: Long = 0,
) { val clave get() = id.take(12) }

/** Lo que llega por Bluetooth antes de tener red: "X quiere mandarte esto, ¿nos conectamos?" */
class Pedido(val id: String, val nombre: String, val que: String, val bytes: Long, val responder: (Boolean) -> Unit)

enum class Ven(val titulo: String, val detalle: String) {
    TODOS("Todos", "Cualquiera cerca puede ofrecerte algo. Tú decides si lo aceptas."),
    DIEZ("Todos por 10 minutos", "Después solo te ofrecen cosas tus aparatos de confianza."),
    CONFIANZA("Solo de confianza", "Lo que manden los demás se rechaza solo."),
    NADIE("Nadie", "No apareces en ningún aparato. Tú sí puedes mandar."),
}

/** Las pantallas que se abren encima de las pestañas. */
sealed class Dentro { data object Lista : Dentro(); data object Sala : Dentro(); data object Camara : Dentro(); data object Carpeta : Dentro(); data object Aparte : Dentro(); data class Charla(val id: String) : Dentro(); data class Mudar(val e: Equipo?) : Dentro() }

object Zas {
    lateinit var ctx: Context; private set
    lateinit var ajustes: Ajustes; private set
    lateinit var nodo: Nodo; private set
    lateinit var guardado: Guardado; private set
    val principal = Handler(Looper.getMainLooper())
    val fondo = Executors.newCachedThreadPool()

    val equipos = mutableStateMapOf<String, Equipo>()
    val traspasos = mutableStateListOf<Traspaso>()
    val bandeja = mutableStateListOf<Fuente>()
    val historial = mutableStateListOf<Registro>()
    var entrante by mutableStateOf<Entrante?>(null)
    var pedido by mutableStateOf<Pedido?>(null)
    /** Cambia varias veces por segundo mientras algo se mueve: así las pantallas saben cuándo redibujar. */
    var pulso by mutableIntStateOf(0)
    var aviso by mutableStateOf<String?>(null)
    var web by mutableStateOf(false)
    var redPropia by mutableStateOf<Puente.Red?>(null)
    var misIps by mutableStateOf<List<String>>(emptyList())
    var aLaVista = false; private set
    var alFrente = false
    /** El recuadro está en pantalla. */
    var recuadro = false
    private val ensenados = HashSet<String>()
    private var encendido = false

    /** Aparatos con los que ya se ha tratado: id → nombre|tipo. Sirven para mandarles algo aunque no estén cerca. */
    val conocidos = mutableStateMapOf<String, Pair<String, String>>()
    val espera = mutableStateListOf<Pendiente>()
    val enlaces = mutableStateListOf<Enlace>()
    var enlaceListo by mutableStateOf<Enlace?>(null)
    var nimbo by mutableStateOf<Nimbo?>(null)
    /** 0 Compartir, 1 Chat, 2 Historial, 3 Ajustes. */
    var pagina by mutableIntStateOf(0)
    var dentro by mutableStateOf<Dentro?>(null)
    /** Segundos que se va a poder ver lo que se mande; 0 si se queda. */
    var borra by mutableIntStateOf(0)
    /** Escogiendo a varios: null si no; si sí, las claves de los marcados. */
    var varios by mutableStateOf<Set<String>?>(null)
    /** El teléfono que se acaba de juntar con este. */
    var juntos by mutableStateOf<Equipo?>(null)
    /** Alguien de confianza que quiere compartir la carpeta. */
    var invita by mutableStateOf<Persona?>(null)
    /** Algo que se borra solo y se está viendo. */
    var fugaz by mutableStateOf<Reserva.Cosa?>(null)
    lateinit var reserva: Reserva; private set
    lateinit var carpeta: Carpeta; private set
    /** La bandeja con huella está abierta. Se cierra al salir de la app. */
    var abierta by mutableStateOf(false)
    var nReserva by mutableIntStateOf(0); var nCarpeta by mutableIntStateOf(0)
    /** Lo recibido que resultó ser un mod de FNF: lugar → sí o no. */
    val mods = mutableStateMapOf<String, Boolean>()
    var webOculta by mutableStateOf(false)
    var aportes by mutableStateOf(0)
    val nube by lazy { Enlaces(ajustes.visitante) }

    private lateinit var radio: Radio
    private lateinit var vecinos: Vecinos

    fun preparar(c: Context) {
        ctx = c.applicationContext; ajustes = Ajustes(ctx); guardado = Guardado(ctx)
        nodo = Nodo(ajustes.llave, { ajustes.nombre }, tipoPropio(), guardado, oyente)
        nodo.vista = { f, l -> Miniaturas.jpeg(ctx, f, l) }
        reserva = Reserva(File(ctx.filesDir, "aparte")) { principal.post { nReserva++; vigilarReserva() } }; nodo.reserva = reserva; vigilarReserva()
        carpeta = Carpeta(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Carpeta")) { principal.post { nCarpeta++; emparejado.clear(); emparejar() } }
        Platicas.cargar(ctx); Respaldo.cargar(); Respaldo.programar(ctx); Mudanza.cargar(); fondo.execute { File(ctx.filesDir, "abierto").deleteRecursively() }
        Lejos.cargar(ctx); ListaZas.cargar(ctx)
        historial.addAll(Registro.leer(ctx)); Guardadito.cargar(ctx); radio = Radio(ctx); vecinos = Vecinos(ctx); Avisos.canales(ctx); Sonidos.preparar(ctx)
        nodo.web.reabrir = { i, l -> if (l.startsWith("content:")) FuenteUri(ctx, android.net.Uri.parse(l), i) else FuenteArchivo(File(l), i.c, i.n, i.m) }
        nodo.web.mini = { f -> Miniaturas.de(ctx, f, 320)?.let { b -> java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 76, it) }.toByteArray() } }
        fondo.execute { File(ctx.cacheDir, "envio").listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000) it.deleteRecursively() } }
    }

    private fun tipoPropio() = if (ctx.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "android"
    fun nombreDeFabrica(): String = (try { Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME) } catch (_: Exception) { null })?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun decir(t: String) { principal.post { aviso = t } }

    // ------------------------------------------------------------ encender

    @Synchronized fun encender() {
        if (encendido) { refrescar(); return }
        encendido = true
        fondo.execute { try { nodo.encender() } catch (e: IOException) { decir("No se pudo abrir la entrada: ${e.message}") }; principal.post { refrescar() } }
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.registerNetworkCallback(android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).addTransportType(android.net.NetworkCapabilities.TRANSPORT_ETHERNET).build(), object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(n: Network, l: LinkProperties) { principal.removeCallbacks(cambioRed); principal.postDelayed(cambioRed, 600) }
            override fun onLost(n: Network) { principal.removeCallbacks(cambioRed); principal.postDelayed(cambioRed, 600) }
        })
        nodo.esDirecta = { Puente.esMia(it) }
        cm.registerNetworkCallback(android.net.NetworkRequest.Builder().addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED).build(), object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { principal.postDelayed({ Lejos.revisar(true) }, 1500) }
        })
        // Al encender el Bluetooth o el Wi-Fi, Zas vuelve a aparecer sin tener que abrirla otra vez
        androidx.core.content.ContextCompat.registerReceiver(ctx, object : android.content.BroadcastReceiver() { override fun onReceive(c: Context, i: android.content.Intent) { principal.removeCallbacks(cambioRadio); principal.postDelayed(cambioRadio, 900) } },
            android.content.IntentFilter().apply { addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED); addAction(WifiManager.WIFI_STATE_CHANGED_ACTION) }, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        principal.post(limpieza)
    }
    private val cambioRed = Runnable { misIps = direcciones(); equipos.toMap().forEach { (k, e) -> if (e.ble == null && e.porRed) equipos.remove(k) else if (e.ble != null && (e.porQr || e.porRed) && !mismaRed(e.ips)) equipos[k] = e.copy(porQr = false, porRed = false) }; vecinos.reiniciar(); radio.cambioFicha() }

    private val cambioRadio = Runnable { for ((k, e) in equipos.toMap()) if (e.ble != null && ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled != true) equipos[k] = e.copy(ble = null); refrescar() }

    /** Se llama al abrir la app, al dar permisos y al cambiar la visibilidad. */
    fun refrescar() {
        misIps = direcciones(); if (nodo.puerto == 0) return
        val visible = ajustes.ven != Ven.NADIE
        val busca = aLaVista || espera.isNotEmpty()
        vecinos.poner(anunciar = visible, buscar = busca); radio.poner(anunciar = visible, quiere = busca, suave = !aLaVista)
        if (visible && (ajustes.siempre || ajustes.ven == Ven.TODOS || ajustes.ven == Ven.DIEZ) || espera.isNotEmpty()) Servicio.encender(ctx) else if (!haySesion()) Servicio.apagar(ctx)
        Mosaico.refrescar(ctx)
    }
    fun enPantalla(si: Boolean) { aLaVista = si; if (encendido) refrescar() }

    private var vuelta = 0; private var barrido = 0L
    private val limpieza = object : Runnable {
        override fun run() {
            val t = System.currentTimeMillis()
            for ((k, e) in equipos.toMap()) if (!e.porQr && !e.porRed && t - e.visto > 25_000 && traspasos.none { it.estado.vivo && it.via == "bluetooth" }) equipos.remove(k)
            emparejar(); ListaZas.sincronizar(); Lejos.revisar(); ajustes.revisarDiez { refrescar() }; if (aLaVista && ++vuelta % 4 == 1) buscarNimbo()
            // Los que entraron por QR no avisan cuando se van: se les toca la puerta de vez en cuando
            if (vuelta % 3 == 0) for (e in equipos.values.filter { it.porQr && !it.porRed }) if (traspasos.none { it.estado.vivo && it.con.id == e.id }) fondo.execute { if (!nodo.alcanza(e.ips, e.puerto)) principal.post { equipos[e.clave]?.let { if (it.ble == null) equipos.remove(it.clave) else equipos[it.clave] = it.copy(porQr = false) } } }
            enlaces.removeAll { !it.vivo }
            // Hay módems que se comen los anuncios: si nadie aparece en esta red, se toca puerta por puerta
            if (aLaVista && vuelta >= 2 && t - barrido > 60_000 && equipos.values.none { it.porRed || it.porQr }) misIps.firstOrNull { privada(it) && !Puente.esMia(it) }?.let { mia -> barrido = t; fondo.execute { nodo.barrer(mia) { p, ip, pu -> vi(Equipo(p.id, p.nombre, p.tipo, listOf(ip), pu, porQr = true)) } } }
            principal.postDelayed(this, 5000)
        }
    }

    fun direcciones(): List<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("rmnet") && !it.name.startsWith("tun") && !it.name.startsWith("dummy") && !it.name.startsWith("ccmni") }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }.flatMap { i -> i.inetAddresses.toList().filterIsInstance<java.net.Inet4Address>().filter { !it.isLinkLocalAddress }.map { it.hostAddress!! } }
    } catch (_: Exception) { emptyList() }

    fun ficha() = Json.texto(mapOf("i" to nodo.yo.id, "n" to ajustes.nombre.take(40), "k" to tipoPropio(), "p" to nodo.puerto, "a" to direcciones().take(3), "v" to 4, "w" to wifiPrendido, "l" to radio.psm))
    val tipo get() = tipoPropio()

    /** Suma lo que se sabe de un aparato por cada camino. */
    fun vi(e: Equipo) = principal.post {
        if (e.id.take(12) == nodo.yo.id.take(12) || e.id in ajustes.bloqueados) return@post
        val v = equipos[e.clave]
        equipos[e.clave] = if (v == null) e.copy(visto = System.currentTimeMillis()) else v.copy(
            id = if (e.id.length > v.id.length) e.id else v.id, nombre = e.nombre.ifEmpty { v.nombre }, tipo = e.tipo.ifEmpty { v.tipo },
            ips = (e.ips + v.ips).distinct().take(6), puerto = if (e.puerto > 0) e.puerto else v.puerto, ble = e.ble ?: v.ble,
            porRed = e.porRed || v.porRed, porQr = e.porQr || v.porQr, visto = System.currentTimeMillis())
        equipos[e.clave]?.let { aparecio(it); Platicas.aparecio(it); if (it.tipo == "nube") Respaldo.quiza(); Rastro.mirar(it) }; if (v == null) Atajos.publicar(ctx)
    }
    fun seFue(clave: String) = principal.post { equipos[clave]?.let { if (it.ble != null) equipos[clave] = it.copy(porRed = false) else if (!it.porQr) equipos.remove(clave) } }

    // ------------------------------------------------------------ mandar

    /** Con un toque, a alguien que quizá no está: si aparece en 8 segundos se manda; si no, queda en espera. */
    fun mandarA(id: String, nombre: String, tipo: String, cosas: List<Fuente>) {
        if (cosas.isEmpty()) return; val fin = System.currentTimeMillis() + 8000
        fun ver() { val e = equipos[id.take(12)]; if (e != null) enviar(e, cosas) else if (System.currentTimeMillis() < fin) principal.postDelayed({ ver() }, 300) else esperar(id, nombre, tipo, cosas) }
        principal.post { if (equipos[id.take(12)] == null) aviso = "Buscando a $nombre…"; ver() }
    }
    /** Se guarda una copia: así puede mandarse mañana, aunque la app se haya cerrado. */
    fun esperar(id: String, nombre: String, tipo: String, cosas: List<Fuente>) = fondo.execute {
        val d = File(ctx.filesDir, "espera/" + codigo(6)); val total = cosas.sumOf { it.item.s }
        try {
            if (total > guardado.libre() - 300_000_000L) throw IOException("No hay espacio para dejarlo en espera")
            d.mkdirs(); val l = cosas.mapIndexed { i, f -> if (f.item.enOferta) f.item to "" else { val x = File(d, "$i"); f.abrir(0).use { e -> x.outputStream().use { e.copyTo(it, 1 shl 18) } }; if (x.length() != f.item.s) throw IOException("No se pudo leer ${f.item.n}"); f.item to x.path } }
            principal.post { espera.add(Pendiente(d.name, id, nombre, tipo, l)); Guardadito.guardar(ctx); refrescar(); aviso = "Se manda cuando aparezca $nombre"; equipos[id.take(12)]?.let { aparecio(it) } }
        } catch (e: Exception) { d.deleteRecursively(); decir(e.message ?: "No se pudo dejar en espera") }
    }
    fun yaNoEsperar(p: Pendiente) { espera.remove(p); Guardadito.guardar(ctx); fondo.execute { File(ctx.filesDir, "espera/${p.x}").deleteRecursively() }; refrescar() }
    private fun aparecio(e: Equipo) {
        val p = espera.firstOrNull { it.id.take(12) == e.clave && !it.va && System.currentTimeMillis() - it.intento > 45_000 } ?: return
        p.va = true; p.intento = System.currentTimeMillis()
        enviar(e, p.cosas.map { (i, r) -> if (r.isEmpty()) FuenteTexto(i) else object : Fuente { override val item = i; override fun abrir(desde: Long) = File(r).inputStream().also { it.channel.position(desde) } } }) { t ->
            p.va = false; if (t.estado == Estado.LISTO || t.estado == Estado.RECHAZADO || t.estado == Estado.CANCELADO) yaNoEsperar(p); if (t.estado == Estado.LISTO && !alFrente) Avisos.simple(ctx, "Ya le llegó a ${p.nombre}", resumen(t.items)) }
    }

    /** Lo último que se copió, a todos los aparatos de confianza que estén cerca. */
    fun pasarCopiado(c: Context) {
        val d = try { c.getSystemService(android.content.ClipboardManager::class.java).primaryClip } catch (_: Exception) { null }; val i = if ((d?.itemCount ?: 0) > 0) d!!.getItemAt(0) else null
        val t = i?.coerceToText(c)?.toString(); val u = i?.uri; if (u == null && t.isNullOrBlank()) return decir("No hay nada copiado")
        fondo.execute { val f = (if (u != null) Cosas.deUri(c, u) else Cosas.textoLargo(ctx, t!!)) ?: return@execute decir("No se pudo leer lo copiado")
            principal.post { val fin = System.currentTimeMillis() + 5000
                fun ver() { val l = equipos.values.filter { it.id in ajustes.confianza }; if (l.isNotEmpty()) { l.forEach { enviar(it, listOf(f)) }; aviso = "Lo copiado va para ${l.joinToString(" y ") { it.nombre }}" } else if (System.currentTimeMillis() < fin) principal.postDelayed({ ver() }, 300) else aviso = if (ajustes.confianza.isEmpty()) "Primero marca tus aparatos como de confianza" else "Ningún aparato de confianza está cerca" }; ver() } }
    }

    fun reenviar(r: Registro) = fondo.execute { val l = r.fuentes(ctx); if (l.isEmpty()) decir("Ya no se puede leer lo que mandaste. Elígelo otra vez") else { if (l.size < r.items.size) decir("Van ${l.size} de ${r.items.size}: lo demás ya no está"); mandarA(r.id, r.con, r.tipo, l) } }

    // ------------------------------------------------------------ enlaces y Nimbo

    fun crearEnlace(cosas: List<Fuente>, lim: Enlaces.Limite) = fondo.execute {
        val l = cosas.filter { !it.item.enOferta }; val nombre = resumen(l.map { it.item }); val junto = l.size > 10 || l.any { '/' in it.item.n }; var f = l; var tmp: File? = null
        try { if (junto) { decir("Juntando todo en un zip…"); val d = File(ctx.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }; tmp = d; val z = File(d, "Zas ${l.size} archivos.zip"); if (Zip.peso(l) < 0) throw IOException("Es demasiado para un solo zip. Manda menos archivos"); z.outputStream().buffered(1 shl 18).use { Zip.escribir(l, it) }; f = listOf(FuenteArchivo(z, mime = "application/zip")) } }
        catch (e: IOException) { tmp?.deleteRecursively(); return@execute decir(e.message ?: "No se pudo juntar") }
        nodo.encargo(Persona("enlace", "tu enlace", "enlace"), f.map { it.item }, null) { t ->
            try { val e = nube.crear(f, nombre, lim, t); principal.post { enlaces.add(0, e); Guardadito.guardar(ctx); enlaceListo = e; if (!alFrente) Avisos.simple(ctx, "Tu enlace está listo", nombre) } } finally { tmp?.deleteRecursively() } }
    }
    fun borrarEnlace(e: Enlace) = fondo.execute { try { nube.borrar(e); principal.post { enlaces.remove(e); Guardadito.guardar(ctx); aviso = "Enlace borrado" } } catch (x: Exception) { decir(x.message ?: "No se pudo borrar") } }

    private fun buscarNimbo() { val n = nimbo ?: return; fondo.execute { Nimbo.buscar(900).firstOrNull { it.id == n.id }?.let { x -> if (x.ip != n.ip || x.puerto != n.puerto) principal.post { nimbo = n.con(x.ip, x.puerto); Guardadito.guardar(ctx) }; vi(Equipo("nimbo", n.nombre, "nube", listOf(x.ip), x.puerto)) } } }
    fun ponerNimbo(n: Nimbo?) { nimbo = n; Guardadito.guardar(ctx); equipos.remove("nimbo"); buscarNimbo() }

    /** Traspasos que se mandan reducidos aunque vayan por Wi-Fi, porque así se pidió. */
    private val ligeros = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val pideLigero = java.util.concurrent.atomic.AtomicInteger()
    /** Envíos que se fueron por Bluetooth porque alguien tenía el Wi-Fi apagado. Se recuerda aunque haya cortes. */
    private val sinWifi = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    var ligeras by mutableStateOf(false)
    var liberar by mutableStateOf(false)

    fun enviar(e: Equipo, cosas: List<Fuente>, modo: Modo = Modo(), alEmpezar: (Traspaso) -> Unit = {}, alFinal: ((Traspaso) -> Unit)? = null) {
        if (cosas.isEmpty()) return
        val achica = ligeras && modo.mudanza == null; val libera = liberar && modo.mudanza == null && modo.borra == 0
        if (modo.borra > 0) { if (e.tipo == "nube") return decir("Lo que se borra solo no se puede guardar en la nube"); if (cosas.any { it.item.c !in setOf("foto", "video", "texto", "enlace") }) return decir("Solo las fotos, los videos y los textos se pueden borrar solos") }
        if (modo.mudanza == null) { Vuelos.lanzar(e.clave, cosas); if (alFrente) Sonidos.envio() }
        if (e.tipo == "nube") { val n = nimbo ?: return; val l = cosas.map { if (it.item.enOferta) Cosas.comoArchivo(ctx, it.item) else it }; fondo.execute { nodo.encargo(Persona("nimbo", n.nombre, "nube"), l.map { it.item }, null) { n.subir(l, it) }.also { anotarFuentes(it, l) } }; return }
        fondo.execute {
            val mini = cosas.firstOrNull { modo.borra == 0 && (it.item.c == "foto" || it.item.c == "video") }?.let { Miniaturas.enTexto(ctx, it) }
            val items = cosas.map { it.item }; val bytes = items.sumOf { it.s }; val clave = e.clave
            if (achica) pideLigero.incrementAndGet()
            val t = nodo.enviar(Persona(e.id, e.nombre, e.tipo), cosas, mini, modo) { t -> if (achica) ligeros.add(t.x); llamar(clave, e, t, resumen(items), bytes) }; alEmpezar(t); if (modo.borra == 0) anotarFuentes(t, cosas)
            if (libera) principal.post(object : Runnable { override fun run() { if (t.estado.vivo) principal.postDelayed(this, 500) else if (t.estado == Estado.LISTO && t.omitidos.isEmpty()) Liberar.pide = Liberar.Pide(e.nombre, cosas.filter { !it.item.enOferta }) } })
            if (alFinal != null) principal.post(object : Runnable { override fun run() { if (t.estado.vivo) principal.postDelayed(this, 300) else alFinal(t) } })
        }
    }

    fun enviarAVarios() { val l = varios?.mapNotNull { equipos[it] } ?: return; val f = bandeja.toList(); varios = null; l.forEach { enviar(it, f, Modo(borra)) }; if (l.size > 1) aviso = "Va para ${l.dropLast(1).joinToString(", ") { it.nombre }} y ${l.last().nombre}" }
    /** Una conexión para platicar: nunca cambia a nadie de red. */
    fun canal(e: Equipo) = llamar(e.clave, e, null)

    // ------------------------------------------------------------ carpeta, reserva y juntar

    private val emparejado = java.util.concurrent.ConcurrentHashMap<String, Long>(); private val emparejando = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** id → cómo va con cada quien: "listo", "no" (falta que acepte), "viejo". */
    val estadoCarpeta = mutableStateMapOf<String, String>()
    /** Con los que comparten la carpeta y están en este mismo Wi-Fi: al cambiar algo, y si no, cada dos minutos. */
    fun emparejar() {
        for (e in equipos.values.toList()) { if (e.id !in ajustes.carpetaCon || e.id !in ajustes.confianza || e.ips.isEmpty() || !(e.porRed || e.porQr)) continue
            if (System.currentTimeMillis() - (emparejado[e.id] ?: 0) < 120_000 || !emparejando.add(e.id)) continue; emparejado[e.id] = System.currentTimeMillis()
            fondo.execute { try { val r = nodo.emparejar(nodo.abrir(e.ips - direcciones().toSet(), e.puerto, e.id.takeIf { it.length == 16 }, 2600), carpeta); principal.post { estadoCarpeta[e.id] = r } } catch (x: Exception) { anota("carpeta con ${e.nombre}: ${x.message}"); emparejado[e.id] = System.currentTimeMillis() - 90_000 } finally { emparejando.remove(e.id) } } }
    }
    fun compartirCarpeta(id: String, si: Boolean) { ajustes.ponerCarpeta(id, si); estadoCarpeta.remove(id); emparejado.remove(id); if (si) emparejar() }

    private val revisa = Runnable { vigilarReserva() }
    private fun vigilarReserva() { principal.removeCallbacks(revisa); val v = reserva.limpiar(); fugaz?.let { if (reserva.buscar(it.id) == null) fugaz = null }; if (v != Long.MAX_VALUE) principal.postDelayed(revisa, (v - System.currentTimeMillis()).coerceIn(50, 3_600_000)) }

    /** Le dice al otro que se juntaron, para que a los dos se les abra. */
    fun avisarJunto(e: Equipo) { val d = e.ble ?: return; fondo.execute { try { EnlaceBle.insistir(ctx) { d }.use { it.escribir(Json.texto(mapOf("t" to "junta", "i" to nodo.yo.id))) } } catch (_: Exception) {} } }

    /** Un QR para que otro Android baje Zas de este teléfono. */
    fun darApp() { val a = ctx.applicationInfo; if (!a.splitSourceDirs.isNullOrEmpty()) return decir("Esta copia de Zas viene partida y no se puede pasar"); abrirWeb(); nodo.web.app = FuenteArchivo(File(a.sourceDir), "app", "Zas.apk", "application/vnd.android.package-archive") }

    private val origenes = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private fun anotarFuentes(t: Traspaso, l: List<Fuente>) { origenes[t.x] = l.map { Cosas.direccion(it) } }

    fun anota(t: String) { android.util.Log.i("Zas", t); Bitacora.pon(t) }
    fun senal(id: String, rssi: Int) { val k = id.take(12); val s = Rastro.senales.getOrPut(k) { Senal() }; s.llega(rssi); Juntar.mira(k, s) }
    val wifiPrendido get() = ctx.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
    private fun mismaRed(ips: List<String>) = direcciones().any { m -> ips.any { it.substringBeforeLast('.') == m.substringBeforeLast('.') } }
    private fun privada(ip: String) = Regex("(10|192\\.168|172\\.(1[6-9]|2\\d|3[01])|169\\.254|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7]))(\\.\\d{1,3}){1,3}").matches(ip)

    /** Lo que pesa hasta esto cabe rápido por Bluetooth: no vale la pena cambiar a nadie de red. */
    private const val CHICO = 1_000_000L
    /** Con menos que esto por pasar, cambiar de camino tarda más que terminar por donde va. */
    private const val VALE_RED = 4_000_000L

    /**
     * Busca el mejor camino, en este orden: el Wi-Fi que ya comparten (tocando de este lado y luego del otro), Bluetooth si es algo chico
     * o alguien tiene apagado el Wi-Fi, y hasta el final una red directa entre los dos. Sin [t] es para hacer sonar: nunca arma red.
     */
    private fun llamar(clave: String, original: Equipo, t: Traspaso?, que: String = "", bytes: Long = 0): Canal {
        val e = equipos[clave] ?: original; val id = e.id.takeIf { it.length == 16 }
        fun directo(ips: List<String>, p: Int, espera: Int): Canal? {
            val l = (ips - direcciones().toSet()).distinct(); if (l.isEmpty() || p !in 1..65535 || direcciones().isEmpty()) return null
            return try { (if (t != null) nodo.directo(l, p, id, null, espera)(t) else nodo.abrir(l, p, id, espera)).also { anota("por el mismo Wi-Fi con ${e.nombre}") } } catch (x: IOException) { anota("Wi-Fi ${l.joinToString()} puerto $p: ${x.message}"); null }
        }
        fun sigue() { if (t?.cancelado == true) throw IOException("cancelado") }
        val yaBt = t?.aBluetooth == true
        if (!yaBt) directo(e.ips, e.puerto, if (e.porRed || e.porQr || mismaRed(e.ips)) 2600 else 900)?.let { return it }; sigue()
        for (i in 0 until 12) { if ((equipos[clave]?.ble ?: e.ble) != null) break; Thread.sleep(250) }
        val dev = equipos[clave]?.ble ?: e.ble
        if (dev == null) { for (p in listOf(48900, 48901, 48902) - e.puerto) directo(e.ips, p, 1100)?.let { return it }; throw IOException("no contesta") }

        var b = EnlaceBle.insistir(ctx) { equipos[clave]?.ble ?: dev }; var queda = false
        try {
            // Por Bluetooth se preguntan dónde están de verdad: la dirección o el puerto pudieron cambiar
            val f = b.leerFicha(); val ips = f.textos("a").filter(::privada); val p = f.n("p").toInt(); val v = f.n("v"); val psm = f.n("l").toInt(); val suWifi = f["w"] != false; val misma = mismaRed(ips)
            anota("Bluetooth con ${e.nombre}: $ips puerto $p, versión $v, Wi-Fi ${if (suWifi) "encendido" else "apagado"}, tubo $psm; yo ${direcciones()}")
            if (id != null && p > 0) vi(Equipo(id, "", "", ips, p)); sigue()
            if (ips.isNotEmpty() && direcciones().isNotEmpty() && !yaBt) {
                directo(ips, p, if (misma) 2600 else 1100)?.let { return it }; sigue()
                if (v >= 3) { // No lo alcanzo: que me llame él, que muchas veces de aquel lado sí se puede
                    val tok = codigo(8); val llamada = nodo.esperarLlamada(tok)
                    try { b.escribir(Json.texto(mapOf("t" to "ven", "a" to direcciones().take(3), "p" to nodo.puerto, "k" to tok, "i" to nodo.yo.id)))
                        for (i in 0 until if (misma) 40 else 12) { sigue(); try { return llamada.get(200, java.util.concurrent.TimeUnit.MILLISECONDS).also { c -> if (id != null && c.idOtro != id) { c.cerrar(); throw IOException("no es el aparato que se buscaba") }; anota("${e.nombre} llamó de regreso") } } catch (_: java.util.concurrent.TimeoutException) {} }
                        anota("tampoco pudo llamar de regreso")
                    } catch (x: IOException) { anota("regreso: ${x.message}") } finally { nodo.olvidarLlamada(tok) }
                }
            }
            sigue(); val puede = psm > 0 && Build.VERSION.SDK_INT >= 29
            fun porBt(): Canal { val apagado = !wifiPrendido || !suWifi || t != null && t.x in sinWifi; if (apagado && t != null) sinWifi.add(t.x); val x = b.tubo(psm); queda = true; val c = try { nodo.porTubo(x, id) } catch (y: IOException) { queda = false; throw y }; anota("por Bluetooth"); if (t != null) vigilar(t, c, b, clave, apagado); return c }
            if (t == null) { if (!puede) throw IOException("no contesta"); return porBt() }
            val mio = wifiPrendido
            if (puede && (yaBt || bytes <= CHICO || !mio || !suWifi)) try { return porBt() } catch (x: IOException) {
                anota("Bluetooth: ${x.message}"); sigue(); if (!mio || !suWifi) throw Nodo.PuenteRoto("Se cortó el Bluetooth. Acérquenlos un poco más, o enciendan el Wi-Fi en los dos")
                b.close(); b = EnlaceBle.insistir(ctx) { equipos[clave]?.ble ?: dev }
            }
            if (!mio) throw Nodo.PuenteRoto("Enciende el Wi-Fi de este teléfono: ${if (Build.VERSION.SDK_INT < 29) "este Android" else e.nombre} no sabe pasarlo solo por Bluetooth")
            if (!suWifi) throw Nodo.PuenteRoto("Enciende el Wi-Fi de ${e.nombre}: este Android no sabe pasarlo solo por Bluetooth")
            decir(if (misma) "Tu Wi-Fi no deja que los aparatos se vean entre ellos. Se conectan directo" else "No están en el mismo Wi-Fi. Se conectan directo")
            return try { redDirecta(b, e, id, t, que, bytes) } catch (x: IOException) {
                // Si ya iba pasando, cualquier tropiezo del cambio regresa al Bluetooth: no se pierde lo que lleva
                anota("red directa: ${x.message}"); if (!puede || t.cancelado || (x !is Nodo.PuenteRoto && t.inicio == 0L)) throw x; decir("Va por Bluetooth, más lento"); try { porBt() } catch (y: IOException) { anota("Bluetooth: ${y.message}"); throw x }
            }
        } finally { if (!queda) b.close() }
    }
    private fun redDirecta(b: EnlaceBle, e: Equipo, id: String?, t: Traspaso, que: String, bytes: Long): Canal {
        val red = try { Puente.crear(ctx) } catch (x: IOException) { throw Nodo.PuenteRoto(x.message ?: "No se pudo crear la red directa") }
        anota("red directa lista: ${red.ssid} ${red.banda}"); val tok = codigo(8); val llamada = nodo.esperarLlamada(tok)
        try {
            b.escribir(Json.texto(mapOf("t" to "unete", "s" to red.ssid, "c" to red.clave, "h" to red.ip, "p" to nodo.puerto, "k" to tok, "i" to nodo.yo.id, "n" to ajustes.nombre.take(30), "q" to que.take(40), "b" to bytes, "v" to 3, "x" to t.x)))
            if (t.inicio == 0L) { t.estado = Estado.ESPERANDO; oyente.traspaso(t) }
            for (i in 0 until 100) {
                try { return llamada.get(1, java.util.concurrent.TimeUnit.SECONDS).also { c -> if (id != null && c.idOtro != id) { c.cerrar(); throw IOException("no es el aparato que se buscaba") }; c.via = "directa" } } catch (_: java.util.concurrent.TimeoutException) {}
                if (t.cancelado) throw IOException("cancelado")
                if (i % 2 == 1) { val r = try { b.leerRed() } catch (_: IOException) { null }; if (r?.n("no") == 1L) throw Nodo.Rechazo("rechazo"); if (r?.n("no") == 2L) throw Nodo.PuenteRoto("${e.nombre} no entró a la red directa") }
            }
            throw Nodo.PuenteRoto("${e.nombre} no se conectó a la red directa")
        } finally { nodo.olvidarLlamada(tok); Puente.soltarLuego(ctx) }
    }
    /**
     * Mientras algo va por Bluetooth se revisa si ya hay un camino más rápido, y el envío se cambia solo y sigue donde iba:
     * por el Wi-Fi que comparten o, si [apagado] decía que alguien lo tenía apagado y ya lo encendieron, por una red directa.
     */
    private fun vigilar(t: Traspaso, c: Canal, b: EnlaceBle, clave: String, apagado: Boolean) = fondo.execute {
        var listos = 0
        while (!c.cerrado && t.estado.vivo) {
            Thread.sleep(4000); if (c.cerrado || t.estado != Estado.PASANDO || t.pausado || t.total - t.hecho < 600_000) continue
            val f = try { b.leerFicha() } catch (_: IOException) { null }
            if (direcciones().isNotEmpty()) {
                val ips = ((f?.textos("a")?.filter(::privada) ?: emptyList()) + (equipos[clave]?.ips ?: emptyList())).distinct() - direcciones().toSet(); val p = f?.n("p")?.toInt()?.takeIf { it > 0 } ?: equipos[clave]?.puerto ?: 0
                if (ips.isNotEmpty() && p != 0 && nodo.alcanza(ips, p)) { anota("ya hay Wi-Fi en común: se cambia"); equipos[clave]?.let { vi(it.copy(ips = ips, puerto = p)) }; Thread.sleep(150); decir("Ya comparten Wi-Fi: sigue más rápido"); nodo.mejorar(t); break }
            }
            // Recién encendido se le dan unos segundos para caer en el Wi-Fi de siempre antes de armar uno propio
            if (apagado && f != null && f["w"] != false && wifiPrendido && t.total - t.hecho > VALE_RED) {
                if (++listos >= 3) { sinWifi.remove(t.x); anota("ya encendieron el Wi-Fi: se cambia a la red directa"); decir("Wi-Fi encendido: se cambia a uno más rápido"); nodo.mejorar(t); break }
            } else listos = 0
        }
    }

    // ------------------------------------------------------------ ubicar

    var sonando by mutableStateOf<Sonando?>(null)
    /** Otro aparato de confianza está buscando este teléfono. */
    var timbre by mutableStateOf<Timbre?>(null)
    fun hacerSonar(e: Equipo) {
        sonando?.parar?.invoke(); val s = Sonando(e.clave, e.nombre); sonando = s
        s.parar = nodo.sonar({ llamar(e.clave, e, null) }) { x -> anota("timbre: $x"); principal.post { s.estado = x } }
    }
    fun dejarDeSonar() { sonando?.parar?.invoke(); sonando = null }

    /** Revisa paso por paso cómo está la conexión con otro aparato. */
    fun probar(e: Equipo, dice: (Boolean, String) -> Unit) = fondo.execute {
        fun di(b: Boolean, t: String) { anota((if (b) "bien: " else "mal: ") + t); principal.post { dice(b, t) } }
        val mias = direcciones(); di(mias.isNotEmpty(), if (mias.isNotEmpty()) "Este teléfono está en un Wi-Fi (${mias[0]})" else if (wifiPrendido) "Este teléfono tiene el Wi-Fi encendido, pero sin red" else "Este teléfono tiene el Wi-Fi apagado")
        val x = equipos[e.clave] ?: e; val rapido = x.ips.isNotEmpty() && mias.isNotEmpty() && nodo.alcanza(x.ips, x.puerto, null)
        if (rapido) di(true, "Se alcanzan por el mismo Wi-Fi")
        val d = x.ble; if (d == null) { if (!rapido) di(false, "No se siente su Bluetooth. Abre Zas en el otro y revisa que los dos lo tengan encendido") else di(false, "No se siente su Bluetooth, pero por Wi-Fi sí jala"); return@execute }
        try { EnlaceBle.insistir(ctx) { d }.use { b -> val f = b.leerFicha(); di(true, "El Bluetooth contesta"); val ips = f.textos("a").filter(::privada); val p = f.n("p").toInt()
            if (f.n("v") < 3) di(false, "${x.nombre} tiene una versión vieja de Zas. Actualízala")
            if (!rapido) { when { f["w"] == false -> di(false, "${x.nombre} tiene el Wi-Fi apagado"); ips.isEmpty() -> di(false, "${x.nombre} no está en ningún Wi-Fi")
                mias.isEmpty() -> {}; !mismaRed(ips) -> di(false, "Están en redes distintas (${mias[0]} y ${ips[0]})"); nodo.alcanza(ips, p) -> di(true, "Se alcanzan por el mismo Wi-Fi"); else -> di(false, "Están en el mismo Wi-Fi, pero el módem no deja que se vean. Busca “aislamiento de clientes” o si es red de invitados") } }
            di(f.n("l") > 0 && Build.VERSION.SDK_INT >= 29, if (f.n("l") > 0) "Puede mandar por Bluetooth sin Wi-Fi" else "No puede mandar solo por Bluetooth") } } catch (_: IOException) { di(false, "El Bluetooth no contestó. Acérquenlos") }
    }

    // ------------------------------------------------------------ lo que llega por Bluetooth

    private val regresos = java.util.concurrent.atomic.AtomicInteger()
    fun mensajeBle(dev: android.bluetooth.BluetoothDevice, m: Map<String, Any?>) {
        val id = m.s("i") ?: return; if (id.length != 16 || id in ajustes.bloqueados || ajustes.ven == Ven.NADIE) return
        if (ajustes.ven == Ven.CONFIANZA && id !in ajustes.confianza) { radio.respuestas[dev.address] = "{\"no\":1}"; return }
        if (m.s("t") == "junta") { Juntar.avisan(id); return }
        val bytes = m.n("b"); val nombre = (m.s("n") ?: "").filter { it >= ' ' }.take(30).ifEmpty { "Alguien" }
        radio.respuestas[dev.address] = "{}"
        // Nos busca y no nos alcanza por el Wi-Fi: le llamamos nosotros. La pregunta de aceptar viene después, como siempre
        if (m.s("t") == "ven") { val ips = m.textos("a").filter(::privada).take(3); val k = m.s("k") ?: return; val p = m.n("p").toInt(); if (ips.isEmpty() || regresos.incrementAndGet() > 3) { regresos.decrementAndGet(); return }
            fondo.execute { try { nodo.regresar(ips, p, id, k) } catch (x: IOException) { anota("regreso a $ips: ${x.message}") } finally { regresos.decrementAndGet() } }; return }
        val tipoMsg = m.s("t"); if (tipoMsg != "unete" && tipoMsg != "pide") return
        principal.post {
            // Es algo que ya se estaba recibiendo y va a cambiar de camino: no se vuelve a preguntar
            val seguido = m.s("x")?.let { nodo.cambiando(id, it) } == true
            if (!seguido && (pedido != null || entrante != null)) { radio.respuestas[dev.address] = "{\"no\":1}"; return@post }
            val p = Pedido(id, nombre, (m.s("q") ?: "algo").filter { it >= ' ' }.take(40), bytes) { si ->
                if (!seguido) principal.post { pedido = null; Avisos.quitarOferta(ctx) }
                if (!si) { radio.respuestas[dev.address] = "{\"no\":1}"; return@Pedido }
                fondo.execute {
                    try {
                        if (tipoMsg == "unete") {
                            val u = Puente.unir(ctx, m.s("s") ?: "", m.s("c") ?: "")
                            try { nodo.unirse(m.s("h") ?: "", m.n("p").toInt(), id, m.s("k") ?: "", bytes, u.fabrica) } finally { u.soltar() }
                        } else {
                            val r = Puente.crear(ctx); nodo.darPase(id, bytes)
                            radio.respuestas[dev.address] = Json.texto(mapOf("s" to r.ssid, "c" to r.clave, "h" to r.ip, "p" to nodo.puerto)); Puente.soltarLuego(ctx, 90_000)
                        }
                    } catch (e: Exception) {
                        // Ya dijo que sí: si por la red no se pudo, que entre por Bluetooth sin volver a preguntar
                        anota("puente: ${e.message}"); nodo.darPase(id, bytes); radio.respuestas[dev.address] = "{\"no\":2}"; if (m.n("v") < 3 || radio.psm == 0) decir(e.message ?: "No se pudo conectar") }
                }
            }
            if (seguido) { p.responder(true); return@post }
            pedido = p; if (!alFrente) avisarPendiente()
            principal.postDelayed({ if (pedido === p) p.responder(false) }, 60_000)
        }
    }

    // ------------------------------------------------------------ avisos del motor

    /** Si hay una pregunta sin contestar y la app no está al frente, la pregunta sale como aviso. */
    fun avisarPendiente() {
        entrante?.traspaso?.let { t -> return Avisos.oferta(ctx, "${t.con.nombre} quiere mandarte algo", resumen(t.items) + (if (t.total > 0) ", ${peso(t.total)}" else ""), t.mini) }
        pedido?.let { p -> Avisos.oferta(ctx, "${p.nombre} quiere mandarte algo", p.que + (if (p.bytes > 0) ", ${peso(p.bytes)}" else ""), null) }
    }
    fun haySesion() = traspasos.any { it.estado.vivo } || web || Mudanza.va
    private var pulsando = false
    private val pulsar = object : Runnable { override fun run() { pulso++; if (traspasos.any { it.estado.vivo }) { if (pulso % 6 == 0) traspasos.lastOrNull { it.estado == Estado.PASANDO }?.let { Avisos.avance(ctx, it) }; principal.postDelayed(this, 100) } else { pulsando = false; Avisos.sinAvance(ctx); candados(false); refrescar() } } }

    val oyente = object : Oyente {
        override fun llave(id: String, publica: ByteArray) = Lejos.guardarLlave(id, publica)
        /** Un zip grande se pregunta aunque sea de confianza: así se puede ver qué trae y bajar solo una parte. */
        override fun decidir(id: String, items: List<Item>): Boolean? {
            val r = decidir(id)
            return if (r == true && ajustes.revisarZip && items.size == 1 && items[0].n.endsWith(".zip", true) && items[0].s > 5_000_000) null else r
        }
        override fun ajustar(t: Traspaso, via: String, fuentes: List<Fuente>): List<Fuente> {
            val pedido = ligeros.remove(t.x)
            if (!pedido && !(via == "bluetooth" && ajustes.ligerasBt && !t.modo.chat)) return fuentes
            return fuentes.map { Ligeras.achicar(ctx, it) }
        }
        override fun lista(p: Persona): Lista? = if (p.id in ajustes.confianza && p.id !in ajustes.bloqueados) ListaZas.lista else null
        override fun pidenVivo(p: Persona, pide: Map<String, Any?>): Boolean {
            if (p.id in ajustes.bloqueados) return false
            val que = pide.s("q") ?: return false; if (que != "sala" && que != "camara") return false
            val conf = p.id in ajustes.confianza
            if (!conf && (ajustes.ven == Ven.CONFIANZA || ajustes.ven == Ven.NADIE)) return false
            // Al walkie de alguien de confianza se entra solo; la cámara siempre se pregunta
            if (que == "sala" && conf && alFrente && !SalaZas.activa) return true
            val f = java.util.concurrent.CompletableFuture<Boolean>(); val x = PideVivo(p, que, f)
            principal.post { if (Pidiendo.pide != null) f.complete(false) else { Pidiendo.pide = x; if (!alFrente) Avisos.enVivo(ctx, p.nombre, que) } }
            return try { f.get(55, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Exception) { false } finally { principal.post { if (Pidiendo.pide === x) Pidiendo.pide = null } }
        }
        override fun enVivo(v: Vivo, pide: Map<String, Any?>) { if (pide.s("q") == "camara") CamaraZas.prestar(v) else SalaZas.entra(v) }
        override fun decidir(id: String): Boolean? = when {
            id in ajustes.bloqueados -> false
            id in ajustes.confianza -> true
            ajustes.ven == Ven.CONFIANZA || ajustes.ven == Ven.NADIE -> false
            else -> null
        }
        override fun conocido(p: Persona, ip: String, puerto: Int) { if (privada(ip) && !Puente.esMia(ip)) vi(Equipo(p.id, p.nombre, p.tipo, listOf(ip), puerto, porQr = true)) }
        override fun suena(t: Timbre): Boolean {
            if (t.con.id !in ajustes.confianza || t.con.id in ajustes.bloqueados || timbre != null) return false
            principal.post { timbre = t; Alarma.sonar(ctx); Avisos.buscan(ctx, t.con.nombre) }; return true
        }
        override fun callo(t: Timbre) { principal.post { if (timbre === t) timbre = null; Alarma.callar(ctx); Avisos.quitarBuscan(ctx) } }
        override fun oferta(e: Entrante) { principal.post {
            // Si ya hay una pregunta en pantalla, esta espera su turno
            if (entrante != null) { cola.add(e); return@post }
            entrante = e; if (!alFrente) avisarPendiente()
        } }
        override fun ofertaTerminada(e: Entrante) { principal.post { cola.remove(e); if (entrante === e) { cola.removeAll { !it.pendiente }; entrante = cola.removeFirstOrNull(); Avisos.quitarOferta(ctx); if (entrante != null && !alFrente) avisarPendiente() } } }
        private val cola = ArrayDeque<Entrante>()
        override fun recados(p: Persona, l: List<Recado>): Boolean { if (decidir(p.id) == false) return false; Platicas.llegan(p, l); return true }
        override fun carpeta(p: Persona): Carpeta? { if (p.id !in ajustes.confianza || p.id in ajustes.bloqueados) return null; if (p.id in ajustes.carpetaCon) { principal.post { estadoCarpeta[p.id] = "listo" }; return carpeta }; principal.post { if (invita == null && p.id !in rechazadas) invita = p }; return null }
        override fun traspaso(t: Traspaso) { principal.post {
            if (t !in traspasos) { traspasos.add(t); if (traspasos.size > 40) traspasos.removeAt(0) }
            pulso++; if (t.cortado) anota("se cortó en ${t.hecho}/${t.total}: ${t.causa}")
            // Con permiso de mostrarse encima, al recibir sube el recuadro con el avance además del aviso
            if (!t.envia && t.estado == Estado.PASANDO && !t.modo.chat && t.modo.mudanza == null && t.modo.borra == 0 && t.con.id != "respaldo" && ensenados.add(t.x) && !alFrente && !recuadro && Recuadro.puedeSalirSolo(ctx)) try { ctx.startActivity(Recuadro.ver(ctx)) } catch (_: Exception) {}
            radio.callada(traspasos.any { it.estado == Estado.PASANDO && it.via == "bluetooth" && !it.cortado })
            if (t.estado.vivo) { if (!pulsando) { pulsando = true; candados(true); if (aLaVista) Servicio.encender(ctx); principal.post(pulsar) } }
            else {
                if (t.estado != Estado.LISTO) android.util.Log.w("Zas", "${t.estado} con ${t.con.nombre}: ${t.error} (${t.causa})")
                if ((t.inicio > 0 || t.envia) && t.con.tipo != "enlace" && t.con.id != "respaldo" && (t.modo.mudanza == null || !t.envia && t.items[0].c == "contacto")) anotar(t)
                val callado = t.con.id == "respaldo" || t.modo.mudanza != null && t.items[0].c != "contacto"; if (t.estado == Estado.LISTO && !t.envia && t.modo.chat) Platicas.llego(t)
                if (t.con.id.length == 16 && t.estado == Estado.LISTO) { conocidos[t.con.id] = t.con.nombre to t.con.tipo; Guardadito.guardar(ctx); Atajos.publicar(ctx) }
                if (t.estado == Estado.LISTO && !t.envia && !callado) { if (alFrente && !t.modo.chat) { Sonidos.llego(); Vuelos.llegar(t.con.id.take(12), t) }; revisarMods(t); nodo.web.album?.let { aportes = it.cosas.size } }
                if (t.estado == Estado.LISTO && !t.envia && t.modo.borra > 0 && (pagina != 0 || dentro != null)) aviso = "Te espera en Compartir. Ábrelo cuando estés listo"
                if (t.estado == Estado.LISTO && !t.envia && !callado && !t.modo.chat) { Avisos.llego(ctx, t); if (t.modo.borra == 0 && !t.aparte && t.items.size == 1 && t.items[0].c in setOf("texto", "enlace") && ajustes.copiar) Acciones.copiar(ctx, t.items[0].v ?: "") }
            }
        } }
    }
    /** A quién se le dijo que no se quiere compartir la carpeta, hasta cerrar la app. */
    val rechazadas = HashSet<String>()
    private fun anotar(t: Traspaso) { val r = Registro.de(t, origenes.remove(t.x) ?: emptyList()); val i = historial.indexOfFirst { it.x == r.x && it.envia == r.envia }; if (i >= 0) historial.removeAt(i); historial.add(0, r); while (historial.size > 300) historial.removeAt(historial.size - 1); guardarHistorial() }
    private fun revisarMods(t: Traspaso) = fondo.execute { t.items.forEachIndexed { i, x -> val l = t.lugares[i]; if (l != null && !l.startsWith("aparte:") && Mods.comprimido(x.n)) { val si = Cosas.esMod(ctx, x, l); principal.post { mods[l] = si } } } }
    fun guardarHistorial() { val l = historial.toList(); fondo.execute { Registro.guardar(ctx, l) } }

    // El Wi-Fi y el procesador se quedan despiertos solo mientras algo pasa
    private val cpu by lazy { ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zas:traspaso").apply { setReferenceCounted(false) } }
    private val wifi by lazy { @Suppress("DEPRECATION") ctx.getSystemService(WifiManager::class.java).createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "zas:wifi").apply { setReferenceCounted(false) } }
    private fun candados(si: Boolean) { try { if (si) { cpu.acquire(3_600_000); wifi.acquire() } else { if (cpu.isHeld) cpu.release(); if (wifi.isHeld) wifi.release() } } catch (_: Exception) {} }

    fun abrirAlbum(n: String) { abrirWeb(); nodo.web.album = Web.Album(n.trim().take(40).ifEmpty { "Álbum" }); aportes = 0 }
    fun abrirWeb() { if (web) cerrarWeb(); webOculta = false; nodo.web.abrir(); nodo.web.ofrece = bandeja.toList(); web = true; Servicio.encender(ctx) }
    fun cerrarWeb() { nodo.web.cerrar(); web = false; if (redPropia != null) { redPropia = null; Puente.soltarLuego(ctx, 0) }; refrescar() }
}

class Ajustes(c: Context) {
    private val p = c.getSharedPreferences("zas", Context.MODE_PRIVATE)
    val llave: Llave = p.getString("llave", null)?.let { try { Llave.desde(it) } catch (_: Exception) { null } } ?: Llave.nueva().also { p.edit().putString("llave", it.guardar()).apply() }
    private val _nombre = mutableStateOf(p.getString("nombre", null) ?: "")
    var nombre: String get() = _nombre.value.ifBlank { Zas.nombreDeFabrica() }; set(v) { _nombre.value = v.trim().take(40); p.edit().putString("nombre", v.trim().take(40)).apply() }
    private val _ven = mutableStateOf(Ven.entries.getOrElse(p.getInt("ven", 0)) { Ven.TODOS })
    var ven: Ven get() = _ven.value; set(v) { _ven.value = v; p.edit().putInt("ven", v.ordinal).putLong("diez", System.currentTimeMillis() + 600_000).apply() }
    fun revisarDiez(f: () -> Unit) { if (ven == Ven.DIEZ && System.currentTimeMillis() > p.getLong("diez", 0)) { ven = Ven.CONFIANZA; f() } }

    private fun bool(k: String, d: Boolean) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        val e = mutableStateOf(p.getBoolean(k, d))
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = e.value
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) { e.value = value; p.edit().putBoolean(k, value).apply() }
    }
    var siempre by bool("siempre", true)
    var galeria by bool("galeria", true)
    var copiar by bool("copiar", true)
    var coloresSistema by bool("dinamico", false)
    var vibrar by bool("vibrar", true)
    var sonidos by bool("sonidos", true)
    /** Anotar dónde se vio por última vez a los aparatos conocidos. */
    var recordar by bool("recordar", false)
    var juntar by bool("juntar", true)
    /** Mensajes para quien está lejos, por el buzón de internet. */
    var lejos by bool("lejos", true)
    var revisarZip by bool("revisarZip", true)
    var ligerasBt by bool("ligerasBt", true)
    var respaldo by bool("respaldo", false)
    var respaldoTodo by bool("respaldoTodo", false)
    private val _carp = mutableStateOf(p.getStringSet("carpeta", emptySet())!!.toSet())
    /** Con quién se comparte la carpeta. */
    val carpetaCon: Set<String> get() = _carp.value
    fun ponerCarpeta(id: String, si: Boolean) { _carp.value = if (si) carpetaCon + id else carpetaCon - id; p.edit().putStringSet("carpeta", _carp.value).apply() }
    val visitante: String = p.getString("visitante", null) ?: ("zas-" + codigo(16)).also { p.edit().putString("visitante", it).apply() }
    var bienvenida by bool("bienvenida", true)
    private val _tema = mutableIntStateOf(p.getInt("tema", 0))
    var tema: Int get() = _tema.intValue; set(v) { _tema.intValue = v; p.edit().putInt("tema", v).apply() }

    private val _conf = mutableStateOf(leerMapa("confianza")); private val _bloq = mutableStateOf(leerMapa("bloqueados"))
    /** id → nombre con el que se conoció */
    val confianza: Map<String, String> get() = _conf.value
    val bloqueados: Map<String, String> get() = _bloq.value
    private fun leerMapa(k: String): Map<String, String> = try { Json.objeto(p.getString(k, "{}")!!).mapValues { it.value.toString() } } catch (_: Exception) { emptyMap() }
    private fun poner(k: String, m: Map<String, String>) { (if (k == "confianza") _conf else _bloq).value = m; p.edit().putString(k, Json.texto(m)).apply() }
    fun confiar(id: String, n: String, si: Boolean) { if (id.length != 16) return; poner("confianza", if (si) confianza + (id to n) else confianza - id); if (si) poner("bloqueados", bloqueados - id) }
    fun bloquear(id: String, n: String, si: Boolean) { if (id.length != 16) return; poner("bloqueados", if (si) bloqueados + (id to n) else bloqueados - id); if (si) poner("confianza", confianza - id) }
}

data class Registro(val x: String, val envia: Boolean, val con: String, val tipo: String, val items: List<Item>, val lugares: Map<Int, String>, val cuando: Long, val estado: Estado, val id: String = "", val origen: List<String> = emptyList(), val borra: Boolean = false) {
    fun fuentes(c: Context): List<Fuente> = if (origen.size != items.size) emptyList() else items.indices.mapNotNull { Cosas.reabrir(c, items[it], origen[it]) }
    val listo get() = estado == Estado.LISTO
    companion object {
        fun de(t: Traspaso, origen: List<String>) = t.items.indices.filter { it !in t.omitidos }.take(200).let { v ->
            // De lo que se borra solo no queda ni el texto ni el nombre
            val it = v.map { i -> t.items[i] }.map { i -> if (t.modo.borra > 0) i.copy(n = when (i.c) { "foto" -> "Foto que se borra sola"; "video" -> "Video que se borra solo"; else -> "Texto que se borra solo" }, v = if (i.enOferta) "Texto que se borra solo" else null) else i }
            Registro(t.x, t.envia, t.con.nombre, t.con.tipo, it, v.mapIndexedNotNull { n, i -> t.lugares[i]?.let { l -> n to l } }.toMap(), System.currentTimeMillis(), t.estado, t.con.id, v.mapNotNull { i -> origen.getOrNull(i) }, t.modo.borra > 0) }
        private fun f(c: Context) = File(c.filesDir, "historial.json")
        fun leer(c: Context): List<Registro> = try {
            Json.lista(f(c).readText()).map { @Suppress("UNCHECKED_CAST") (it as Map<String, Any?>) }.map { o -> Registro(o.s("x")!!, o["e"] == true, o.s("c") ?: "", o.s("k") ?: "", o.objetos("i").map { Item.de(it) }, (o["l"] as? Map<*, *>)?.entries?.associate { it.key.toString().toInt() to it.value.toString() } ?: emptyMap(), o.n("t"), Estado.valueOf(o.s("s")!!), o.s("p") ?: "", o.textos("o"), o["b"] == true) }
        } catch (_: Exception) { emptyList() }
        @Synchronized fun guardar(c: Context, l: List<Registro>) = try { val t = File(c.filesDir, "historial.tmp"); t.writeText(Json.texto(l.map { mapOf("x" to it.x, "e" to it.envia, "c" to it.con, "k" to it.tipo, "i" to it.items.map { i -> i.mapa() }, "l" to it.lugares, "t" to it.cuando, "s" to it.estado.name, "p" to it.id, "o" to it.origen, "b" to it.borra) })); t.renameTo(f(c)); Unit } catch (_: Exception) {}
    }
}
