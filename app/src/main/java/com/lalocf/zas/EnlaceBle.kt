package com.lalocf.zas

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import com.lalocf.zas.core.*
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Los mismos en Android y en iPhone: ver PROTOCOLO.md. */
object Ble {
    val SERVICIO: UUID = UUID.fromString("5a617300-9b1e-4c1d-8a53-6c616c6f6366")
    val FICHA: UUID = UUID.fromString("5a617301-9b1e-4c1d-8a53-6c616c6f6366")
    val BUZON: UUID = UUID.fromString("5a617302-9b1e-4c1d-8a53-6c616c6f6366")
    val RED: UUID = UUID.fromString("5a617303-9b1e-4c1d-8a53-6c616c6f6366")
}

/** Una plática por Bluetooth con otro aparato, paso por paso. No se usa en el hilo de la pantalla. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class EnlaceBle(c: Context, private val d: BluetoothDevice) : Closeable {
    private val ev = LinkedBlockingQueue<Pair<String, Any?>>()
    private val g: BluetoothGatt = d.connectGatt(c, false, object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, st: Int, n: Int) { android.util.Log.i("Zas", "gatt estado=$st nuevo=$n"); ev.add((if (n == BluetoothProfile.STATE_CONNECTED && st == 0) "con" else "fuera") to st) }
        override fun onMtuChanged(g: BluetoothGatt, m: Int, st: Int) { ev.add("mtu" to m) }
        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) { ev.add("serv" to st) }
        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, st: Int) { ev.add("lee" to (if (st == 0) ch.value else null)) }
        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, st: Int) { ev.add("esc" to st) }
    }, BluetoothDevice.TRANSPORT_LE) ?: throw IOException("Bluetooth apagado")
    private val sv: BluetoothGattService

    init {
        try {
            esperar("con", 12); g.requestMtu(517); esperar("mtu", 5)
            g.discoverServices(); esperar("serv", 10); sv = g.getService(Ble.SERVICIO) ?: throw IOException("no es Zas")
        } catch (e: IOException) { close(); throw e }
    }
    private fun esperar(q: String, seg: Long): Any? {
        val fin = System.nanoTime() + seg * 1_000_000_000
        while (true) { val e = ev.poll(maxOf(1, (fin - System.nanoTime()) / 1_000_000), TimeUnit.MILLISECONDS) ?: throw IOException("Bluetooth no contestó ($q)"); if (e.first == q) return e.second; if (e.first == "fuera") throw IOException("se cortó el Bluetooth") }
    }
    private fun leer(u: UUID): Map<String, Any?> {
        val ch = sv.getCharacteristic(u) ?: throw IOException("no es Zas"); if (!g.readCharacteristic(ch)) throw IOException("no se pudo leer")
        val b = esperar("lee", 8) as? ByteArray ?: throw IOException("no se pudo leer"); return try { Json.objeto(String(b, Charsets.UTF_8)) } catch (_: IllegalArgumentException) { throw IOException("respuesta rara") }
    }
    fun leerFicha() = leer(Ble.FICHA)
    fun leerRed() = leer(Ble.RED)
    fun escribir(t: String) {
        val ch = sv.getCharacteristic(Ble.BUZON) ?: throw IOException("no es Zas"); ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; ch.value = t.toByteArray()
        if (!g.writeCharacteristic(ch)) throw IOException("no se pudo escribir"); if (esperar("esc", 10) != 0) throw IOException("no se pudo escribir")
    }
    /** Abre un tubo de datos con el otro: así se puede mandar aunque no haya Wi-Fi. Al cerrarlo se cierra también esta plática. */
    fun tubo(psm: Int): Tubo {
        if (android.os.Build.VERSION.SDK_INT < 29) throw IOException("este Android no sabe mandar por Bluetooth")
        g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        try { g.setPreferredPhy(BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_OPTION_NO_PREFERRED) } catch (_: Exception) {}
        val s = d.createInsecureL2capChannel(psm); val reloj = kotlin.concurrent.thread(isDaemon = true) { try { Thread.sleep(12_000); s.close() } catch (_: Exception) {} }
        try { s.connect() } catch (e: IOException) { try { s.close() } catch (_: IOException) {}; throw IOException("no abrió el tubo de Bluetooth: ${e.message}") } finally { reloj.interrupt() }
        return Tubo(s.inputStream, s.outputStream) { try { s.close() } catch (_: IOException) {}; close() }
    }
    override fun close() { try { g.disconnect() } catch (_: Exception) {}; try { g.close() } catch (_: Exception) {} }

    companion object {
        /** En Android el primer intento por Bluetooth falla seguido sin razón (error 133): se insiste, con la dirección más nueva. */
        fun insistir(c: Context, dev: () -> BluetoothDevice): EnlaceBle {
            for (i in 1..3) try { return EnlaceBle(c, dev()) } catch (e: IOException) { android.util.Log.w("Zas", "Bluetooth, intento $i: ${e.message}"); if (i == 3) throw Nodo.PuenteRoto("No se pudo hablar por Bluetooth. Acérquenlos y revisa que siga abierta la app en el otro"); Thread.sleep(500L * i) }
            throw IOException()
        }
    }
}
