package com.lalocf.zas.core

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Llave P-256. La de cada aparato es fija (es su identidad); la de cada conexión se tira al terminar. */
class Llave private constructor(private val priv: PrivateKey, val pub: ByteArray) {
    val id: String by lazy { idDe(pub) }

    fun acordar(otra: ByteArray): ByteArray =
        KeyAgreement.getInstance("ECDH").run { init(priv); doPhase(leer(otra), true); generateSecret() }

    fun guardar(): String = hex(priv.encoded) + ":" + hex(pub)

    companion object {
        val azar = SecureRandom()

        fun nueva(): Llave {
            val g = KeyPairGenerator.getInstance("EC"); g.initialize(ECGenParameterSpec("secp256r1"), azar)
            val p = g.generateKeyPair(); return Llave(p.private, puntos(p.public as ECPublicKey))
        }

        fun desde(s: String): Llave {
            val (a, b) = s.split(":"); return Llave(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes(a))), bytes(b))
        }

        fun idDe(pub: ByteArray) = hex(sha(pub).copyOf(8))

        private val curva: ECParameterSpec by lazy {
            val g = KeyPairGenerator.getInstance("EC"); g.initialize(ECGenParameterSpec("secp256r1"))
            (g.generateKeyPair().public as ECPublicKey).params
        }

        private fun puntos(k: ECPublicKey): ByteArray {
            val r = ByteArray(65); r[0] = 4
            fun pon(n: BigInteger, en: Int) { val b = n.toByteArray(); val q = minOf(32, b.size); System.arraycopy(b, b.size - q, r, en + 32 - q, q) }
            pon(k.w.affineX, 1); pon(k.w.affineY, 33); return r
        }

        private fun leer(b: ByteArray): java.security.PublicKey {
            if (b.size != 65 || b[0] != 4.toByte()) throw IOException("llave inválida")
            val x = BigInteger(1, b.copyOfRange(1, 33)); val y = BigInteger(1, b.copyOfRange(33, 65))
            // El punto debe estar en la curva; si no, alguien podría sacar pedazos de la llave privada
            val p = (curva.curve.field as ECFieldFp).p
            if (x >= p || y >= p || y.multiply(y).mod(p) != x.pow(3).add(curva.curve.a.multiply(x)).add(curva.curve.b).mod(p)) throw IOException("llave inválida")
            return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), curva))
        }
    }
}

fun hex(b: ByteArray): String { val s = StringBuilder(b.size * 2); for (x in b) { s.append("0123456789abcdef"[(x.toInt() shr 4) and 15]); s.append("0123456789abcdef"[x.toInt() and 15]) }; return s.toString() }
fun bytes(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
fun sha(vararg p: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { p.forEach { update(it) }; digest() }
fun hmac(k: ByteArray, vararg p: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); p.forEach { update(it) }; doFinal() }
fun codigo(n: Int): String = ByteArray(n).also { Llave.azar.nextBytes(it) }.let(::hex)

class Alto(val porElOtro: Boolean) : IOException("cancelado")

/**
 * Conexión cifrada de punta a punta entre dos aparatos. Ver PROTOCOLO.md.
 * El que llama se compromete primero con un resumen de sus llaves: así nadie en medio
 * puede acomodar las suyas para que el código de 4 números salga igual en los dos lados.
 */
class Canal private constructor(
    val socket: Socket, private val entrada: InputStream, private val salida: OutputStream,
    kEnv: ByteArray, kRec: ByteArray, val llaveOtro: ByteArray, val pin: String,
) {
    val idOtro = Llave.idDe(llaveOtro)
    private val entra = DataInputStream(entrada)
    private val llaveEnv = SecretKeySpec(kEnv, "AES"); private val llaveRec = SecretKeySpec(kRec, "AES")
    private val cEnv = Cipher.getInstance("AES/GCM/NoPadding"); private val cRec = Cipher.getInstance("AES/GCM/NoPadding")
    private var nEnv = 0L; private var nRec = 0L
    private var bufEnv = ByteArray(BLOQUE + 64); private var bufRec = ByteArray(BLOQUE + 64)
    var claro = ByteArray(BLOQUE + 64); private set
    @Volatile var cerrado = false; private set
    /** Qué versión del idioma habla el otro. La 2 sabe pausar. */
    @Volatile var version = 1
    /** Por dónde va: "wifi", "directa" (la red que arma un Android) o "bluetooth". */
    @Volatile var via = if (socket is Tubo) "bluetooth" else "wifi"
    /** Por Bluetooth los bloques son chicos para que el avance y la pausa respondan. */
    val bloque = if (socket is Tubo) 8 * 1024 else BLOQUE

    private fun iv(n: Long) = GCMParameterSpec(128, ByteArray(12).also { for (i in 0..7) it[4 + i] = (n ushr (56 - 8 * i)).toByte() })

    /** [b] trae libre el lugar 0 (ahí va el tipo) y el contenido desde el 1. */
    @Synchronized fun mandar(tipo: Char, b: ByteArray, n: Int) {
        if (cerrado) throw IOException("cerrado")
        // Por Bluetooth, lo que se pueda apretar (texto, XML, JSON) viaja apretado y pesa mucho menos
        if (tipo == 'D' && version >= 5 && socket is Tubo && n >= 512) Aprieta.apretar(b, 1, n)?.let { z -> val x = ByteArray(z.size + 1); z.copyInto(x, 1); mandar('Z', x, z.size); return }
        b[0] = tipo.code.toByte(); val largo = n + 1 + 16
        if (bufEnv.size < largo + 4) bufEnv = ByteArray(largo + 4)
        cEnv.init(Cipher.ENCRYPT_MODE, llaveEnv, iv(nEnv++)); cEnv.doFinal(b, 0, n + 1, bufEnv, 4)
        bufEnv[0] = (largo ushr 24).toByte(); bufEnv[1] = (largo ushr 16).toByte(); bufEnv[2] = (largo ushr 8).toByte(); bufEnv[3] = largo.toByte()
        salida.write(bufEnv, 0, largo + 4); salida.flush()
    }

    fun json(vararg p: Pair<String, Any?>) { val b = Json.texto(mapOf(*p)).toByteArray(); val c = ByteArray(b.size + 1); b.copyInto(c, 1); mandar('J', c, b.size) }

    /** Lee un registro: deja el contenido en [claro] desde el lugar 1 y devuelve su tamaño; el tipo queda en claro[0]. */
    fun leer(): Int {
        val largo = entra.readInt()
        if (largo < 17 || largo > MAXIMO) throw IOException("registro inválido")
        if (bufRec.size < largo) bufRec = ByteArray(largo)
        if (claro.size < largo) claro = ByteArray(largo)
        entra.readFully(bufRec, 0, largo)
        cRec.init(Cipher.DECRYPT_MODE, llaveRec, iv(nRec++))
        val n = try { cRec.doFinal(bufRec, 0, largo, claro, 0) } catch (e: java.security.GeneralSecurityException) { throw IOException("registro alterado") }
        if (n > 0 && claro[0] == 'Z'.code.toByte()) {
            val s = Aprieta.soltar(claro, 1, n - 1, BLOQUE); if (claro.size < s.size + 1) claro = ByteArray(s.size + 1)
            claro[0] = 'D'.code.toByte(); s.copyInto(claro, 1); return s.size
        }
        return n - 1
    }
    val tipo get() = claro[0].toInt().toChar()

    /** ¿Ya llegó algo? Espera hasta [ms] sin consumirlo. Si el otro colgó, avisa con un error: preguntarle al socket cuánto hay no lo dice. */
    fun hay(ms: Int): Boolean {
        val v = socket.soTimeout; socket.soTimeout = ms
        try { entrada.mark(1); if (entrada.read() < 0) throw java.io.EOFException(); entrada.reset(); return true } catch (_: java.net.SocketTimeoutException) { return false } finally { try { socket.soTimeout = v } catch (_: IOException) {} }
    }

    fun leerJson(): Map<String, Any?> {
        val n = leer(); if (tipo != 'J') throw IOException("se esperaba un mensaje")
        val m = try { Json.objeto(String(claro, 1, n, Charsets.UTF_8)) } catch (e: IllegalArgumentException) { throw IOException("mensaje inválido") }
        if (m.s("t") == "alto") throw Alto(true)
        return m
    }

    fun cerrar() { cerrado = true; try { socket.close() } catch (_: IOException) {} }

    companion object {
        const val BLOQUE = 256 * 1024
        const val MAXIMO = 4 * 1024 * 1024
        val MAGIA = "ZAS1".toByteArray()

        fun cliente(s: Socket, yo: Llave): Canal {
            val e = s.getInputStream().buffered(128 * 1024); val o = s.getOutputStream()
            val ef = Llave.nueva(); val nonce = ByteArray(16).also { Llave.azar.nextBytes(it) }
            val commit = sha(ef.pub, yo.pub, nonce)
            o.write(MAGIA + commit); o.flush()
            val r = ByteArray(146); DataInputStream(e).readFully(r)
            o.write(ef.pub + yo.pub + nonce); o.flush()
            val eO = r.copyOfRange(0, 65); val sO = r.copyOfRange(65, 130)
            val h = sha(MAGIA, commit, r, ef.pub, yo.pub, nonce)
            return armar(s, e, o, h, ef.acordar(eO), yo.acordar(eO), ef.acordar(sO), sO, true)
        }

        /** Ya se leyeron los 4 bytes de [MAGIA]. */
        fun servidor(s: Socket, e: InputStream, yo: Llave): Canal {
            val o = s.getOutputStream(); val d = DataInputStream(e)
            val commit = ByteArray(32); d.readFully(commit)
            val ef = Llave.nueva(); val nonce = ByteArray(16).also { Llave.azar.nextBytes(it) }
            val r = ef.pub + yo.pub + nonce; o.write(r); o.flush()
            val c = ByteArray(146); d.readFully(c)
            if (!MessageDigest.isEqual(sha(c), commit)) throw IOException("el otro cambió sus llaves")
            val eO = c.copyOfRange(0, 65); val sO = c.copyOfRange(65, 130)
            val h = sha(MAGIA, commit, r, c)
            return armar(s, e, o, h, ef.acordar(eO), ef.acordar(sO), yo.acordar(eO), sO, false)
        }

        private fun armar(s: Socket, e: InputStream, o: OutputStream, h: ByteArray, ee: ByteArray, cliS: ByteArray, serS: ByteArray, otro: ByteArray, cliente: Boolean): Canal {
            val base = hmac(h, ee, cliS, serS); val uno = byteArrayOf(1)
            val ida = hmac(base, "zas c>s".toByteArray(), uno); val vuelta = hmac(base, "zas s>c".toByteArray(), uno)
            val p = hmac(base, "zas pin".toByteArray(), uno)
            val num = ((p[0].toLong() and 255) shl 24) or ((p[1].toLong() and 255) shl 16) or ((p[2].toLong() and 255) shl 8) or (p[3].toLong() and 255)
            return Canal(s, e, o, if (cliente) ida else vuelta, if (cliente) vuelta else ida, otro, (num % 10000).toString().padStart(4, '0'))
        }
    }
}
