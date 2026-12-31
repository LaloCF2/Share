package com.lalocf.zas.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.lalocf.zas.*
import com.lalocf.zas.core.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors

private tailrec fun android.content.Context.actividad(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.actividad()

@Composable private fun Titulo2(t: String, fin: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton({ Zas.dentro = null }) { Icon(Icons.Rounded.ArrowBack, "Regresar") }; Text(t, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); fin() }

// ---------------------------------------------------------------- walkie-talkie y grupo

/** Los que están cerca y se pueden llamar. */
private fun paraLlamar() = Zas.equipos.values.filter { it.id.length == 16 && it.tipo != "nube" }.sortedWith(compareByDescending<Equipo> { it.id in Zas.ajustes.confianza }.thenBy { it.nombre.lowercase() })

@Composable fun HojaLlamar(cerrar: () -> Unit) = Base(cerrar) {
    val cs = MaterialTheme.colorScheme; val l = paraLlamar()
    Text("Walkie-talkie", style = MaterialTheme.typography.headlineSmall)
    Text(if (l.isEmpty()) "No hay nadie cerca. Abre Zas en el otro aparato, por Wi-Fi o Bluetooth." else "Toca a quién llamar. Ya adentro puedes agregar a más.", Modifier.padding(top = 4.dp, bottom = 12.dp), color = cs.onSurfaceVariant)
    for (e in l) key(e.clave) { Row(Modifier.fillMaxWidth().hundir(RoundedCornerShape(24.dp)) { cerrar(); SalaZas.invitar(e) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(52.dp)); Text(e.nombre, style = MaterialTheme.typography.titleMedium) } }
}

@Composable fun ColumnScope.PaginaSala() {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val h = LocalHapticFeedback.current
    var t by remember { mutableStateOf("") }; var agrega by remember { mutableStateOf(false) }; var aprieto by remember { mutableStateOf(false) }
    val lista = rememberLazyListState()
    LaunchedEffect(SalaZas.dicho.size) { if (SalaZas.dicho.isNotEmpty()) lista.animateScrollToItem(0) }
    val micro = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (!it) Zas.decir("Sin el micrófono solo puedes oír y escribir") }
    LaunchedEffect(Unit) { if (!tiene(c, Manifest.permission.RECORD_AUDIO)) micro.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) { onDispose { SalaZas.soltar() } }
    if (agrega) Base({ agrega = false }) {
        Text("Agregar a la sala", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.headlineSmall)
        val l = paraLlamar().filter { it.nombre !in SalaZas.gente }
        if (l.isEmpty()) Text("No hay nadie más cerca.", color = cs.onSurfaceVariant)
        for (e in l) key(e.clave) { Renglon(Icons.Rounded.PersonAdd, e.nombre, null) { agrega = false; SalaZas.invitar(e) } }
    }
    Titulo2("Walkie") {
        if (SalaZas.activa && SalaZas.centro) IconButton({ agrega = true }) { Icon(Icons.Rounded.PersonAdd, "Agregar a alguien") }
        TextButton({ SalaZas.colgar(); Zas.dentro = null }) { Text(if (SalaZas.activa) "Salir" else "Cerrar") }
    }
    val quienes = SalaZas.gente.toList()
    Text(when { !SalaZas.activa -> "La sala se cerró"; quienes.isEmpty() -> "Llamando a ${SalaZas.con}…"; else -> "Con " + quienes.joinToString(", ") },
        Modifier.padding(horizontal = 22.dp, vertical = 4.dp), color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), lista, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(SalaZas.dicho.asReversed().toList()) { d -> Column(Modifier.fillMaxWidth(), horizontalAlignment = if (d.mio) Alignment.End else Alignment.Start) {
            if (!d.mio && quienes.size > 1) Text(d.de, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Text(d.texto, Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(22.dp)).background(if (d.mio) cs.primary else cs.surface).padding(horizontal = 16.dp, vertical = 10.dp), color = if (d.mio) cs.onPrimary else cs.onSurface)
        } }
    }
    // El botón grande: mientras esté apretado, se oye del otro lado
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val escala by animateFloatAsState(if (aprieto) 1.1f else 1f, spring(.55f, 300f), label = "aprieta")
        val onda by rememberInfiniteTransition(label = "voz").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "o")
        val suena = SalaZas.habla
        val activo = SalaZas.activa && quienes.isNotEmpty()
        Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
            if (aprieto || suena != null) Canvas(Modifier.fillMaxSize()) { for (i in 0..1) { val q = (onda + i / 2f) % 1f; drawCircle(cs.primary.copy(alpha = .45f * (1 - q)), size.minDimension * (.37f + .13f * q)) } }
            Box(Modifier.size(126.dp).graphicsLayer { scaleX = escala; scaleY = escala; alpha = if (activo) 1f else .4f }.clip(CircleShape).background(if (aprieto) cs.primary else cs.secondaryContainer)
                .semantics { contentDescription = "Mantén apretado para hablar" }
                .pointerInput(activo) { if (activo) detectTapGestures(onPress = {
                    if (!tiene(c, Manifest.permission.RECORD_AUDIO)) { micro.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                    aprieto = true; if (Zas.ajustes.vibrar) h.performHapticFeedback(HapticFeedbackType.LongPress); SalaZas.apretar()
                    try { tryAwaitRelease() } finally { aprieto = false; SalaZas.soltar() }
                }) }, contentAlignment = Alignment.Center) {
                Icon(if (suena != null && !aprieto) Icons.Rounded.VolumeUp else Icons.Rounded.Mic, null, Modifier.size(52.dp), tint = if (aprieto) cs.onPrimary else cs.onSecondaryContainer)
            }
        }
    }
    Text(when { aprieto -> "Te están oyendo"; SalaZas.habla != null -> "Habla ${SalaZas.habla}"; else -> "Mantén apretado para hablar" }, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(t, { t = it }, Modifier.weight(1f).heightIn(min = 54.dp), placeholder = { Text("Escribe a la sala") }, maxLines = 4, shape = RoundedCornerShape(27.dp), colors = TextFieldDefaults.colors(focusedContainerColor = cs.surface, unfocusedContainerColor = cs.surface, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        FilledIconButton({ SalaZas.dice(t); t = "" }, Modifier.size(54.dp), enabled = SalaZas.activa && t.isNotBlank()) { Icon(Icons.Rounded.Send, "Mandar") }
    }
}

// ---------------------------------------------------------------- cámara a distancia

@Composable fun ColumnScope.PaginaCamara() {
    val cs = MaterialTheme.colorScheme
    if (CamaraZas.presto != null) { PrestoCamara(); return }
    val v = CamaraZas.veo
    DisposableEffect(Unit) { onDispose { CamaraZas.colgar() } }
    Titulo2(if (v == null) "Cámara" else "Cámara de ${v.con.nombre}")
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(30.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
        val m = CamaraZas.cuadro
        if (m != null) Image(m.asImageBitmap(), "Lo que ve la otra cámara", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) { CircularProgressIndicator(); Text(if (v == null) "Esperando que acepte" else "Abriendo su cámara", color = Color.White) }
    }
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
        FilledTonalIconButton({ v?.mandar("t" to "voltea") }, Modifier.size(58.dp), enabled = v != null) { Icon(Icons.Rounded.Cameraswitch, "Cambiar de cámara") }
        Box(Modifier.size(84.dp).hundir(CircleShape, activo = v != null) { v?.mandar("t" to "dispara"); Zas.aviso = "Tomando la foto" }.border(4.dp, cs.primary, CircleShape).padding(9.dp).clip(CircleShape).background(cs.primary).semantics { contentDescription = "Tomar la foto" })
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(16.dp)).background(cs.surface), contentAlignment = Alignment.Center) {
            val f = CamaraZas.foto
            if (f == null) Icon(Icons.Rounded.Image, null, tint = cs.onSurfaceVariant)
            else { val c = LocalContext.current; Box(Modifier.fillMaxSize().clickable { Acciones.abrir(c, Item("foto.jpg", 0, "image/jpeg", 0, "foto"), f) }.semantics { contentDescription = "Ver la foto" }) { Mini(f, "foto", Modifier.fillMaxSize()) { Miniaturas.de(c, Acciones.uri(c, f), "foto", 200) } } }
        }
    }
}

/** Prestando la cámara: se ve en pantalla lo mismo que ve el otro, con un aviso claro. */
@Composable private fun ColumnScope.PrestoCamara() {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val v = CamaraZas.presto ?: return
    var hay by remember { mutableStateOf(tiene(c, Manifest.permission.CAMERA)) }
    val pide = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hay = it; if (!it) { CamaraZas.colgar(); Zas.dentro = null; Zas.decir("Sin el permiso de cámara no se puede mostrar") } }
    LaunchedEffect(Unit) { if (!hay) pide.launch(Manifest.permission.CAMERA) }
    DisposableEffect(Unit) { onDispose { CamaraZas.colgar() } }
    Titulo2("Tu cámara")
    Row(Modifier.padding(horizontal = 22.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val p by rememberInfiniteTransition(label = "vivo").animateFloat(.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "v")
        Box(Modifier.size(12.dp).graphicsLayer { alpha = p }.clip(CircleShape).background(cs.primary))
        Text("${v.con.nombre} está viendo tu cámara", style = MaterialTheme.typography.titleMedium)
    }
    var toma by remember { mutableStateOf<ImageCapture?>(null) }
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(30.dp)).background(Color.Black)) {
        if (hay) key(CamaraZas.frente) {
            val dueno = c.actividad() as? LifecycleOwner
            val hilo = remember { Executors.newSingleThreadExecutor() }
            val vista = remember { PreviewView(c).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
            AndroidView({ vista }, Modifier.fillMaxSize())
            DisposableEffect(Unit) {
                val futuro = ProcessCameraProvider.getInstance(c); var quitar: (() -> Unit)? = null; var fuera = false
                futuro.addListener({
                    if (fuera || dueno == null) return@addListener
                    try {
                        val p = futuro.get()
                        val previa = Preview.Builder().build().also { it.setSurfaceProvider(vista.surfaceProvider) }
                        val foto = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                        val cuadros = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        cuadros.setAnalyzer(hilo) { i -> mandarCuadro(i) }
                        val cual = if (CamaraZas.frente && p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                        p.unbindAll(); p.bindToLifecycle(dueno, cual, previa, foto, cuadros); toma = foto
                        quitar = { p.unbindAll() }
                    } catch (e: Exception) { Zas.decir("No se pudo abrir la cámara") }
                }, androidx.core.content.ContextCompat.getMainExecutor(c))
                onDispose { fuera = true; quitar?.invoke(); hilo.shutdown() }
            }
        }
    }
    DisposableEffect(toma) {
        CamaraZas.disparar = {
            toma?.takePicture(androidx.core.content.ContextCompat.getMainExecutor(c), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(i: ImageProxy) {
                    val giro = i.imageInfo.rotationDegrees
                    val b = try { i.toBitmap() } catch (_: Exception) { null }; i.close()
                    if (b != null) Zas.fondo.execute { CamaraZas.mandarFoto(jpg(girar(b, giro, 4096), 90)) }
                }
                override fun onError(e: ImageCaptureException) { Zas.decir("No salió la foto") }
            })
        }
        onDispose { CamaraZas.disparar = null }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Grande("Dejar de mostrar", Modifier.weight(1f), suave = true) { CamaraZas.colgar(); Zas.dentro = null }
        Grande("Tomar foto", Modifier.weight(1f)) { CamaraZas.disparar?.invoke() }
    }
}
private fun girar(b: Bitmap, grados: Int, lado: Int): Bitmap {
    val k = minOf(1f, lado.toFloat() / maxOf(b.width, b.height))
    return if (grados == 0 && k == 1f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(k, k); postRotate(grados.toFloat()) }, true)
}
private fun jpg(b: Bitmap, q: Int) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
/** Un cuadro chico para que el otro vea; solo cuando ya pintó el anterior. */
private fun mandarCuadro(i: ImageProxy) {
    try {
        val v = CamaraZas.presto
        if (v != null && CamaraZas.listo) {
            val d = jpg(girar(i.toBitmap(), i.imageInfo.rotationDegrees, 640), 55)
            if (d.size < 250_000) { CamaraZas.listo = false; v.datos('f', 0, d) }
        }
    } catch (_: Exception) {} finally { i.close() }
}

@Composable fun HojaPideVivo(x: PideVivo) {
    val camara = x.que == "camara"; val cs = MaterialTheme.colorScheme
    Base({ x.respuesta.complete(false); Pidiendo.pide = null }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(x.quien.id, x.quien.tipo, -1f, false, false, Modifier.size(68.dp)); Text(if (camara) "${x.quien.nombre} quiere ver tu cámara" else "${x.quien.nombre} te llama por walkie", style = MaterialTheme.typography.headlineSmall) }
        Text(if (camara) "Va a ver lo que apunte tu cámara y puede tomar fotos. Lo dejas de mostrar cuando quieras." else "Se abre el walkie-talkie. Tu micrófono solo se oye mientras aprietas el botón.", Modifier.padding(top = 12.dp, bottom = 20.dp), color = cs.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Ahora no", Modifier.weight(1f), suave = true) { x.respuesta.complete(false); Pidiendo.pide = null }; Grande(if (camara) "Mostrar" else "Contestar", Modifier.weight(1f)) { x.respuesta.complete(true); Pidiendo.pide = null } }
    }
}

// ---------------------------------------------------------------- lista compartida

@Composable fun ColumnScope.PaginaLista() {
    val cs = MaterialTheme.colorScheme; ListaZas.n; val l = ListaZas.lista.todo(); var t by remember { mutableStateOf("") }
    fun agrega() { if (t.isNotBlank()) { ListaZas.lista.agregar(t); t = ""; ListaZas.cambiada() } }
    LaunchedEffect(Unit) { while (true) { ListaZas.sincronizar(); kotlinx.coroutines.delay(15_000) } }
    Titulo2("Lista compartida") { if (l.any { it.hecho }) TextButton({ ListaZas.lista.limpiar(); ListaZas.cambiada() }) { Text("Quitar tachados") } }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text(if (Zas.ajustes.confianza.isEmpty()) "Para compartirla, marca el otro teléfono como de confianza (mantén el dedo sobre él) y pídele lo mismo de su lado." else "Se pone al día sola con tus aparatos de confianza cuando se ven.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = cs.onSurfaceVariant) }
        if (l.isEmpty()) item { Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Rounded.Checklist, null, Modifier.size(48.dp), tint = cs.primary); Text("Escribe lo primero abajo", style = MaterialTheme.typography.titleMedium) } }
        items(l, { it.x }) { r -> Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surface).toggleable(r.hecho, role = Role.Checkbox) { ListaZas.lista.marcar(r.x, it); ListaZas.cambiada() }.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(r.hecho, null, Modifier.padding(10.dp))
            Text(r.t, Modifier.weight(1f).graphicsLayer { alpha = if (r.hecho) .5f else 1f }, style = MaterialTheme.typography.bodyLarge, textDecoration = if (r.hecho) TextDecoration.LineThrough else null)
            IconButton({ ListaZas.lista.quitar(r.x); ListaZas.cambiada() }) { Icon(Icons.Rounded.Close, "Quitar ${r.t}") }
        } }
    }
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(t, { t = it.take(300) }, Modifier.weight(1f), placeholder = { Text("Leche, tortillas, pendiente…") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { agrega() }), shape = RoundedCornerShape(27.dp), colors = TextFieldDefaults.colors(focusedContainerColor = cs.surface, unfocusedContainerColor = cs.surface, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        FilledIconButton({ agrega() }, Modifier.size(54.dp), enabled = t.isNotBlank()) { Icon(Icons.Rounded.Add, "Agregar") }
    }
}

// ---------------------------------------------------------------- escanear a PDF

/** El escáner de Google recorta la hoja y arma el PDF; de aquí sale como cualquier archivo. */
@Composable fun escanerPdf(listo: (Fuente) -> Unit): () -> Unit {
    val c = LocalContext.current
    val l = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val pdf = if (r.resultCode == Activity.RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.uri else null
        if (pdf != null) Zas.fondo.execute {
            try {
                val d = File(c.cacheDir, "envio/" + System.nanoTime()).apply { mkdirs() }
                val x = File(d, "Escaneo " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.US).format(java.util.Date()) + ".pdf")
                c.contentResolver.openInputStream(pdf)!!.use { e -> x.outputStream().use { e.copyTo(it) } }
                Zas.principal.post { listo(FuenteArchivo(x, "archivo", x.name, "application/pdf")) }
            } catch (_: Exception) { Zas.decir("No se pudo guardar el escaneo") }
        }
    }
    return {
        val a = c.actividad()
        if (a != null) GmsDocumentScanning.getClient(GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build())
            .getStartScanIntent(a)
            .addOnSuccessListener { s -> l.launch(IntentSenderRequest.Builder(s).build()) }
            .addOnFailureListener { Zas.decir("El escáner necesita los servicios de Google Play, y con internet la primera vez") }
    }
}

// ---------------------------------------------------------------- lo último y liberar espacio

/** Última captura, foto, video y descarga, para mandarlos sin abrir la galería. */
@Composable fun LoUltimo(archivo: (Fuente) -> Unit, elegido: (android.net.Uri) -> Unit) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme
    var hay by remember { mutableStateOf(Recientes.hayPermiso(c)) }
    val pide = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hay = Recientes.hayPermiso(c); if (hay) Recientes.buscar(c) else Zas.decir("Sin ese permiso usa el botón Fotos") }
    val dueno = c.actividad() as? LifecycleOwner
    DisposableEffect(hay) {
        Recientes.buscar(c)
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { hay = Recientes.hayPermiso(c); Recientes.buscar(c) } }
        dueno?.lifecycle?.addObserver(o); onDispose { dueno?.lifecycle?.removeObserver(o) }
    }
    var explica by remember { mutableStateOf(false) }
    if (explica) AlertDialog({ explica = false }, { TextButton({ explica = false; Recientes.pedirDescargas(c) }) { Text("Abrir el permiso") } }, dismissButton = { TextButton({ explica = false }) { Text("Ahora no") } },
        title = { Text("Para ver tus descargas") }, text = { Text("Android solo deja ver las descargas de otras apps si le das a Zas acceso a todos los archivos. Zas solo busca la más reciente de Descargas cuando abres esto.") })
    @Composable fun pastilla(t: String, mini: @Composable () -> Unit, tocar: () -> Unit) = Row(Modifier.hundir(CircleShape, tocar = tocar).background(cs.surfaceContainerHigh).padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(34.dp).clip(CircleShape), contentAlignment = Alignment.Center) { mini() }; Text(t, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!hay) pastilla("Lo último que tomaste", { Icon(Icons.Rounded.Bolt, null, tint = cs.primary) }) { pide.launch(Recientes.permisos()) }
        else for (r in Recientes.l) key(r.uri) { pastilla(r.titulo, { Mini(r.uri.toString(), if (r.video) "video" else "foto", Modifier.fillMaxSize()) { Miniaturas.de(c, r.uri, if (r.video) "video" else "foto", 120) } }) { elegido(r.uri) } }
        if (Recientes.puedeDescargas) Recientes.descarga?.let { f -> pastilla("Última descarga", { Icon(Icons.Rounded.Download, null, tint = cs.primary) }) { archivo(Recientes.fuente(f)) } }
        else if (android.os.Build.VERSION.SDK_INT >= 30) pastilla("Última descarga", { Icon(Icons.Rounded.Download, null, tint = cs.primary) }) { explica = true }
    }
}

/** Ya llegó completo: se ofrece borrarlo de aquí. */
@Composable fun PreguntaLiberar() {
    val c = LocalContext.current; val p = Liberar.pide ?: return
    val confirma = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) Zas.decir("Listo, se borró de este teléfono") }
    DisposableEffect(Unit) { Liberar.confirmar = { pi -> confirma.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }; onDispose { } }
    val bytes = p.cosas.sumOf { it.item.s }
    AlertDialog({ Liberar.pide = null }, { TextButton({ Liberar.borrar(c, p.cosas); Liberar.pide = null }) { Text("Borrar de aquí") } }, dismissButton = { TextButton({ Liberar.pide = null }) { Text("Conservar") } },
        title = { Text("Ya llegó a ${p.nombre}") }, text = { Text("¿Borrar de este teléfono ${if (p.cosas.size == 1) "“${p.cosas[0].item.n.substringAfterLast('/')}”" else "las ${p.cosas.size} cosas que mandaste"}? Liberas ${peso(bytes)}. No se puede deshacer.") })
}

// ---------------------------------------------------------------- ver qué trae un zip

/** Las carpetas y archivos del zip, para bajar solo lo que se quiera. Devuelve lo que NO se quiere. */
/** [quiere] y lo que devuelve [listo] son los renglones del zip que SÍ se van a bajar; null es todo. */
@Composable fun VerZip(e: Entrante, i: Int, quiere: Set<Int>?, listo: (Set<Int>?) -> Unit) = Base({ listo(quiere) }) {
    val cs = MaterialTheme.colorScheme; var l by remember { mutableStateOf<List<Pair<String, Long>>?>(null) }; var fallo by remember { mutableStateOf(false) }
    var no by remember { mutableStateOf(emptySet<Int>()) }; var dentro by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { Zas.fondo.execute { val x = try { e.contenido(i) } catch (_: Exception) { null }; Zas.principal.post { l = x; fallo = x == null; if (x != null && quiere != null) no = x.indices.toSet() - quiere } } }
    Text("Qué trae", style = MaterialTheme.typography.headlineSmall)
    Text(e.traspaso.items[i].n, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    val x = l
    if (x == null) { if (fallo) Text("No se pudo ver por dentro. Se puede aceptar completo.", Modifier.padding(vertical = 14.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 18.dp)) }
    else {
        // Se muestra una carpeta a la vez: cada renglón es un archivo o una carpeta con todo lo suyo
        val filas = remember(x, dentro) {
            val g = LinkedHashMap<String, ArrayList<Int>>()
            x.forEachIndexed { k, (n, _) -> if (n.startsWith(dentro) && n.length > dentro.length) { val r = n.substring(dentro.length); val p = r.indexOf('/'); g.getOrPut(if (p < 0) r else r.substring(0, p + 1)) { ArrayList() }.add(k) } }
            g.entries.map { it.key to it.value.toList() }.sortedWith(compareBy({ !it.first.endsWith('/') }, { it.first.lowercase() }))
        }
        if (dentro.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { dentro = dentro.dropLast(1).substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(Icons.Rounded.ArrowUpward, null); Text(dentro.dropLast(1), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp).padding(top = 6.dp)) { items(filas, { dentro + it.first }) { (n, ids) ->
            val quitados = ids.count { it in no }; val carpeta = n.endsWith('/')
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(carpeta) { dentro += n }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TriStateCheckbox(if (quitados == 0) androidx.compose.ui.state.ToggleableState.On else if (quitados == ids.size) androidx.compose.ui.state.ToggleableState.Off else androidx.compose.ui.state.ToggleableState.Indeterminate, { no = if (quitados == 0) no + ids else no - ids.toSet() })
                Icon(if (carpeta) Icons.Rounded.Folder else Icons.Rounded.Description, null, Modifier.padding(end = 10.dp).size(22.dp), tint = cs.primary)
                Text(n.removeSuffix("/"), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(peso(ids.sumOf { x[it].second }), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        } }
        val quedan = x.indices.filter { it !in no }
        Text(if (no.isEmpty()) "Todo, ${peso(x.sumOf { it.second })} ya descomprimido" else "${quedan.size} de ${x.size}, ${peso(quedan.sumOf { x[it].second })} ya descomprimido", Modifier.padding(vertical = 10.dp), color = cs.onSurfaceVariant)
    }
    Grande(if (x != null && x.indices.all { it in no }) "Marca al menos una" else "Listo", Modifier.fillMaxWidth(), activo = x == null || x.indices.any { it !in no }) { listo(if (x == null) quiere else if (no.isEmpty()) null else x.indices.toSet() - no) }
}
