package com.lalocf.zas.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Mensajes de texto para alguien que está lejos. Se dejan cifrados en un buzón público (ntfy) y el otro
 * los recoge cuando agarra internet. El buzón solo ve letras revueltas: la llave sale de las identidades
 * de los dos aparatos, que ya se conocieron en persona.
 */
class Buzon(private val yo: Llave, private val base: String = "https://ntfy.sh") {
    private fun secreto(otra: ByteArray) = hmac("zas buzon 1".toByteArray(), yo.acordar(otra))
    /** El buzón de [para] dentro de esta pareja. Nadie más puede adivinar su nombre. */
    fun tema(otra: ByteArray, para: String) = "zas" + hex(hmac(secreto(otra), "tema $para".toByteArray())).take(40)

    fun sellar(otra: ByteArray, para: String, o: Map<String, Any?>): String {
        val iv = ByteArray(12).also { Llave.azar.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(hmac(secreto(otra), "sello".toByteArray()), "AES"), GCMParameterSpec(128, iv)); c.updateAAD(tema(otra, para).toByteArray())
        return java.util.Base64.getEncoder().encodeToString(iv + c.doFinal(Json.texto(o).toByteArray()))
    }
    /** null si no era para aquí o viene alterado. */
    fun abrir(otra: ByteArray, para: String, s: String): Map<String, Any?>? = try {
        val b = java.util.Base64.getDecoder().decode(s)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, SecretKeySpec(hmac(secreto(otra), "sello".toByteArray()), "AES"), GCMParameterSpec(128, b, 0, 12)); c.updateAAD(tema(otra, para).toByteArray())
        Json.objeto(String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8))
    } catch (_: Exception) { null }

    private fun pedir(ruta: String, cuerpo: String?): String {
        val c = URL(base + ruta).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 20_000; c.setRequestProperty("User-Agent", "Zas")
            if (cuerpo != null) { c.doOutput = true; c.requestMethod = "POST"; c.outputStream.use { it.write(cuerpo.toByteArray()) } }
            if (c.responseCode !in 200..299) throw IOException("el buzón contestó ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }

    /** Deja un recado en el buzón del otro. */
    fun mandar(otra: ByteArray, o: Map<String, Any?>) { val para = Llave.idDe(otra); pedir("/" + tema(otra, para), sellar(otra, para, o)) }

    /** Lo que hay para este aparato de parte de [contactos], desde [desde] (segundos). Devuelve quién, qué y hasta cuándo se leyó. */
    fun leer(contactos: List<ByteArray>, desde: Long): Pair<List<Pair<String, Map<String, Any?>>>, Long> {
        if (contactos.isEmpty()) return emptyList<Pair<String, Map<String, Any?>>>() to desde
        val temas = contactos.take(40).associateBy { tema(it, yo.id) }
        var hasta = desde; val r = ArrayList<Pair<String, Map<String, Any?>>>()
        for (linea in pedir("/" + temas.keys.joinToString(",") + "/json?poll=1&since=" + (if (desde > 0) desde.toString() else "all"), null).lineSequence()) {
            val m = try { Json.objeto(linea) } catch (_: Exception) { continue }
            if (m.s("event") != "message") continue
            val k = temas[m.s("topic")] ?: continue; hasta = maxOf(hasta, m.n("time"))
            abrir(k, yo.id, m.s("message") ?: continue)?.let { r.add(Llave.idDe(k) to it) }
        }
        return r to hasta
    }
    /** Lo más que cabe en un recado. */
    companion object { const val TOPE = 2500 }
}
