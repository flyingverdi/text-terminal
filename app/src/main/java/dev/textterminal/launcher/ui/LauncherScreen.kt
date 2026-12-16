package dev.textterminal.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.textterminal.core.AppEntry
import dev.textterminal.core.Badges
import dev.textterminal.core.ClockFormatter
import dev.textterminal.core.CommandParser
import dev.textterminal.core.OutputLine
import dev.textterminal.core.PrecipType
import dev.textterminal.core.Sky
import dev.textterminal.core.Weather
import dev.textterminal.core.WeatherCodes
import dev.textterminal.core.UvIndex
import dev.textterminal.core.WeatherFormat
import dev.textterminal.launcher.LauncherViewModel
import dev.textterminal.core.LetterAccent
import dev.textterminal.core.matchRange
import kotlin.math.roundToInt
import java.time.LocalDateTime
import kotlinx.coroutines.delay

object Tags {
    const val CLOCK = "clock"
    const val SEARCH = "search"
    const val APP_LIST = "app_list"
    const val CURSOR = "cursor"
    const val COUNT = "count"
    const val OUTPUT = "output"
    const val STOPWATCH = "stopwatch"
    const val WEATHER = "weather"
    fun app(app: AppEntry) = "app:${app.key}"
    fun badge(app: AppEntry) = "badge:${app.key}"
}

/**
 * The whole home screen. Stateless, so tests can drive it with fake data.
 */
@Composable
fun LauncherScreen(
    apps: List<AppEntry>,
    query: String,
    output: List<OutputLine>,
    now: LocalDateTime,
    stopwatchLine: String? = null,
    calcPreview: String? = null,
    weather: LauncherViewModel.WeatherUi = LauncherViewModel.WeatherUi(),
    onWeatherTap: () -> Unit = {},
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onAppTap: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    /** Notification counts by package name, shown in red at the end of an app's line. */
    badges: Map<String, Int> = emptyMap(),
) {
    val filter = CommandParser.filterText(query)
    Column(
        modifier
            .fillMaxSize()
            .background(Gotham.background)
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = clockLine(now),
            style = TerminalText,
            modifier = Modifier.testTag(Tags.CLOCK),
        )
        if (stopwatchLine != null) {
            Text(stopwatchLine, style = TerminalText, color = Gotham.green, modifier = Modifier.testTag(Tags.STOPWATCH))
        }
        val noMatch = apps.isEmpty() && filter.isNotBlank()

        val accentSlots = remember(apps) { LetterAccent.groupSlots(apps.map { it.label }, RowAccents.size) }
        // Back to the top whenever the filter changes, including after a
        // command clears the prompt.
        val listState = rememberLazyListState()
        LaunchedEffect(filter) { listState.scrollToItem(0) }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag(Tags.APP_LIST),
        ) {
            // The weather and the app count are the first rows of the list, so
            // they scroll away with it and leave the apps more room.
            item(key = "header:weather") { WeatherLines(weather, onWeatherTap) }
            item(key = "header:count") { CountLine(apps.size, noMatch, filter, calcPreview) }
            itemsIndexed(apps, key = { _, app -> app.key }) { i, app ->
                AppRow(app, RowAccents[accentSlots[i]], filter, Badges.forApp(badges, app), onAppTap, onLongPress)
            }
        }

        HorizontalDivider(thickness = 1.dp, color = Gotham.blue)

        OutputLog(output)

        PromptLine(
            query = query,
            onQueryChange = onQueryChange,
            onSubmit = onSubmit,
        )
    }
}

/** `# 5 apps`, or the calc answer while a sum is typed, or why nothing matched. */
@Composable
private fun CountLine(count: Int, noMatch: Boolean, filter: String, calcPreview: String?) {
    Text(
        // While a sum is typed, its answer takes the place of the app count.
        text = when {
            calcPreview != null -> "# $calcPreview"
            noMatch -> "# no match for '${filter.trim()}'"
            else -> "# $count apps"
        },
        style = TerminalText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = when {
            calcPreview != null -> Gotham.green
            noMatch -> Gotham.red
            else -> Gotham.comment
        },
        modifier = Modifier.padding(bottom = 6.dp).testTag(Tags.COUNT),
    )
}

/** Accent colours for the row markers, stepped through in order, one per letter group. */
private val RowAccents = listOf(Gotham.red, Gotham.orange, Gotham.yellow, Gotham.green, Gotham.cyan, Gotham.purple)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(
    app: AppEntry,
    accent: Color,
    query: String,
    badge: String?,
    onTap: (AppEntry) -> Unit,
    onLongPress: (AppEntry) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { onTap(app) }, onLongClick = { onLongPress(app) })
            .padding(vertical = 6.dp)
            .testTag(Tags.app(app)),
    ) {
        Text("> ", style = TerminalText, color = accent)
        // One line per app: a long name is cut with … rather than wrapped.
        Text(
            highlightMatch(app.label, query),
            style = TerminalText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // How many notifications the app has, only when it has some.
        if (badge != null) {
            Text(
                badge,
                style = TerminalText,
                color = Gotham.red,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp).testTag(Tags.badge(app)),
            )
        }
    }
}

/**
 * Results of commands, printed between the list and the prompt. It is at most
 * about eight lines tall, scrolls, and keeps the newest line in view; the app
 * list gets all the rest of the space.
 */
@Composable
private fun OutputLog(lines: List<OutputLine>) {
    if (lines.isEmpty()) return
    val state = rememberLazyListState()
    LaunchedEffect(lines) { state.scrollToItem(lines.lastIndex) }
    LazyColumn(
        state = state,
        modifier = Modifier
            .heightIn(max = OUTPUT_MAX_HEIGHT)
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag(Tags.OUTPUT),
    ) {
        items(lines.size) { i ->
            val line = lines[i]
            // Command output is already wrapped to fit; the echo of a long
            // typed line is cut with … instead of taking two lines.
            Text(
                text = line.text,
                style = TerminalText,
                maxLines = if (line.kind == OutputLine.Kind.ECHO) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                color = when (line.kind) {
                    OutputLine.Kind.ECHO -> Gotham.comment
                    OutputLine.Kind.INFO -> Gotham.foregroundDim
                    OutputLine.Kind.ERROR -> Gotham.red
                },
            )
        }
    }
}

/**
 * Up to three short weather lines at the top of the list, or one dim line
 * saying why there is no weather (tap it, e.g. to allow location). Nothing
 * when weather is off.
 */
@Composable
private fun WeatherLines(ui: LauncherViewModel.WeatherUi, onTap: () -> Unit) {
    if (!ui.enabled) return
    val w = ui.weather
    Column(Modifier.clickable(onClick = onTap).testTag(Tags.WEATHER)) {
        if (w != null) {
            Text(weatherLine1(w), style = TerminalText, softWrap = false, maxLines = 1)
            Text(weatherLine2(w), style = TerminalText, softWrap = false, maxLines = 1)
            weatherLine3(w)?.let { Text(it, style = TerminalText, softWrap = false, maxLines = 1) }
        }
        val problem = ui.problem ?: if (w == null) "weather: loading" else null
        if (problem != null) {
            Text(problem, style = TerminalText, color = Gotham.comment, softWrap = false, maxLines = 1)
        }
    }
}

private fun skyColor(sky: Sky) = when (sky) {
    Sky.CLEAR -> Gotham.yellow
    Sky.CLOUDY -> Gotham.foregroundDim
    Sky.FOG -> Gotham.comment
    Sky.RAIN -> Gotham.cyan
    Sky.SNOW -> Gotham.foregroundBright
    Sky.STORM -> Gotham.orange
}

/** Same text as [WeatherFormat.line1], coloured piece by piece. */
private fun weatherLine1(w: Weather): AnnotatedString = buildAnnotatedString {
    val text = WeatherFormat.line1(w)
    append(text)
    val symbolEnd = text.indexOf(' ')
    addStyle(SpanStyle(color = skyColor(WeatherCodes.sky(w.code))), 0, symbolEnd)
    val tempEnd = text.indexOf(' ', symbolEnd + 1)
    addStyle(SpanStyle(color = Gotham.yellow), symbolEnd + 1, tempEnd)
    // The humidity is left off when the line is too long.
    val rh = text.lastIndexOf(" rh").takeIf { it >= 0 } ?: text.length
    addStyle(SpanStyle(color = Gotham.foreground), tempEnd + 1, rh)
    if (rh < text.length) addStyle(SpanStyle(color = Gotham.comment), rh + 1, text.length)
}

/** Same text as [WeatherFormat.line2], coloured piece by piece. */
private fun weatherLine2(w: Weather): AnnotatedString = buildAnnotatedString {
    val text = WeatherFormat.line2(w)
    append(text)
    val symbolEnd = text.indexOf(' ')
    addStyle(SpanStyle(color = if (w.precipType == PrecipType.SNOW) Gotham.foregroundBright else Gotham.cyan), 0, symbolEnd)
    val speedStart = text.lastIndexOf(' ', text.lastIndexOf(' ') - 1) + 1
    addStyle(SpanStyle(color = Gotham.foregroundDim), symbolEnd + 1, speedStart)
    addStyle(SpanStyle(color = Gotham.green), speedStart, text.length)
}

/** Same text as [WeatherFormat.line3]: feels-like in yellow, UV and AQI coloured by how bad they are. */
private fun weatherLine3(w: Weather): AnnotatedString? {
    val text = WeatherFormat.line3(w) ?: return null
    return buildAnnotatedString {
        append(text)
        fun colour(word: String, color: Color) {
            val start = text.indexOf(word).takeIf { it >= 0 } ?: return
            val end = text.indexOf(' ', start + word.length).takeIf { it >= 0 } ?: text.length
            addStyle(SpanStyle(color = Gotham.comment), start, start + word.length)
            addStyle(SpanStyle(color = color), start + word.length, end)
        }
        colour("feels ", Gotham.yellow)
        w.uvIndex?.let { colour("uv", levelColor(UvIndex.level(it.roundToInt()))) }
        w.aqi?.let { colour("aqi", levelColor(w.aqiScale.level(it))) }
    }
}

/** Green for fine through red and magenta for dangerous. */
private fun levelColor(level: Int): Color =
    listOf(Gotham.green, Gotham.yellow, Gotham.orange, Gotham.red, Gotham.magenta, Gotham.magenta)[level.coerceIn(0, 5)]

// A weight with fill = false would reserve space it doesn't use, leaving an
// empty band when the keyboard closes, so the log gets a plain height cap.
private val OUTPUT_MAX_HEIGHT = 168.dp

/** `[11:07 PM] 12/09/2026` with dim brackets, cyan time and magenta date. */
private fun clockLine(now: LocalDateTime): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = Gotham.comment)) { append("[") }
    withStyle(SpanStyle(color = Gotham.cyan)) { append(ClockFormatter.time(now)) }
    withStyle(SpanStyle(color = Gotham.comment)) { append("] ") }
    withStyle(SpanStyle(color = Gotham.magenta)) { append(ClockFormatter.date(now)) }
}

/** The app label with the part matching the search shown in yellow on the selection colour. */
private fun highlightMatch(label: String, query: String): AnnotatedString = buildAnnotatedString {
    append(label)
    matchRange(label, query)?.let {
        addStyle(SpanStyle(color = Gotham.yellow, background = Gotham.selection), it.first, it.last + 1)
    }
}

@Composable
private fun PromptLine(query: String, onQueryChange: (String) -> Unit, onSubmit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text("> ", style = TerminalText, color = Gotham.yellow)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TerminalText.copy(color = Gotham.foregroundBright),
            // The block cursor below replaces the system cursor.
            cursorBrush = SolidColor(Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onSubmit() }, onDone = { onSubmit() }),
            decorationBox = { innerTextField ->
                Box {
                    innerTextField()
                    // An invisible copy of the typed text puts the cursor right
                    // after it. The real text field is wider than its text, so
                    // placing the cursor after the field would leave a gap.
                    Row {
                        Text(
                            query,
                            style = TerminalText,
                            color = Color.Transparent,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                        BlinkingCursor()
                    }
                }
            },
            modifier = Modifier.weight(1f).testTag(Tags.SEARCH),
        )
    }
}

/**
 * A terminal-style block cursor that blinks about twice a second.
 *
 * It flips a flag on a timer instead of running a continuous animation, so it
 * redraws only twice a second, and it stops blinking whenever the home screen
 * is not visible.
 */
@Composable
private fun BlinkingCursor() {
    var visible by remember { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                visible = true
                delay(CURSOR_BLINK_MS)
                visible = false
                delay(CURSOR_BLINK_MS)
            }
        }
    }
    Text(
        text = "█",
        style = TerminalText,
        color = if (visible) Gotham.yellow else Color.Transparent,
        modifier = Modifier.testTag(Tags.CURSOR),
    )
}

private const val CURSOR_BLINK_MS = 530L

@Preview(widthDp = 240, heightDp = 427)
@Composable
private fun LauncherScreenPreview() {
    TerminalTheme {
        LauncherScreen(
            apps = listOf("Calculator", "Camera", "Clock", "Maps", "Phone").map { AppEntry(it, "p.$it", "Main") },
            query = "",
            output = listOf(OutputLine("> rm cam", OutputLine.Kind.ECHO), OutputLine("rm: 2 apps match", OutputLine.Kind.ERROR), OutputLine("  Camera, Bandcamp", OutputLine.Kind.INFO)),
            now = LocalDateTime.of(2026, 12, 9, 23, 7),
            onQueryChange = {},
            onSubmit = {},
            onAppTap = {},
            onLongPress = {},
            badges = mapOf("p.Clock" to 1, "p.Phone" to 3),
        )
    }
}
