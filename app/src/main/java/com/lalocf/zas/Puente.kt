package com.lalocf.zas

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import com.lalocf.zas.core.Llave
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * La red directa entre dos aparatos, para cuando no hay Wi-Fi en común. Primero se intenta en 5 GHz, que es la rápida.
 * Es una red normal con nombre y contraseña: también un iPhone se puede unir.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
object Puente {
    class Red(val ssid: String, val clave: String, val ip: String, val banda: String)
    class Union(val fabrica: SocketFactory?, val soltar: () -> Unit)

    @Volatile private var red: Red? = null; private var reserva: WifiManager.LocalOnlyHotspotReservation? = null
    private var canal: WifiP2pManager.Channel? = null; private var turno = 0

    private fun p2p(c: Context): Pair<WifiP2pManager, WifiP2pManager.Channel>? {
        val m = c.getSystemService(WifiP2pManager::class.java) ?: return null
        val k = canal ?: m.initialize(c, c.mainLooper) { canal = null } ?: return null; canal = k; return m to k
    }
    private fun azar(n: Int) = String(CharArray(n) { "abcdefghjkmnpqrstuvwxyz23456789"[Llave.azar.nextInt(31)] })
    /** La red dice de quién es, para que nadie se asuste con un nombre raro: DIRECT-Zs-Galaxy-de-Lalo-x7. */
    private fun nombreRed(): String {
        val n = java.text.Normalizer.normalize(Zas.ajustes.nombre, java.text.Normalizer.Form.NFD).filter { it.code < 128 }.map { if (it.isLetterOrDigit()) it else '-' }.joinToString("").replace(Regex("-+"), "-").trim('-').take(18)
        return "DIRECT-Zs-" + (if (n.isEmpty()) "" else "$n-") + azar(2)
    }
    /** ¿Esta dirección es de la red que armamos nosotros? */
    fun esMia(ip: String) = red?.ip == ip
    private fun ipDe(i: String?) = try { java.net.NetworkInterface.getByName(i)?.inetAddresses?.toList()?.filterIsInstance<java.net.Inet4Address>()?.firstOrNull()?.hostAddress } catch (_: Exception) { null }

    @Synchronized fun crear(c: Context): Red {
        turno++; red?.let { r -> if (com.lalocf.zas.Zas.direcciones().contains(r.ip)) return r }; red = null
        val wm = c.applicationContext.getSystemService(WifiManager::class.java)
        if (!wm.isWifiEnabled) throw IOException("Enciende el Wi-Fi: hace falta para conectarlos directo, aunque no haya internet")
        if (!tiene(c, *permisosCerca())) throw IOException("Falta el permiso de aparatos cercanos")
        if (Build.VERSION.SDK_INT < 33 && c.getSystemService(android.location.LocationManager::class.java)?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } == false) throw IOException("Enciende la ubicación: esta versión de Android la pide para conectar dos aparatos directo")
        if (Build.VERSION.SDK_INT >= 29) for (b in intArrayOf(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ, WifiP2pConfig.GROUP_OWNER_BAND_AUTO)) grupo(c, b)?.let { red = it; return it }
        return punto(wm).also { red = it }
    }

    private fun grupo(c: Context, banda: Int): Red? {
        if (Build.VERSION.SDK_INT < 29) return null
        val (m, k) = p2p(c) ?: return null; val s = nombreRed(); val p = azar(10)
        fun hacer(f: (WifiP2pManager.ActionListener) -> Unit): Boolean { val r = CompletableFuture<Boolean>(); f(object : WifiP2pManager.ActionListener { override fun onSuccess() { r.complete(true) }; override fun onFailure(e: Int) { r.complete(false) } }); return try { r.get(6, TimeUnit.SECONDS) } catch (_: Exception) { false } }
        try {
            val cfg = WifiP2pConfig.Builder().setNetworkName(s).setPassphrase(p).setGroupOperatingBand(banda).build()
            if (!hacer { m.createGroup(k, cfg, it) }) return null
            for (i in 0 until 40) {
                val g = CompletableFuture<WifiP2pGroup?>(); m.requestGroupInfo(k) { g.complete(it) }; val x = try { g.get(3, TimeUnit.SECONDS) } catch (_: Exception) { null }
                if (x != null && x.isGroupOwner) { if (x.networkName != s) return null; val ip = ipDe(x.`interface`); if (ip != null) return Red(s, p, ip, if (x.frequency > 5900) "6 GHz" else if (x.frequency > 4900) "5 GHz" else "2.4 GHz") }
                Thread.sleep(200)
            }
            hacer { m.removeGroup(k, it) }
        } catch (_: Exception) {}
        return null
    }

    /** Si no hay Wi-Fi Direct, una zona Wi-Fi sin internet que da el propio Android. */
    private fun punto(wm: WifiManager): Red {
        val antes = Zas.direcciones().toSet(); val r = CompletableFuture<WifiManager.LocalOnlyHotspotReservation>()
        try { Zas.principal.post { try { wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() { override fun onStarted(x: WifiManager.LocalOnlyHotspotReservation) { r.complete(x) }; override fun onFailed(e: Int) { r.completeExceptionally(IOException()) } }, Zas.principal) } catch (e: Exception) { r.completeExceptionally(e) } }
            val x = r.get(15, TimeUnit.SECONDS); reserva = x
            val (s, p) = if (Build.VERSION.SDK_INT >= 30) x.softApConfiguration.let { (it.ssid ?: "") to (it.passphrase ?: "") } else x.wifiConfiguration!!.let { it.SSID to it.preSharedKey }
            for (i in 0 until 25) { (Zas.direcciones().toSet() - antes).firstOrNull()?.let { return Red(s.trim('"'), p.trim('"'), it, "") }; Thread.sleep(200) }
        } catch (_: Exception) {}
        reserva?.close(); reserva = null; throw IOException("No se pudo crear la red directa. Apaga la zona Wi-Fi si está encendida y vuelve a intentar")
    }

    /** La red se apaga sola cuando ya nadie la usa. */
    fun soltarLuego(c: Context, ms: Long = 45_000) {
        val mio = ++turno
        Zas.principal.postDelayed(object : Runnable { override fun run() {
            if (mio != turno) return
            if (Zas.redPropia != null || Zas.traspasos.any { it.estado.vivo }) { Zas.principal.postDelayed(this, 15_000); return }
            red = null; reserva?.close(); reserva = null; try { p2p(c)?.let { (m, k) -> m.removeGroup(k, null) } } catch (_: Exception) {}
        } }, ms)
    }

    /** Se une a la red del otro. Android enseña su propia ventana para confirmar. */
    fun unir(c: Context, ssid: String, clave: String): Union {
        if (ssid.isEmpty() || ssid.length > 32 || clave.length !in 8..63) throw IOException("La red del otro aparato no es válida")
        val wm = c.applicationContext.getSystemService(WifiManager::class.java); val cm = c.getSystemService(ConnectivityManager::class.java)
        if (!wm.isWifiEnabled) throw IOException("Enciende el Wi-Fi para recibirlo")
        if (Build.VERSION.SDK_INT >= 29) {
            val q = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(clave).build()).build()
            val r = CompletableFuture<Network>(); val cb = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) { r.complete(n) }; override fun onUnavailable() { r.completeExceptionally(IOException()) } }
            cm.requestNetwork(q, cb, 60_000)
            return try { val n = r.get(62, TimeUnit.SECONDS); Union(n.socketFactory) { try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {} } } catch (_: Exception) { try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {}; throw IOException("No se pudo entrar a la red del otro aparato") }
        }
        val id = wm.addNetwork(WifiConfiguration().apply { SSID = "\"$ssid\""; preSharedKey = "\"$clave\"" }); if (id < 0) throw IOException("No se pudo entrar a la red del otro aparato")
        val previa = wm.connectionInfo?.networkId ?: -1; wm.enableNetwork(id, true)
        for (i in 0 until 50) { Thread.sleep(400); if (wm.connectionInfo?.ssid?.trim('"') == ssid && wm.connectionInfo.ipAddress != 0) { val n = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }; return Union(n?.socketFactory) { wm.removeNetwork(id); if (previa >= 0) wm.enableNetwork(previa, true) } } }
        wm.removeNetwork(id); if (previa >= 0) wm.enableNetwork(previa, true); throw IOException("No se pudo entrar a la red del otro aparato")
    }
}
