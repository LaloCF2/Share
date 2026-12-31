package com.lalocf.zas.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lalocf.zas.*
import com.lalocf.zas.core.*

@Composable private fun Titulo(t: String, fin: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(t, Modifier.weight(1f), style = MaterialTheme.typography.displaySmall); fin() }

@Composable fun Historial(volver: () -> Unit) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; var filtro by remember { mutableIntStateOf(0) }; var abierto by remember { mutableStateOf<String?>(null) }; var borrar by remember { mutableStateOf(false) }
    Zas.nReserva; Zas.nCarpeta; val nk = Zas.carpeta.lista().size; val nh = Zas.reserva.lista().count { it.borra == 0 }
    val l = Zas.historial.filter { filtro == 0 || (filtro == 1) != it.envia }
    if (borrar) AlertDialog({ borrar = false }, { TextButton({ Zas.historial.clear(); Zas.guardarHistorial(); borrar = false }) { Text("Borrar") } }, dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } }, title = { Text("¿Borrar el historial?") }, text = { Text("Lo que recibiste se queda en tu teléfono.") })
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Titulo("Historial") { if (Zas.historial.isNotEmpty()) IconButton({ borrar = true }) { Icon(Icons.Rounded.DeleteSweep, "Borrar el historial") } } }
        item { Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Cajon(Modifier.weight(1f).fillMaxHeight(), Icons.Rounded.FolderShared, "Carpeta compartida", if (nk == 0) "En todos tus aparatos" else if (nk == 1) "1 archivo" else "$nk archivos") { Zas.dentro = Dentro.Carpeta }
            Cajon(Modifier.weight(1f).fillMaxHeight(), Icons.Rounded.Fingerprint, "Con huella", if (nh == 0) "Para lo delicado" else if (nh == 1) "1 cosa guardada" else "$nh cosas guardadas") { Zas.dentro = Dentro.Aparte } } }
        if (Zas.historial.isNotEmpty()) item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Todo", "Recibido", "Enviado").forEachIndexed { i, t -> FilterChip(filtro == i, { filtro = i }, { Text(t) }, shape = RoundedCornerShape(50)) } } }
        if (Zas.enlaces.isNotEmpty() && filtro != 1) item { Tarjeta { Text("Enlaces activos", Modifier.padding(start = 20.dp, top = 16.dp), style = MaterialTheme.typography.titleMedium)
            Zas.enlaces.forEachIndexed { i, e -> if (i > 0) Raya(); val h = (e.caduca - System.currentTimeMillis()) / 3_600_000; Renglon(Icons.Rounded.Link, e.nombre, if (h < 1) "Vence en menos de 1 hora" else if (h < 48) "Vence en $h horas" else "Vence en ${h / 24} días") { Zas.enlaceListo = e } } } }
        if (l.isEmpty()) item { Column(Modifier.fillMaxWidth().padding(top = 80.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Todavía no hay nada", style = MaterialTheme.typography.titleMedium); Text("Lo que mandes y recibas queda anotado aquí.", color = cs.onSurfaceVariant); TextButton(volver) { Text("Mandar algo") } } }
        items(l, { it.x + it.envia }) { r -> val k = r.x + r.envia; val ab = abierto == k
            Tarjeta(Modifier.animateItem().animateContentSize()) {
                Row(Modifier.clickable { if (r.items.size == 1 && !r.envia && r.listo) Acciones.abrir(c, r.items[0], r.lugares[0]) else abierto = if (ab) null else k }.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val i = r.items.firstOrNull(); Mini(r.lugares[0] ?: k, i?.c ?: "archivo", Modifier.size(56.dp).clip(RoundedCornerShape(18.dp))) { r.lugares[0]?.takeIf { !it.startsWith("aparte:") }?.let { Miniaturas.de(c, Acciones.uri(c, it), i?.c ?: "") } }
                    Column(Modifier.weight(1f)) { Text(if (i != null && r.items.size == 1 && i.c in setOf("texto", "enlace") || i != null && r.borra && r.items.size == 1) i.v ?: i.n else resumen(r.items), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text((if (r.envia) "A " else "De ") + r.con + ", " + hace(r.cuando), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        if (!r.listo) Text(when (r.estado) { Estado.RECHAZADO -> "No lo aceptó"; Estado.CANCELADO -> "Cancelado"; else -> "Se cortó" }, style = MaterialTheme.typography.bodyMedium, color = cs.error) }
                    IconButton({ abierto = if (ab) null else k }) { Icon(if (ab) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (ab) "Cerrar" else "Ver más") }
                }
                if (ab) { Raya(); for ((n, i) in r.items.withIndex().take(60)) Row(Modifier.fillMaxWidth().clickable(!r.envia || i.enOferta) { Acciones.abrir(c, i, r.lugares[n]) }.padding(horizontal = 20.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(iconoClase(i.c), null, Modifier.size(20.dp), tint = cs.primary); Text(i.v?.takeIf { i.c != "wifi" } ?: i.n, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis); if (i.s > 0) Text(peso(i.s), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                    if (r.items.size > 60) Text("y ${r.items.size - 60} más", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = cs.onSurfaceVariant)
                    r.lugares.entries.firstOrNull { Mods.comprimido(r.items[it.key].n) && Zas.mods[it.value] == true }?.let { (k, l) -> TextButton({ Acciones.aFunkVault(c, r.items[k], l) }, Modifier.padding(start = 10.dp)) { Text("Abrir en FunkVault") } }
                    FlowRow(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { if (r.envia && (r.id.length == 16 || r.id == "nimbo") && r.origen.isNotEmpty()) TextButton({ Zas.reenviar(r); volver() }) { Text("Mandar otra vez") };  if (r.listo && (r.lugares.isNotEmpty() || r.items.any { it.v != null })) TextButton({ Acciones.compartir(c, r) }) { Text("Compartir con otra app") }; TextButton({ Zas.historial.remove(r); Zas.guardarHistorial() }) { Text("Quitar de la lista") } } }
            } }
        item { Spacer(Modifier.height(16.dp)) }
    } }
}

@Composable fun PaginaAjustes() {
    val c = LocalContext.current; val a = Zas.ajustes; val cs = MaterialTheme.colorScheme; var nombre by remember { mutableStateOf<String?>(null) }; var nube by remember { mutableStateOf(false) }; if (nube) HojaAbierta(Hoja.Nube) { nube = false }
    nombre?.let { n -> AlertDialog({ nombre = null }, { TextButton({ a.nombre = n; Zas.refrescar(); nombre = null }) { Text("Guardar") } }, dismissButton = { TextButton({ nombre = null }) { Text("Cancelar") } }, title = { Text("Así te van a ver") }, text = { OutlinedTextField(n, { nombre = it.take(40) }, singleLine = true, shape = RoundedCornerShape(18.dp)) }) }
    @Composable fun grupo(t: String) = Text(t, Modifier.padding(start = 8.dp, top = 12.dp), style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Titulo("Ajustes")
        Tarjeta { Row(Modifier.clickable { nombre = a.nombre }.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(Zas.nodo.yo.id, Zas.tipo, -1f, false, false, Modifier.size(68.dp)); Column(Modifier.weight(1f)) { Text(a.nombre, style = MaterialTheme.typography.headlineSmall); Text("Toca para cambiar cómo te ven", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) } } }
        grupo("Recibir")
        Tarjeta {
            Interruptor("Recibir con la app cerrada", "Deja un aviso fijo pequeño. Gasta muy poca batería.", a.siempre) { a.siempre = it; if (!it) Servicio.apagar(c); Zas.refrescar() }; Raya()
            Interruptor("Fotos y videos a la galería", if (a.galeria) "Quedan en el álbum Zas" else "Quedan en Descargas, carpeta Zas", a.galeria) { a.galeria = it }; Raya()
            Interruptor("Juntar los teléfonos", "Pones uno junto al otro, con Zas abierta en los dos, y se abre el envío", a.juntar) { a.juntar = it }; Raya()
            Interruptor("Copiar textos y enlaces", "Al llegar quedan listos para pegar", a.copiar) { a.copiar = it }; Raya()
            Interruptor("Revisar los ZIP antes de recibirlos", "Si pesa más de 5 MB pregunta, aunque sea de confianza, para que veas qué trae", a.revisarZip) { a.revisarZip = it }; Raya()
            Interruptor("Fotos ligeras por Bluetooth", "Se mandan reducidas y llegan mucho antes. Por Wi-Fi van completas.", a.ligerasBt) { a.ligerasBt = it }
        }
        grupo("Con quien está lejos")
        Tarjeta {
            Interruptor("Mensajes a distancia", "Un texto para alguien que ya viste en persona viaja cifrado por un buzón gratis de internet (ntfy.sh) y le llega cuando agarre Wi-Fi o datos", a.lejos) { a.lejos = it; if (it) Lejos.revisar(true) }
        }
        grupo("Como Quick Share")
        Tarjeta { SiempreVisible() }
        grupo("Apariencia")
        Tarjeta {
            Column(Modifier.padding(20.dp)) { Text("Tema", style = MaterialTheme.typography.bodyLarge); Spacer(Modifier.height(10.dp)); SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { listOf("Automático", "Claro", "Oscuro").forEachIndexed { i, t -> SegmentedButton(a.tema == i, { a.tema = i }, SegmentedButtonDefaults.itemShape(i, 3), icon = {}) { Text(t, maxLines = 1) } } } }
            if (android.os.Build.VERSION.SDK_INT >= 31) { Raya(); Interruptor("Colores de mi fondo de pantalla", null, a.coloresSistema) { a.coloresSistema = it } }; Raya()
            Interruptor("Vibrar al mandar", null, a.vibrar) { a.vibrar = it }; Raya()
            Interruptor("Sonidos de Zas", "Al mandar y al recibir. Se callan si el teléfono está en silencio.", a.sonidos) { a.sonidos = it; if (it) Sonidos.envio() }
        }
        if (a.confianza.isNotEmpty()) { grupo("De confianza"); Tarjeta { a.confianza.entries.forEachIndexed { i, (id, n) -> if (i > 0) Raya(); Renglon(Icons.Rounded.VerifiedUser, n, "Se acepta solo lo que mande", sabor(id), { TextButton({ a.confiar(id, n, false) }) { Text("Quitar") } }) } } }
        if (a.bloqueados.isNotEmpty()) { grupo("Bloqueados"); Tarjeta { a.bloqueados.entries.forEachIndexed { i, (id, n) -> if (i > 0) Raya(); Renglon(Icons.Rounded.Block, n, null, cs.onSurfaceVariant, { TextButton({ a.bloquear(id, n, false) }) { Text("Permitir") } }) } } }
        grupo("Nimbo")
        Tarjeta { val n = Zas.nimbo; if (n == null) Renglon(Icons.Rounded.Cloud, "Conectar con Nimbo", "Para guardar en tu nube igual que se lo mandas a alguien") { nube = true } else Renglon(Icons.Rounded.Cloud, n.nombre, if ("nimbo" in Zas.equipos) "Conectada" else "Aparece cuando estén en el mismo Wi-Fi", fin = { TextButton({ Zas.ponerNimbo(null) }) { Text("Quitar") } })
            if (n != null) { Raya(); FilaRespaldo() } }
        grupo("Otro teléfono")
        Tarjeta { Renglon(Icons.Rounded.PhonelinkSetup, "Cambiar de teléfono", "Pasa fotos, contactos y carpetas de un jalón") { Zas.dentro = Dentro.Mudar(null) }; Raya(); Renglon(Icons.Rounded.InstallMobile, "Pasarle Zas a alguien", "Con un QR, directo de tu teléfono y sin internet") { Zas.darApp() } }
        grupo("Acerca de")
        Tarjeta { Renglon(Icons.Rounded.Lock, "Cifrado de punta a punta", "Lo de cerca no pasa por internet; solo los mensajes a distancia y los enlaces. En “Sin app” el navegador no puede cifrar: úsalo en un Wi-Fi de confianza."); Raya()
            Renglon(Icons.Rounded.Code, "Zas ${BuildConfig.VERSION_NAME}, de LaloCF", "Ver el código") { try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/LaloCF2/Share"))) } catch (_: Exception) {} } }
        Spacer(Modifier.height(16.dp))
    } }
}
