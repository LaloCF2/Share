package com.lalocf.zas

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/** Pide la huella, la cara o el PIN del teléfono. Zas nunca los ve: solo sabe si Android dijo que sí. */
object Huella {
    internal var espera: ((Boolean) -> Unit)? = null
    @Suppress("DEPRECATION") fun pedir(a: MainActivity, titulo: String, f: (Boolean) -> Unit) {
        val k = a.getSystemService(KeyguardManager::class.java)
        if (!k.isDeviceSecure) { Zas.decir("Primero ponle huella, PIN o patrón a tu teléfono en sus ajustes"); return f(false) }
        try {
            if (Build.VERSION.SDK_INT >= 29) BiometricPrompt.Builder(a).setTitle(titulo).apply { if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) else setDeviceCredentialAllowed(true) }.build()
                .authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult?) = f(true); override fun onAuthenticationError(c: Int, t: CharSequence?) = f(false) })
            else { espera = f; a.startActivityForResult(k.createConfirmDeviceCredentialIntent(titulo, null), 77) }
        } catch (_: Exception) { Zas.decir("No se pudo pedir la huella"); f(false) }
    }
}

/** Juntar dos teléfonos: la señal del otro sube de golpe hasta estar pegado. */
object Juntar {
    private val lejos = HashSet<String>(); private var ultimo = 0L
    fun mira(clave: String, s: Senal) {
        if (s.valor < -56f) lejos.add(clave)
        if (s.valor < CERCA || clave !in lejos || s.subida() < 9f || !puede()) return
        Zas.principal.post { if (puede()) Zas.equipos[clave]?.let { e -> lejos.remove(clave); abrir(e); Zas.avisarJunto(e) } }
    }
    private fun puede() = Zas.alFrente && Zas.ajustes.juntar && Zas.juntos == null && Zas.entrante == null && Zas.pedido == null && Zas.timbre == null && Zas.dentro == null && !Zas.web && !Zas.haySesion() && System.currentTimeMillis() - ultimo > 8000
    private fun abrir(e: Equipo) { ultimo = System.currentTimeMillis(); Zas.juntos = e; @Suppress("DEPRECATION") if (Zas.ajustes.vibrar) try { Zas.ctx.getSystemService(android.os.Vibrator::class.java).vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 28, 70, 45), -1)) } catch (_: Exception) {} }
    /** El otro ya notó que están juntos. Se le cree solo si aquí también se siente cerca. */
    fun avisan(id: String) = Zas.principal.post { val k = id.take(12); val s = Rastro.senales[k]; val e = Zas.equipos[k]; if (e != null && s != null && s.viva && s.valor > -60f && puede()) { lejos.remove(k); abrir(e) } }
    private const val CERCA = -45f
}
