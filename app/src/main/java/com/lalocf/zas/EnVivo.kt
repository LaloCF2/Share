package com.lalocf.zas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Lo que suena y lo que graba el walkie-talkie. */
object Audio {
    private val cola = LinkedBlockingDeque<ShortArray>()
    @Volatile private var suena: Thread? = null
    @Volatile private var graba = false

    fun abrir() {
        if (suena != null) return
        cola.clear()
        suena = thread(name = "zas-bocina", isDaemon = true) {
            val yo = Thread.currentThread()
            val f = AudioFormat.Builder().setSampleRate(Voces.HZ).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val t = try {
                AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(f)
                    .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(Voces.HZ, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), Voces.HZ / 2)).setTransferMode(AudioTrack.MODE_STREAM).build().also { it.play() }
            } catch (_: Exception) { return@thread }
            try { while (suena === yo) { val x = cola.poll(200, TimeUnit.MILLISECONDS) ?: continue; t.write(x, 0, x.size); while (cola.size > 25) cola.poll() } } catch (_: Exception) {}
            try { t.stop(); t.release() } catch (_: Exception) {}
        }
    }
    fun oye(b: ByteArray) { cola.add(Voces.abrir(b, 0, b.size)) }
    /** Graba mientras [graba]; cada pedacito (40 ms) sale por [sale] ya apretado. */
    @SuppressLint("MissingPermission") fun hablar(sale: (ByteArray) -> Unit) {
        if (graba) return
        graba = true
        thread(name = "zas-micro", isDaemon = true) {
            var r: AudioRecord? = null
            try {
                r = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, Voces.HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(AudioRecord.getMinBufferSize(Voces.HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192))
                r.startRecording(); val x = ShortArray(640)
                while (graba) { val n = r.read(x, 0, x.size); if (n <= 0) break; sale(Voces.apretar(x, n)) }
            } catch (_: Exception) { Zas.decir("No se pudo usar el micrófono") }
            try { r?.stop(); r?.release() } catch (_: Exception) {}
            graba = false
        }
    }
    fun callar() { graba = false }
    fun cerrar() { graba = false; suena = null; cola.clear() }
}

class Dicho(val de: String, val texto: String, val mio: Boolean)

/** La sala en la que está este teléfono: walkie-talkie y chat, de dos o de varios. */
object SalaZas {
    var sala: Sala? = null; private set
    var activa by mutableStateOf(false); private set
    val dicho = mutableStateListOf<Dicho>()
    val gente = mutableStateListOf<String>()
    var habla by mutableStateOf<String?>(null); private set
    var con by mutableStateOf(""); private set
    var centro by mutableStateOf(false); private set
    private val quita = Runnable { habla = null }

    private fun nueva(soyCentro: Boolean, titulo: String): Sala {
        sala?.cerrar(); dicho.clear(); gente.clear(); habla = null; con = titulo; centro = soyCentro
        val s = Sala(Zas.ajustes.nombre.take(40), soyCentro); sala = s; activa = true
        s.alDice = { de, t -> Zas.principal.post { if (sala === s) { dicho.add(Dicho(de, t, false)); if (Zas.dentro !is Dentro.Sala || !Zas.alFrente) Avisos.simple(Zas.ctx, de, t) else Sonidos.llego() } } }
        s.alVoz = { de, b, d, n -> Audio.oye(b.copyOfRange(d, d + n)); Zas.principal.post { habla = de; Zas.principal.removeCallbacks(quita); Zas.principal.postDelayed(quita, 500) } }
        s.alGente = { l -> Zas.principal.post { if (sala === s) { gente.clear(); gente.addAll(l) } } }
        s.alCerrar = { Zas.principal.post { if (sala === s) { activa = false; gente.clear(); Audio.cerrar() } } }
        Audio.abrir(); return s
    }
    /** Abre la sala (o suma a la que ya se tiene abierta como centro) e invita a [e]. */
    fun invitar(e: Equipo) {
        val s = sala?.takeIf { activa && centro } ?: nueva(true, e.nombre)
        Zas.dentro = Dentro.Sala
        Zas.fondo.execute {
            try {
                val v = Zas.nodo.abrirVivo(Zas.canal(e), Persona(e.id, e.nombre, e.tipo), mapOf("q" to "sala")) { s.sumar(it) }
                if (v == null) Zas.decir("${e.nombre} no entró")
            } catch (x: Exception) { Zas.decir(x.message?.takeIf { "versión" in it } ?: "No se pudo llamar a ${e.nombre}") }
        }
    }
    fun entra(v: Vivo) { nueva(false, v.con.nombre).sumar(v); Zas.principal.post { Zas.dentro = Dentro.Sala } }
    fun dice(t: String) { val v = t.trim().take(4000); if (v.isEmpty()) return; sala?.dice(v); dicho.add(Dicho(Zas.ajustes.nombre, v, true)) }
    fun apretar() { val s = sala ?: return; Audio.hablar { s.voz(it) } }
    fun soltar() = Audio.callar()
    fun colgar() { sala?.cerrar(); sala = null; activa = false; gente.clear(); Audio.cerrar() }
}

/** La cámara a distancia: de este lado se ve la del otro, o se presta la de aquí. */
object CamaraZas {
    /** La conexión mientras yo veo la cámara del otro. */
    var veo by mutableStateOf<Vivo?>(null); private set
    var cuadro by mutableStateOf<Bitmap?>(null); private set
    var foto by mutableStateOf<String?>(null); private set
    /** La conexión mientras el otro ve la mía. */
    var presto by mutableStateOf<Vivo?>(null); private set
    var frente by mutableStateOf(false)
    /** El otro pidió otra imagen: hasta entonces no se manda, así no se junta atraso. */
    @Volatile var listo = true
    /** La pantalla pone aquí cómo tomar la foto. */
    var disparar: (() -> Unit)? = null
    private var llega: ByteArrayOutputStream? = null

    fun pedir(e: Equipo) {
        cuadro = null; foto = null; Zas.dentro = Dentro.Camara; Zas.aviso = "Esperando que ${e.nombre} acepte"
        Zas.fondo.execute {
            try {
                val v = Zas.nodo.abrirVivo(Zas.canal(e), Persona(e.id, e.nombre, e.tipo), mapOf("q" to "camara")) { x ->
                    x.alDatos = { clase, _, b, desde, n ->
                        if (clase == 'f') { BitmapFactory.decodeByteArray(b, desde, n)?.let { m -> Zas.principal.post { cuadro = m } }; x.mandar("t" to "otro") }
                        else if (clase == 'F') llega?.write(b, desde, n)
                    }
                    x.alMensaje = { m -> when (m.s("t")) {
                        "foto" -> llega = ByteArrayOutputStream()
                        "finfoto" -> { val d = llega?.toByteArray(); llega = null; if (d != null && d.isNotEmpty()) guardar(d, e.nombre) }
                    } }
                    x.alCerrar = { Zas.principal.post { if (veo === x) { veo = null; if (Zas.dentro is Dentro.Camara) Zas.dentro = null } } }
                    Zas.principal.post { veo = x }
                }
                if (v == null) Zas.principal.post { Zas.decir("${e.nombre} no quiso"); if (Zas.dentro is Dentro.Camara) Zas.dentro = null }
            } catch (x: Exception) { Zas.decir(x.message?.takeIf { "versión" in it } ?: "No se pudo conectar con ${e.nombre}"); Zas.principal.post { if (Zas.dentro is Dentro.Camara) Zas.dentro = null } }
        }
    }
    private fun guardar(d: ByteArray, de: String) = Zas.fondo.execute {
        try {
            val t = File(Zas.ctx.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }
            val x = File(t, "Camara " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date()) + ".jpg"); x.writeBytes(d)
            val item = Item(x.name, x.length(), "image/jpeg", System.currentTimeMillis(), "foto")
            x.inputStream().use { e -> Zas.guardado.abrir("camara", item, 0).use { s -> e.copyTo(s) } }
            val l = Zas.guardado.terminar("camara", item)
            Zas.principal.post { foto = l; Zas.aviso = "Foto guardada en este teléfono" }
        } catch (e: Exception) { Zas.decir("No se pudo guardar la foto") }
    }
    fun prestar(v: Vivo) {
        presto?.cerrar(); listo = true; frente = false
        v.alMensaje = { m -> when (m.s("t")) { "otro" -> listo = true; "dispara" -> Zas.principal.post { disparar?.invoke() }; "voltea" -> Zas.principal.post { frente = !frente; listo = true } } }
        v.alCerrar = { Zas.principal.post { if (presto === v) { presto = null; if (Zas.dentro is Dentro.Camara) Zas.dentro = null } } }
        Zas.principal.post { presto = v; Zas.dentro = Dentro.Camara }
    }
    /** La foto completa va al que la pidió, y queda también aquí. */
    fun mandarFoto(d: ByteArray) {
        val v = presto ?: return; guardar(d, v.con.nombre)
        v.mandar("t" to "foto", "s" to d.size)
        var p = 0; while (p < d.size) { val n = minOf(200_000, d.size - p); v.datos('F', 0, d, p, n, false); p += n }
        v.mandar("t" to "finfoto")
    }
    fun colgar() { veo?.cerrar(); presto?.cerrar(); veo = null; presto = null; cuadro = null; disparar = null }
}

/** Alguien pide entrar en vivo: se pregunta antes. */
class PideVivo(val quien: Persona, val que: String, val respuesta: java.util.concurrent.CompletableFuture<Boolean>)
object Pidiendo { var pide by mutableStateOf<PideVivo?>(null) }
