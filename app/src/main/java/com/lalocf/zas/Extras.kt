package com.lalocf.zas

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Offset
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.lalocf.zas.core.*
import java.io.File

/** Algo que espera a que aparezca su dueño. [cosas]: cada cosa con la ruta de su copia. */
class Pendiente(val x: String, val id: String, val nombre: String, val tipo: String, val cosas: List<Pair<Item, String>>) { @Volatile var va = false; var intento = 0L }

/** Lo que se recuerda entre una vez y otra: conocidos, lo que está en espera, enlaces y Nimbo. */
object Guardadito {
    private fun f(c: Context) = File(c.filesDir, "recuerdos.json")
    /** Cada parte se lee por su lado: si una viene dañada, las demás no se pierden. */
    fun cargar(c: Context) {
        val o = try { Json.objeto(f(c).readText()) } catch (_: Exception) { return }; val z = Zas
        fun cada(k: String, h: (Map<String, Any?>) -> Unit) = o.objetos(k).forEach { try { h(it) } catch (_: Exception) {} }
        cada("conocidos") { z.conocidos[it.s("i")!!] = (it.s("n") ?: "") to (it.s("k") ?: "") }
        cada("espera") { p -> val x = Pendiente(p.s("x")!!, p.s("i")!!, p.s("n") ?: "", p.s("k") ?: "", p.objetos("c").map { Item.de(it) to (it.s("r") ?: "") }); if (x.cosas.all { (i, r) -> r.isEmpty() || File(r).length() == i.s }) z.espera.add(x) }
        cada("enlaces") { e -> Enlace.de(e).takeIf { it.vivo }?.let(z.enlaces::add) }
        cada("vistos") { Rastro.vistos[it.s("i")!!] = Visto(it.n("t"), (it["la"] as? Number)?.toDouble(), (it["lo"] as? Number)?.toDouble()) }
        cada("nimbo") { z.nimbo = Nimbo(it.s("ip")!!, it.n("p").toInt(), it.s("i")!!, it.s("n") ?: "Nimbo", it.s("h"), it.s("f") ?: "") }
    }
    fun guardar(c: Context) {
        val z = Zas; val t = Json.texto(mapOf("conocidos" to z.conocidos.entries.toList().takeLast(60).map { mapOf("i" to it.key, "n" to it.value.first, "k" to it.value.second) },
            "espera" to z.espera.map { p -> mapOf("x" to p.x, "i" to p.id, "n" to p.nombre, "k" to p.tipo, "c" to p.cosas.map { (i, r) -> i.mapa() + ("r" to r) }) }, "enlaces" to z.enlaces.map { it.mapa() },
            "vistos" to Rastro.vistos.entries.sortedByDescending { it.value.t }.take(60).map { (i, v) -> mapOf("i" to i, "t" to v.t, "la" to v.la, "lo" to v.lo) },
            "nimbo" to listOfNotNull(z.nimbo).map { mapOf("ip" to it.ip, "p" to it.puerto, "i" to it.id, "n" to it.nombre, "h" to it.huella, "f" to it.ficha) }))
        z.fondo.execute { synchronized(this) { try { val x = File(c.filesDir, "recuerdos.tmp"); x.writeText(t); x.renameTo(f(c)) } catch (_: Exception) {} } }
    }
}

/** Los aparatos salen por su nombre en el menú Compartir de Android, sin abrir Zas. */
object Atajos {
    private var ultimo = ""
    fun quien(id: String): Pair<String, String>? = Zas.equipos[id.take(12)]?.let { it.nombre to it.tipo } ?: Zas.conocidos[id] ?: Zas.ajustes.confianza[id]?.let { it to "" }
    fun publicar(c: Context) {
        val z = Zas; val l = LinkedHashMap<String, String>()
        z.equipos.values.filter { it.id.length == 16 && it.nombre.isNotEmpty() }.sortedByDescending { it.id in z.ajustes.confianza }.forEach { l[it.id] = it.nombre }
        z.ajustes.confianza.forEach { (i, n) -> l.putIfAbsent(i, n) }; z.conocidos.entries.reversed().forEach { l.putIfAbsent(it.key, it.value.first) }
        val a = l.entries.filter { it.key !in z.ajustes.bloqueados }.take(4).map { it.key to it.value }; val k = a.toString(); if (k == ultimo) return; ultimo = k
        z.fondo.execute { try { ShortcutManagerCompat.setDynamicShortcuts(c, a.mapIndexed { i, (id, n) -> val ic = IconCompat.createWithAdaptiveBitmap(dibujo(id, n))
            ShortcutInfoCompat.Builder(c, "zas-$id").setShortLabel(n).setLongLived(true).setRank(i).setIcon(ic).setCategories(setOf("com.lalocf.zas.PERSONA")).setPerson(Person.Builder().setName(n).setIcon(ic).setKey(id).build())
                .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("zas://para?i=$id"), c, MainActivity::class.java)).build() }) } catch (_: Exception) {} }
    }
    private fun dibujo(id: String, n: String): Bitmap { val b = Bitmap.createBitmap(324, 324, Bitmap.Config.ARGB_8888); val k = Canvas(b); k.drawColor(com.lalocf.zas.ui.saborFijo(id))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 128f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }; k.drawText(n.trim().take(1).uppercase(), 162f, 162f - (p.ascent() + p.descent()) / 2, p); return b }
}

object Sonidos {
    private var s: SoundPool? = null; private var a = 0; private var b = 0
    fun preparar(c: Context) = try { s = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build(); a = s!!.load(c, R.raw.zas_envio, 1); b = s!!.load(c, R.raw.zas_llego, 1) } catch (_: Exception) {}
    private fun suena(i: Int) { if (Zas.ajustes.sonidos && Zas.ctx.getSystemService(android.media.AudioManager::class.java).ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL) s?.play(i, .6f, .6f, 1, 0, 1f) }
    fun envio() = suena(a)
    fun llego() = suena(b)
}

/** Lo que se manda vuela de la bandeja al aparato; lo que llega, del aparato a la bandeja. */
object Vuelos {
    class Vuelo(val f: Fuente?, val clase: String, val de: Offset, val a: Offset, val orden: Int, val mini: String? = null)
    val lista = mutableStateListOf<Vuelo>(); var bandeja = Offset.Zero; val aparatos = HashMap<String, Offset>()
    private val hay get() = Zas.alFrente && bandeja != Offset.Zero
    fun lanzar(clave: String, l: List<Fuente>) { val a = aparatos[clave] ?: return; if (!hay) return; Zas.principal.post { if (lista.size < 12) l.take(4).forEachIndexed { i, f -> lista.add(Vuelo(f, f.item.c, bandeja, a, i)) } } }
    fun llegar(clave: String, t: Traspaso) { val d = aparatos[clave] ?: return; if (hay) t.items.take(3).forEachIndexed { i, x -> lista.add(Vuelo(null, x.c, d, bandeja, i, if (i == 0) t.mini else null)) } }
}
