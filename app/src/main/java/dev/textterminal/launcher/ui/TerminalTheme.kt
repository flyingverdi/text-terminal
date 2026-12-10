package dev.textterminal.launcher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import dev.textterminal.core.GothamPalette

object Gotham {
    private fun c(rgb: Int) = Color(0xFF000000 or rgb.toLong())

    val background = c(GothamPalette.BACKGROUND)
    val backgroundAlt = c(GothamPalette.BACKGROUND_ALT)
    val selection = c(GothamPalette.SELECTION)
    val comment = c(GothamPalette.COMMENT)
    val foregroundDim = c(GothamPalette.FOREGROUND_DIM)
    val foreground = c(GothamPalette.FOREGROUND)
    val foregroundBright = c(GothamPalette.FOREGROUND_BRIGHT)
    val green = c(GothamPalette.GREEN)
    val cyan = c(GothamPalette.CYAN)
    val yellow = c(GothamPalette.YELLOW)
    val red = c(GothamPalette.RED)
    val orange = c(GothamPalette.ORANGE)
    val magenta = c(GothamPalette.MAGENTA)
    val purple = c(GothamPalette.PURPLE)
    val violet = c(GothamPalette.VIOLET)
    val blue = c(GothamPalette.BLUE)
}

val TerminalText = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = Gotham.foreground)

@Composable
fun TerminalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Gotham.background,
            surface = Gotham.background,
            onBackground = Gotham.foreground,
            onSurface = Gotham.foreground,
            primary = Gotham.cyan,
        ),
        typography = Typography(bodyLarge = TerminalText),
        content = content,
    )
}
