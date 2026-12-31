package com.lalocf.zas.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lalocf.zas.*
import com.lalocf.zas.core.*

private fun que(tan: Float) = when { tan > .84f -> "Lo tienes al lado"; tan > .64f -> "A unos pasos"; tan > .4f -> "Cerca, en el mismo lugar"; else -> "Lejos, apenas se siente" }

/** Todos los aparatos que conoces: los que están aquí y dónde viste a los demás. */
@Composable fun HojaAparatos(ir: (Hoja?) -> Unit) = Base({ ir(null) }) {
    Text("Ubicar", style = MaterialTheme.typography.headlineSmall)
    val cerca = Zas.equipos.values.filter { it.tipo != "nube" }.sortedBy { it.nombre.lowercase() }; val ids = cerca.map { it.clave }.toSet()
    val lejos = (Zas.conocidos.map { Equipo(it.key, it.value.first, it.value.second) } + Zas.ajustes.confianza.filter { it.key !in Zas.conocidos }.map { Equipo(it.key, it.value, "") }).filter { it.clave !in ids && it.id !in Zas.ajustes.bloqueados }.sortedByDescending { Rastro.vistos[it.id]?.t ?: 0 }.take(20)
    Text(if (cerca.isEmpty() && lejos.isEmpty()) "Aquí van a salir los aparatos con los que compartas. Abre Zas en el otro para empezar." else "Elige cuál quieres encontrar.", Modifier.padding(top = 4.dp, bottom = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (e in cerca + lejos) key(e.clave) { val v = Rastro.vistos[e.id]
        Row(Modifier.fillMaxWidth().hundir(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)) { ir(Hoja.Ubicar(e)) }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Vaso(e.id, e.tipo, -1f, false, false, Modifier.size(52.dp))
            Column(Modifier.weight(1f)) { Text(e.nombre.ifEmpty { "Zas" }, style = MaterialTheme.typography.titleMedium); Text(if (e.clave in ids) "Está cerca" else if (v == null) "No está cerca" else "Visto ${hace(v.t)}" + if (v.la != null) ", con lugar en el mapa" else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
}

/** El vaso se llena conforme te acercas. */
@Composable fun HojaUbicar(e0: Equipo, ir: (Hoja?) -> Unit) = Base({ Zas.dejarDeSonar(); ir(null) }) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme; val hap = LocalHapticFeedback.current; val e = Zas.equipos[e0.clave] ?: e0
    var nivel by remember { mutableFloatStateOf(0f) }; var viva by remember { mutableStateOf(false) }; var rumbo by remember { mutableIntStateOf(0) }
    LaunchedEffect(e0.clave) { while (true) { val s = Rastro.senales[e0.clave]; viva = s?.viva == true; if (viva) { nivel = s!!.nivel; rumbo = s.rumbo() }; kotlinx.coroutines.delay(250) } }
    // Como un detector: vibra más seguido entre más cerca
    LaunchedEffect(e0.clave) { while (true) { kotlinx.coroutines.delay((1500 - 1250 * nivel).toLong().coerceAtLeast(180)); if (viva && nivel > .3f && Zas.ajustes.vibrar) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
    DisposableEffect(e0.clave) { onDispose { Zas.dejarDeSonar() } }
    val v = Rastro.vistos[e.id]; val aqui = e.clave in Zas.equipos
    Text(e.nombre.ifEmpty { "Zas" }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
        val col = sabor(e.id); val s = Zas.sonando?.estado == "sonando"
        if (s) { val o by rememberInfiniteTransition(label = "suena").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "o")
            Canvas(Modifier.size(250.dp)) { for (i in 0..1) { val q = (o + i / 2f) % 1f; drawCircle(col.copy(alpha = .5f * (1 - q)), size.minDimension * (.36f + .14f * q), style = Stroke(4.dp.toPx())) } } }
        Vaso(e.id, e.tipo, if (viva) nivel.coerceAtMost(.99f) else 0f, false, false, Modifier.size(180.dp))
    }
    AnimatedContent(if (viva) que(nivel) else if (aqui) "Está en tu mismo Wi-Fi" else "No está cerca", Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, label = "que") { Text(it, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
    Text(when { viva && rumbo > 0 -> "Te estás acercando"; viva && rumbo < 0 -> "Te estás alejando"; viva -> "Camina despacio: el vaso se llena cuando te acercas"; aqui -> "No se siente su Bluetooth, así que no sé qué tan cerca. Hazlo sonar"; v != null -> "Lo viste ${hace(v.t)}"; else -> "Zas lo ubica cuando tiene la app abierta y el Bluetooth encendido" },
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 18.dp), color = cs.onSurfaceVariant, textAlign = TextAlign.Center)

    if (aqui) { HaciaDonde(e0.clave, sabor(e.id)); val s = Zas.sonando?.takeIf { it.clave == e.clave }?.estado
        Grande(when (s) { "llamando" -> "Llamando…"; "sonando" -> "Dejar de sonar"; else -> "Hacer sonar" }, Modifier.fillMaxWidth(), suave = s == "sonando", activo = s != "llamando") { if (s == "sonando") Zas.dejarDeSonar() else Zas.hacerSonar(e) }
        when (s) { "no" -> "${e.nombre} no te tiene de confianza. En ese aparato, deja presionado el tuyo y activa “De confianza”"; "viejo" -> "${e.nombre} tiene una versión vieja de Zas. Actualízala"; "fallo" -> "No se pudo avisar. Acércate un poco más"; "listo" -> "Ya lo encontraron"; else -> null }?.let { Text(it, Modifier.fillMaxWidth().padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, color = if (s == "listo") cs.primary else cs.error, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(10.dp))
    }
    if (v?.la != null) { Grande(if (aqui) "Ver el lugar en el mapa" else "Ver dónde lo vi", Modifier.fillMaxWidth(), suave = aqui) { Rastro.abrirMapa(c, e.id, e.nombre) }; Spacer(Modifier.height(10.dp)) }
    var recuerda by remember { mutableStateOf(Zas.ajustes.recordar) }
    val pide = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) { Zas.ajustes.recordar = true; recuerda = true; Rastro.anotarYa() } else Zas.decir("Hace falta el permiso de ubicación para anotar el lugar") }
    Interruptor("Recordar dónde lo vi", "Anota en el mapa dónde estabas la última vez que apareció. Se queda en este teléfono.", recuerda) { si -> if (!si) { Zas.ajustes.recordar = false; recuerda = false } else if (tiene(c, Manifest.permission.ACCESS_COARSE_LOCATION)) { Zas.ajustes.recordar = true; recuerda = true; Rastro.anotarYa() } else pide.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    if (aqui && e.tipo != "nube") { val l = remember { mutableStateListOf<Pair<Boolean, String>>() }; var va by remember { mutableStateOf(false) }
        Renglon(Icons.Rounded.NetworkCheck, "Probar la conexión", if (l.isEmpty()) "Dice por dónde se pueden ver y qué falta encender" else null) { if (!va) { l.clear(); va = true; Zas.probar(e) { b, t -> l.add(b to t) }; Zas.principal.postDelayed({ va = false }, 4000) } }
        for ((b, t) in l) Row(Modifier.padding(horizontal = 20.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(if (b) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, if (b) "Bien" else "Falta", Modifier.size(20.dp), tint = if (b) sabor("000002") else cs.error); Text(t, style = MaterialTheme.typography.bodyMedium) }
        if (l.isNotEmpty()) TextButton({ Acciones.copiar(c, Bitacora.todo(c)); Zas.decir("Registro copiado") }, Modifier.padding(start = 8.dp)) { Text("Copiar el registro") } }
}

/** La flecha: se da una vuelta y se anota por dónde llega más fuerte, con el giroscopio. Sin permisos. */
@Composable private fun HaciaDonde(clave: String, color: Color) {
    val c = LocalContext.current; val cs = MaterialTheme.colorScheme
    val sm = remember { c.getSystemService(SensorManager::class.java) }
    val giro = remember { sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) }; val gravedad = remember { sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) }
    if (sm == null || giro == null || gravedad == null) return
    var va by remember { mutableStateOf(false) }; var vuelta by remember { mutableIntStateOf(0) }
    if (!va) { Grande("Buscar hacia dónde está", Modifier.fillMaxWidth(), suave = true) { va = true }; Spacer(Modifier.height(10.dp)); return }
    var rumbo by remember { mutableFloatStateOf(0f) }; var cubierto by remember { mutableFloatStateOf(0f) }; var hacia by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(vuelta) {
        rumbo = 0f
        val oye = object : SensorEventListener {
            var arriba = floatArrayOf(0f, 0f, 1f); var antes = 0L
            override fun onSensorChanged(e: SensorEvent) {
                if (e.sensor.type == Sensor.TYPE_GRAVITY) { val n = kotlin.math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]); if (n > 1f) arriba = floatArrayOf(e.values[0] / n, e.values[1] / n, e.values[2] / n); return }
                // Lo que se giró alrededor de la vertical desde la lectura anterior, en el sentido del reloj
                if (antes > 0) rumbo -= Math.toDegrees(((e.values[0] * arriba[0] + e.values[1] * arriba[1] + e.values[2] * arriba[2]) * (e.timestamp - antes) * 1e-9)).toFloat()
                antes = e.timestamp
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(oye, gravedad, SensorManager.SENSOR_DELAY_GAME); sm.registerListener(oye, giro, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(oye) }
    }
    LaunchedEffect(vuelta) {
        val b = Brujula(); var visto = 0L; cubierto = 0f; hacia = null
        while (true) { val s = Rastro.senales[clave]; if (s != null && s.cuando != visto) { visto = s.cuando; b.anota(rumbo, s.crudo); cubierto = b.cubierto; hacia = b.hacia() }; kotlinx.coroutines.delay(60) }
    }
    Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(progress = { cubierto }, modifier = Modifier.size(120.dp), color = color, strokeWidth = 7.dp)
        val h = hacia
        if (h != null) Icon(Icons.Rounded.Navigation, "Por allá", Modifier.size(70.dp).graphicsLayer { rotationZ = h - rumbo }, tint = color) else Icon(Icons.Rounded.Autorenew, null, Modifier.size(44.dp), tint = cs.onSurfaceVariant)
    }
    Text(if (hacia != null) "La flecha señala por dónde pega más fuerte. Camina unos pasos y da otra vuelta para afinar" else if (cubierto < .75f) "Con el teléfono frente a ti, da una vuelta completa despacio" else "Se siente parejo por todos lados. Aléjate de paredes o metal y sigue girando",
        Modifier.fillMaxWidth().padding(vertical = 8.dp), color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { TextButton({ vuelta++ }) { Text("Empezar de nuevo") }; TextButton({ va = false }) { Text("Quitar la flecha") } }
}

/** Alguien está buscando este teléfono. */
@Composable fun HojaTimbre(t: Timbre) = Base({ t.callar() }) {
    val giro by rememberInfiniteTransition(label = "t").animateFloat(-9f, 9f, infiniteRepeatable(tween(110, easing = LinearEasing), RepeatMode.Reverse), label = "g")
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) { Vaso(Zas.nodo.yo.id, Zas.tipo, -1f, false, false, Modifier.size(120.dp).graphicsLayer { rotationZ = giro }) }
    Text("${t.con.nombre} busca este teléfono", Modifier.fillMaxWidth().padding(bottom = 18.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Grande("Aquí está", Modifier.fillMaxWidth()) { t.callar() }
}
