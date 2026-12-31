package com.lalocf.zas.ui

import android.Manifest
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lalocf.zas.*
import com.lalocf.zas.core.*

/** Las pantallas que se abren encima de las pestañas. */
@Composable fun PantallaDentro(act: MainActivity, x: Dentro) {
    BackHandler { Zas.dentro = null }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) {}.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) { when (x) { is Dentro.Carpeta -> PaginaCarpeta(); is Dentro.Aparte -> PaginaAparte(act); is Dentro.Charla -> PaginaCharla(x.id); is Dentro.Mudar -> PaginaMudar(x.e); is Dentro.Lista -> PaginaLista(); is Dentro.Sala -> PaginaSala(); is Dentro.Camara -> PaginaCamara() } }
    }
}
@Composable private fun Cabecera(t: String, fin: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton({ Zas.dentro = null }) { Icon(Icons.Rounded.ArrowBack, "Regresar") }; Text(t, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); fin() }
@Composable fun Cajon(mod: Modifier, i: ImageVector, t: String, d: String, f: () -> Unit) = Column(mod.hundir(RoundedCornerShape(28.dp), tocar = f).background(MaterialTheme.colorScheme.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Icon(i, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary); Text(t, style = MaterialTheme.typography.titleMedium, maxLines = 2); Text(d, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
@Composable private fun Vacio(i: ImageVector, t: String, d: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(i, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary); Text(t, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center); Text(d, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }

// ---------------------------------------------------------------- chat

@Composable fun Charlas() {
    val cs = MaterialTheme.colorScheme; val l = Platicas.todas.values.filter { it.l.isNotEmpty() }.sortedByDescending { it.l.last().cuando }; val ya = l.map { it.id }.toSet()
    val cerca = Zas.equipos.values.filter { it.id.length == 16 && it.id !in ya }.sortedBy { it.nombre.lowercase() }; var borrar by remember { mutableStateOf<Platica?>(null) }
    borrar?.let { p -> AlertDialog({ borrar = null }, { TextButton({ Platicas.borrar(p); borrar = null }) { Text("Borrar") } }, dismissButton = { TextButton({ borrar = null }) { Text("Cancelar") } }, title = { Text("¿Borrar la plática con ${p.nombre}?") }, text = { Text("Se borra solo de este teléfono.") }) }
    var llamar by remember { mutableStateOf(false) }; if (llamar) HojaLlamar { llamar = false }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Text("Chat", Modifier.padding(start = 8.dp, top = 14.dp, bottom = 14.dp), style = MaterialTheme.typography.displaySmall) }
        item { Row(Modifier.padding(bottom = 8.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Cajon(Modifier.weight(1f).fillMaxHeight(), Icons.Rounded.Mic, "Walkie-talkie", if (SalaZas.activa) "Volver a la sala" else "Hablar o escribir con varios") { if (SalaZas.activa) Zas.dentro = Dentro.Sala else llamar = true }
            Cajon(Modifier.weight(1f).fillMaxHeight(), Icons.Rounded.Checklist, "Lista compartida", ListaZas.n.let { ListaZas.lista.todo().count { !it.hecho }.let { k -> if (k == 0) "Mandado y pendientes" else if (k == 1) "Falta 1 cosa" else "Faltan $k cosas" } }) { Zas.dentro = Dentro.Lista }
        } }
        if (l.isEmpty() && cerca.isEmpty()) item { Vacio(Icons.Rounded.Forum, "Platica sin internet", "Con quien esté cerca y tenga Zas abierta, por Wi-Fi o Bluetooth. Aquí van a salir los aparatos que se encuentren.") }
        items(l, { it.id }) { p -> val m = p.l.last(); val aqui = p.id.take(12) in Zas.equipos
            Row(Modifier.animateItem().fillMaxWidth().hundir(RoundedCornerShape(26.dp), largo = { borrar = p }) { Zas.dentro = Dentro.Charla(p.id) }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Vaso(p.id, p.tipo, -1f, false, false, Modifier.size(54.dp).graphicsLayer { alpha = if (aqui) 1f else .5f })
                Column(Modifier.weight(1f)) { Row { Text(p.nombre, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(hace(m.cuando), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant) }
                    Row(verticalAlignment = Alignment.CenterVertically) { Text((if (m.mio) "Tú: " else "") + (m.texto ?: if (m.voz) "Nota de voz" else m.item?.let { resumen(listOf(it)) } ?: ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (p.sinLeer > 0) cs.onSurface else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); if (p.sinLeer > 0) Badge { Text("${p.sinLeer}") } } } } }
        if (cerca.isNotEmpty()) { item { Text("Están cerca", Modifier.padding(start = 8.dp, top = 18.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant) }
            items(cerca, { "c" + it.id }) { e -> Row(Modifier.fillMaxWidth().hundir(RoundedCornerShape(26.dp)) { Platicas.con(e.id, e.nombre, e.tipo); Zas.dentro = Dentro.Charla(e.id) }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(54.dp)); Text(e.nombre, style = MaterialTheme.typography.titleMedium) } } }
        item { Spacer(Modifier.height(16.dp)) }
    } }
}

@Composable private fun ColumnScope.PaginaCharla(id: String) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val p = Platicas.todas[id] ?: run { LaunchedEffect(Unit) { Zas.dentro = null }; return }; val aqui = Zas.equipos[id.take(12)]
    var t by remember { mutableStateOf("") }; var elegir by remember { mutableStateOf(false) }; val lista = rememberLazyListState(); var reloj by remember { mutableIntStateOf(0) }
    LaunchedEffect(p.l.size) { Platicas.leida(p); if (p.l.isNotEmpty()) lista.animateScrollToItem(0) }
    LaunchedEffect(Voz.desde) { while (Voz.desde > 0) { reloj = ((System.currentTimeMillis() - Voz.desde) / 1000).toInt(); kotlinx.coroutines.delay(200) } }
    DisposableEffect(Unit) { onDispose { Voz.parar(false); Voz.callar() } }
    val micro = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) Voz.grabar(c) else Zas.decir("Hace falta el micrófono para grabar una nota de voz") }
    if (elegir) Base({ elegir = false }) { Text("Mandarle a ${p.nombre}", Modifier.padding(bottom = 14.dp), style = MaterialTheme.typography.headlineSmall); Opciones(null, {}, { l -> Platicas.mandarCosas(p, l) }) { elegir = false } }
    Cabecera(p.nombre) { Text(if (aqui == null) "No está cerca" else if (aqui.porRed || aqui.porQr) "Mismo Wi-Fi" else "Por Bluetooth", Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        if (aqui != null && aqui.tipo != "nube") IconButton({ SalaZas.invitar(aqui) }) { Icon(Icons.Rounded.Call, "Hablar por walkie con ${p.nombre}") } }
    Column(Modifier.fillMaxSize()) {
        if (p.l.isEmpty()) Box(Modifier.weight(1f)) { Vacio(Icons.Rounded.Forum, "Escríbele a ${p.nombre}", if (Lejos.puede(p.id)) "Va cifrado. Si está lejos, un texto le llega cuando agarre internet; lo demás, cuando vuelva a estar cerca." else "Va cifrado de un aparato al otro. Si se aleja, el mensaje sale solo cuando vuelva a estar cerca.") }
        else LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), lista, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 10.dp)) { items(p.l.reversed(), { it.x }) { m -> Burbuja(Modifier.animateItem(), p, m) } }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (Voz.desde > 0) {
                val pu = rememberInfiniteTransition(label = "graba").animateFloat(.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "g")
                IconButton({ Voz.parar(false) }, Modifier.size(54.dp)) { Icon(Icons.Rounded.Delete, "Descartar") }
                Row(Modifier.weight(1f).height(54.dp).clip(CircleShape).background(cs.surface).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Box(Modifier.size(12.dp).graphicsLayer { alpha = pu.value }.clip(CircleShape).background(cs.primary)); Text("Grabando  %d:%02d".format(reloj / 60, reloj % 60)) }
                FilledIconButton({ Voz.parar(true)?.let { Platicas.mandarCosas(p, listOf(it)) } }, Modifier.size(54.dp)) { Icon(Icons.Rounded.Send, "Mandar la nota") }
            } else {
                IconButton({ elegir = true }, Modifier.size(54.dp)) { Icon(Icons.Rounded.Add, "Mandar un archivo") }
                TextField(t, { t = it }, Modifier.weight(1f).heightIn(min = 54.dp), placeholder = { Text("Mensaje") }, maxLines = 5, shape = RoundedCornerShape(27.dp), colors = TextFieldDefaults.colors(focusedContainerColor = cs.surface, unfocusedContainerColor = cs.surface, focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
                if (t.isBlank()) FilledTonalIconButton({ if (aqui == null) Zas.decir("${p.nombre} no está cerca. Las notas de voz salen cuando los dos están presentes") else if (tiene(c, Manifest.permission.RECORD_AUDIO)) Voz.grabar(c) else micro.launch(Manifest.permission.RECORD_AUDIO) }, Modifier.size(54.dp)) { Icon(Icons.Rounded.Mic, "Grabar nota de voz") }
                else FilledIconButton({ Platicas.mandar(p, t); t = "" }, Modifier.size(54.dp)) { Icon(Icons.Rounded.Send, "Mandar") }
            }
        }
    }
}
@Composable private fun Burbuja(mod: Modifier, p: Platica, m: Mensaje) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val f = if (m.mio) cs.primary else cs.surface; val t = if (m.mio) cs.onPrimary else cs.onSurface
    val aqui = p.id.take(12) in Zas.equipos
    Column(mod.fillMaxWidth(), horizontalAlignment = if (m.mio) Alignment.End else Alignment.Start) {
        val forma = RoundedCornerShape(24.dp, 24.dp, if (m.mio) 8.dp else 24.dp, if (m.mio) 24.dp else 8.dp)
        Box(Modifier.widthIn(max = 310.dp).clip(forma).background(f).combinedClickable(onLongClick = { m.texto?.let { Acciones.copiar(c, it) } }) { if (m.estado == 2) Platicas.reintentar(p, m) else if (m.voz) Voz.tocar(c, m) else if (m.item != null) Acciones.abrir(c, m.item, m.lugar) else if (m.texto != null && Regex("https?://\\S+").matches(m.texto)) Acciones.abrir(c, Item("", 0, "", 0, "enlace", m.texto), null) }) {
            val i = m.item
            if (i == null) Text(m.texto ?: "", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = t)
            else if (m.voz) { val yo = Voz.tocando == m.x; Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(if (yo) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (yo) "Parar" else "Oír nota de voz", Modifier.size(30.dp), tint = t); LinearProgressIndicator({ if (yo) Voz.avance else 0f }, Modifier.width(140.dp), color = t, trackColor = t.copy(alpha = .3f), drawStopIndicator = {}); Text("Voz", color = t, style = MaterialTheme.typography.labelMedium) } }
            else if ((i.c == "foto" || i.c == "video") && m.lugar != null) Mini(m.x, i.c, Modifier.size(210.dp)) { Miniaturas.de(c, Acciones.uri(c, m.lugar), i.c, 400) }
            else Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(iconoClase(i.c), null, tint = t); Column { Text(i.n.substringAfterLast('/'), color = t, maxLines = 2, overflow = TextOverflow.Ellipsis); if (i.s > 0) Text(peso(i.s), color = t.copy(alpha = .75f), style = MaterialTheme.typography.labelMedium) } }
        }
        val e = when { !m.mio -> null; m.estado == 0 -> if (aqui) "Mandando" else if (m.item == null && Lejos.puede(p.id)) "Falta internet para mandarlo" else "Sale cuando ${p.nombre} esté cerca"; m.estado == 4 -> "Enviado, le llega cuando tenga internet"; m.estado == 2 -> "No llegó. Toca para mandarlo otra vez"; m.estado == 3 -> "${p.nombre} tiene una versión vieja de Zas"; m === p.l.lastOrNull { it.mio } -> "Entregado"; else -> null }
        if (e != null) Text(e, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = if (m.estado == 2 || m.estado == 3) cs.error else cs.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- carpeta compartida

@Composable private fun ColumnScope.PaginaCarpeta() {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; Zas.nCarpeta; val l = Zas.carpeta.lista(); var elegir by remember { mutableStateOf(false) }; var quita by remember { mutableStateOf<Carpeta.Cosa?>(null) }
    val gente = Zas.ajustes.confianza.entries.toList()
    if (elegir) Base({ elegir = false }) { Text("Agregar a la carpeta", Modifier.padding(bottom = 14.dp), style = MaterialTheme.typography.headlineSmall); Opciones(null, {}, { f -> Zas.fondo.execute { var mal = 0; for (x in f) try { Zas.carpeta.meter(if (x.item.enOferta) Cosas.comoArchivo(c, x.item) else x, Zas.ajustes.nombre) } catch (_: Exception) { mal++ }; if (mal > 0) Zas.decir("No se pudieron leer $mal") } }) { elegir = false } }
    quita?.let { x -> AlertDialog({ quita = null }, { TextButton({ quita = null; Zas.fondo.execute { Zas.carpeta.quitar(x.id) } }) { Text("Quitar de todos") } }, dismissButton = { TextButton({ quita = null }) { Text("Cancelar") } }, title = { Text("¿Quitar ${x.n}?") }, text = { Text("También se quita de los demás aparatos que comparten la carpeta.") }) }
    Cabecera("Carpeta compartida")
    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Lo que metas aquí aparece en los aparatos que marques, cuando estén en el mismo Wi-Fi con Zas.", Modifier.padding(horizontal = 8.dp), color = cs.onSurfaceVariant) }
        item { Tarjeta { if (gente.isEmpty()) Renglon(Icons.Rounded.VerifiedUser, "Primero marca un aparato como de confianza", "Mantén el dedo sobre él en Compartir y actívalo") else gente.forEachIndexed { i, (id, n) -> if (i > 0) Raya(); val si = id in Zas.ajustes.carpetaCon
            Interruptor(n, if (!si) null else when (Zas.estadoCarpeta[id]) { "no" -> "Falta que acepte en ese aparato"; "viejo" -> "Tiene una versión vieja de Zas"; "listo" -> "Al día"; else -> "Se empareja cuando estén en el mismo Wi-Fi" }, si) { Zas.compartirCarpeta(id, it) } } } }
        if (l.isEmpty()) item { Vacio(Icons.Rounded.FolderShared, "La carpeta está vacía", "Agrega un archivo y aparece en los demás.") }
        items(l, { it.id }) { x -> Tarjeta(Modifier.animateItem()) { Row(Modifier.clickable { Acciones.abrir(c, Item(x.a, x.s, x.m, x.d, x.c), Zas.carpeta.archivo(x).path) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Mini(x.id, x.c, Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))) { Miniaturas.de(c, FuenteArchivo(Zas.carpeta.archivo(x), x.c)) }
            Column(Modifier.weight(1f)) { Text(x.a, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("${peso(x.s)}, de ${x.de}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
            IconButton({ Zas.bandeja.add(FuenteArchivo(Zas.carpeta.archivo(x), x.c, x.a, x.m)); Zas.dentro = null; Zas.aviso = "Listo para mandar" }) { Icon(Icons.Rounded.SwapHoriz, "Mandarlo a alguien") }; IconButton({ quita = x }) { Icon(Icons.Rounded.Delete, "Quitar ${x.n}") } } } }
        item { Spacer(Modifier.height(8.dp)) }
    }
    Grande("Agregar", Modifier.fillMaxWidth().padding(16.dp)) { elegir = true }
}
@Composable fun HojaInvita(q: Persona) {
    fun no() { Zas.rechazadas.add(q.id); Zas.invita = null }
    Base({ no() }) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Vaso(q.id, q.tipo, -1f, false, false, Modifier.size(64.dp)); Text("${q.nombre} quiere compartir su carpeta contigo", style = MaterialTheme.typography.headlineSmall) }
        Text("Lo que cualquiera de los dos meta o quite en la carpeta de Zas se refleja en el otro cuando estén en el mismo Wi-Fi.", Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Grande("Ahora no", Modifier.weight(1f), suave = true) { no() }; Grande("Compartir", Modifier.weight(1f)) { Zas.compartirCarpeta(q.id, true); Zas.invita = null } } }
}

// ---------------------------------------------------------------- bandeja con huella

@Composable private fun ColumnScope.PaginaAparte(act: MainActivity) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; Zas.nReserva; val l = Zas.reserva.lista().filter { it.borra == 0 }; var elegir by remember { mutableStateOf(false) }; var ver by remember { mutableStateOf<Reserva.Cosa?>(null) }
    val pide = { Huella.pedir(act, "Abrir la bandeja con huella") { if (it) Zas.abierta = true } }
    DisposableEffect(Unit) { act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); onDispose { act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); Zas.abierta = false } }
    LaunchedEffect(Unit) { if (!Zas.abierta) pide() }
    if (elegir) Base({ elegir = false }) { Text("Guardar con huella", style = MaterialTheme.typography.headlineSmall); Text("Aquí queda una copia. El original sigue donde estaba: bórralo tú si ya no lo quieres a la vista.", Modifier.padding(top = 4.dp, bottom = 14.dp), color = cs.onSurfaceVariant)
        Opciones(null, {}, { f -> Zas.fondo.execute { var mal = 0; for (x in f) try { Zas.reserva.meter(x, Zas.ajustes.nombre) } catch (_: Exception) { mal++ }; Zas.decir(if (mal > 0) "No se pudieron leer $mal" else "Guardado con huella") } }) { elegir = false } }
    if (ver != null && Zas.abierta) VerReserva(ver!!, { ver = null })
    Cabecera("Con huella")
    if (!Zas.abierta) { Vacio(Icons.Rounded.Fingerprint, "Está cerrada", "Se abre con tu huella, tu cara o el PIN del teléfono."); Grande("Abrir", Modifier.fillMaxWidth().padding(16.dp)) { pide() } }
    else { if (l.isEmpty()) Vacio(Icons.Rounded.Fingerprint, "No hay nada guardado", "Cuando te manden algo delicado, marca “Guardar en la bandeja con huella”. También puedes agregar algo tuyo.")
        else LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(l, { it.id }) { x -> Column(Modifier.animateItem().hundir(RoundedCornerShape(24.dp)) { ver = x }.background(cs.surface)) { Mini(x.id, x.item.c, Modifier.fillMaxWidth().aspectRatio(1.2f)) { MiniReserva.de(x) }; Column(Modifier.padding(12.dp)) { Text(x.item.v ?: x.item.n.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${x.de}, ${hace(x.cuando)}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1) } } } }
        Grande("Agregar", Modifier.fillMaxWidth().padding(16.dp)) { elegir = true } }
}

// ---------------------------------------------------------------- cambio de teléfono

@Composable fun TarjetaMudanza() {
    @Suppress("UNUSED_EXPRESSION") Zas.pulso; val m = Mudanza; val x = m.plan; val cs = MaterialTheme.colorScheme
    Tarjeta(relleno = PaddingValues(18.dp)) {
        if (m.termino) Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Ya pasó todo", style = MaterialTheme.typography.titleMedium); Text("${m.cosas} cosas, ${peso(m.total)}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }; TextButton({ Mudanza.olvidar() }) { Text("Listo") } }
        else if (x != null) { Text(if (m.va) "Pasando todo a ${x.nombre}" else "La mudanza a ${x.nombre} está detenida", style = MaterialTheme.typography.titleMedium)
            Text(if (m.va) (if (m.total == 0L) "Juntando lo que se va a pasar" else "${peso(m.hecho)} de ${peso(m.total)}" + (if (m.velocidad > 0) ", " + cuanto((m.total - m.hecho) / m.velocidad) else "")) else (m.parada ?: "") + ". Lo que ya pasó no se repite.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            if (m.va && m.total > 0) LinearProgressIndicator({ (m.hecho.toDouble() / m.total).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(vertical = 10.dp).height(8.dp), drawStopIndicator = {}) else Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (m.va) Grande("Pausar", Modifier.weight(1f), suave = true) { m.parar() } else { Grande("Olvidarla", Modifier.weight(1f), suave = true) { m.olvidar() }; Grande("Seguir", Modifier.weight(1f)) { m.seguir() } } } }
    }
}
@Composable private fun ColumnScope.PaginaMudar(e0: Equipo?) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; var para by remember { mutableStateOf(e0) }; var fotos by remember { mutableStateOf(true) }; var contactos by remember { mutableStateOf(true) }; var carpetas by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var cuantas by remember { mutableStateOf<Pair<Int, Long>?>(null) }; var va by remember { mutableStateOf(false) }
    fun cuenta() { Zas.fondo.execute { if (Galeria.puede(c)) { val l = Galeria.desde(c, 0, 0, false); Zas.principal.post { cuantas = l.size to l.sumOf { it.f.item.s } } } } }; LaunchedEffect(Unit) { cuenta() }
    val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (fotos && !Galeria.puede(c)) Zas.decir("Elige “Permitir todas” para poder pasar todas tus fotos") else if (contactos && !tiene(c, Manifest.permission.READ_CONTACTS)) Zas.decir("Falta el permiso de contactos") else { cuenta(); va = true } }
    val carpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u: Uri? -> if (u != null) { try { c.contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}; if (carpetas.none { it.first == u.toString() }) carpetas = carpetas + (u.toString() to (u.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.ifEmpty { null } ?: "Carpeta")) } }
    val q = para
    if (va && q != null) LaunchedEffect(Unit) { Mudanza.empezar(q, fotos, contactos, carpetas.map { it.first }); Zas.dentro = null; Zas.pagina = 0 }
    Cabecera("Cambiar de teléfono")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Pasa lo tuyo al otro aparato por Wi-Fi. Si se corta, sigue donde iba y no repite nada. Déjalos cargando y con Zas abierta en los dos.", Modifier.padding(horizontal = 8.dp), color = cs.onSurfaceVariant)
        val l = Zas.equipos.values.filter { it.id.length == 16 }.sortedBy { it.nombre.lowercase() }
        Text("¿A cuál?", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Tarjeta { if (l.isEmpty()) Renglon(Icons.Rounded.PhonelinkSetup, "Abre Zas en el otro aparato", "Aquí va a aparecer") else l.forEachIndexed { i, e -> if (i > 0) Raya(); Renglon(iconoTipo(e.tipo), e.nombre, if (e.porRed || e.porQr) "En el mismo Wi-Fi" else "Entren al mismo Wi-Fi para que vaya rápido", sabor(e.id), { RadioButton(q?.clave == e.clave, null) }) { para = e } } }
        Text("¿Qué se lleva?", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Tarjeta { Interruptor("Fotos y videos", cuantas?.let { "${it.first} en total, ${peso(it.second)}" } ?: "Los de este teléfono", fotos) { fotos = it }; Raya(); Interruptor("Contactos", "Llegan en un archivo que se abre y se agrega", contactos) { contactos = it }
            for (x in carpetas) { Raya(); Renglon(Icons.Rounded.Folder, x.second, null, fin = { IconButton({ carpetas = carpetas - x }) { Icon(Icons.Rounded.Close, "Quitar ${x.second}") } }) }; Raya(); Renglon(Icons.Rounded.CreateNewFolder, "Agregar una carpeta", "Por ejemplo Documentos o Descargas") { carpeta.launch(null) } }
        Text("Los chats de otras apps, como WhatsApp, y las apps con sesión iniciada no se pueden pasar así: cada una tiene su propio respaldo.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
    Grande("Empezar", Modifier.fillMaxWidth().padding(16.dp), activo = q != null && !Mudanza.va && (fotos || contactos || carpetas.isNotEmpty())) { permisos.launch((if (fotos) Galeria.permisos() else emptyArray()) + (if (contactos) arrayOf(Manifest.permission.READ_CONTACTS) else emptyArray()) + (if (!fotos && !contactos) arrayOf(Manifest.permission.READ_CONTACTS) else emptyArray())) }
}

// ---------------------------------------------------------------- respaldo

@Composable fun FilaRespaldo() {
    val c = LocalContext.current; val a = Zas.ajustes; val cs = MaterialTheme.colorScheme; var cual by remember { mutableStateOf(false) }
    val pide = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (Galeria.puede(c)) cual = true else Zas.decir("Elige “Permitir todas” para que se puedan respaldar solas") }
    if (cual) AlertDialog({ cual = false }, { TextButton({ cual = false; Respaldo.encender(c, true) }) { Text("Todas") } }, dismissButton = { TextButton({ cual = false; Respaldo.encender(c, false) }) { Text("Solo las nuevas") } }, title = { Text("¿Qué fotos se guardan?") }, text = { Text("Puedes subir también las que ya tienes, o empezar con las que tomes desde ahora.") })
    Column(Modifier.animateContentSize()) {
        Interruptor("Respaldar mis fotos", if (!a.respaldo) "Las nuevas se guardan solas cuando llegas al Wi-Fi de tu nube" else if (Respaldo.va) "Guardando ahora" else Respaldo.error ?: ("${Respaldo.total} guardadas" + if (Respaldo.ultima > 0) ". Revisado ${hace(Respaldo.ultima)}" else ""), a.respaldo) { if (it) pide.launch(Galeria.permisos()) else Respaldo.apagar(c) }
        if (a.respaldo) { Raya(); Interruptor("También las de otras apps", "Capturas, WhatsApp y descargas, no solo las de la cámara", a.respaldoTodo) { a.respaldoTodo = it } }
    }
}

// ---------------------------------------------------------------- juntar

/** Los dos teléfonos se tocaron: sus dibujos se juntan en medio. */
@Composable fun HojaJuntos(e: Equipo, ir: (Hoja) -> Unit, cerrar: () -> Unit) = Base(cerrar) {
    val p = remember { Animatable(1f) }; LaunchedEffect(Unit) { p.animateTo(0f, spring(.55f, 190f)) }
    Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
        Vaso(Zas.nodo.yo.id, Zas.tipo, -1f, false, false, Modifier.size(116.dp).graphicsLayer { translationX = -(46.dp.toPx() + 170.dp.toPx() * p.value); rotationZ = -30f * p.value })
        Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(116.dp).graphicsLayer { translationX = 46.dp.toPx() + 170.dp.toPx() * p.value; rotationZ = 30f * p.value })
    }
    val n = Zas.bandeja.toList()
    Text("Estás junto a ${e.nombre}", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center); Spacer(Modifier.height(16.dp))
    if (n.isNotEmpty()) { Grande("Mandarle ${resumen(n.map { it.item })}", Modifier.fillMaxWidth()) { Zas.enviar(e, n, Modo(Zas.borra)); cerrar() }; TextButton(cerrar, Modifier.align(Alignment.CenterHorizontally)) { Text("Ahora no") } }
    else Opciones(e, { cerrar(); ir(it) }) { cerrar() }
}
