package com.lalocf.zas.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lalocf.zas.*
import com.lalocf.zas.core.*

@Composable fun Raiz(act: MainActivity) = Tema {
    val cs = MaterialTheme.colorScheme; var hoja by remember { mutableStateOf<Hoja?>(null) }
    val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Zas.refrescar() }
    androidx.activity.compose.BackHandler(act.pagina != 0) { act.pagina = 0 }
    val sn = remember { SnackbarHostState() }
    LaunchedEffect(Zas.aviso) { Zas.aviso?.let { t -> sn.showSnackbar(t); Zas.aviso = null } }
    Box(Modifier.fillMaxSize().background(cs.background)) {
        // Con otra pantalla encima, lo de atrás no existe para los lectores de pantalla
        BoxWithConstraints((if (Zas.dentro != null) Modifier.clearAndSetSemantics {} else Modifier).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
            val ancho = maxWidth > 720.dp
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    AnimatedContent(act.pagina, transitionSpec = { val d = if (targetState > initialState) 1 else -1; (slideInHorizontally(spring(.9f, 500f)) { it / 8 * d } + fadeIn(tween(180))) togetherWith fadeOut(tween(90)) }, label = "pagina") { p ->
                        when (p) { 0 -> Compartir(ancho) { hoja = it }; 1 -> Charlas(); 2 -> Historial { act.pagina = 0 }; else -> PaginaAjustes() }
                    }
                }
                Barra(act)
            }
        }
        AnimatedContent(Zas.dentro, transitionSpec = { (slideInHorizontally(spring(1f, 500f)) { it / 5 } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(tween(160)) { it / 6 } + fadeOut(tween(140))) }, label = "dentro") { x -> if (x != null) PantallaDentro(act, x) else Spacer(Modifier) }
        CapaVuelos()
        SnackbarHost(sn, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 84.dp)) { Snackbar(it, shape = RoundedCornerShape(24.dp)) }
    }
    HojaAbierta(hoja) { hoja = it }
    Zas.timbre?.let { HojaTimbre(it) }
    Zas.juntos?.let { e -> HojaJuntos(e, { hoja = it }) { Zas.juntos = null } }
    Zas.invita?.let { HojaInvita(it) }
    Zas.fugaz?.let { Fugaz(it) }
    Zas.entrante?.let { HojaOferta(it) } ?: Zas.pedido?.let { HojaPedido(it) }
    if (Zas.web && !Zas.webOculta) HojaWeb()
    Zas.enlaceListo?.let { HojaEnlace(it) }
    Pidiendo.pide?.let { HojaPideVivo(it) }
    PreguntaLiberar()
    if (Zas.ajustes.bienvenida) Bienvenida { Zas.ajustes.bienvenida = false; permisos.launch(permisosCerca() + (if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(android.Manifest.permission.POST_NOTIFICATIONS) else emptyArray()) + (if (android.os.Build.VERSION.SDK_INT <= 28) arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) else emptyArray())) }
}

@Composable private fun Barra(act: MainActivity) {
    val cs = MaterialTheme.colorScheme; val l = listOf("Compartir" to Icons.Rounded.SwapHoriz, "Chat" to Icons.Rounded.Forum, "Historial" to Icons.Rounded.History, "Ajustes" to Icons.Rounded.Tune)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            l.forEachIndexed { i, (t, ic) -> val si = act.pagina == i
                val c by animateColorAsState(if (si) cs.primary else cs.onSurfaceVariant, label = "c"); val f by animateColorAsState(if (si) cs.secondaryContainer else Color.Transparent, label = "f")
                Column(Modifier.weight(1f).hundir { act.pagina = i }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.clip(CircleShape).background(f).padding(horizontal = 18.dp, vertical = 4.dp)) { val nv = if (i == 1) Platicas.nuevas else 0; BadgedBox({ if (nv > 0) Badge { Text("$nv") } }) { Icon(ic, null, tint = c) } }
                    Text(t, style = MaterialTheme.typography.labelMedium, color = c)
                }
            }
        }
    }
}

@Composable private fun Compartir(ancho: Boolean, abrir: (Hoja) -> Unit) {
    if (ancho) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f)) { Cabeza(abrir); Plaza(Modifier.weight(1f), abrir) }
        Column(Modifier.width(400.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { EnCurso(); Panel(abrir) }
    } else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Cabeza(abrir); Plaza(Modifier.weight(1f), abrir)
        Column(Modifier.animateContentSize(spring(.9f, 400f)), verticalArrangement = Arrangement.spacedBy(12.dp)) { EnCurso(); Panel(abrir) }
    }
}

@Composable private fun Cabeza(abrir: (Hoja) -> Unit) {
    val cs = MaterialTheme.colorScheme; val v = Zas.ajustes.ven
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Zas", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall)
        if (Zas.equipos.values.any { it.id in Zas.ajustes.confianza }) { val c = LocalContext.current; IconButton({ Zas.pasarCopiado(c) }) { Icon(Icons.Rounded.ContentPasteGo, "Pasar lo copiado a mis aparatos") } }
        IconButton({ abrir(Hoja.Aparatos) }) { Icon(Icons.Rounded.NearMe, "Ubicar aparatos") }
        IconButton({ abrir(Hoja.Escanear) }) { Icon(Icons.Rounded.QrCodeScanner, "Escanear un QR de Zas") }
    }
    Row(Modifier.hundir(CircleShape) { abrir(Hoja.Visible) }.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(if (v == Ven.NADIE) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null, Modifier.size(20.dp), tint = if (v == Ven.NADIE) cs.onSurfaceVariant else cs.primary)
        Text((if (v == Ven.NADIE) "No te ve nadie" else "Te ven como ${Zas.ajustes.nombre}"), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
        Icon(Icons.Rounded.ExpandMore, "Cambiar quién te ve", Modifier.size(20.dp), tint = cs.onSurfaceVariant)
    }
}

/** Donde aparecen los aparatos cercanos. */
@Composable private fun Plaza(mod: Modifier, abrir: (Hoja) -> Unit) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val h = LocalHapticFeedback.current
    val l = Zas.equipos.values.sortedWith(compareByDescending<Equipo> { it.id in Zas.ajustes.confianza }.thenBy { it.nombre.lowercase() })
    val radar = rememberInfiniteTransition(label = "radar"); val o by radar.animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "o")
    BoxWithConstraints(mod.fillMaxWidth()) {
        if (l.isEmpty()) {
            // Tu aparato en medio, buscando; el texto va abajo para que los aros no lo crucen
            val col = sabor(Zas.nodo.yo.id); val bajito = maxHeight < 260.dp; val ruedo = if (bajito) 110.dp else minOf(maxWidth, maxHeight - 110.dp, 300.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(ruedo), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) { for (i in 0..2) { val q = (o + i / 3f) % 1f; drawCircle(col.copy(alpha = .45f * (1 - q)), size.minDimension * (.17f + .33f * q), style = Stroke(2.dp.toPx())) } }
                    Vaso(Zas.nodo.yo.id, Zas.tipo, -1f, false, false, Modifier.fillMaxSize(if (bajito) .5f else .3f))
                }
                Text("Buscando aparatos cerca", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text("Abre Zas en el otro aparato y ya.", Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                Faltantes(); TextButton({ Zas.darApp() }) { Text("¿No tiene Zas? Pásasela") }
            }
        } else FlowRow(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalArrangement = Arrangement.Center) {
            for (e in l) key(e.clave) {
                var listo by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { listo = true }; val s by animateFloatAsState(if (listo) 1f else .4f, spring(.55f, 260f), label = "entra")
                @Suppress("UNUSED_EXPRESSION") Zas.pulso
                val t = Zas.traspasos.lastOrNull { (it.con.id.take(12) == e.clave) && (it.estado.vivo || System.currentTimeMillis() - it.fin < 2600) }
                val lado = if (l.size <= 2) 124.dp else 92.dp
                Column(Modifier.width(lado + 44.dp).padding(6.dp).graphicsLayer { scaleX = s; scaleY = s; alpha = s }.hundir(RoundedCornerShape(30.dp), largo = { h.performHapticFeedback(HapticFeedbackType.LongPress); abrir(Hoja.Aparato(e)) }) {
                    val vs = Zas.varios; if (vs != null) Zas.varios = if (e.clave in vs) vs - e.clave else vs + e.clave
                    else if (Zas.bandeja.isEmpty()) abrir(Hoja.Elegir(e)) else { if (Zas.ajustes.vibrar) h.performHapticFeedback(HapticFeedbackType.LongPress); Zas.enviar(e, Zas.bandeja.toList(), Modo(Zas.borra)) }
                }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val sel = Zas.varios?.contains(e.clave)
                    Box { Vaso(e.id, e.tipo, if (t != null && (t.estado == Estado.PASANDO || t.estado == Estado.LISTO)) t.fraccion else -1f, t != null && (t.estado == Estado.CONECTANDO || t.estado == Estado.ESPERANDO), t?.estado == Estado.LISTO, Modifier.size(lado).onGloballyPositioned { Vuelos.aparatos[e.clave] = it.boundsInRoot().center }.graphicsLayer { alpha = if (sel == false) .45f else 1f })
                        if (sel != null) Icon(if (sel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (sel) "Marcado" else "Sin marcar", Modifier.align(Alignment.TopEnd).size(32.dp).clip(CircleShape).background(cs.background).padding(2.dp), tint = if (sel) cs.primary else cs.onSurfaceVariant) }
                    Spacer(Modifier.height(6.dp)); Text(e.nombre.ifEmpty { "Zas" }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(when { t == null -> if (e.tipo == "nube") "Tu nube" else if (e.porRed || e.porQr) "Mismo Wi-Fi" else "Por Bluetooth"; t.pausado -> "En pausa"; t.estado == Estado.CONECTANDO -> "Conectando"; t.estado == Estado.ESPERANDO -> "Esperando"; t.estado == Estado.PASANDO -> "${(t.fraccion * 100).toInt()} %"; t.estado == Estado.LISTO -> "Listo"; else -> "No pasó" }, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

/** Dice qué está apagado o sin permiso, con el botón que lo arregla. */
@Composable private fun Faltantes() {
    val c = LocalContext.current; var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); n++ } }
    val pide = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { !it }) try { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) } catch (_: Exception) {}; Zas.refrescar() }
    key(n / 2) {
        val bt = c.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        fun ir(a: String) = try { c.startActivity(Intent(a)) } catch (_: Exception) {}
        when {
            Zas.ajustes.bienvenida -> {}
            !tiene(c, *permisosCerca()) -> TextButton({ pide.launch(permisosCerca()) }) { Text("Dar permiso de aparatos cercanos") }
            bt != null && !bt.isEnabled -> TextButton({ ir(Settings.ACTION_BLUETOOTH_SETTINGS) }) { Text("Encender Bluetooth") }
            !Zas.wifiPrendido -> TextButton({ ir(if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS) }) { Text("Encender Wi-Fi") }
            android.os.Build.VERSION.SDK_INT <= 30 && !androidx.core.location.LocationManagerCompat.isLocationEnabled(c.getSystemService(android.location.LocationManager::class.java)) -> TextButton({ ir(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }) { Text("Encender la ubicación") }
        }
    }
}

/** Con algo en la bandeja se puede elegir también a quien no está: queda en espera. */
@Composable private fun NoEstan() {
    val l = Zas.conocidos.entries.filter { it.key.take(12) !in Zas.equipos && it.key !in Zas.ajustes.bloqueados }.sortedByDescending { it.key in Zas.ajustes.confianza }.take(8); if (Zas.bandeja.isEmpty() || l.isEmpty()) return
    Column(Modifier.padding(horizontal = 8.dp)) { Text("No están cerca. Se manda cuando aparezcan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((id, q) in l) Row(Modifier.hundir(CircleShape) { Zas.esperar(id, q.first, q.second, Zas.bandeja.toList()) }.background(MaterialTheme.colorScheme.surface).padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Vaso(id, q.second, -1f, false, false, Modifier.size(34.dp).graphicsLayer { alpha = .55f }); Text(q.first, style = MaterialTheme.typography.labelLarge) } } }
}

@Composable private fun EnCurso() {
    if (SalaZas.activa) Tarjeta { Renglon(Icons.Rounded.Mic, "Walkie abierto", if (SalaZas.gente.isEmpty()) "Llamando a ${SalaZas.con}…" else "Con " + SalaZas.gente.joinToString(", "), fin = { TextButton({ SalaZas.colgar() }) { Text("Salir") } }) { Zas.dentro = Dentro.Sala } }
    if (Zas.web && Zas.webOculta) Tarjeta { Renglon(Icons.Rounded.PhotoLibrary, Zas.nodo.web.album?.nombre ?: "Sin app", if (Zas.nodo.web.album != null) "Álbum abierto, ${Zas.aportes} recibidas" else "La página sigue abierta", fin = { TextButton({ Zas.cerrarWeb() }) { Text("Cerrar") } }) { Zas.webOculta = false } }
    Zas.nReserva.let { for (x in Zas.reserva.lista().filter { it.borra > 0 && it.abierta == 0L }.take(3)) key(x.id) { Tarjeta { Renglon(Icons.Rounded.Timer, "${x.de} te mandó ${if (x.item.c == "foto") "una foto" else if (x.item.c == "video") "un video" else "un texto"} que se borra", "Se va a ver ${tiempo(x.borra)}. Ábrelo cuando estés listo.", fin = { TextButton({ Zas.fugaz = x }) { Text("Ver") } }) } } }
    if (Mudanza.plan != null || Mudanza.termino) TarjetaMudanza()
    for (p in Zas.espera) key(p.x) { if (!p.va) Tarjeta { Renglon(Icons.Rounded.Schedule, "Para ${p.nombre}, cuando aparezca", resumen(p.cosas.map { it.first }), fin = { IconButton({ Zas.yaNoEsperar(p) }) { Icon(Icons.Rounded.Close, "Ya no mandarlo") } }) } }
    NoEstan()
    @Suppress("UNUSED_EXPRESSION") Zas.pulso
    val cs = MaterialTheme.colorScheme; val l = Zas.traspasos.filter { !(it.modo.mudanza != null && it.envia) && !(it.modo.chat && !it.estado.vivo) && !(it.modo.borra > 0 && !it.envia && it.estado == Estado.LISTO) }.filter { it.estado.vivo && !(it.estado == Estado.ESPERANDO && !it.envia) || (!it.estado.vivo && System.currentTimeMillis() - it.fin < 9000 && it.estado != Estado.LISTO) || (it.estado == Estado.LISTO && !it.envia && System.currentTimeMillis() - it.fin < 9000) }.takeLast(3)
    LaunchedEffect(l.size, Zas.traspasos.size) { kotlinx.coroutines.delay(9200); Zas.pulso++ }
    val c = LocalContext.current
    for (t in l) key(t.x) { Tarjeta(relleno = PaddingValues(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when (t.estado) { Estado.LISTO -> "Llegó de ${t.con.nombre}"; Estado.CONECTANDO -> "Conectando con ${t.con.nombre}"; Estado.ESPERANDO -> "Esperando a que ${t.con.nombre} acepte"; Estado.PASANDO -> if (t.cortado) "Volviendo a conectar con ${t.con.nombre}" else if (t.pausaOtro) "${t.con.nombre} lo pausó" else if (t.pausaMia) "En pausa" else (if (t.con.id == "respaldo") "Guardando fotos en " else if (t.modo.mudanza != null) "Pasando todo de " else if (t.con.tipo == "enlace") "Subiendo " else if (t.envia) "Mandando a " else "Recibiendo de ") + t.con.nombre; else -> t.error ?: "No pasó" }, style = MaterialTheme.typography.titleMedium)
                Text(when (t.estado) { Estado.PASANDO -> if (t.pausado) "${peso(t.hecho - t.fuera)} de ${peso(t.total - t.fuera)}" else listOf("${peso(t.hecho - t.fuera)} de ${peso(t.total - t.fuera)}", if (t.velocidad > 0) "${peso(t.velocidad)}/s" + (if (t.via == "bluetooth") " por Bluetooth" else "") else "", cuanto(t.faltan)).filter { it.isNotEmpty() }.joinToString(", "); Estado.ESPERANDO -> t.pin?.let { "Debe ver el código $it" } ?: resumen(t.quedan); else -> resumen(t.quedan) }, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            if (t.sabePausar) IconButton({ Zas.nodo.pausar(t, !t.pausaMia) }) { Icon(if (t.pausaMia) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (t.pausaMia) "Seguir" else "Pausar") }
            if (t.estado.vivo) IconButton({ Zas.nodo.cancelar(t) }) { Icon(Icons.Rounded.Close, "Cancelar") }
            else if (t.lugares[0]?.let { Zas.mods[it] } == true) TextButton({ Acciones.aFunkVault(c, t.items[0], t.lugares[0]!!) }) { Text("Abrir en FunkVault") }
            else if (t.estado == Estado.LISTO && t.items.size == 1) TextButton({ Acciones.abrir(c, t.items[0], t.lugares[0]) }) { Text(if (t.items[0].c == "texto") "Copiar" else if (t.items[0].c == "wifi") "Guardar red" else "Abrir") }
        }
        if (t.estado == Estado.PASANDO && t.via == "bluetooth" && t.total - t.hecho > 1_500_000) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val on = Zas.wifiPrendido; Text(if (on) "Por Bluetooth va lento. Con el Wi-Fi encendido en los dos se cambia solo, aunque no haya internet." else "Por Bluetooth va lento. Enciende el Wi-Fi en los dos, aunque no haya internet, y se cambia solo.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            TextButton({ try { c.startActivity(Intent(if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)) } catch (_: Exception) {} }) { Text(if (on) "Elegir Wi-Fi" else "Encender Wi-Fi") } }
        if (t.estado == Estado.PASANDO) { val f by animateFloatAsState(t.fraccion, tween(200), label = "f"); LinearProgressIndicator({ f }, Modifier.fillMaxWidth().padding(top = 10.dp, end = 12.dp).height(6.dp), drawStopIndicator = {}) }
    } }
}

/** Abajo: qué se va a mandar. */
@Composable private fun Panel(abrir: (Hoja) -> Unit) {
    val cs = MaterialTheme.colorScheme; val c = LocalContext.current; val b = Zas.bandeja
    if (b.isEmpty()) Tarjeta(relleno = PaddingValues(14.dp)) { Text("¿Qué quieres mandar?", Modifier.padding(start = 8.dp, top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.titleMedium); Opciones(null, abrir) {} }
    else Tarjeta(relleno = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(resumen(b.map { it.item }), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); val p = b.sumOf { it.item.s }; Text((if (p > 0) peso(p) + ". " else "") + (if (Zas.varios != null) "Marca a quiénes" else "Toca a quién se lo mandas"), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
            IconButton({ b.clear(); Zas.borra = 0; Zas.varios = null; Zas.ligeras = false; Zas.liberar = false }) { Icon(Icons.Rounded.Close, "Quitar todo") }
        }
        LazyRow(Modifier.padding(vertical = 14.dp).onGloballyPositioned { val r = it.boundsInRoot(); Vuelos.bandeja = androidx.compose.ui.geometry.Offset(r.left + r.width * .2f, r.center.y) }, horizontalArrangement = Arrangement.spacedBy(10.dp)) { itemsIndexed(b.take(40)) { i, f ->
            Box(Modifier.size(76.dp).hundir(RoundedCornerShape(20.dp)) { if (i < b.size) b.removeAt(i) }.semantics { contentDescription = "Quitar ${f.item.n}" }) { Mini(f, f.item.c, Modifier.fillMaxSize()) { Miniaturas.de(c, f) }
                Icon(Icons.Rounded.Close, null, Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(Color(0x99000000)).padding(3.dp), tint = Color.White) } } }
        val vs = Zas.varios
        if (vs != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Grande("Cancelar", Modifier.weight(1f), suave = true) { Zas.varios = null }; Grande(if (vs.isEmpty()) "Marca a quiénes" else if (vs.size == 1) "Mandar a 1" else "Mandar a los ${vs.size}", Modifier.weight(1.5f), activo = vs.isNotEmpty()) { Zas.enviarAVarios() } }
        else { Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (b.any { it.item.c == "foto" && it.item.s >= 700_000 }) FilterChip(Zas.ligeras, { Zas.ligeras = !Zas.ligeras }, { Text("Fotos ligeras", Modifier.padding(vertical = 8.dp)) }, leadingIcon = { Icon(if (Zas.ligeras) Icons.Rounded.Check else Icons.Rounded.Compress, null) }, shape = CircleShape)
            if (Zas.borra == 0 && b.any { !it.item.enOferta }) FilterChip(Zas.liberar, { Zas.liberar = !Zas.liberar }, { Text("Borrar de aquí al llegar", Modifier.padding(vertical = 8.dp)) }, leadingIcon = { Icon(if (Zas.liberar) Icons.Rounded.Check else Icons.Rounded.DeleteSweep, null) }, shape = CircleShape)
            if (Zas.equipos.size > 1) FilterChip(false, { Zas.varios = emptySet() }, { Text("A varios", Modifier.padding(vertical = 8.dp)) }, leadingIcon = { Icon(Icons.Rounded.Groups, null) }, shape = CircleShape)
            if (b.all { it.item.c in setOf("foto", "video", "texto", "enlace") }) FilterChip(Zas.borra > 0, { abrir(Hoja.Borra) }, { Text(if (Zas.borra > 0) "Se ve ${tiempo(Zas.borra)} y se borra" else "Que se borre solo", Modifier.padding(vertical = 8.dp)) }, leadingIcon = { Icon(Icons.Rounded.Timer, null) }, shape = CircleShape) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Grande("Agregar", Modifier.weight(1f), suave = true) { abrir(Hoja.Elegir(null)) }; Grande("Enlace", Modifier.weight(1f), suave = true) { abrir(Hoja.Enlazar) }; Grande("Sin app", Modifier.weight(1f), suave = true) { Zas.abrirWeb() } } }
    }
}
