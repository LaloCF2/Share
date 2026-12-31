package com.lalocf.zas

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.location.LocationManagerCompat
import com.lalocf.zas.core.*
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Qué tan fuerte llega el Bluetooth de un aparato. No dice hacia dónde está, solo qué tan cerca. */
class Senal {
    @Volatile var valor = 0f; private set
    @Volatile var cuando = 0L; private set
    /** La lectura tal cual llegó, para saber hacia dónde pega más fuerte. */
    @Volatile var crudo = 0; private set
    private val antes = ArrayDeque<Pair<Long, Float>>(); private val mediana = Mediana()
    @Synchronized fun llega(rssi: Int) {
        if (rssi >= 0 || rssi < -120) return; val t = System.currentTimeMillis(); crudo = rssi
        // La señal brinca mucho aunque nadie se mueva: primero se quitan los brincos sueltos y luego se suaviza, más despacio cuando baja que cuando sube
        val m = mediana.llega(t, rssi)
        valor = if (t - cuando > 6000) m else valor + (m - valor) * if (m > valor) .45f else .25f
        cuando = t; antes.addLast(t to valor); while (antes.isNotEmpty() && t - antes.first().first > 5000) antes.removeFirst()
    }
    /** De 0 (apenas se siente) a 1 (pegado). */
    val nivel get() = ((valor + 95) / 50f).coerceIn(.04f, 1f)
    /** Cuánto subió la señal en los últimos 5 segundos. */
    @Synchronized fun subida() = valor - (antes.minOfOrNull { it.second } ?: valor)
    val viva get() = System.currentTimeMillis() - cuando < 9000
    /** 1: te acercas, -1: te alejas, 0: igual. */
    @Synchronized fun rumbo(): Int { val v = antes.firstOrNull()?.takeIf { cuando - it.first > 2000 } ?: return 0; val d = valor - v.second; return if (d > 3.5f) 1 else if (d < -3.5f) -1 else 0 }
}

/** La última vez que se vio a un aparato. El lugar es el de este teléfono en ese momento y solo se guarda aquí. */
class Visto(val t: Long, val la: Double? = null, val lo: Double? = null)

object Rastro {
    val senales = ConcurrentHashMap<String, Senal>()
    /** id → última vez */
    val vistos = mutableStateMapOf<String, Visto>()
    private var guardo = 0L; private var pregunto = 0L; private var aqui: Triple<Long, Double, Double>? = null

    fun mirar(e: Equipo) {
        if (e.id.length != 16 || (e.id !in Zas.conocidos && e.id !in Zas.ajustes.confianza)) return
        val t = System.currentTimeMillis(); val v = vistos[e.id]; if (v != null && t - v.t < 30_000) return
        val a = aqui?.takeIf { t - it.first < 120_000 }
        vistos[e.id] = if (a != null) Visto(t, a.second, a.third) else Visto(t, null, null).let { n -> if (v?.la != null && t - v.t < 600_000) Visto(t, v.la, v.lo) else n }
        if (Zas.ajustes.recordar && a == null) buscar { la, lo -> vistos[e.id]?.let { vistos[e.id] = Visto(it.t, la, lo) } }
        if (t - guardo > 60_000) { guardo = t; Guardadito.guardar(Zas.ctx) }
    }
    @SuppressLint("MissingPermission") private fun buscar(f: (Double, Double) -> Unit) {
        val c = Zas.ctx; if (!Zas.aLaVista || !tiene(c, android.Manifest.permission.ACCESS_COARSE_LOCATION)) return
        val t = System.currentTimeMillis(); if (t - pregunto < 20_000) return; pregunto = t
        val m = c.getSystemService(LocationManager::class.java) ?: return; val p = listOf("fused", "gps", "network").firstOrNull { try { m.isProviderEnabled(it) } catch (_: Exception) { false } } ?: return
        try { LocationManagerCompat.getCurrentLocation(m, p, null as android.os.CancellationSignal?, androidx.core.content.ContextCompat.getMainExecutor(c)) { l -> if (l != null) { aqui = Triple(System.currentTimeMillis(), l.latitude, l.longitude); f(l.latitude, l.longitude); Guardadito.guardar(c) } } } catch (_: Exception) {}
    }
    /** Al dar permiso se anota el lugar de los que ya están a la vista. */
    fun anotarYa() { pregunto = 0; val l = Zas.equipos.values.map { it.id }; buscar { la, lo -> for (i in l) vistos[i]?.let { vistos[i] = Visto(it.t, la, lo) } } }
    fun abrirMapa(c: Context, id: String, n: String) { val v = vistos[id] ?: return; if (v.la != null && v.lo != null) Acciones.mapa(c, v.la, v.lo, n) }
}

/** Lo que fue pasando al conectar, para saber por qué algo no jala. No lleva nada de lo que se manda. */
object Bitacora {
    private val l = ArrayDeque<String>(); private val h = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
    @Synchronized fun pon(t: String) { l.addLast(h.format(java.util.Date()) + " " + t); while (l.size > 120) l.removeFirst() }
    @Synchronized fun todo(c: Context) = "Zas ${BuildConfig.VERSION_NAME}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}\n" + l.joinToString("\n")
}

/** El sonido para encontrar este teléfono: usa el volumen de alarma, así se oye aunque esté en silencio. */
object Alarma {
    private var m: MediaPlayer? = null; private var volumen = -1
    fun sonar(c: Context) { callar(c)
        try {
            val a = c.getSystemService(AudioManager::class.java); volumen = a.getStreamVolume(AudioManager.STREAM_ALARM); val alto = a.getStreamMaxVolume(AudioManager.STREAM_ALARM) * 9 / 10; if (volumen < alto) try { a.setStreamVolume(AudioManager.STREAM_ALARM, alto, 0) } catch (_: SecurityException) {}
            m = MediaPlayer().apply { setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); c.resources.openRawResourceFd(R.raw.zas_busca).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }; isLooping = true; prepare(); start() }
        } catch (_: Exception) {}
        @Suppress("DEPRECATION") try { c.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 250, 350, 550), 0)) } catch (_: Exception) {}
    }
    fun callar(c: Context) {
        val x = m; m = null; if (x != null) { try { x.stop() } catch (_: Exception) {}; x.release(); if (volumen >= 0) try { c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, volumen, 0) } catch (_: Exception) {}; volumen = -1 }
        @Suppress("DEPRECATION") try { c.getSystemService(Vibrator::class.java).cancel() } catch (_: Exception) {}
    }
}

/** Hacer sonar a otro aparato. */
class Sonando(val clave: String, val nombre: String) { var estado by mutableStateOf("llamando"); var parar: () -> Unit = {} }
