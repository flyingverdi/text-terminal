package dev.textterminal.core

/**
 * The Gotham colour scheme as 0xRRGGBB values, shared by the app's theme.
 * Source: https://terminalcolors.com/themes/gotham/default/
 */
object GothamPalette {
    const val BACKGROUND = 0x0C1014
    const val BACKGROUND_ALT = 0x11151C
    const val SELECTION = 0x091F2E
    const val COMMENT = 0x245361
    const val FOREGROUND_DIM = 0x599CAB
    const val FOREGROUND = 0x99D1CE
    const val FOREGROUND_BRIGHT = 0xD3EBE9

    const val RED = 0xC23127
    const val ORANGE = 0xD26937
    const val YELLOW = 0xEDB443
    const val MAGENTA = 0x888CA6
    const val VIOLET = 0x4E5166
    const val BLUE = 0x195466
    const val CYAN = 0x33859E
    const val GREEN = 0x2AA889

    /**
     * Not part of Gotham: a stronger purple for the row markers, because
     * Gotham's MAGENTA reads as grey-lavender on the phone. About 5:1 contrast
     * on BACKGROUND.
     */
    const val PURPLE = 0xA06BD6
}
