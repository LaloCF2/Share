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

sealed class Hoja { data object Visible : Hoja(); data object Enlazar : Hoja(); data object Album : Hoja(); data object Nube : Hoja(); data object Escanear : Hoja(); data class Elegir(val para: Equipo?) : Hoja(); data class Aparato(val e: Equipo) : Hoja(); data object Aparatos : Hoja(); data class Ubicar(val e: Equipo) : Hoja(); data class Escribir(val para: Equipo?) : Hoja(); data class Wifi(val para: Equipo?) : Hoja(); data class Apps(val para: Equipo?) : Hoja(); data object Borra : Hoja() }

fun tiempo(s: Int) = when { s < 60 -> "$s segundos"; s < 3600 -> (s / 60).let { if (it == 1) "1 minuto" else "$it minutos" }; s < 86400 -> (s / 3600).let { if (it == 1) "1 hora" else "$it horas" }; else -> (s / 86400).let { if (it == 1) "1 día" else "$it días" } }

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
        is Hoja.Elegir -> Base({ ir(null) }) { Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (h.para != null) "¿Qué le mandas a ${h.para.nombre}?" else "Agregar", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall); if (h.para != null && h.para.tipo != "nube") IconButton({ ir(Hoja.Ubicar(h.para)) }) { Icon(Icons.Rounded.NearMe, "Ubicar a ${h.para.nombre}") } }; Opciones(h.para, { ir(it) }) { ir(null) } }
        is Hoja.Borra -> Base({ ir(null) }) {
            Text("Que se borre solo", style = MaterialTheme.typography.headlineSmall)
            Text("Se ve dentro de Zas, no cae en la galería y se borra al acabarse el tiempo. En Android no deja tomar captura; en iPhone eso no se puede impedir, y nadie evita que le tomen foto a la pantalla con otro teléfono.", Modifier.padding(top = 4.dp, bottom = 12.dp), color = cs.onSurfaceVariant)
            for ((s, t) in listOf(0 to "No, que se quede", 10 to "Se ve 10 segundos", 60 to "Se ve 1 minuto", 3600 to "Se ve 1 hora", 86400 to "Se ve 1 día")) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable { Zas.borra = s; ir(null) }.padding(vertical = 14.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(Zas.borra == s, null); Text(t, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleMedium) }
        }
        is Hoja.Album -> Base({ ir(null) }) {
            var n by remember { mutableStateOf("") }; Text("Álbum entre varios", style = MaterialTheme.typography.headlineSmall)
            Text("Todos escanean un QR, suben sus fotos y se llevan las de los demás. No necesitan la app; lo que suban se guarda también en tu teléfono.", Modifier.padding(top = 4.dp, bottom = 14.dp), color = cs.onSurfaceVariant)
            OutlinedTextField(n, { n = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Nombre del álbum") }, placeholder = { Text("Cumple de Ana") }, singleLine = true, shape = RoundedCornerShape(18.dp)); Spacer(Modifier.height(14.dp))
            if (Zas.bandeja.isNotEmpty()) Text("Empieza con lo que ya elegiste: ${resumen(Zas.bandeja.map { it.item })}.", Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            Grande("Abrir el álbum", Modifier.fillMaxWidth()) { ir(null); Zas.abrirAlbum(n) }
        }
        is Hoja.Enlazar -> Base({ ir(null) }) {
            var dias by remember { mutableIntStateOf(3) }; var clave by remember { mutableStateOf("") }; var tope by remember { mutableIntStateOf(0) }
            val l = Zas.bandeja.filter { !it.item.enOferta }; val no = Zas.nube.rechazados(l.map { it.item }); val gordo = l.any { it.item.s >= 5_000_000_000 }
            Text("Enlace para alguien lejos", style = MaterialTheme.typography.headlineSmall)
            Text("Se sube a storage.to, un servicio gratis, y se borra solo al vencer. No va cifrado de punta a punta: para algo privado, ponle contraseña.", Modifier.padding(top = 4.dp, bottom = 18.dp), color = cs.onSurfaceVariant)
            Text("Se vence en", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (d in 1..7) if (!gordo || d <= 3) FilterChip(dias == d, { dias = d }, { Text(if (d == 1) "1 día" else "$d días", Modifier.padding(vertical = 8.dp)) }, shape = CircleShape) }
            Text("Descargas", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (d in listOf(0, 1, 5, 20, 100)) FilterChip(tope == d, { tope = d }, { Text(if (d == 0) "Sin límite" else if (d == 1) "Solo 1" else "Hasta $d", Modifier.padding(vertical = 8.dp)) }, shape = CircleShape) }
            OutlinedTextField(clave, { clave = it.take(60) }, Modifier.fillMaxWidth().padding(vertical = 8.dp), label = { Text("Contraseña (opcional)") }, supportingText = if (clave.length in 1..3) {{ Text("Mínimo 4 letras o números") }} else null, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password), shape = RoundedCornerShape(18.dp))
            if (gordo) Text("Un archivo de más de 5 GB dura 3 días como máximo.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            if (no.isNotEmpty()) Text("storage.to no acepta apps ni programas (${no.first().n.substringAfterLast('/')}). Quítalo para poder crear el enlace.", Modifier.padding(vertical = 8.dp), color = cs.error)
            if (l.isEmpty()) Text("Agrega al menos un archivo o una foto. Un texto lo puedes mandar directo por mensaje.", Modifier.padding(vertical = 8.dp), color = cs.error)
            Spacer(Modifier.height(8.dp)); Grande("Crear enlace", Modifier.fillMaxWidth(), activo = l.isNotEmpty() && no.isEmpty() && clave.length !in 1..3) { Zas.crearEnlace(l, Enlaces.Limite(if (gordo) minOf(dias, 3) else dias, clave.ifEmpty { null }, tope.takeIf { it > 0 })); ir(null) }
        }
        is Hoja.Nube -> Base({ ir(null) }) {
            var l by remember { mutableStateOf<List<Nimbo>?>(null) }; var cual by remember { mutableStateOf<Nimbo?>(null) }; var clave by remember { mutableStateOf("") }; var mal by remember { mutableStateOf<String?>(null) }; var va by remember { mutableStateOf(false) }
            fun busca() { l = null; Zas.fondo.execute { val x = Nimbo.buscar(2500); Zas.principal.post { l = x; cual = x.firstOrNull() } } }; LaunchedEffect(Unit) { busca() }
            Text("Conectar con Nimbo", style = MaterialTheme.typography.headlineSmall); val x = l
            Text(if (x == null) "Buscando tu nube en este Wi-Fi…" else if (x.isEmpty()) "No se encontró. Abre Nimbo en el aparato que hace de servidor y conéctate a su mismo Wi-Fi." else "Tu nube va a aparecer junto a los demás aparatos. Lo que le mandes queda en Mi nube, carpeta Zas.", Modifier.padding(top = 4.dp, bottom = 14.dp), color = cs.onSurfaceVariant)
            if (x == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else if (x.isEmpty()) Grande("Buscar otra vez", Modifier.fillMaxWidth(), suave = true) { busca() } else {
                if (x.size > 1) for (n in x) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { cual = n }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(cual == n, null); Text(n.nombre, Modifier.padding(start = 12.dp)) } else Text(x[0].nombre, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(clave, { clave = it; mal = null }, Modifier.fillMaxWidth().padding(vertical = 12.dp), label = { Text("Contraseña de Nimbo") }, isError = mal != null, supportingText = mal?.let { m -> { Text(m) } }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password), shape = RoundedCornerShape(18.dp))
                Grande(if (va) "Entrando…" else "Conectar", Modifier.fillMaxWidth(), activo = clave.isNotEmpty() && !va) { va = true; Zas.fondo.execute { val r = try { cual!!.entrar(clave, Zas.ajustes.nombre) } catch (e: Exception) { Zas.principal.post { mal = e.message ?: "No se pudo entrar"; va = false }; null }; if (r != null) Zas.principal.post { Zas.ponerNimbo(r); Zas.aviso = "Listo, ${r.nombre} ya aparece en Zas"; ir(null) } } }
            }
        }
        is Hoja.Visible -> Base({ ir(null) }) {
            Text("¿Quién te ve?", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.headlineSmall)
            for (v in Ven.entries) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable { Zas.ajustes.ven = v; Zas.refrescar(); ir(null) }.padding(vertical = 12.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(Zas.ajustes.ven == v, null); Spacer(Modifier.width(16.dp)); Column { Text(v.titulo, style = MaterialTheme.typography.titleMedium); Text(v.detalle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) } }
        }
        is Hoja.Aparatos -> HojaAparatos(ir)
        is Hoja.Ubicar -> HojaUbicar(h.e, ir)
        is Hoja.Aparato -> Base({ ir(null) }) {
            val e = Zas.equipos[h.e.clave] ?: h.e; val conf = e.id in Zas.ajustes.confianza
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(72.dp)); Column { Text(e.nombre, style = MaterialTheme.typography.headlineSmall); Text(listOf(when (e.tipo) { "iphone" -> "iPhone"; "ipad" -> "iPad"; "tablet" -> "Tablet"; "pc", "mac" -> "Computadora"; else -> "Android" }, if (e.porRed || e.porQr) "en el mismo Wi-Fi" else "cerca por Bluetooth").joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) } }
            Spacer(Modifier.height(14.dp)); Interruptor("De confianza", "Lo que mande se acepta solo, sin preguntarte", conf) { Zas.ajustes.confiar(e.id, e.nombre, it) }
            if (e.id.length == 16) Renglon(null, "Platicar", "Mensajes y notas de voz, sin internet") { Platicas.con(e.id, e.nombre, e.tipo); Zas.dentro = Dentro.Charla(e.id); ir(null) }
            if (e.id.length == 16 && e.tipo != "nube") {
                Renglon(null, "Walkie-talkie", "Aprieta y habla, de dos o de varios") { ir(null); SalaZas.invitar(e) }
                Renglon(null, "Ver su cámara", "Si acepta, ves lo que apunta y tomas la foto desde aquí") { ir(null); CamaraZas.pedir(e) }
            }
            if (conf && e.tipo != "nube") Interruptor("Compartir mi carpeta", "Lo que metas en ella aparece también en ${e.nombre}", e.id in Zas.ajustes.carpetaCon) { Zas.compartirCarpeta(e.id, it) }
            Renglon(null, "Pasarle todo", "Fotos, contactos y carpetas, si es tu teléfono nuevo") { Zas.dentro = Dentro.Mudar(e); ir(null) }
            Renglon(null, "Ubicar", "Qué tan cerca está, hacerlo sonar y dónde lo viste") { ir(Hoja.Ubicar(e)) }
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

/** Todo lo que se puede mandar. Con [a], lo escogido va a otro lado: una plática, la carpeta o la bandeja con huella. */
@Composable fun Opciones(para: Equipo?, ir: (Hoja) -> Unit, a: ((List<Fuente>) -> Unit)? = null, cerrar: () -> Unit) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme
    fun pon(l: List<Fuente>) { if (a == null) poner(l, para) else if (l.isEmpty()) Zas.decir("No se pudo leer") else Zas.principal.post { a(l) } }
    fun uris(l: List<Uri>) { if (l.isEmpty()) return; cerrar(); Zas.fondo.execute { pon(l.mapNotNull { Cosas.deUri(c, it) }) } }
    val fotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris(it) }
    val archivos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris(it) }
    val carpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) { cerrar(); Zas.fondo.execute { val l = Cosas.carpeta(c, u); if (l.isEmpty()) Zas.decir("Esa carpeta está vacía") else pon(l) } } }
    val contacto = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { u -> if (u != null) { cerrar(); Zas.fondo.execute { pon(listOfNotNull(Cosas.contacto(c, u))) } } }
    val pContacto = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) contacto.launch(null) else Zas.decir("Hace falta el permiso de contactos para poder mandar uno") }
    val escanear = escanerPdf { f -> cerrar(); pon(listOf(f)) }
    val pLugar = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) { cerrar(); lugar(c, ::pon) } else Zas.decir("Hace falta el permiso de ubicación para mandar dónde estás") }
    val l = listOf<Triple<String, ImageVector, () -> Unit>>(
        Triple("Fotos", Icons.Rounded.Image) { fotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        Triple("Archivos", Icons.Rounded.Description) { archivos.launch(arrayOf("*/*")) },
        Triple("Texto", Icons.Rounded.Notes) { ir(Hoja.Escribir(para)) },
        Triple("Contacto", Icons.Rounded.Person) { if (tiene(c, Manifest.permission.READ_CONTACTS)) contacto.launch(null) else pContacto.launch(Manifest.permission.READ_CONTACTS) },
        Triple("Copiado", Icons.Rounded.ContentPaste) { val d = c.getSystemService(ClipboardManager::class.java).primaryClip; val i = if ((d?.itemCount ?: 0) > 0) d!!.getItemAt(0) else null; val u = i?.uri; val t = i?.coerceToText(c)?.toString()
            if (u != null) uris(listOf(u)) else if (t.isNullOrBlank()) Zas.decir("No hay nada copiado") else { cerrar(); pon(listOf(Cosas.textoLargo(c, t))) } },
        Triple("App", Icons.Rounded.Android) { ir(Hoja.Apps(para)) },
        Triple("Carpeta", Icons.Rounded.Folder) { carpeta.launch(null) },
        Triple("Ubicación", Icons.Rounded.Place) { if (tiene(c, Manifest.permission.ACCESS_FINE_LOCATION)) { cerrar(); lugar(c, ::pon) } else pLugar.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
        Triple("Wi-Fi", Icons.Rounded.Wifi) { ir(Hoja.Wifi(para)) },
        Triple("Escanear", Icons.Rounded.DocumentScanner) { escanear() },
    ).filter { a == null || it.first !in setOf("Texto", "App", "Wi-Fi") } + listOfNotNull<Triple<String, ImageVector, () -> Unit>>(
        if (para == null && a == null) Triple("Álbum", Icons.Rounded.PhotoLibrary) { ir(Hoja.Album) } else null,
        if (para == null && a == null && Zas.bandeja.isEmpty()) Triple("Sin app", Icons.Rounded.QrCode2) { Zas.abrirWeb() } else null)
    LoUltimo({ f -> cerrar(); pon(listOf(f)) }, { u -> uris(listOf(u)) })
    for (fila in l.chunked(4)) Row(Modifier.fillMaxWidth()) { for ((t, i, f) in fila) Column(Modifier.weight(1f).hundir(RoundedCornerShape(20.dp), tocar = f).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(i, null, Modifier.size(28.dp), tint = cs.primary); Text(t, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }; repeat(4 - fila.size) { Spacer(Modifier.weight(1f)) } }
}

@android.annotation.SuppressLint("MissingPermission") private fun lugar(c: android.content.Context, pon: (List<Fuente>) -> Unit) {
    val m = c.getSystemService(android.location.LocationManager::class.java); if (!androidx.core.location.LocationManagerCompat.isLocationEnabled(m)) return Zas.decir("Enciende la ubicación del teléfono")
    Zas.decir("Buscando dónde estás…"); val p = listOf("fused", "gps", "network").filter { try { m.isProviderEnabled(it) } catch (_: Exception) { false } }
    val pr = p.firstOrNull() ?: return Zas.decir("No se pudo saber dónde estás")
    try { androidx.core.location.LocationManagerCompat.getCurrentLocation(m, pr, null as android.os.CancellationSignal?, c.mainExecutorCompat()) { l -> val x = l ?: p.firstNotNullOfOrNull { try { m.getLastKnownLocation(it) } catch (_: Exception) { null } }; if (x == null) Zas.decir("No se pudo saber dónde estás") else pon(listOf(Cosas.lugar(x.latitude, x.longitude))) } } catch (_: Exception) { Zas.decir("No se pudo saber dónde estás") }
}
private fun android.content.Context.mainExecutorCompat() = androidx.core.content.ContextCompat.getMainExecutor(this)

@Composable fun HojaOferta(e: Entrante) {
    val t = e.traspaso; val cs = MaterialTheme.colorScheme; var siempre by remember(e) { mutableStateOf(false) }; val img = remember(e) { Miniaturas.deTexto(t.mini)?.asImageBitmap() }
    var aparte by remember(e) { mutableStateOf(false) }; var no by remember(e) { mutableStateOf(emptySet<Int>()) }; var ver by remember(e) { mutableStateOf(false) }; val b = t.modo.borra
    var recortes by remember(e) { mutableStateOf(mapOf<Int, Set<Int>>()) }; var zip by remember(e) { mutableStateOf<Int?>(null) }
    fun di(s: Boolean) { if (s && siempre) Zas.ajustes.confiar(t.con.id, t.con.nombre, true); Zas.fondo.execute { e.responder(s, no, aparte, recortes) } }
    zip?.let { i -> VerZip(e, i, recortes[i]) { x -> recortes = if (x == null) recortes - i else recortes + (i to x); zip = null } }
    if (ver) VerAntes(e, no, { no = it }) { ver = false }
    val quedan = t.items.indices.filter { it !in no }.map { t.items[it] }
    Base({ di(false) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(t.con.id, t.con.tipo, -1f, false, false, Modifier.size(64.dp)); Text(if (t.modo.mudanza != null) "${t.con.nombre} quiere pasarte todo lo suyo" else "${t.con.nombre} quiere mandarte algo", style = MaterialTheme.typography.headlineSmall) }
        Spacer(Modifier.height(18.dp))
        if (b > 0) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { Icon(Icons.Rounded.Timer, null, tint = cs.primary); Text("Se va a poder ver ${tiempo(b)} y luego se borra. No cae en tu galería.") }
        else if (img != null) Image(img, null, Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(RoundedCornerShape(26.dp)).clickable(e.puedeVer) { ver = true }, contentScale = ContentScale.Crop)
        else t.items.firstOrNull { it.c == "texto" || it.c == "enlace" }?.let { Text(it.v ?: "", Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(18.dp), maxLines = 6, overflow = TextOverflow.Ellipsis) }
        Text(if (t.modo.mudanza != null) "Va por partes. Esta trae ${resumen(t.items)}, y las demás entran sin preguntarte." else if (quedan.isEmpty()) "No elegiste nada" else resumen(quedan) + quedan.sumOf { it.s }.let { if (it > 0) ", ${peso(it)}" else "" }, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium)
        Text("Código ${t.pin}. Debe ser igual en el otro aparato.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        if (e.puedeVer && t.modo.mudanza == null) Grande(if (t.items.size > 1) "Ver y elegir cuáles" else "Ver en grande", Modifier.fillMaxWidth().padding(top = 12.dp), suave = true) { ver = true }
        for (i in t.items.indices.filter { it !in no && e.esZip(it) }.take(3)) Grande(if (recortes[i] != null) "Vas a bajar una parte. Cambiar" else "Ver qué trae" + if (t.items.size > 1) " ${t.items[i].n.substringAfterLast('/').take(22)}" else " el ZIP", Modifier.fillMaxWidth().padding(top = 12.dp), suave = true) { zip = i }
        if (b == 0 && t.modo.mudanza == null && !t.modo.chat) Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).toggleable(aparte, role = Role.Checkbox) { aparte = it }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(aparte, null, Modifier.padding(horizontal = 6.dp)); Text("Guardar en la bandeja con huella", Modifier.padding(start = 8.dp)) }
        Row(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).toggleable(siempre, role = Role.Checkbox) { siempre = it }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(siempre, null, Modifier.padding(horizontal = 6.dp)); Text("Aceptar siempre lo que mande ${t.con.nombre}", Modifier.padding(start = 8.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Rechazar", Modifier.weight(1f), suave = true) { di(false) }; Grande(if (no.isEmpty()) "Aceptar" else "Aceptar ${quedan.size}", Modifier.weight(1f), activo = quedan.isNotEmpty()) { di(true) } }
    }
}
@Composable fun HojaPedido(p: Pedido) = Base({ p.responder(false) }) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(p.id, "", -1f, false, false, Modifier.size(64.dp)); Text("${p.nombre} quiere mandarte algo", style = MaterialTheme.typography.headlineSmall) }
    Text(p.que + (if (p.bytes > 0) ", ${peso(p.bytes)}" else ""), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
    Text("No comparten Wi-Fi, así que se conectan directo entre los dos. Puede que Android te pida confirmar.", Modifier.padding(top = 4.dp, bottom = 20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Rechazar", Modifier.weight(1f), suave = true) { p.responder(false) }; Grande("Aceptar", Modifier.weight(1f)) { p.responder(true) } }
}

@Composable fun HojaEnlace(e: Enlace) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val f = java.text.SimpleDateFormat("EEEE d 'de' MMMM", java.util.Locale("es")).format(java.util.Date(e.caduca))
    Base({ Zas.enlaceListo = null }) {
        Text("Tu enlace está listo", style = MaterialTheme.typography.headlineSmall); Text("${e.nombre}, ${peso(e.bytes)}. Funciona hasta el $f${if (e.clave) " y pide la contraseña" else ""}.", Modifier.padding(top = 4.dp, bottom = 16.dp), color = cs.onSurfaceVariant)
        Qr(e.url, Modifier.widthIn(max = 250.dp).align(Alignment.CenterHorizontally), "QR del enlace"); Text(e.url.removePrefix("https://"), Modifier.align(Alignment.CenterHorizontally).padding(14.dp), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Copiar", Modifier.weight(1f), suave = true) { Acciones.copiar(c, e.url) }; Grande("Compartir", Modifier.weight(1f)) { Acciones.compartirTexto(c, e.url) } }
        TextButton({ Zas.borrarEnlace(e); Zas.enlaceListo = null }, Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) { Text("Borrar ahora") }
    }
}

@Composable fun HojaWeb() {
    val alb = Zas.nodo.web.album; val app = Zas.nodo.web.app != null
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val red = Zas.redPropia; val ip = red?.ip ?: Zas.misIps.firstOrNull(); var arma by remember { mutableStateOf(false) }
    val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    // Al soltar una red directa el sistema no avisa: se vuelve a leer la dirección para no enseñar un QR viejo
    LaunchedEffect(Unit) { while (true) { val l = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Zas.direcciones() }; if (l != Zas.misIps) Zas.misIps = l; kotlinx.coroutines.delay(2000) } }
    val n = Zas.bandeja.size
    Base({ Zas.webOculta = true }) {
        Text(if (app) "Pásale Zas" else alb?.nombre ?: "Sin app", style = MaterialTheme.typography.headlineSmall)
        Text(if (app) "Que apunte su cámara al QR y toque Bajar Zas. Sale directo de tu teléfono, sin internet. Es para Android; en iPhone, Apple no deja instalar apps así." else if (alb != null) "Que todos escaneen este QR. " + (if (Zas.aportes == 0) "Aquí vas a ver cuántas fotos llegan." else "Ya llegaron ${Zas.aportes}, y también están en tu teléfono.") else if (n > 0) "El otro escanea y descarga ${resumen(Zas.bandeja.map { it.item })}. También puede mandarte cosas." else "El otro escanea y te manda lo que quiera desde su navegador.", Modifier.padding(top = 4.dp, bottom = 16.dp), color = cs.onSurfaceVariant)
        if (red != null) { Text("1. Que entre a esta red", style = MaterialTheme.typography.titleMedium); Text("Red ${red.ssid}\nContraseña ${red.clave}", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            Qr("WIFI:T:WPA;S:${red.ssid};P:${red.clave};;", Modifier.widthIn(max = 230.dp).align(Alignment.CenterHorizontally), "QR para entrar a la red"); Text("2. Que abra esta página", Modifier.padding(top = 22.dp, bottom = 10.dp), style = MaterialTheme.typography.titleMedium) }
        if (ip != null) { val u = Zas.nodo.web.enlace(ip); Qr(u, Modifier.widthIn(max = if (red != null) 230.dp else 280.dp).align(Alignment.CenterHorizontally), "QR de la página"); Text(u.substringBefore('#'), Modifier.align(Alignment.CenterHorizontally).padding(12.dp).clickable { Acciones.copiar(c, u.substringBefore('#')) }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (red == null) Text("Los dos deben estar en el mismo Wi-Fi.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
        else Text("Ahora mismo no estás en ningún Wi-Fi. Crea una red directa y el otro entra a ella.", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        if (red == null) Grande(if (arma) "Creando la red…" else "No compartimos Wi-Fi", Modifier.fillMaxWidth(), suave = ip != null, activo = !arma) {
            if (!tiene(c, *permisosCerca())) permisos.launch(permisosCerca()) else { arma = true; Zas.fondo.execute { val r = try { Puente.crear(c) } catch (e: Exception) { Zas.decir(e.message ?: "No se pudo crear la red"); null }; Zas.principal.post { arma = false; if (Zas.web) Zas.redPropia = r } } } }
        Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Seguir en Zas", Modifier.weight(1f), suave = true) { Zas.webOculta = true }; Grande(if (alb != null) "Cerrar álbum" else "Cerrar", Modifier.weight(1f)) { Zas.cerrarWeb() } }
        Text(if (alb != null) "Al cerrarlo ya nadie puede entrar. Lo que subieron se queda contigo." else "Al cerrar, la página deja de funcionar.", Modifier.fillMaxWidth().padding(top = 10.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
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
