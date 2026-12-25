package com.lalocf.zas.ui

import android.os.Build
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lalocf.zas.*
import com.lalocf.zas.core.*
import kotlin.math.*

/** Cada aparato tiene su sabor de agua fresca y su forma, sacados de su id: siempre se ve igual. */
class Sabor(val claro: Color, val oscuro: Color)
private val sabores = listOf(Sabor(Color(0xFFD3224C), Color(0xFFFF5C7C)), Sabor(Color(0xFFE08A00), Color(0xFFFFB938)), Sabor(Color(0xFF4F9A14), Color(0xFF93D859)), Sabor(Color(0xFF0D7FC4), Color(0xFF5DB8F5)), Sabor(Color(0xFF7447D1), Color(0xFFAE8BFF)), Sabor(Color(0xFF00897B), Color(0xFF4FD1C1)))
private fun semilla(id: String) = id.take(6).toIntOrNull(16) ?: id.hashCode().absoluteValue
@Composable fun sabor(id: String) = sabores[semilla(id) % sabores.size].let { if (esOscuro()) it.oscuro else it.claro }
fun saborFijo(id: String): Int = sabores[semilla(id) % sabores.size].claro.toArgb()
fun petalos(id: String) = intArrayOf(8, 5, 6, 10, 4, 7)[(semilla(id) / 7) % 6]

@Composable fun esOscuro() = when (Zas.ajustes.tema) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }

@Composable fun Tema(contenido: @Composable () -> Unit) {
    val osc = esOscuro(); val c = LocalContext.current
    val col = if (Zas.ajustes.coloresSistema && Build.VERSION.SDK_INT >= 31) (if (osc) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c))
    else if (osc) darkColorScheme(primary = Color(0xFFFF5C7C), onPrimary = Color(0xFF2A0009), primaryContainer = Color(0xFF4A0A1C), onPrimaryContainer = Color(0xFFFFD9DF), background = Color.Black, onBackground = Color(0xFFF3F3F8), surface = Color(0xFF17171C), onSurface = Color(0xFFF3F3F8), surfaceVariant = Color(0xFF26262E), onSurfaceVariant = Color(0xFFA9AAB8), surfaceContainer = Color(0xFF17171C), surfaceContainerLow = Color(0xFF1B1B21), surfaceContainerHigh = Color(0xFF26262E), surfaceContainerHighest = Color(0xFF30303A), outline = Color(0xFF4B4C58), outlineVariant = Color(0xFF2C2D36), secondaryContainer = Color(0xFF3A1822), onSecondaryContainer = Color(0xFFFFD9DF))
    else lightColorScheme(primary = Color(0xFFD3224C), onPrimary = Color.White, primaryContainer = Color(0xFFFFDDE3), onPrimaryContainer = Color(0xFF5C0A20), background = Color(0xFFF4F5FA), onBackground = Color(0xFF17171D), surface = Color.White, onSurface = Color(0xFF17171D), surfaceVariant = Color(0xFFECEDF4), onSurfaceVariant = Color(0xFF5E5F6C), surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color(0xFFECEDF4), surfaceContainerHighest = Color(0xFFE2E3EC), outline = Color(0xFFB6B7C4), outlineVariant = Color(0xFFE2E3EC), secondaryContainer = Color(0xFFFFE6EA), onSecondaryContainer = Color(0xFF5C0A20))
    // Las barras del sistema siguen al tema de Zas, también cuando cambia con la app abierta
    LaunchedEffect(osc) { (c as? androidx.activity.ComponentActivity)?.let { a -> val e = if (osc) androidx.activity.SystemBarStyle.dark(0) else androidx.activity.SystemBarStyle.light(0, 0); a.enableEdgeToEdge(e, e); if (Build.VERSION.SDK_INT >= 29) a.window.isNavigationBarContrastEnforced = false } }
    val b = Typography()
    MaterialTheme(col, typography = b.copy(
        displaySmall = TextStyle(fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
        headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleMedium = b.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), bodyLarge = b.bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = b.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        labelLarge = b.labelLarge.copy(fontSize = 15.sp, letterSpacing = 0.sp), labelMedium = b.labelMedium.copy(fontSize = 13.sp, letterSpacing = 0.sp),
    ), content = { CompositionLocalProvider(LocalContentColor provides col.onBackground, content = contenido) })
}

/** Una flor de n pétalos suaves. */
class Flor(private val n: Int, private val hondo: Float = 0.075f) : Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) = Outline.Generic(camino(size))
    fun camino(s: Size) = Path().apply {
        val r = min(s.width, s.height) / 2 / (1 + hondo)
        for (i in 0..120) { val a = i / 120f * 2 * PI.toFloat() - PI.toFloat() / 2; val q = r * (1 + hondo * cos(n * a + n * PI.toFloat() / 2)); val x = s.width / 2 + q * cos(a); val y = s.height / 2 + q * sin(a); if (i == 0) moveTo(x, y) else lineTo(x, y) }
        close()
    }
}

fun iconoTipo(t: String): ImageVector = when (t) { "iphone" -> Icons.Rounded.PhoneIphone; "ipad", "tablet" -> Icons.Rounded.TabletAndroid; "pc", "mac" -> Icons.Rounded.Computer; "web" -> Icons.Rounded.Language; "nube" -> Icons.Rounded.Cloud; "enlace" -> Icons.Rounded.Link; else -> Icons.Rounded.PhoneAndroid }
fun iconoClase(c: String): ImageVector = when (c) { "foto" -> Icons.Rounded.Image; "video" -> Icons.Rounded.Movie; "app" -> Icons.Rounded.Android; "contacto" -> Icons.Rounded.Person; "texto" -> Icons.Rounded.Notes; "enlace" -> Icons.Rounded.Link; "lugar" -> Icons.Rounded.Place; "wifi" -> Icons.Rounded.Wifi; else -> Icons.Rounded.Description }

/**
 * El aparato como un vaso: mientras algo se manda, se va llenando.
 * [lleno] va de 0 a 1; negativo significa que no hay nada en curso.
 */
@Composable fun Vaso(id: String, tipo: String, lleno: Float, espera: Boolean, listo: Boolean, mod: Modifier = Modifier) {
    val col = sabor(id); val f = remember(id) { Flor(petalos(id)) }
    val nivel by animateFloatAsState(if (listo) 1f else lleno.coerceAtLeast(0f), tween(350, easing = LinearOutSlowInEasing), label = "nivel")
    val vivo = espera || (lleno in 0f..0.999f && !listo)
    val inf = if (vivo) rememberInfiniteTransition(label = "vaso") else null
    val ola = inf?.animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "ola")
    val giro = if (espera) inf?.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "giro") else null
    val fondoV = MaterialTheme.colorScheme.surface
    Box(mod.drawBehind {
        val p = f.camino(size)
        rotate(giro?.value ?: 0f) {
            drawPath(p, fondoV); drawPath(p, col.copy(alpha = if (lleno >= 0 || espera) .22f else 1f))
        }
        if (nivel > 0f && (lleno >= 0 || listo)) clipPath(p) {
            val y = size.height * (1 - nivel); val alto = if (vivo) size.height * .035f else 0f
            val agua = Path().apply { moveTo(0f, size.height); var x = 0f; while (x <= size.width + 6) { lineTo(x, y + alto * sin(x / size.width * 2 * PI.toFloat() * 1.3f + (ola?.value ?: 0f))); x += 6 }; lineTo(size.width, size.height); close() }
            drawPath(agua, col)
        }
    }, contentAlignment = Alignment.Center) {
        val sobre = if (lleno < 0 && !espera || nivel > .55f) (if (esOscuro()) Color(0xFF121216) else Color.White) else col
        Icon(if (listo) Icons.Rounded.Check else iconoTipo(tipo), null, Modifier.fillMaxSize(.4f), tint = sobre)
    }
}

/** Capa de arriba: las cosas que van volando de un lado a otro. */
@Composable fun CapaVuelos() {
    val c = LocalContext.current; val d = androidx.compose.ui.platform.LocalDensity.current; val lado = 64.dp
    for (v in Vuelos.lista.toList()) key(v) {
        val p = remember { Animatable(0f) }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(v.orden * 70L); p.animateTo(1f, tween(560, easing = CubicBezierEasing(.45f, 0f, .2f, 1f))); Vuelos.lista.remove(v) }
        val m = with(d) { lado.toPx() / 2 }; val alto = with(d) { 90.dp.toPx() }
        Mini(v, v.clase, Modifier.size(lado).graphicsLayer {
            val t = p.value; translationX = v.de.x + (v.a.x - v.de.x) * t - m; translationY = v.de.y + (v.a.y - v.de.y) * t - alto * sin(PI.toFloat() * t) - m
            val e = 1f - .62f * t; scaleX = e; scaleY = e; rotationZ = (if (v.orden % 2 == 0) 14f else -14f) * sin(PI.toFloat() * t); alpha = if (t == 0f) 0f else if (t > .85f) (1f - t) / .15f else 1f
        }.clip(RoundedCornerShape(18.dp))) { v.f?.let { Miniaturas.de(c, it) } ?: Miniaturas.deTexto(v.mini) }
    }
}

/** Botones y renglones que se hunden un poco al tocarlos. */
@Composable fun Modifier.hundir(forma: Shape = RoundedCornerShape(24.dp), activo: Boolean = true, largo: (() -> Unit)? = null, tocar: () -> Unit): Modifier {
    val i = remember { MutableInteractionSource() }; val p by i.collectIsPressedAsState(); val e by animateFloatAsState(if (p) .95f else 1f, spring(.6f, 700f), label = "hundir")
    return this.graphicsLayer { scaleX = e; scaleY = e }.clip(forma).combinedClickable(i, ripple(), activo, role = Role.Button, onLongClick = largo, onClick = tocar)
}

@Composable fun Tarjeta(mod: Modifier = Modifier, relleno: PaddingValues = PaddingValues(0.dp), c: @Composable ColumnScope.() -> Unit) = Column(mod.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surface).padding(relleno), content = c)

@Composable fun Renglon(icono: ImageVector?, titulo: String, detalle: String? = null, color: Color = MaterialTheme.colorScheme.primary, fin: @Composable (() -> Unit)? = null, tocar: (() -> Unit)? = null) {
    Row((if (tocar != null) Modifier.clickable(onClick = tocar) else Modifier).fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (icono != null) Icon(icono, null, Modifier.size(24.dp), tint = color)
        Column(Modifier.weight(1f)) { Text(titulo, style = MaterialTheme.typography.bodyLarge); if (detalle != null) Text(detalle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        fin?.invoke()
    }
}
@Composable fun Interruptor(titulo: String, detalle: String?, v: Boolean, f: (Boolean) -> Unit) = Row(Modifier.toggleable(v, role = Role.Switch, onValueChange = f).fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Column(Modifier.weight(1f)) { Text(titulo, style = MaterialTheme.typography.bodyLarge); if (detalle != null) Text(detalle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }; Switch(v, null)
}
@Composable fun Raya() = HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable fun Grande(t: String, mod: Modifier = Modifier, suave: Boolean = false, activo: Boolean = true, f: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(mod.heightIn(min = 54.dp).hundir(RoundedCornerShape(27.dp), activo, tocar = f).background(if (suave) cs.surfaceContainerHigh else if (activo) cs.primary else cs.surfaceContainerHigh).padding(horizontal = 22.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(t, style = MaterialTheme.typography.titleMedium, color = if (suave || !activo) cs.onSurface else cs.onPrimary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Foto en miniatura si la hay; si no, el dibujo de su clase. */
@Composable fun Mini(clave: Any?, clase: String, mod: Modifier, cargar: () -> android.graphics.Bitmap?) {
    var b by remember(clave) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(clave) { if (clase == "foto" || clase == "video") Zas.fondo.execute { val x = try { cargar()?.asImageBitmap() } catch (_: Exception) { null }; Zas.principal.post { b = x } } }
    Box(mod.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val x = b; if (x != null) Image(x, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(iconoClase(clase), null, Modifier.fillMaxSize(.46f), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable fun Qr(t: String, mod: Modifier, desc: String) {
    val m = remember(t) { com.google.zxing.qrcode.encoder.Encoder.encode(t, com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M).matrix }
    Canvas(mod.clip(RoundedCornerShape(24.dp)).background(Color.White).padding(18.dp).aspectRatio(1f).semantics { contentDescription = desc }) {
        val k = size.width / m.width
        for (y in 0 until m.height) { var x = 0; while (x < m.width) { if (m.get(x, y).toInt() == 1) { var z = x; while (z < m.width && m.get(z, y).toInt() == 1) z++; drawRect(Color.Black, Offset(x * k, y * k), Size((z - x) * k + .3f, k + .3f)); x = z } else x++ } }
    }
}

fun cuanto(s: Long) = when { s < 0 -> ""; s < 60 -> "faltan $s s"; s < 3600 -> "faltan ${s / 60} min"; else -> "faltan ${s / 3600} h ${s % 3600 / 60} min" }

fun hace(t: Long): String { val m = (System.currentTimeMillis() - t) / 60_000
    return when { m < 1 -> "hace un momento"; m < 60 -> "hace $m min"; m < 1440 -> "hace ${m / 60} h"; m < 2880 -> "ayer"; else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale("es")).format(java.util.Date(t)) } }
