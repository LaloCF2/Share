package com.lalocf.zas.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.lalocf.zas.*
import com.lalocf.zas.core.*

/** Una ventana que ocupa toda la pantalla, encima de lo que haya. Con [secreta] Android no deja tomar captura. */
@Composable private fun Entera(cerrar: () -> Unit, secreta: Boolean = false, fondo: Color = Color.Black, c: @Composable BoxScope.() -> Unit) = Dialog(cerrar, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = if (secreta) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit)) {
    val v = androidx.compose.ui.platform.LocalView.current; val claro = fondo.luminance() > .5f
    SideEffect { (v.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w -> androidx.core.view.WindowCompat.getInsetsController(w, v).run { isAppearanceLightStatusBars = claro; isAppearanceLightNavigationBars = claro } } }
    Box(Modifier.fillMaxSize().background(fondo).windowInsetsPadding(WindowInsets.safeDrawing), content = c)
}

/** Un video que todavía está en el otro teléfono: se pide por pedazos, solo lo que se va viendo. */
private class VideoLejos(val e: Entrante, val i: Int, val s: Long) : MediaDataSource() {
    private val m = object : LinkedHashMap<Long, ByteArray>(16, .75f, true) { override fun removeEldestEntry(x: MutableMap.MutableEntry<Long, ByteArray>?) = size > 24 }
    private val b = 256L * 1024; @Volatile var cerrado = false
    override fun getSize() = s
    override fun readAt(p: Long, d: ByteArray, o: Int, n: Int): Int {
        if (cerrado || p >= s || n == 0) return -1; val k = p / b
        val x = synchronized(m) { m[k] } ?: run { val de = k * b; val quiero = minOf(b, s - de).toInt(); var a = ByteArray(0); while (a.size < quiero) a += e.trozo(i, de + a.size, quiero - a.size) ?: return -1; synchronized(m) { m[k] = a }; a }
        val q = (p - k * b).toInt(); val c = minOf(n, x.size - q); if (c <= 0) return -1; System.arraycopy(x, q, d, o, c); return c
    }
    override fun close() { cerrado = true }
}

@Composable private fun Video(fuente: Any, mod: Modifier, portada: ImageBitmap?) {
    var listo by remember(fuente) { mutableStateOf(false) }; var corre by remember(fuente) { mutableStateOf(false) }; var mal by remember(fuente) { mutableStateOf(false) }; var forma by remember(fuente) { mutableFloatStateOf(portada?.let { it.width.toFloat() / it.height } ?: 1.6f) }; var van by remember(fuente) { mutableFloatStateOf(0f) }
    val mp = remember(fuente) { MediaPlayer() }
    DisposableEffect(fuente) { onDispose { (fuente as? VideoLejos)?.close(); Zas.fondo.execute { try { mp.release() } catch (_: Exception) {} } } }
    LaunchedEffect(corre, listo) { while (corre) { try { van = mp.currentPosition / maxOf(1f, mp.duration.toFloat()) } catch (_: Exception) {}; kotlinx.coroutines.delay(150) } }
    Box(mod.clickable(listo) { try { if (corre) mp.pause() else mp.start(); corre = !corre } catch (_: Exception) {} }, contentAlignment = Alignment.Center) {
        AndroidView({ c -> SurfaceView(c).apply { var ya = false; holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) { try { mp.setDisplay(h); if (!ya) { ya = true
                mp.setOnPreparedListener { try { if (it.videoHeight > 0) forma = it.videoWidth.toFloat() / it.videoHeight; it.start(); listo = true; corre = true } catch (_: Exception) {} }; mp.setOnCompletionListener { corre = false; van = 1f }; mp.setOnErrorListener { _, _, _ -> mal = true; true }
                Zas.fondo.execute { try { when (fuente) { is MediaDataSource -> mp.setDataSource(fuente); else -> mp.setDataSource(fuente.toString()) }; mp.prepareAsync() } catch (_: Exception) { mal = true } } } } catch (_: Exception) {} }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, a: Int, b: Int) {}
            override fun surfaceDestroyed(h: SurfaceHolder) { try { mp.setDisplay(null) } catch (_: Exception) {} }
        }) } }, Modifier.aspectRatio(forma.coerceIn(.3f, 3f)))
        if (!listo && portada != null) Image(portada, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (mal) Text("Este video no se puede ver aquí. Acéptalo para abrirlo con otra app.", Modifier.padding(32.dp), color = Color.White, textAlign = TextAlign.Center)
        else if (!listo) CircularProgressIndicator(color = Color.White)
        else if (!corre) Icon(Icons.Rounded.PlayArrow, "Reproducir", Modifier.size(72.dp).clip(CircleShape).background(Color(0x99000000)).padding(12.dp), tint = Color.White)
        if (listo) LinearProgressIndicator({ van }, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(20.dp), color = Color.White, trackColor = Color(0x55FFFFFF), drawStopIndicator = {})
    }
}

@Composable private fun Foto(b: ImageBitmap?, falla: Boolean, mod: Modifier = Modifier) {
    var z by remember(b) { mutableFloatStateOf(1f) }; var o by remember(b) { mutableStateOf(Offset.Zero) }
    Box(mod.fillMaxSize().then(if (b == null) Modifier else Modifier.pointerInput(b) { awaitPellizco { d, k -> z = (z * k).coerceIn(1f, 6f); o = if (z <= 1.01f) Offset.Zero else o + d } }), contentAlignment = Alignment.Center) {
        if (b != null) Image(b, null, Modifier.fillMaxSize().graphicsLayer { scaleX = z; scaleY = z; translationX = o.x; translationY = o.y }, contentScale = ContentScale.Fit)
        else if (falla) Text("No se pudo traer la vista", color = Color.White) else CircularProgressIndicator(color = Color.White) }
}
/** Pellizcar con dos dedos, sin quitarle al de un dedo el pasar de foto. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.awaitPellizco(f: (Offset, Float) -> Unit) = awaitPointerEventScope {
    while (true) { val e = awaitPointerEvent(); val p = e.changes.filter { it.pressed }; if (p.size == 2) { val (a, b) = p; val antes = (a.previousPosition - b.previousPosition).getDistance(); val ya = (a.position - b.position).getDistance()
        f((a.position + b.position - a.previousPosition - b.previousPosition) / 2f, if (antes > 1f) ya / antes else 1f); e.changes.forEach { it.consume() } } }
}

/** Lo que ofrecen, antes de aceptarlo: se mira en grande y se escoge qué se queda. */
@Composable fun VerAntes(e: Entrante, no: Set<Int>, cambia: (Set<Int>) -> Unit, cerrar: () -> Unit) {
    val cs = MaterialTheme.colorScheme; val t = e.traspaso; val l = remember(e) { t.items.indices.filter { t.items[it].c == "foto" || t.items[it].c == "video" } }; val chicas = remember(e) { mutableStateMapOf<Int, ImageBitmap?>() }; var grande by remember { mutableStateOf<Int?>(if (l.size == 1) l[0] else null) }
    fun pon(i: Int) = cambia(if (i in no) no - i else no + i)
    Entera(cerrar, fondo = cs.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(cerrar) { Icon(Icons.Rounded.ArrowBack, "Regresar", tint = cs.onBackground) }; Column(Modifier.weight(1f)) { Text("De ${t.con.nombre}", style = MaterialTheme.typography.titleMedium, color = cs.onBackground); Text("${l.count { it !in no }} de ${l.size} marcadas. Todavía no se descarga nada.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
                TextButton({ cambia(if (l.any { it in no }) no - l.toSet() else no + l) }) { Text(if (l.any { it in no }) "Todas" else "Ninguna") } }
            LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(l, { it }) { i -> val x = t.items[i]; val si = i !in no; val s by animateFloatAsState(if (si) 1f else .86f, spring(.6f, 500f), label = "s")
                LaunchedEffect(i) { if (i !in chicas) Zas.fondo.execute { val b = e.ver(i, 320)?.let { deBytes(it) }; Zas.principal.post { chicas[i] = b } } }
                Box(Modifier.aspectRatio(1f).graphicsLayer { scaleX = s; scaleY = s }.clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerHigh).clickable { grande = i }, contentAlignment = Alignment.Center) {
                    val b = chicas[i]; if (b != null) Image(b, x.n, Modifier.fillMaxSize().graphicsLayer { alpha = if (si) 1f else .4f }, contentScale = ContentScale.Crop) else Icon(iconoClase(x.c), x.n, Modifier.size(34.dp), tint = cs.primary)
                    if (x.c == "video") Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.BottomStart).padding(6.dp).size(26.dp).clip(CircleShape).background(Color(0x99000000)).padding(3.dp), tint = Color.White)
                    IconButton({ pon(i) }, Modifier.align(Alignment.TopEnd)) { Icon(if (si) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (si) "Quitar ${x.n}" else "Escoger ${x.n}", Modifier.clip(CircleShape).background(if (si) Color.White else Color(0x66000000)), tint = if (si) cs.primary else Color.White) } } } }
            Grande("Listo", Modifier.fillMaxWidth().padding(16.dp)) { cerrar() }
        }
    }
    grande?.let { g -> Entera({ if (l.size == 1) cerrar() else grande = null }) { val ps = rememberPagerState(l.indexOf(g)) { l.size }
        HorizontalPager(ps, Modifier.fillMaxSize()) { k -> val i = l[k]; val x = t.items[i]; var b by remember(i) { mutableStateOf<ImageBitmap?>(null) }; var falla by remember(i) { mutableStateOf(false) }
            LaunchedEffect(i) { Zas.fondo.execute { val y = e.ver(i, 1600)?.let { deBytes(it) }; Zas.principal.post { b = y; falla = y == null } } }
            if (x.c == "video" && t.via != "bluetooth" && ps.settledPage == k) { val f = remember(i) { VideoLejos(e, i, x.s) }; Video(f, Modifier.fillMaxSize(), b) } else Foto(b, falla) }
        val i = l[ps.currentPage]; val si = i !in no
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) { IconButton({ if (l.size == 1) cerrar() else grande = null }) { Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White) }; Text(t.items[i].n, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); if (l.size > 1) IconButton({ pon(i) }) { Icon(if (si) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (si) "Quitar esta" else "Escoger esta", tint = Color.White) } }
        if (t.items[i].c == "video" && t.via == "bluetooth") Text("Por Bluetooth solo se ve un cuadro del video", Modifier.align(Alignment.BottomCenter).padding(24.dp), color = Color.White)
    } }
}
private fun deBytes(b: ByteArray): ImageBitmap? = try { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth > 2200 || o.outHeight > 2200) null else BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } catch (_: Exception) { null }

object MiniReserva {
    fun de(x: Reserva.Cosa, lado: Int = 400): Bitmap? { val f = Zas.reserva.archivo(x); return if (x.item.c == "video") try { android.media.MediaMetadataRetriever().run { setDataSource(f.path); getFrameAtTime(500_000).also { release() } } } catch (_: Exception) { null } else Miniaturas.de(Zas.ctx, FuenteArchivo(f, "foto"), lado) }
}
@Composable private fun Contenido(x: Reserva.Cosa) {
    var b by remember(x.id) { mutableStateOf<ImageBitmap?>(null) }; var falla by remember(x.id) { mutableStateOf(false) }
    if (x.item.c == "foto" || x.item.c == "video") LaunchedEffect(x.id) { Zas.fondo.execute { val y = MiniReserva.de(x, 1800)?.asImageBitmap(); Zas.principal.post { b = y; falla = y == null } } }
    when (x.item.c) { "foto" -> Foto(b, falla); "video" -> Video(Zas.reserva.archivo(x).path, Modifier.fillMaxSize(), b)
        else -> Box(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { Text(x.item.v ?: x.item.n.substringAfterLast('/') + "\n" + peso(x.item.s), color = Color.White, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) } }
}

/** Lo que se borra solo: el tiempo corre desde que se abre, aunque se cierre. */
@Composable fun Fugaz(x0: Reserva.Cosa) {
    val x = remember(x0.id) { Zas.reserva.ver(x0) }; var queda by remember { mutableLongStateOf(x.vence - System.currentTimeMillis()) }
    LaunchedEffect(x.id) { while (true) { queda = x.vence - System.currentTimeMillis(); if (queda <= 0) break; kotlinx.coroutines.delay(50) }; Zas.fugaz = null; Zas.fondo.execute { Zas.reserva.limpiar() }; Zas.decir("Se borró") }
    Entera({ Zas.fugaz = null }, secreta = true) { Contenido(x)
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator({ (queda.toFloat() / (x.borra * 1000f)).coerceIn(0f, 1f) }, Modifier.size(46.dp), color = Color.White, trackColor = Color(0x44FFFFFF)); val s = (queda + 999) / 1000; Text(if (s < 100) "$s" else if (s < 6000) "${s / 60}m" else "${s / 3600}h", color = Color.White, style = MaterialTheme.typography.labelMedium) }
            Text("De ${x.de}", Modifier.weight(1f), color = Color.White); IconButton({ Zas.fugaz = null }) { Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White) } } }
}

/** Algo de la bandeja con huella, ya abierta. */
@Composable fun VerReserva(x: Reserva.Cosa, cerrar: () -> Unit) {
    val c = LocalContext.current; var borrar by remember { mutableStateOf(false) }
    Entera(cerrar, secreta = true) { Contenido(x)
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(cerrar) { Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White) }; Text(x.item.n.substringAfterLast('/').takeIf { x.item.v == null } ?: "Texto", Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Grande("Borrar", Modifier.weight(1f), suave = true) { borrar = true }
            if (x.item.enOferta) Grande("Copiar", Modifier.weight(1f)) { Acciones.copiar(c, x.item.v ?: "") } else Grande("Sacar de aquí", Modifier.weight(1f)) { cerrar(); Zas.fondo.execute { try { sacar(x); Zas.decir(if (x.item.c == "foto" || x.item.c == "video") "Ya está en tu galería" else "Ya está en Descargas, carpeta Zas") } catch (_: Exception) { Zas.decir("No se pudo sacar. Revisa el espacio") } } } }
    }
    if (borrar) AlertDialog({ borrar = false }, { TextButton({ borrar = false; cerrar(); Zas.fondo.execute { Zas.reserva.quitar(x) } }) { Text("Borrar") } }, dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } }, title = { Text("¿Borrarlo para siempre?") }, text = { Text("No queda copia en este teléfono.") })
}
private fun sacar(x: Reserva.Cosa) { val f = Zas.reserva.archivo(x); Zas.guardado.abrir("aparte", x.item, 0).use { o -> f.inputStream().use { it.copyTo(o, 1 shl 18) } }; Zas.guardado.terminar("aparte", x.item); Zas.reserva.quitar(x) }
