package com.lalocf.zas

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.lalocf.zas.core.*
import com.lalocf.zas.ui.Raiz

class MainActivity : ComponentActivity() {
    var pagina by mutableIntStateOf(0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(); if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setContent { Raiz(this) }
        Zas.encender(); if (b == null) atender(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); atender(i) }
    // Android puede tardar en llamar a onStop: para saber si hay que avisar, cuenta quién está al frente
    override fun onResume() { super.onResume(); Zas.alFrente = true; Avisos.quitarOferta(this) }
    override fun onPause() { super.onPause(); Zas.alFrente = false; Zas.avisarPendiente() }
    override fun onStart() { super.onStart(); Zas.enPantalla(true) }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) Zas.enPantalla(false) }

    @Suppress("DEPRECATION") private fun atender(i: Intent?) {
        if (i?.getStringExtra("ir") == "historial") pagina = 1
        when (i?.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val u = if (i.action == Intent.ACTION_SEND) listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
                val t = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim(); pagina = 0
                Zas.fondo.execute { val l = u.filter { it.authority != "com.lalocf.zas.archivos" && it.scheme == "content" }.mapNotNull { Cosas.deUri(this, it) } + (if (u.isEmpty() && !t.isNullOrEmpty()) listOf(Cosas.textoLargo(this, t)) else emptyList())
                    Zas.principal.post { Zas.bandeja.clear(); Zas.bandeja.addAll(l); if (l.isEmpty()) Zas.aviso = "No se pudo leer lo que compartiste" } }
            }
            Intent.ACTION_VIEW -> i.data?.let { conectar(it) }
        }
    }

    companion object {
        /** Entiende el QR de Zas (http://ip:puerto/clave#id) y los enlaces zas://conectar?h=ip&p=puerto&i=id */
        fun conectar(u: Uri) {
            val ip: String; val p: Int; val id: String?
            if (u.scheme == "zas") { ip = u.getQueryParameter("h") ?: return; p = u.getQueryParameter("p")?.toIntOrNull() ?: return; id = u.getQueryParameter("i") }
            else { ip = u.host ?: return Zas.decir("Ese QR no es de Zas"); p = u.port; id = u.fragment }
            if (p !in 1..65535 || !Regex("[\\d.]{7,15}").matches(ip) || (id != null && !Regex("[0-9a-f]{16}").matches(id))) return Zas.decir("Ese QR no es de Zas")
            Zas.fondo.execute { try { val q = Zas.nodo.conocer(listOf(ip), p, id); Zas.vi(Equipo(q.id, q.nombre, q.tipo, listOf(ip), p, porQr = true)); Zas.decir("Listo, ya aparece ${q.nombre}") } catch (_: Exception) { Zas.decir("No se pudo conectar. Los dos tienen que estar en la misma red") } }
        }
    }
}
