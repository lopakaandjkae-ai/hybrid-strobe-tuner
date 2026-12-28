package com.tuner.hybrid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt

private val Bg = Color(0xFF0B0D10)
private val Panel = Color(0xFF14181E)
private val Red = Color(0xFFFF3B30)
private val Green = Color(0xFF00E676)
private val Dim = Color(0xFF6B7280)
private val Names = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
private const val IN_TUNE = 2f

@Composable
fun TunerScreen(pitch: Float?, granted: Boolean, onAllowMic: () -> Unit) {
    var a4 by rememberSaveable { mutableStateOf(440) }
    val midi = pitch?.let { 69f + 12f * log2(it / a4) }
    val note = midi?.roundToInt()
    val cents = if (midi != null && note != null) (midi - note) * 100f else null
    val inTune = cents != null && abs(cents) <= IN_TUNE
    val accent = when {
        cents == null -> Dim
        inTune -> Green
        else -> Red
    }

    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.weight(1.3f).window(inTune)) {
            Dial(cents, accent)
            Row(Modifier.align(Alignment.TopCenter), verticalAlignment = Alignment.Bottom) {
                Text(
                    note?.let { Names[Math.floorMod(it, 12)] } ?: "—",
                    color = accent, fontSize = 88.sp, fontWeight = FontWeight.Bold
                )
                if (note != null) Text(
                    "${Math.floorDiv(note, 12) - 1}",
                    color = accent, fontSize = 34.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Text(pitch?.let { String.format(Locale.US, "%.2f Hz", it) } ?: "--.-- Hz",
                color = Color.White, fontSize = 22.sp)
            Text(cents?.let { String.format(Locale.US, "%+.1f cents", it) } ?: "--.- cents",
                color = accent, fontSize = 22.sp)
        }
        Box(Modifier.weight(1f).window(inTune)) { Strobe(cents, accent) }
        if (!granted) Button(onClick = onAllowMic) { Text("Allow microphone") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { a4 = (a4 - 1).coerceIn(435, 445) }, enabled = a4 > 435) {
                Text("−", fontSize = 22.sp)
            }
            Text("A4 = $a4 Hz", color = Color.White, fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 20.dp))
            OutlinedButton(onClick = { a4 = (a4 + 1).coerceIn(435, 445) }, enabled = a4 < 445) {
                Text("+", fontSize = 22.sp)
            }
        }
    }
}

/** A tuner "window": tinted with a glowing green border when in tune. */
private fun Modifier.window(inTune: Boolean): Modifier {
    val shape = RoundedCornerShape(18.dp)
    return fillMaxWidth()
        .border(4.dp, if (inTune) Green.copy(alpha = 0.3f) else Color.Transparent, shape)
        .padding(4.dp)
        .background(if (inTune) lerp(Panel, Green, 0.14f) else Panel, shape)
        .border(2.dp, if (inTune) Green else Color.White.copy(alpha = 0.08f), shape)
        .padding(8.dp)
        .clipToBounds()
}

@Composable
private fun Dial(cents: Float?, accent: Color) {
    val needle by animateFloatAsState((cents ?: 0f).coerceIn(-50f, 50f), animationSpec = spring(dampingRatio = 1f, stiffness = 60f), label = "needle")
    Canvas(Modifier.fillMaxSize()) {
        val pivot = Offset(size.width / 2, size.height - 12.dp.toPx())
        val r = minOf(size.width * 0.55f, size.height * 0.62f)
        // -50..+50 cents spans -60..+60 degrees from vertical
        for (c in -50..50 step 5) {
            val long = c % 25 == 0
            rotate(c * 1.2f, pivot) {
                drawLine(
                    if (c == 0) Green else Dim,
                    Offset(pivot.x, pivot.y - r),
                    Offset(pivot.x, pivot.y - r + (if (long) 22 else 11).dp.toPx()),
                    strokeWidth = (if (long) 3.dp else 1.5.dp).toPx()
                )
            }
        }
        rotate(needle * 1.2f, pivot) {
            drawLine(accent, pivot, Offset(pivot.x, pivot.y - r + 6.dp.toPx()),
                strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(accent, 9.dp.toPx(), pivot)
    }
    Box(Modifier.fillMaxSize()) {
        Text("♭ −50", color = Dim, modifier = Modifier.align(Alignment.BottomStart))
        Text("+50 ♯", color = Dim, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun Strobe(cents: Float?, accent: Color) {
    val latest by rememberUpdatedState(cents)
    // Each row's position, in stripe cycles of the top row (0 = lined up)
    var phases by remember { mutableStateOf(List(4) { it * 0.23f }) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            val c = latest ?: continue
            phases = phases.mapIndexed { band, p ->
                if (abs(c) <= IN_TUNE) {
                    // Glide the shortest way into line, then stay locked
                    val gap = if (p > 0.5f) 1f - p else -p
                    (p + gap * (dt * 6f).coerceAtMost(1f)).mod(1f)
                } else {
                    // Flat drifts left, sharp drifts right, each row at its own speed
                    val speed = 0.03f * (0.6f + 0.35f * band)
                    (p + c.coerceIn(-50f, 50f) * speed * dt).mod(1f)
                }
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val base = size.width / 4f
        val row = size.height / 4f
        for (band in 0..3) {
            val period = base / (1 shl band)
            var x = (phases[band] * base).mod(period) - period
            while (x < size.width) {
                drawRect(
                    accent.copy(alpha = 1f - band * 0.14f),
                    topLeft = Offset(x, band * row + 3.dp.toPx()),
                    size = Size(period / 2, row - 6.dp.toPx())
                )
                x += period
            }
        }
    }
}
