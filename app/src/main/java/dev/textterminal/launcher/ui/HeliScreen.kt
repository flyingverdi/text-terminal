package dev.textterminal.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.SymaChannel
import dev.textterminal.core.SymaFrame
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

object HeliTags {
    const val SCREEN = "heli"
    const val THROTTLE = "heli_throttle"
    const val STICK = "heli_stick"
    const val READOUT = "heli_readout"
    const val CUT = "heli_cut"
    const val EXIT = "heli_exit"
    const val TRIM_LEFT = "heli_trim_left"
    const val TRIM_RIGHT = "heli_trim_right"
}

/**
 * Flies a Syma S107G. The left bar is the throttle and stays where it is
 * left, like the real controller's stick. The right pad steers: left/right
 * turns, up/down flies forward/back, and it springs back to centre when
 * let go. [cut] drops the throttle to zero.
 *
 * While this screen is visible it sends one frame every 120 ms, as the
 * helicopter needs; leaving it (Back, [exit], Home or the screen turning
 * off) stops the stream, and the helicopter powers down on its own.
 */
@Composable
fun HeliScreen(channel: SymaChannel, onSend: (SymaFrame) -> Unit, onExit: () -> Unit) {
    var throttle by remember { mutableIntStateOf(0) }
    var yaw by remember { mutableIntStateOf(SymaFrame.CENTER) }
    var pitch by remember { mutableIntStateOf(SymaFrame.CENTER) }
    var trim by remember { mutableIntStateOf(SymaFrame.CENTER) }
    val frame = SymaFrame(throttle, yaw, pitch, trim, channel)
    val latest by rememberUpdatedState(frame)
    val send by rememberUpdatedState(onSend)

    val exit = {
        // One last frame at zero throttle, so it doesn't wait for the stream to time out.
        onSend(latest.copy(throttle = 0))
        onExit()
    }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    BackHandler(onBack = exit)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(channel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                send(latest)
                delay(SymaFrame.PERIOD_MS)
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Gotham.background)
            .pointerInput(Unit) { detectTapGestures { } }
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(HeliTags.SCREEN),
    ) {
        Text("heli: syma ch ${channel.name.lowercase()}", style = TerminalText, color = Gotham.cyan)
        Column(Modifier.testTag(HeliTags.READOUT)) {
            frame.describe().forEach { Text(it, style = TerminalText, color = Gotham.foreground) }
        }
        Text("─".repeat(22), style = TerminalText, color = Gotham.selection, maxLines = 1)
        Row(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThrottleBar(throttle, onChange = { throttle = it }, Modifier.width(56.dp).fillMaxHeight())
            Stick(
                yaw,
                pitch,
                onMove = { x, y -> yaw = x; pitch = y },
                Modifier.weight(1f).aspectRatio(1f, matchHeightConstraintsFirst = false),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Key("[trim<]", Gotham.foregroundBright, HeliTags.TRIM_LEFT) { trim = (trim - 2).coerceAtLeast(0) }
            Key("[trim>]", Gotham.foregroundBright, HeliTags.TRIM_RIGHT) { trim = (trim + 2).coerceAtMost(SymaFrame.MAX) }
            Key("[cut]", Gotham.red, HeliTags.CUT) { throttle = 0 }
        }
        Key("[exit]", Gotham.foregroundDim, HeliTags.EXIT, onClick = exit)
    }
}

@Composable
private fun Key(text: String, color: androidx.compose.ui.graphics.Color, tag: String, onClick: () -> Unit) {
    Text(
        text,
        style = TerminalText,
        color = color,
        modifier = Modifier
            .heightIn(min = 40.dp)
            .wrapContentHeight()
            .clickable(onClick = onClick)
            .testTag(tag),
    )
}

/** Calls [onPoint] for the first touch and every move while held, then [onRelease]. */
private fun Modifier.track(onPoint: (Offset, IntSize) -> Unit, onRelease: () -> Unit = {}) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        onPoint(down.position, size)
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            onPoint(change.position, size)
            change.consume()
        }
        onRelease()
    }
}

private fun scale(pos: Float, length: Int): Int =
    (pos / length.coerceAtLeast(1) * SymaFrame.MAX).roundToInt().coerceIn(0, SymaFrame.MAX)

@Composable
private fun ThrottleBar(value: Int, onChange: (Int) -> Unit, modifier: Modifier) {
    val change by rememberUpdatedState(onChange)
    Canvas(
        modifier
            .track({ p, size -> change(SymaFrame.MAX - scale(p.y, size.height)) })
            .testTag(HeliTags.THROTTLE),
    ) {
        val filled = size.height * value / SymaFrame.MAX
        drawRect(Gotham.backgroundAlt)
        drawRect(Gotham.cyan, topLeft = Offset(0f, size.height - filled), size = Size(size.width, filled))
        drawRect(Gotham.selection, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun Stick(x: Int, y: Int, onMove: (Int, Int) -> Unit, modifier: Modifier) {
    val move by rememberUpdatedState(onMove)
    Canvas(
        modifier
            .track(
                { p, size -> move(scale(p.x, size.width), SymaFrame.MAX - scale(p.y, size.height)) },
                onRelease = { move(SymaFrame.CENTER, SymaFrame.CENTER) },
            )
            .testTag(HeliTags.STICK),
    ) {
        drawRect(Gotham.backgroundAlt)
        drawRect(Gotham.selection, style = Stroke(2.dp.toPx()))
        drawLine(Gotham.selection, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height))
        drawLine(Gotham.selection, Offset(0f, size.height / 2), Offset(size.width, size.height / 2))
        val dot = Offset(size.width * x / SymaFrame.MAX, size.height * (SymaFrame.MAX - y) / SymaFrame.MAX)
        drawCircle(Gotham.green, radius = 10.dp.toPx(), center = dot)
    }
}

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun HeliScreenPreview() {
    HeliScreen(SymaChannel.A, onSend = {}, onExit = {})
}
