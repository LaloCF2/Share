package com.lalocf.finge

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.net.*
import android.net.wifi.WifiNetworkSpecifier
import android.os.Bundle
import android.os.ParcelUuid
import android.util.Log
import com.lalocf.zas.Ble
import com.lalocf.zas.EnlaceBle
import com.lalocf.zas.core.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Hace paso por paso lo mismo que Zas.swift cuando un iPhone le manda a un Android sin Wi-Fi en común. */
@SuppressLint("MissingPermission")
class Main : Activity() {
    override fun onCreate(b: Bundle?) { super.onCreate(b); Thread { try { todo(); Log.i("FINGE", "BIEN") } catch (e: Throwable) { Log.e("FINGE", "FALLA $e", e) } }.start() }
    private fun todo() {
        val dev = CompletableFuture<BluetoothDevice>(); val s = getSystemService(BluetoothManager::class.java).adapter.bluetoothLeScanner
        val cb = object : ScanCallback() { override fun onScanResult(t: Int, r: ScanResult) { dev.complete(r.device) } }
        s.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(Ble.SERVICIO)).build()), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb); val d = dev.get(40, TimeUnit.SECONDS); s.stopScan(cb)
        val fin = CompletableFuture<Traspaso>(); val yo = Llave.nueva()
        val n = Nodo(yo, { "iPhone de mentira" }, "iphone", DestinoCarpeta(cacheDir), object : Oyente { override fun decidir(id: String) = false; override fun oferta(e: Entrante) {}; override fun traspaso(t: Traspaso) { if (!t.estado.vivo) fin.complete(t) } })
        EnlaceBle.insistir(this) { d }.use { e ->
            val f = e.leerFicha(); Log.i("FINGE", "ficha $f"); val cosas = listOf(FuenteTexto(Item("Hola", 0, "", 0, "texto", "Hola desde el iPhone")))
            e.escribir(Json.texto(mapOf("t" to "pide", "i" to yo.id, "n" to "iPhone de mentira", "q" to "Texto", "b" to 0)))
            var r: Map<String, Any?> = emptyMap(); for (i in 0..80) { Thread.sleep(1000); r = try { e.leerRed() } catch (_: Exception) { continue }; if (r.n("no") == 1L) error("rechazado"); if (r.s("s") != null) break }
            Log.i("FINGE", "red ${r.s("s")} ${r.s("h")}:${r.n("p")}"); val cm = getSystemService(ConnectivityManager::class.java); val red = CompletableFuture<Network>()
            cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(r.s("s")!!).setWpa2Passphrase(r.s("c")!!).build()).build(), object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) { red.complete(n) } })
            val w = red.get(70, TimeUnit.SECONDS); n.enviar(Persona(f.s("i")!!, f.s("n") ?: "", ""), cosas, null, n.directo(listOf(r.s("h")!!), r.n("p").toInt(), f.s("i"), w.socketFactory))
            val t = fin.get(60, TimeUnit.SECONDS); if (t.estado != Estado.LISTO) error("${t.estado} ${t.error} ${t.causa}")
        }
    }
}
