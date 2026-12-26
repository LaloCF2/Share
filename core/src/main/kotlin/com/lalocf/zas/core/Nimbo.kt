package com.lalocf.zas.core

import java.io.IOException
import java.net.*
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Nimbo, la nube personal de LaloCF, como si fuera un aparato más.
 * [huella] identifica su certificado: se aprende al entrar y desde entonces no se acepta otro.
 */
class Nimbo(val ip: String, val puerto: Int, val id: String, val nombre: String, val huella: String?, val ficha: String = "") {
    @Volatile private var vista: String? = null
    private val fabrica by lazy { SSLContext.getInstance("TLS").apply { init(null, arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
        override fun checkServerTrusted(c: Array<X509Certificate>, a: String) { val h = hex(sha(c[0].encoded)); if (huella != null && !h.equals(huella, true)) throw java.security.cert.CertificateException("no es tu nube"); vista = h }
        override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
    }), Llave.azar) }.socketFactory }

    private fun abrir(m: String, ruta: String): HttpURLConnection = (URL("https://$ip:$puerto/api/$ruta").openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
        sslSocketFactory = fabrica; setHostnameVerifier { _, _ -> true } // la huella ya dice quién es
        requestMethod = m; connectTimeout = 4000; readTimeout = 60_000; setRequestProperty("X-Nimbo", "1"); if (ficha.isNotEmpty()) setRequestProperty("Authorization", "Bearer $ficha")
    }
    private fun leer(c: HttpURLConnection): Map<String, Any?> {
        val cod = try { c.responseCode } catch (e: HttpRetryException) { e.responseCode() }; val o = try { Json.objeto(String((if (cod < 400) c.inputStream else c.errorStream).use { it.readBytes() })) } catch (_: Exception) { emptyMap() }
        if (cod == 401 && ficha.isNotEmpty()) throw Nodo.Avisado("Nimbo pide la contraseña otra vez. Vuelve a conectarlo en Ajustes")
        if (cod >= 400) throw Nodo.Avisado(o.s("error") ?: "Nimbo contestó $cod"); return o
    }
    fun entrar(clave: String, aparato: String): Nimbo {
        val c = abrir("POST", "entrar"); val b = Json.texto(mapOf("clave" to clave, "nombre" to "Zas en $aparato", "app" to true)).toByteArray(); c.doOutput = true; c.outputStream.use { it.write(b) }
        val o = leer(c); val f = o.s("ficha")?.takeIf { it.isNotEmpty() } ?: throw IOException("sin ficha")
        return Nimbo(ip, puerto, o.s("id") ?: id, o.s("nombre") ?: nombre, vista ?: throw IOException("sin certificado"), f)
    }
    fun con(ip: String, puerto: Int) = Nimbo(ip, puerto, id, nombre, huella, ficha)

    /** Sube a una carpeta de "Mi nube", en pedazos de 8 MB; si se corta, sigue donde iba. Con [saltar], lo que ya no se puede leer no detiene a lo demás. */
    fun subir(l: List<Fuente>, t: Traspaso, raiz: String = "Zas", saltar: Boolean = false, hecha: (Int) -> Unit = {}) {
        var antes = 0L
        fun e(s: String) = URLEncoder.encode(s, "UTF-8")
        for ((num, f) in l.withIndex()) {
            val i = f.item; if (saltar) try { f.abrir(0).close() } catch (_: Exception) { antes += i.s; t.hecho = antes; hecha(num); continue }
            val carpeta = ("$raiz/" + i.n.substringBeforeLast('/', "")).trimEnd('/'); val n = i.n.substringAfterLast('/')
            val k = hex(sha("$carpeta|$n|${i.s}|${i.d}|${t.x}".toByteArray())).take(32); var off = 0L; var mal = 0
            while (true) try {
                if (t.cancelado) throw Alto(false); while (t.pausaMia && !t.cancelado) Thread.sleep(200)
                val q = minOf(8L shl 20, i.s - off); val c = abrir("POST", "subir?v=nube&p=${e(carpeta)}&n=${e(n)}&id=$k&off=$off&total=${i.s}&m=${i.d}&modo="); c.doOutput = true; c.setFixedLengthStreamingMode(q)
                c.outputStream.use { o -> if (q > 0) f.abrir(off).use { en -> val b = ByteArray(128 * 1024); var p = 0L; while (p < q) { if (t.cancelado) throw Alto(false); val r = en.read(b, 0, minOf(b.size.toLong(), q - p).toInt()); if (r <= 0) throw Nodo.FuenteRota("$n cambió mientras se mandaba"); o.write(b, 0, r); p += r; t.hecho = antes + off + p; t.medir() } } }
                val r = leer(c); if (r["listo"] == true) break; val v = r.n("tengo"); if (v == off && ++mal > 4) throw IOException("no avanza"); off = v
            } catch (x: IOException) { if (x is Alto || x is Nodo.Avisado || x is Nodo.FuenteRota || ++mal > 4) throw x; Thread.sleep(800L * mal); off = try { leer(abrir("GET", "subir?v=nube&id=$k")).n("tengo") } catch (_: IOException) { off } }
            antes += i.s; t.hecho = antes; hecha(num)
        }
    }

    companion object {
        /** Pregunta en la red quién es Nimbo. */
        fun buscar(ms: Int = 1200): List<Nimbo> {
            val r = LinkedHashMap<String, Nimbo>()
            try { DatagramSocket().use { s -> s.broadcast = true; s.soTimeout = 200; val q = "NIMBO1?".toByteArray(); val fin = System.currentTimeMillis() + ms; var otra = 0L; val b = ByteArray(4096)
                val a = ArrayList<InetAddress>(); try { for (i in NetworkInterface.getNetworkInterfaces()) if (i.isUp) i.interfaceAddresses.forEach { it.broadcast?.let(a::add) } } catch (_: Exception) {}; a.add(InetAddress.getByName("255.255.255.255")); a.add(InetAddress.getByName("127.0.0.1"))
                while (System.currentTimeMillis() < fin) {
                    if (System.currentTimeMillis() > otra) { otra = System.currentTimeMillis() + 500; for (d in a) try { s.send(DatagramPacket(q, q.size, d, 48271)) } catch (_: IOException) {} }
                    val p = DatagramPacket(b, b.size); try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                    try { val o = Json.objeto(String(b, 0, p.length)); if (o.n("nimbo") == 1L) { val id = o.s("id") ?: ""; if (id !in r || r[id]!!.ip == "127.0.0.1") r[id] = Nimbo(p.address.hostAddress!!, o.n("puerto").toInt(), id, o.s("nombre") ?: "Nimbo", o.s("huella")) } } catch (_: IllegalArgumentException) {}
                } } } catch (_: IOException) {}
            return r.values.toList()
        }
    }
}
