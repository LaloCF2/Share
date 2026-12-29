package com.lalocf.zas

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ParcelUuid
import com.lalocf.zas.core.*
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

fun tiene(c: Context, vararg p: String) = p.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
fun permisosCerca(): Array<String> = when {
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.NEARBY_WIFI_DEVICES)
    Build.VERSION.SDK_INT >= 31 -> arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
}
fun bluetoothPermitido(c: Context) = if (Build.VERSION.SDK_INT >= 31) tiene(c, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) else tiene(c, Manifest.permission.ACCESS_FINE_LOCATION)

/** Búsqueda en el mismo Wi-Fi (Bonjour), que es la que también entiende el iPhone. */
class Vecinos(private val c: Context) {
    private val nsd = c.getSystemService(NsdManager::class.java)
    private val hilo = Executors.newSingleThreadExecutor()
    private val multi by lazy { c.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("zas").apply { setReferenceCounted(false) } }
    private var registro: NsdManager.RegistrationListener? = null; private var busca: NsdManager.DiscoveryListener? = null
    private var quiereAnunciar = false; private var quiereBuscar = false; private var nombreAnunciado = ""
    private val claves = ConcurrentHashMap<String, String>()

    @Synchronized fun poner(anunciar: Boolean, buscar: Boolean) {
        quiereAnunciar = anunciar; quiereBuscar = buscar
        if (registro != null && (!anunciar || nombreAnunciado != Zas.ajustes.nombre)) { try { nsd.unregisterService(registro) } catch (_: Exception) {}; registro = null }
        if (anunciar && registro == null) {
            nombreAnunciado = Zas.ajustes.nombre
            val i = NsdServiceInfo().apply { serviceName = "Zas-" + Zas.nodo.yo.id.take(12); serviceType = TIPO; port = Zas.nodo.puerto; setAttribute("i", Zas.nodo.yo.id); setAttribute("n", nombreAnunciado); setAttribute("k", Zas.tipo) }
            val l = object : NsdManager.RegistrationListener { override fun onServiceRegistered(s: NsdServiceInfo) {}; override fun onRegistrationFailed(s: NsdServiceInfo, e: Int) { synchronized(this@Vecinos) { registro = null } }; override fun onServiceUnregistered(s: NsdServiceInfo) {}; override fun onUnregistrationFailed(s: NsdServiceInfo, e: Int) {} }
            try { nsd.registerService(i, NsdManager.PROTOCOL_DNS_SD, l); registro = l } catch (_: Exception) {}
        }
        if (!buscar) pararBusqueda() else if (busca == null) {
            try { multi.acquire() } catch (_: Exception) {}
            val l = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(t: String, e: Int) { synchronized(this@Vecinos) { busca = null } }
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onServiceFound(s: NsdServiceInfo) { if (!s.serviceName.contains(Zas.nodo.yo.id.take(12))) hilo.execute { resolver(s, 0) } }
                override fun onServiceLost(s: NsdServiceInfo) { claves.remove(s.serviceName)?.let { Zas.seFue(it) } }
            }
            try { nsd.discoverServices(TIPO, NsdManager.PROTOCOL_DNS_SD, l); busca = l } catch (_: Exception) {}
        }
    }
    @Synchronized private fun pararBusqueda() { busca?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }; busca = null; try { if (multi.isHeld) multi.release() } catch (_: Exception) {} }
    @Synchronized fun reiniciar() { registro?.let { try { nsd.unregisterService(it) } catch (_: Exception) {} }; registro = null; pararBusqueda(); poner(quiereAnunciar, quiereBuscar) }

    @Suppress("DEPRECATION") private fun resolver(s: NsdServiceInfo, vez: Int) {
        val ya = CountDownLatch(1); var mal = false
        try { nsd.resolveService(s, object : NsdManager.ResolveListener {
            override fun onResolveFailed(x: NsdServiceInfo, e: Int) { mal = true; ya.countDown() }
            override fun onServiceResolved(x: NsdServiceInfo) {
                val a = x.attributes; fun t(k: String) = a[k]?.toString(Charsets.UTF_8) ?: ""
                val ips = if (Build.VERSION.SDK_INT >= 34) x.hostAddresses.mapNotNull { it.hostAddress } else listOfNotNull(x.host?.hostAddress)
                val id = t("i"); if (id.length == 16) { claves[s.serviceName] = id.take(12); Zas.vi(Equipo(id, t("n").take(40).ifEmpty { "Zas" }, t("k"), ips.sortedBy { it.contains(':') }, x.port, porRed = true)) }
                ya.countDown()
            }
        }) } catch (_: Exception) { mal = true; ya.countDown() }
        if (!ya.await(6, TimeUnit.SECONDS)) mal = true
        if (mal && vez < 3) { Thread.sleep(400); resolver(s, vez + 1) }
    }
    companion object { const val TIPO = "_zas._tcp." }
}

/** Bluetooth de bajo consumo: encuentra aparatos aunque no compartan Wi-Fi y pasa los datos de la red directa. */
@SuppressLint("MissingPermission")
class Radio(private val c: Context) {
    private val man = c.getSystemService(BluetoothManager::class.java); private val ad get() = man?.adapter
    /** Lo que se le contesta a cada aparato cuando lee [RED]. */
    val respuestas = ConcurrentHashMap<String, String>()
    /** La puerta por la que otros mandan por Bluetooth. 0: este teléfono no puede. */
    @Volatile var psm = 0; private set
    private var puerta: BluetoothServerSocket? = null
    private var servidor: BluetoothGattServer? = null; private var anuncia: AdvertiseCallback? = null; private var escucha: ScanCallback? = null
    private val largos = ConcurrentHashMap<String, java.io.ByteArrayOutputStream>()
    private val fichas = Executors.newSingleThreadExecutor()
    private val conocidos = ConcurrentHashMap<String, String>(); private val intentos = ConcurrentHashMap<String, Long>()
    @Volatile private var ficha = ByteArray(0)

    private var callado = false
    /** Mientras algo pasa por Bluetooth se deja de buscar: escuchar anuncios le roba velocidad. */
    fun callada(si: Boolean) { if (callado == si) return; callado = si; Zas.refrescar() }
    fun cambioFicha() { ficha = Zas.ficha().toByteArray() }
    private var eraSuave = false
    @Synchronized fun poner(anunciar: Boolean, quiere: Boolean, suave: Boolean = false) {
        val buscar = quiere && !callado
        cambioFicha()
        val a = ad; if (a == null || !bluetoothPermitido(c) || !a.isEnabled) { anuncia = null; escucha = null; servidor = null; cerrarPuerta(); return }
        try {
            if (anunciar && anuncia == null) { abrirPuerta(a); abrirServidor(); anunciar(a) }
            if (!anunciar && anuncia != null) { a.bluetoothLeAdvertiser?.stopAdvertising(anuncia); anuncia = null; servidor?.close(); servidor = null; cerrarPuerta() }
            if (escucha != null && eraSuave != suave) { a.bluetoothLeScanner?.stopScan(escucha); escucha = null }
            if (buscar && escucha == null) { eraSuave = suave; escuchar(a) }
            if (!buscar && escucha != null) { a.bluetoothLeScanner?.stopScan(escucha); escucha = null }
        } catch (_: Exception) {}
    }

    private fun abrirPuerta(a: BluetoothAdapter) {
        if (Build.VERSION.SDK_INT < 29 || puerta != null) return
        val s = try { a.listenUsingInsecureL2capChannel() } catch (e: Exception) { Zas.anota("sin puerta de Bluetooth: ${e.message}"); return }
        puerta = s; psm = s.psm
        kotlin.concurrent.thread(name = "zas-ble", isDaemon = true) {
            while (puerta === s) try { val k = s.accept(); Zas.nodo.entrar(Tubo(k.inputStream, k.outputStream) { try { k.close() } catch (_: IOException) {} }) } catch (_: IOException) { break }
            if (puerta === s) cerrarPuerta()
        }
    }
    private fun cerrarPuerta() { val s = puerta; puerta = null; psm = 0; try { s?.close() } catch (_: IOException) {} }

    private fun anunciar(a: BluetoothAdapter) {
        val l = a.bluetoothLeAdvertiser ?: return
        val s = AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(0).build()
        val d = AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICIO)).setIncludeDeviceName(false).build()
        val r = AdvertiseData.Builder().addServiceData(ParcelUuid(SERVICIO), bytes(Zas.nodo.yo.id.take(12))).build()
        val cb = object : AdvertiseCallback() { override fun onStartFailure(e: Int) { if (e != ADVERTISE_FAILED_ALREADY_STARTED) anuncia = null } }
        anuncia = cb; l.startAdvertising(s, d, r, cb)
    }

    private fun abrirServidor() {
        servidor?.close()
        val s = man.openGattServer(c, object : BluetoothGattServerCallback() {
            override fun onConnectionStateChange(d: BluetoothDevice, st: Int, n: Int) {
                if (n == BluetoothProfile.STATE_DISCONNECTED) largos.remove(d.address)
                // Al recibir también se pide la radio rápida, no solo al mandar
                else if (n == BluetoothProfile.STATE_CONNECTED) try { servidor?.setPreferredPhy(d, BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_OPTION_NO_PREFERRED) } catch (_: Exception) {}
            }
            override fun onCharacteristicReadRequest(d: BluetoothDevice, req: Int, off: Int, ch: BluetoothGattCharacteristic) {
                if (off == 0 && ch.uuid == FICHA) cambioFicha()
                val v = when (ch.uuid) { FICHA -> ficha; RED -> (respuestas[d.address] ?: "{}").toByteArray(); else -> ByteArray(0) }
                servidor?.sendResponse(d, req, BluetoothGatt.GATT_SUCCESS, off, if (off >= v.size) ByteArray(0) else v.copyOfRange(off, v.size))
            }
            override fun onCharacteristicWriteRequest(d: BluetoothDevice, req: Int, ch: BluetoothGattCharacteristic, prep: Boolean, resp: Boolean, off: Int, v: ByteArray) {
                if (prep) { val b = largos.getOrPut(d.address) { java.io.ByteArrayOutputStream() }; if (b.size() + v.size < 2000) b.write(v) } else llego(d, v)
                if (resp) servidor?.sendResponse(d, req, BluetoothGatt.GATT_SUCCESS, off, v)
            }
            override fun onExecuteWrite(d: BluetoothDevice, req: Int, si: Boolean) { val b = largos.remove(d.address); servidor?.sendResponse(d, req, BluetoothGatt.GATT_SUCCESS, 0, null); if (si && b != null) llego(d, b.toByteArray()) }
        }) ?: return
        servidor = s; val sv = BluetoothGattService(SERVICIO, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        sv.addCharacteristic(BluetoothGattCharacteristic(FICHA, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ))
        sv.addCharacteristic(BluetoothGattCharacteristic(BUZON, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE))
        sv.addCharacteristic(BluetoothGattCharacteristic(RED, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ))
        s.addService(sv)
    }
    private fun llego(d: BluetoothDevice, v: ByteArray) { try { Zas.mensajeBle(d, Json.objeto(String(v, Charsets.UTF_8))) } catch (_: IllegalArgumentException) {} }

    private fun escuchar(a: BluetoothAdapter) {
        val s = a.bluetoothLeScanner ?: return
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                val d = r.device; val ya = conocidos[d.address]
                if (ya != null) { Zas.senal(ya, r.rssi); Zas.vi(Equipo(ya, "", "", ble = d)); return }
                // El anuncio trae el principio del id (Android en los datos, iPhone en el nombre); si ya se conoce por Wi-Fi no hace falta conectarse
                val corto = r.scanRecord?.getServiceData(ParcelUuid(SERVICIO))?.takeIf { it.size == 6 }?.let(::hex)
                    ?: r.scanRecord?.deviceName?.takeIf { it.length == 8 }?.let { try { hex(android.util.Base64.decode(it, android.util.Base64.URL_SAFE)) } catch (_: Exception) { null } }
                corto?.let { Zas.senal(it, r.rssi) }
                val e = corto?.let { Zas.equipos[it] }; if (e != null && e.id.length == 16 && e.nombre.isNotEmpty()) { conocidos[d.address] = e.id; Zas.vi(e.copy(ble = d, porRed = false)); return }
                val n = System.currentTimeMillis(); if (n - (intentos[d.address] ?: 0) < 6000) return; intentos[d.address] = n
                fichas.execute { try { EnlaceBle(c, d).use { b -> val f = b.leerFicha(); val id = f.s("i") ?: return@execute; if (id.length != 16) return@execute; conocidos[d.address] = id
                    Zas.vi(Equipo(id, (f.s("n") ?: "").take(40), f.s("k") ?: "", f.textos("a"), f.n("p").toInt(), ble = d)) } } catch (_: Exception) {} }
            }
            override fun onScanFailed(e: Int) { escucha = null }
        }
        escucha = cb
        s.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICIO)).build()), ScanSettings.Builder().setScanMode(if (eraSuave) ScanSettings.SCAN_MODE_LOW_POWER else ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
    }

    companion object { val SERVICIO = Ble.SERVICIO; val FICHA = Ble.FICHA; val BUZON = Ble.BUZON; val RED = Ble.RED }
}
