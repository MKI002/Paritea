package io.github.mki002.paritea.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun T(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, color: Color = pal.ink, bold: Int = 400,
    align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE, style: TextStyle = Body,
) = BasicText(
    text, modifier,
    style.copy(color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight(bold), textAlign = align),
    overflow = TextOverflow.Ellipsis, maxLines = lines,
)

/** All line icons, drawn from the same paths as the design. */
object Icons {
    const val DASH = "M3 13a8 8 0 1 1 16 0M11 13l3.5-4.5M5 17.5h12"
    const val MAIN = "M4 4h14v6H4ZM4 12h14v6H4ZM14.5 7v.01M14.5 15v.01"
    const val SHARES = "M3 5.5h6l2 2.5h8v9H3Z"
    const val DOCKER = "M3 11h16c0 4-3 6.5-7.5 6.5S3 15 3 11ZM6 8h3v3H6ZM10 8h3v3h-3ZM10 4.5h3V8h-3Z"
    const val VMS = "M3 4.5h16v10H3ZM8 18h6"
    const val MORE = "M4 6h14M4 11h14M4 16h14"
    const val BELL = "M6 10a6 6 0 0 1 12 0c0 5 2 6.5 2 6.5H4S6 15 6 10ZM10 20h4"
    const val FOLDER = "M3 6.5h6.5l2 2.5H21v10H3Z"
    const val SSD = "M4 5h16v14H4ZM8 9h8M8 13h5"
    const val USB = "M8 9h8v11H8ZM10 4h4v5h-4Z"
    const val HDD = "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM12 11.5a.5.5 0 1 0 0 1 .5.5 0 0 0 0-1ZM12 6.5a5.5 5.5 0 0 1 5.5 5.5"
    const val SEARCH = "M8 2.5a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11ZM12.5 12.5l3.5 3.5"
    const val PLAY = "M6 4v12l10-6Z"
    const val STOP = "M5 5h10v10H5Z"
    const val PAUSE = "M7 5v10M13 5v10"
    const val RESTART = "M16 10a6 6 0 1 1-2-4.5M16 2.5v4h-4"
    const val WEB = "M10 2.5a7.5 7.5 0 1 0 0 15 7.5 7.5 0 0 0 0-15ZM2.5 10h15M10 2.5c-5 5-5 10 0 15 5-5 5-10 0-15"
    const val LOGS = "M4 5h12M4 10h12M4 15h8"
    const val UPDATE = "M10 3v9M6 8.5l4 4 4-4M4 16.5h12"
    const val CROSS = "M5 5l10 10M15 5 5 15"
    const val DOWN = "M1.5 1.2 5.5 5.2l4-4"
    const val NEXT = "M1.5 1.5l5 5-5 5"
    const val TICK = "M4 10.5l4 4 8-9"
    const val ON_MARK = "M1.5 0.5v9L9.5 5Z"
    const val OFF_MARK = "M1 1h8v8H1Z"
    const val PAUSE_MARK = "M1.5 1h2.5v8H1.5ZM6 1h2.5v8H6Z"
}

@Composable
fun Line(path: String, box: Float, size: Dp, color: Color, modifier: Modifier = Modifier, stroke: Float = 2f, fill: Boolean = false) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.minDimension / box, Offset.Zero) {
            if (fill) drawPath(p, color)
            else drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A tap that makes the surface give way a little, like pressing something soft. */
fun Modifier.tap(label: String? = null, enabled: Boolean = true, squish: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed && squish) .96f else 1f, spring(.45f, 700f), label = "tap")
    graphicsLayer { scaleX = s; scaleY = s }
        .clickable(source, null, enabled, label, Role.Button, onClick)
}

val CardShape = RoundedCornerShape(8.dp)

@Composable
fun Modifier.card() = clip(CardShape).background(pal.card).border(1.dp, pal.line, CardShape)

@Composable
fun Tile(modifier: Modifier = Modifier, gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().card().padding(14.dp), Arrangement.spacedBy(gap), content = content)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    T(text, modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() }, 16.sp, bold = 700)

@Composable
fun Bar(fraction: Float, brush: Brush, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "bar")
    val track = pal.track
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(3.dp)).background(track)
            .drawBehind { drawRect(brush, size = Size(size.width * f, size.height)) },
    )
}

/** Unraid's outlined button with the red to orange border. */
@Composable
fun GradientButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.graphicsLayer { alpha = if (enabled) 1f else .5f }.tap(enabled = enabled, onClick = onClick)
            .heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp)).border(2.dp, Brand, RoundedCornerShape(6.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        Alignment.Center,
    ) { ButtonText(text) }
}

@Composable
private fun ButtonText(text: String) =
    T(text.uppercase(), size = 13.sp, color = pal.orange, bold = 700, align = TextAlign.Center, style = Body.copy(letterSpacing = 1.1.sp))

/** Fills while the finger stays down, so the array can't be stopped by an accidental tap. */
@Composable
fun HoldButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, onHeld: () -> Unit) {
    val fill = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val done by rememberUpdatedState(onHeld)
    Box(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(6.dp))
            .drawBehind { drawRect(Brand, size = Size(size.width * fill.value, size.height), alpha = .32f) }
            .border(2.dp, Brand, RoundedCornerShape(6.dp))
            .graphicsLayer { alpha = if (enabled) 1f else .5f }
            .testTag("hold")
            .semantics(mergeDescendants = true) { role = Role.Button; if (enabled) onLongClick(text) { done(); true } }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    val job = scope.launch {
                        fill.animateTo(1f, tween(1100, easing = LinearEasing))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        done()
                        fill.animateTo(0f, tween(300))
                    }
                    waitForUpOrCancellation()
                    if (fill.value < 1f && job.isActive) {
                        job.cancel()
                        scope.launch { fill.animateTo(0f, spring(.7f, 300f)) }
                    }
                }
            },
        Alignment.Center,
    ) { ButtonText(text) }
}

@Composable
fun CheckRow(text: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, boxFirst: Boolean = true, onChange: (Boolean) -> Unit) {
    val grow by animateFloatAsState(if (on) 1f else 0f, spring(.5f, 600f), label = "tick")
    val mark: @Composable () -> Unit = {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(4.dp)).background(if (on) Color(0xFFD9560B) else Color.Transparent)
                .border(if (on) 0.dp else 2.dp, if (on) Color.Transparent else pal.mute, RoundedCornerShape(4.dp)),
            Alignment.Center,
        ) { if (on) Line(Icons.TICK, 20f, 16.dp, Color.White, Modifier.graphicsLayer { scaleX = grow; scaleY = grow }, 2.6f) }
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 46.dp).toggleable(on, remember { MutableInteractionSource() }, null, enabled, Role.Checkbox, onChange)
            .padding(horizontal = 2.dp),
        if (boxFirst) Arrangement.spacedBy(10.dp) else Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        if (boxFirst) mark()
        T(text, Modifier.weight(1f, fill = false))
        if (!boxFirst) mark()
    }
}

/** A short hop for things that just changed. */
@Composable
fun hop(trigger: Any?): Float {
    val y = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(trigger) {
        if (first) { first = false; return@LaunchedEffect }
        y.animateTo(-5f, tween(130, easing = FastOutSlowInEasing))
        y.animateTo(0f, spring(.4f, 500f))
    }
    return y.value
}

@Composable
fun spin(on: Boolean): Float {
    if (!on) return 0f
    val t = rememberInfiniteTransition(label = "spin")
    val r by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "spin")
    return r
}

@Composable
fun Facts(facts: List<Pair<String, String>>, columns: Int, modifier: Modifier = Modifier) =
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        facts.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (k, v) ->
                    Column(Modifier.weight(1f)) { T(k, size = 13.sp, color = pal.mute); T(v, bold = 600) }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

@Composable
fun Quiet(text: String) = T(text, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp), color = pal.mute, align = TextAlign.Center)
