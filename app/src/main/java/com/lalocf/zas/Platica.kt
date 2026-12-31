package com.lalocf.zas

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import java.io.File

class Mensaje(val x: String, val mio: Boolean, val texto: String?, val item: Item?, val lugar: String?, val cuando: Long, estado: Int) {
    /** 0 en camino, 1 entregado, 2 no llegó, 3 el otro tiene una versión vieja, 4 esperando en el buzón. */
    var estado by mutableIntStateOf(estado)
    val voz get() = item?.m == "audio/mp4"
}
class Platica(val id: String, nombre: String, val tipo: String) {
    var nombre by mutableStateOf(nombre); val l = mutableStateListOf<Mensaje>(); var sinLeer by mutableIntStateOf(0)
    @Volatile internal var va = false; @Volatile internal var intento = 0L
}

/** Las pláticas viven solo en los dos aparatos. Lo que no se pudo entregar sale solo cuando el otro aparece. */
object Platicas {
    val todas = mutableStateMapOf<String, Platica>()
    private fun f(c: Context) = File(c.filesDir, "platicas.json")
    val nuevas get() = todas.values.sumOf { it.sinLeer }

    fun cargar(c: Context) = try {
        Json.lista(f(c).readText()).forEach { @Suppress("UNCHECKED_CAST") val o = it as Map<String, Any?>; val p = Platica(o.s("i") ?: return@forEach, o.s("n") ?: "", o.s("k") ?: ""); p.sinLeer = o.n("s").toInt()
            p.l.addAll(o.objetos("l").map { m -> Mensaje(m.s("x") ?: "", m["y"] == true, m.s("t"), m.objetos("c").firstOrNull()?.let(Item::de), m.s("r"), m.n("d"), m.n("e").toInt()) }); todas[p.id] = p }
    } catch (_: Exception) {}
    fun guardar() { val t = Json.texto(todas.values.map { p -> mapOf("i" to p.id, "n" to p.nombre, "k" to p.tipo, "s" to p.sinLeer, "l" to p.l.toList().takeLast(400).map { mapOf("x" to it.x, "y" to it.mio, "t" to it.texto, "c" to listOfNotNull(it.item?.mapa()), "r" to it.lugar, "d" to it.cuando, "e" to it.estado) }) })
        Zas.fondo.execute { synchronized(this) { try { val x = File(Zas.ctx.filesDir, "platicas.tmp"); x.writeText(t); x.renameTo(f(Zas.ctx)) } catch (_: Exception) {} } } }

    fun con(id: String, nombre: String, tipo: String): Platica { val p = todas.getOrPut(id) { Platica(id, nombre, tipo) }; if (nombre.isNotEmpty()) p.nombre = nombre; return p }
    fun leida(p: Platica) { if (p.sinLeer > 0) { p.sinLeer = 0; guardar() }; Avisos.quitarMensaje(Zas.ctx, p.id) }
    fun borrar(p: Platica) { todas.remove(p.id); guardar() }

    fun mandar(p: Platica, t: String) { val v = t.trim(); if (v.isEmpty()) return; p.l.add(Mensaje(codigo(6), true, v.take(20_000), null, null, System.currentTimeMillis(), 0)); guardar(); p.intento = 0; empujar(p); if (Zas.equipos[p.id.take(12)] == null) Lejos.dejar(p) }
    fun mandarCosas(p: Platica, l: List<Fuente>) {
        val e = Zas.equipos[p.id.take(12)] ?: return Zas.decir("${p.nombre} no está cerca. Los archivos salen cuando los dos están presentes")
        for (f in l) { if (f.item.c == "texto" || f.item.c == "enlace") { mandar(p, f.item.v ?: ""); continue }
            val m = Mensaje(codigo(6), true, null, f.item, Cosas.direccion(f), System.currentTimeMillis(), 0); p.l.add(m)
            Zas.enviar(e, listOf(f), Modo(chat = true)) { t -> m.estado = if (t.estado == Estado.LISTO) 1 else 2; guardar() } }
        guardar()
    }
    fun reintentar(p: Platica, m: Mensaje) { if (m.estado != 2) return; if (m.texto != null) { m.estado = 0; p.intento = 0; empujar(p) } else { val f = m.item?.let { i -> m.lugar?.let { Cosas.reabrir(Zas.ctx, i, it) } } ?: return Zas.decir("Ya no se puede leer. Mándalo otra vez"); p.l.remove(m); mandarCosas(p, listOf(f)) } }

    fun aparecio(e: Equipo) { todas[e.id]?.let { empujar(it) } }
    private fun empujar(p: Platica) {
        val e = Zas.equipos[p.id.take(12)] ?: return; val pend = p.l.filter { it.mio && it.texto != null && (it.estado == 0 || it.estado == 4) }
        if (p.va || pend.isEmpty() || System.currentTimeMillis() - p.intento < 15_000) return
        p.va = true; p.intento = System.currentTimeMillis()
        Zas.fondo.execute {
            val r = try { Zas.nodo.platicar(Zas.canal(e), pend.map { Recado(it.x, it.texto!!, it.cuando) }) } catch (x: Exception) { Zas.anota("mensaje: ${x.message}"); Zas.principal.post { Lejos.dejar(p) }; null }
            Zas.principal.post { p.va = false; if (r != null) { pend.forEach { it.estado = when (r) { "si" -> 1; "viejo" -> 3; else -> 2 } }; guardar(); if (r == "no") Zas.decir("${p.nombre} no está recibiendo mensajes tuyos"); p.intento = 0; empujar(p) } }
        }
    }

    private fun alaVista(id: String) = Zas.alFrente && (Zas.dentro as? Dentro.Charla)?.id == id
    fun llegan(q: Persona, l: List<Recado>) = Zas.principal.post {
        val p = con(q.id, q.nombre, q.tipo); val nuevos = l.filter { r -> p.l.none { it.x == r.x } }; if (nuevos.isEmpty()) return@post
        p.l.addAll(nuevos.map { Mensaje(it.x, false, it.texto, null, null, System.currentTimeMillis(), 1) }); if (alaVista(q.id)) Sonidos.llego() else { p.sinLeer += nuevos.size; Avisos.mensaje(Zas.ctx, p, nuevos.last().texto) }; guardar()
    }
    /** Un archivo o una nota de voz que venía en la plática. */
    fun llego(t: Traspaso) {
        val p = con(t.con.id, t.con.nombre, t.con.tipo); if (p.l.any { it.x == t.x + "0" }) return
        t.items.forEachIndexed { i, x -> if (i !in t.omitidos) p.l.add(Mensaje(t.x + i, false, x.v, x.takeIf { !it.enOferta }, t.lugares[i], System.currentTimeMillis(), 1)) }
        if (!alaVista(p.id)) { p.sinLeer++; Avisos.mensaje(Zas.ctx, p, if (t.items[0].m == "audio/mp4") "Nota de voz" else resumen(t.items)) }; guardar()
    }
}

/** Grabar y oír notas de voz. */
object Voz {
    private var r: MediaRecorder? = null; private var f: File? = null
    var desde by mutableLongStateOf(0L)
    @Suppress("DEPRECATION") fun grabar(c: Context): Boolean = try {
        callar(); val d = File(c.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }; val x = File(d, "nota.m4a"); f = x
        r = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c) else MediaRecorder()).apply { setAudioSource(MediaRecorder.AudioSource.MIC); setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); setAudioEncoder(MediaRecorder.AudioEncoder.AAC); setAudioEncodingBitRate(64_000); setAudioSamplingRate(44_100); setAudioChannels(1); setMaxDuration(600_000); setOutputFile(x.path); prepare(); start() }
        desde = System.currentTimeMillis(); true
    } catch (_: Exception) { r?.release(); r = null; Zas.decir("No se pudo usar el micrófono"); false }
    /** Devuelve la nota, o null si se descartó o duró casi nada. */
    fun parar(guardar: Boolean): Fuente? {
        val corta = System.currentTimeMillis() - desde < 700; val x = r ?: return null; r = null; desde = 0; val bien = try { x.stop(); true } catch (_: Exception) { false }; x.release()
        val a = f; f = null; if (!guardar || corta || !bien || a == null) { a?.delete(); if (guardar) Zas.decir("Quedó muy corta. Toca el micrófono, habla y luego manda"); return null }
        return FuenteArchivo(a, "archivo", "Notas de voz/Nota " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date()) + ".m4a", "audio/mp4")
    }

    private var m: MediaPlayer? = null
    var tocando by mutableStateOf<String?>(null); var avance by mutableFloatStateOf(0f)
    fun tocar(c: Context, x: Mensaje) {
        if (tocando == x.x) return callar(); callar(); val l = x.lugar ?: return Zas.decir("Ya no está en el teléfono")
        try { m = MediaPlayer().apply { if (l.startsWith("content:")) setDataSource(c, android.net.Uri.parse(l)) else setDataSource(l); setOnCompletionListener { callar() }; prepare(); start() }; tocando = x.x; seguir() } catch (_: Exception) { callar(); Zas.decir("No se pudo reproducir") }
    }
    private fun seguir() { val x = m ?: return; try { avance = x.currentPosition / maxOf(1f, x.duration.toFloat()) } catch (_: Exception) {}; Zas.principal.postDelayed({ if (m === x) seguir() }, 80) }
    fun callar() { val x = m; m = null; tocando = null; avance = 0f; try { x?.release() } catch (_: Exception) {} }
}
