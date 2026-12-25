package com.lalocf.zas.ui

import android.Manifest
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.lalocf.zas.*
import com.lalocf.zas.core.*

sealed class Hoja { data object Visible : Hoja(); data object Escanear : Hoja(); data class Elegir(val para: Equipo?) : Hoja(); data class Aparato(val e: Equipo) : Hoja(); data class Escribir(val para: Equipo?) : Hoja(); data class Wifi(val para: Equipo?) : Hoja(); data class Apps(val para: Equipo?) : Hoja() }

@Composable fun Base(cerrar: () -> Unit, c: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(cerrar, sheetState = rememberModalBottomSheetState(true), shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp), content = c)
}

/** Agrega a la bandeja, o manda directo si ya se había escogido a quién. */
private fun poner(l: List<Fuente>, para: Equipo?) { if (l.isEmpty()) Zas.decir("No se pudo leer") else Zas.principal.post { if (para != null) Zas.enviar(para, l) else Zas.bandeja.addAll(l); if (Zas.web) Zas.nodo.web.ofrece = Zas.bandeja.toList() } }

@Composable fun HojaAbierta(h: Hoja?, ir: (Hoja?) -> Unit) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme
    val escaner = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { MainActivity.conectar(Uri.parse(it)) } }
    when (h) {
        null -> {}
        is Hoja.Escanear -> LaunchedEffect(Unit) { ir(null); escaner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false).setPrompt("Apunta al QR que sale en “Sin app” del otro aparato")) }
        is Hoja.Elegir -> Base({ ir(null) }) { Text(if (h.para != null) "¿Qué le mandas a ${h.para.nombre}?" else "Agregar", Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.headlineSmall); Opciones(h.para, { ir(it) }) { ir(null) } }
        is Hoja.Visible -> Base({ ir(null) }) {
            Text("¿Quién te ve?", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.headlineSmall)
            for (v in Ven.entries) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable { Zas.ajustes.ven = v; Zas.refrescar(); ir(null) }.padding(vertical = 12.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(Zas.ajustes.ven == v, null); Spacer(Modifier.width(16.dp)); Column { Text(v.titulo, style = MaterialTheme.typography.titleMedium); Text(v.detalle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) } }
        }
        is Hoja.Aparato -> Base({ ir(null) }) {
            val e = Zas.equipos[h.e.clave] ?: h.e; val conf = e.id in Zas.ajustes.confianza
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(72.dp)); Column { Text(e.nombre, style = MaterialTheme.typography.headlineSmall); Text(listOf(when (e.tipo) { "iphone" -> "iPhone"; "ipad" -> "iPad"; "tablet" -> "Tablet"; "pc", "mac" -> "Computadora"; else -> "Android" }, if (e.porRed || e.porQr) "en el mismo Wi-Fi" else "cerca por Bluetooth").joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) } }
            Spacer(Modifier.height(14.dp)); Interruptor("De confianza", "Lo que mande se acepta solo, sin preguntarte", conf) { Zas.ajustes.confiar(e.id, e.nombre, it) }
            Renglon(null, "Bloquear", "Deja de aparecer y no puede mandarte nada") { Zas.ajustes.bloquear(e.id, e.nombre, true); Zas.equipos.remove(e.clave); ir(null) }
            Spacer(Modifier.height(8.dp)); Grande("Mandarle algo", Modifier.fillMaxWidth()) { ir(Hoja.Elegir(e)) }
        }
        is Hoja.Escribir -> Base({ ir(null) }) {
            var t by remember { mutableStateOf("") }; Text("Texto o enlace", Modifier.padding(bottom = 14.dp), style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth().heightIn(min = 130.dp), placeholder = { Text("Escribe o pega aquí") }, shape = RoundedCornerShape(22.dp))
            Spacer(Modifier.height(14.dp)); Grande(if (h.para != null) "Mandar" else "Agregar", Modifier.fillMaxWidth(), activo = t.isNotBlank()) { poner(listOf(Cosas.textoLargo(c, t)), h.para); ir(null) }
        }
        is Hoja.Wifi -> Base({ ir(null) }) {
            var s by remember { mutableStateOf("") }; var p by remember { mutableStateOf("") }; Text("Red Wi-Fi", style = MaterialTheme.typography.headlineSmall)
            Text("Android no deja que las apps lean tus contraseñas guardadas, así que hay que escribirla.", Modifier.padding(top = 4.dp, bottom = 14.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            OutlinedTextField(s, { s = it }, Modifier.fillMaxWidth(), label = { Text("Nombre de la red") }, singleLine = true, shape = RoundedCornerShape(18.dp)); Spacer(Modifier.height(8.dp))
            OutlinedTextField(p, { p = it }, Modifier.fillMaxWidth(), label = { Text("Contraseña") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password), shape = RoundedCornerShape(18.dp)); Spacer(Modifier.height(14.dp))
            Grande(if (h.para != null) "Mandar" else "Agregar", Modifier.fillMaxWidth(), activo = s.isNotBlank() && (p.isEmpty() || p.length >= 8)) { poner(listOf(Cosas.wifi(s.trim(), p)), h.para); ir(null) }
        }
        is Hoja.Apps -> ModalBottomSheet({ ir(null) }, sheetState = rememberModalBottomSheetState(true), shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp), containerColor = cs.surfaceContainerLow) {
            var l by remember { mutableStateOf<List<Cosas.AppInfo>?>(null) }; val e = remember { mutableStateListOf<Cosas.AppInfo>() }; var q by remember { mutableStateOf("") }
            LaunchedEffect(Unit) { Zas.fondo.execute { val x = Cosas.apps(c); Zas.principal.post { l = x } } }
            Column(Modifier.fillMaxHeight(.88f).padding(horizontal = 18.dp)) {
                Text("Apps", Modifier.padding(start = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Buscar") }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = CircleShape)
                LazyColumn(Modifier.weight(1f).padding(vertical = 8.dp)) { items(l?.filter { it.nombre.contains(q, true) } ?: emptyList(), { it.paquete }) { a -> val si = a in e
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).toggleable(si, role = Role.Checkbox) { if (si) e.remove(a) else e.add(a) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        var ic by remember(a.paquete) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                        LaunchedEffect(a.paquete) { Zas.fondo.execute { val b = try { val d = c.packageManager.getApplicationIcon(a.paquete); android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, 120, 120); d.draw(android.graphics.Canvas(it)) }.asImageBitmap() } catch (_: Exception) { null }; Zas.principal.post { ic = b } } }
                        Box(Modifier.size(46.dp)) { ic?.let { Image(it, null, Modifier.fillMaxSize()) } }
                        Column(Modifier.weight(1f)) { Text(a.nombre, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(peso(a.bytes), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }; Checkbox(si, null) } } }
                Grande(if (e.isEmpty()) "Elige una app" else if (h.para != null) "Mandar ${e.size}" else "Agregar ${e.size}", Modifier.fillMaxWidth().padding(bottom = 14.dp).navigationBarsPadding(), activo = e.isNotEmpty()) { val s = e.toList(); ir(null); if (s.any { it.rutas.size > 1 }) Zas.decir("Preparando…"); Zas.fondo.execute { poner(s.mapNotNull { try { Cosas.app(c, it) } catch (_: Exception) { null } }, h.para) } }
            }
        }
    }
}

/** Todo lo que se puede mandar. */
@Composable fun Opciones(para: Equipo?, ir: (Hoja) -> Unit, cerrar: () -> Unit) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme
    fun uris(l: List<Uri>) { if (l.isEmpty()) return; cerrar(); Zas.fondo.execute { poner(l.mapNotNull { Cosas.deUri(c, it) }, para) } }
    val fotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris(it) }
    val archivos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris(it) }
    val carpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) { cerrar(); Zas.fondo.execute { val l = Cosas.carpeta(c, u); if (l.isEmpty()) Zas.decir("Esa carpeta está vacía") else poner(l, para) } } }
    val contacto = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { u -> if (u != null) { cerrar(); Zas.fondo.execute { poner(listOfNotNull(Cosas.contacto(c, u)), para) } } }
    val pContacto = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) contacto.launch(null) else Zas.decir("Hace falta el permiso de contactos para poder mandar uno") }
    val pLugar = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) { cerrar(); lugar(c, para) } else Zas.decir("Hace falta el permiso de ubicación para mandar dónde estás") }
    val l = listOf<Triple<String, ImageVector, () -> Unit>>(
        Triple("Fotos", Icons.Rounded.Image) { fotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        Triple("Archivos", Icons.Rounded.Description) { archivos.launch(arrayOf("*/*")) },
        Triple("Texto", Icons.Rounded.Notes) { ir(Hoja.Escribir(para)) },
        Triple("Contacto", Icons.Rounded.Person) { if (tiene(c, Manifest.permission.READ_CONTACTS)) contacto.launch(null) else pContacto.launch(Manifest.permission.READ_CONTACTS) },
        Triple("Copiado", Icons.Rounded.ContentPaste) { val d = c.getSystemService(ClipboardManager::class.java).primaryClip; val i = if ((d?.itemCount ?: 0) > 0) d!!.getItemAt(0) else null; val u = i?.uri; val t = i?.coerceToText(c)?.toString()
            if (u != null) uris(listOf(u)) else if (t.isNullOrBlank()) Zas.decir("No hay nada copiado") else { cerrar(); poner(listOf(Cosas.textoLargo(c, t)), para) } },
        Triple("App", Icons.Rounded.Android) { ir(Hoja.Apps(para)) },
        Triple("Carpeta", Icons.Rounded.Folder) { carpeta.launch(null) },
        Triple("Ubicación", Icons.Rounded.Place) { if (tiene(c, Manifest.permission.ACCESS_FINE_LOCATION)) { cerrar(); lugar(c, para) } else pLugar.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
        Triple("Wi-Fi", Icons.Rounded.Wifi) { ir(Hoja.Wifi(para)) },
    ) + if (para == null && Zas.bandeja.isEmpty()) listOf<Triple<String, ImageVector, () -> Unit>>(Triple("Sin app", Icons.Rounded.QrCode2) { Zas.abrirWeb() }) else emptyList()
    for (fila in l.chunked(5)) Row(Modifier.fillMaxWidth()) { for ((t, i, f) in fila) Column(Modifier.weight(1f).hundir(RoundedCornerShape(20.dp), tocar = f).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(i, null, Modifier.size(28.dp), tint = cs.primary); Text(t, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }; repeat(5 - fila.size) { Spacer(Modifier.weight(1f)) } }
}

@android.annotation.SuppressLint("MissingPermission") private fun lugar(c: android.content.Context, para: Equipo?) {
    val m = c.getSystemService(android.location.LocationManager::class.java); if (!androidx.core.location.LocationManagerCompat.isLocationEnabled(m)) return Zas.decir("Enciende la ubicación del teléfono")
    Zas.decir("Buscando dónde estás…"); val p = listOf("fused", "gps", "network").filter { try { m.isProviderEnabled(it) } catch (_: Exception) { false } }
    val pr = p.firstOrNull() ?: return Zas.decir("No se pudo saber dónde estás")
    try { androidx.core.location.LocationManagerCompat.getCurrentLocation(m, pr, null as android.os.CancellationSignal?, c.mainExecutorCompat()) { l -> val x = l ?: p.firstNotNullOfOrNull { try { m.getLastKnownLocation(it) } catch (_: Exception) { null } }; if (x == null) Zas.decir("No se pudo saber dónde estás") else poner(listOf(Cosas.lugar(x.latitude, x.longitude)), para) } } catch (_: Exception) { Zas.decir("No se pudo saber dónde estás") }
}
private fun android.content.Context.mainExecutorCompat() = androidx.core.content.ContextCompat.getMainExecutor(this)

@Composable fun HojaOferta(e: Entrante) {
    val t = e.traspaso; val cs = MaterialTheme.colorScheme; var siempre by remember(e) { mutableStateOf(false) }; val img = remember(e) { Miniaturas.deTexto(t.mini)?.asImageBitmap() }
    fun di(s: Boolean) { if (s && siempre) Zas.ajustes.confiar(t.con.id, t.con.nombre, true); e.responder(s) }
    Base({ di(false) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(t.con.id, t.con.tipo, -1f, false, false, Modifier.size(64.dp)); Text("${t.con.nombre} quiere mandarte algo", style = MaterialTheme.typography.headlineSmall) }
        Spacer(Modifier.height(18.dp))
        if (img != null) Image(img, null, Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(RoundedCornerShape(26.dp)), contentScale = ContentScale.Crop)
        else t.items.firstOrNull { it.c == "texto" || it.c == "enlace" }?.let { Text(it.v ?: "", Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(18.dp), maxLines = 6, overflow = TextOverflow.Ellipsis) }
        Text(resumen(t.items) + (if (t.total > 0) ", ${peso(t.total)}" else ""), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium)
        Text("Código ${t.pin}. Debe ser igual en el otro aparato.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Row(Modifier.padding(vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).toggleable(siempre, role = Role.Checkbox) { siempre = it }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(siempre, null, Modifier.padding(horizontal = 6.dp)); Text("Aceptar siempre lo que mande ${t.con.nombre}", Modifier.padding(start = 8.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Rechazar", Modifier.weight(1f), suave = true) { di(false) }; Grande("Aceptar", Modifier.weight(1f)) { di(true) } }
    }
}
@Composable fun HojaPedido(p: Pedido) = Base({ p.responder(false) }) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(p.id, "", -1f, false, false, Modifier.size(64.dp)); Text("${p.nombre} quiere mandarte algo", style = MaterialTheme.typography.headlineSmall) }
    Text(p.que + (if (p.bytes > 0) ", ${peso(p.bytes)}" else ""), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
    Text("No comparten Wi-Fi, así que se conectan directo entre los dos. Puede que Android te pida confirmar.", Modifier.padding(top = 4.dp, bottom = 20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Rechazar", Modifier.weight(1f), suave = true) { p.responder(false) }; Grande("Aceptar", Modifier.weight(1f)) { p.responder(true) } }
}

@Composable fun HojaWeb() {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val red = Zas.redPropia; val ip = red?.ip ?: Zas.misIps.firstOrNull(); var arma by remember { mutableStateOf(false) }
    val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val n = Zas.bandeja.size
    Base({ Zas.cerrarWeb() }) {
        Text("Sin app", style = MaterialTheme.typography.headlineSmall)
        Text(if (n > 0) "El otro escanea y descarga ${resumen(Zas.bandeja.map { it.item })}. También puede mandarte cosas." else "El otro escanea y te manda lo que quiera desde su navegador.", Modifier.padding(top = 4.dp, bottom = 16.dp), color = cs.onSurfaceVariant)
        if (red != null) { Text("1. Que entre a esta red", style = MaterialTheme.typography.titleMedium); Text("Red ${red.ssid}\nContraseña ${red.clave}", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            Qr("WIFI:T:WPA;S:${red.ssid};P:${red.clave};;", Modifier.widthIn(max = 230.dp).align(Alignment.CenterHorizontally), "QR para entrar a la red"); Text("2. Que abra esta página", Modifier.padding(top = 22.dp, bottom = 10.dp), style = MaterialTheme.typography.titleMedium) }
        if (ip != null) { val u = Zas.nodo.web.enlace(ip); Qr(u, Modifier.widthIn(max = if (red != null) 230.dp else 280.dp).align(Alignment.CenterHorizontally), "QR de la página"); Text(u.substringBefore('#'), Modifier.align(Alignment.CenterHorizontally).padding(12.dp).clickable { Acciones.copiar(c, u.substringBefore('#')) }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (red == null) Text("Los dos deben estar en el mismo Wi-Fi.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
        else Text("Ahora mismo no estás en ningún Wi-Fi. Crea una red directa y el otro entra a ella.", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        if (red == null) Grande(if (arma) "Creando la red…" else "No compartimos Wi-Fi", Modifier.fillMaxWidth(), suave = ip != null, activo = !arma) {
            if (!tiene(c, *permisosCerca())) permisos.launch(permisosCerca()) else { arma = true; Zas.fondo.execute { val r = try { Puente.crear(c) } catch (e: Exception) { Zas.decir(e.message ?: "No se pudo crear la red"); null }; Zas.principal.post { arma = false; if (Zas.web) Zas.redPropia = r } } } }
        Spacer(Modifier.height(10.dp)); Grande("Cerrar", Modifier.fillMaxWidth()) { Zas.cerrarWeb() }
        Text("Al cerrar, la página deja de funcionar.", Modifier.fillMaxWidth().padding(top = 10.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
}

@Composable fun Bienvenida(seguir: () -> Unit) = Base({}) {
    var n by remember { mutableStateOf(Zas.ajustes.nombre) }
    Text("Pasa lo que sea, a quien esté cerca", style = MaterialTheme.typography.headlineSmall)
    Text("Entre Android y iPhone, con Wi-Fi o sin él. Todo va cifrado de un aparato al otro, sin pasar por internet.", Modifier.padding(top = 6.dp, bottom = 18.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(n, { n = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Así te van a ver") }, singleLine = true, shape = RoundedCornerShape(18.dp))
    Text("Ahora Android te va a pedir permiso para encontrar aparatos cercanos y para avisarte cuando te manden algo.", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Grande("Empezar", Modifier.fillMaxWidth()) { Zas.ajustes.nombre = n; seguir() }
}
