package com.lalocf.zas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lalocf.zas.*
import com.lalocf.zas.core.*

@Composable fun PantallaRecuadro(a: Recuadro) = Tema {
    val cs = MaterialTheme.colorScheme
    BackHandler { a.salir() }
    var sube by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { sube = true }
    val velo by animateFloatAsState(if (sube) .4f else 0f, tween(220), label = "velo")
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = velo)).clickable(remember { MutableInteractionSource() }, null) { a.salir() }, contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(sube, enter = slideInVertically(spring(.85f, 380f)) { it } + fadeIn(tween(150))) {
            // Nunca pasa de poco menos de media pantalla
            Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .48f).coerceAtLeast(300f).dp).clickable(remember { MutableInteractionSource() }, null) {},
                shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp), color = cs.surfaceContainerLow) {
                Column(Modifier.animateContentSize(spring(.9f, 400f)).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 16.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).size(38.dp, 4.dp).clip(CircleShape).background(cs.outline))
                    Spacer(Modifier.height(12.dp))
                    @Suppress("UNUSED_EXPRESSION") Zas.pulso
                    if (a.destino != null || a.viendo) Avance(a) else Elegir(a)
                }
            }
        }
    }
    Zas.entrante?.let { HojaOferta(it) } ?: Zas.pedido?.let { HojaPedido(it) }
    Pidiendo.pide?.let { HojaPideVivo(it) }
}

@Composable private fun ColumnScope.Elegir(a: Recuadro) {
    val cs = MaterialTheme.colorScheme; var todos by remember { mutableStateOf(false) }
    Text(if (a.leyendo) "Preparando…" else "Mandar " + resumen(a.cosas.map { it.item }), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    val bytes = a.cosas.sumOf { it.item.s }
    if (bytes > 0) Text(peso(bytes), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    val cerca = Zas.equipos.values.sortedWith(compareByDescending<Equipo> { it.id in Zas.ajustes.confianza }.thenBy { it.nombre.lowercase() })
    val enlazados = Zas.ajustes.confianza.keys
    // Primero solo los enlazados; los que no están cerca se ven apagados y el envío los espera
    val lista = if (todos || enlazados.isEmpty()) cerca else cerca.filter { it.id in enlazados }
    val lejos = if (enlazados.isEmpty()) emptyList() else Zas.ajustes.confianza.entries.filter { it.key.take(12) !in Zas.equipos && it.key.length == 16 }.map { Equipo(it.key, it.value, Zas.conocidos[it.key]?.second ?: "") }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        if (lista.isEmpty() && lejos.isEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp); Text("Buscando aparatos cerca. Abre Zas en el otro.", color = cs.onSurfaceVariant) }
        else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (e in lista) key(e.clave) { Aparato(e, true, !a.leyendo) { a.mandar(e.id, e.nombre, e.tipo) } }
            for (e in lejos) key("l" + e.id) { Aparato(e, false, !a.leyendo) { a.mandar(e.id, e.nombre, e.tipo) } }
        }
        if (enlazados.isEmpty()) Text("Para que solo salga tu otro teléfono, márcalo de confianza en Zas.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        else if (!todos && cerca.any { it.id !in enlazados }) TextButton({ todos = true }) { Text("Otros aparatos cerca") }
    }
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Grande("Cancelar", Modifier.weight(1f), suave = true) { a.finish() }
        Grande("Más opciones", Modifier.weight(1f), suave = true, activo = !a.leyendo) { a.masOpciones() }
    }
}

@Composable private fun Aparato(e: Equipo, aqui: Boolean, activo: Boolean, tocar: () -> Unit) {
    var listo by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { listo = true }; val s by animateFloatAsState(if (listo) 1f else .5f, spring(.55f, 260f), label = "entra")
    Column(Modifier.width(96.dp).graphicsLayer { scaleX = s; scaleY = s; alpha = if (aqui) 1f else .55f }.hundir(RoundedCornerShape(24.dp), activo = activo, tocar = tocar).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(66.dp))
        Spacer(Modifier.height(6.dp)); Text(e.nombre.ifEmpty { "Zas" }, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!aqui) Text("No está cerca", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun ColumnScope.Avance(a: Recuadro) {
    val cs = MaterialTheme.colorScheme; val c = LocalContext.current
    // El envío cambia por dentro sin avisarle a Compose: sin esto el avance se queda congelado
    @Suppress("UNUSED_EXPRESSION") Zas.pulso
    val l = a.traspasos(); SideEffect { if (a.viendo) a.vistos.addAll(l) }
    val vivos = l.filter { it.estado.vivo }
    val espera = a.destino != null && l.isEmpty() && Zas.espera.any { it.id.take(12) == a.destino && !it.va }
    // Al terminar bien un envío, se quita solo
    val termino = a.destino != null && l.isNotEmpty() && l.all { it.estado == Estado.LISTO }
    LaunchedEffect(termino) { if (termino) { kotlinx.coroutines.delay(2200); a.finish() } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        if (l.isEmpty()) Row(Modifier.padding(vertical = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (espera) Icon(Icons.Rounded.Schedule, null, Modifier.size(30.dp), tint = cs.primary) else if (a.destino != null) CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
            Text(if (espera) "${a.nombreDestino} no está cerca. Se le manda en cuanto aparezca" else if (a.destino != null) "Buscando a ${a.nombreDestino}…" else "No hay nada pasando", style = MaterialTheme.typography.titleMedium)
        }
        for (t in l) key(t.x) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Vaso(t.con.id, t.con.tipo, if (t.estado == Estado.PASANDO || t.estado == Estado.LISTO) t.fraccion else -1f, t.estado == Estado.CONECTANDO || t.estado == Estado.ESPERANDO, t.estado == Estado.LISTO, Modifier.size(62.dp))
                Column(Modifier.weight(1f)) {
                    Text(when (t.estado) { Estado.LISTO -> if (t.envia) "Le llegó a ${t.con.nombre}" else "Llegó de ${t.con.nombre}"; Estado.CONECTANDO -> "Conectando con ${t.con.nombre}"; Estado.ESPERANDO -> "Esperando a que ${t.con.nombre} acepte"; Estado.PASANDO -> if (t.cortado) "Volviendo a conectar" else if (t.pausado) "En pausa" else (if (t.envia) "Mandando a " else "Recibiendo de ") + t.con.nombre; else -> t.error ?: "No pasó" }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    Text(when (t.estado) { Estado.PASANDO -> listOf("${peso(t.hecho - t.fuera)} de ${peso(t.total - t.fuera)}", if (t.velocidad > 0) "${peso(t.velocidad)}/s" else "", cuanto(t.faltan)).filter { it.isNotEmpty() }.joinToString(", "); Estado.ESPERANDO -> t.pin?.let { "Debe ver el código $it" } ?: resumen(t.quedan); else -> resumen(t.quedan) }, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
                if (t.sabePausar) IconButton({ Zas.nodo.pausar(t, !t.pausaMia) }) { Icon(if (t.pausaMia) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (t.pausaMia) "Seguir" else "Pausar") }
            }
            if (t.estado == Estado.PASANDO) { val f by animateFloatAsState(t.fraccion, tween(200), label = "f"); LinearProgressIndicator({ f }, Modifier.fillMaxWidth().height(8.dp), drawStopIndicator = {}) }
            if (t.estado == Estado.LISTO && !t.envia && t.items.size == 1 && t.modo.borra == 0) TextButton({ Acciones.abrir(c, t.items[0], t.lugares[0]); a.finish() }) { Text(if (t.items[0].c == "texto") "Copiar" else "Abrir") }
        }
    }
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val sigue = vivos.isNotEmpty() || a.destino != null && l.isEmpty()
        if (sigue) Grande("Cancelar", Modifier.weight(1f), suave = true) {
            vivos.forEach { Zas.nodo.cancelar(it) }
            Zas.espera.filter { it.id.take(12) == a.destino }.toList().forEach { Zas.yaNoEsperar(it) }
            a.finish()
        }
        Grande(if (sigue) "Salir" else "Cerrar", Modifier.weight(1f)) { if (sigue) a.salir() else a.finish() }
    }
}

/** En Ajustes: lo necesario para que Zas se vea y aparezca como Quick Share. */
@Composable fun SiempreVisible() {
    val c = LocalContext.current; var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); n++ } }
    key(n) {
        val v = Zas.ajustes.ven; val duerme = Recuadro.duerme(c); val solo = Recuadro.puedeSalirSolo(c)
        Renglon(Icons.Rounded.Visibility, if (v == Ven.TODOS || v == Ven.DIEZ || v != Ven.NADIE && Zas.ajustes.siempre) "Te ven aunque Zas esté cerrada" else if (v == Ven.NADIE) "Ahora no te ve nadie" else "Solo te ven con Zas abierta",
            "Con “Todos” o “Todos por 10 minutos” queda un aviso fijo pequeño y también vuelve al prender el teléfono")
        Raya()
        Renglon(Icons.Rounded.BatteryChargingFull, if (duerme) "Que el teléfono no la duerma" else "El teléfono ya no la duerme", if (duerme) "Toca y elige Permitir. En Samsung evita que deje de aparecer" else null, fin = { if (!duerme) Icon(Icons.Rounded.CheckCircle, "Listo", tint = MaterialTheme.colorScheme.primary) }) { if (duerme) Recuadro.queNoDuerma(c) }
        Raya()
        Renglon(Icons.Rounded.VerticalAlignBottom, if (solo) "El recuadro sale solo al recibir" else "Que el recuadro salga solo al recibir", if (solo) null else "Toca y activa “Mostrar sobre otras apps” para Zas. Sin eso, se abre al tocar el aviso", fin = { if (solo) Icon(Icons.Rounded.CheckCircle, "Listo", tint = MaterialTheme.colorScheme.primary) }) { if (!solo) Recuadro.pedirSalirSolo(c) }
    }
}
