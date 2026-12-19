package ru.kapterka.desktop.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Токены дизайн-системы «Каптёрки». Имена совпадают с переменными Figma
 * (страница «04 · Дизайн-система», code syntax ANDROID): bg/brand → KapterkaTheme.colors.bgBrand.
 */
object Palette {
    val white = Color(0xFFFFFFFF)
    val yellow100 = Color(0xFFFFF1C2)
    val yellow400 = Color(0xFFFFC21A)
    val yellow500 = Color(0xFFE5A800)
    val graphite50 = Color(0xFFFAF7F1)
    val graphite100 = Color(0xFFF1ECE2)
    val graphite200 = Color(0xFFEAE4D8)
    val graphite300 = Color(0xFFB3AA9C)
    val graphite500 = Color(0xFF7A7267)
    val graphite600 = Color(0xFF6F675C)
    val graphite900 = Color(0xFF1E1B16)
    val blue100 = Color(0xFFE3EDF5)
    val blue600 = Color(0xFF2F6690)
    val green100 = Color(0xFFE3F3E6)
    val green600 = Color(0xFF2F9E44)
    val orange100 = Color(0xFFFDEBD0)
    val orange600 = Color(0xFFF08C00)
    val red100 = Color(0xFFFBE3E1)
    val red600 = Color(0xFFD92D20)
    val violet100 = Color(0xFFECE6F7)
    val violet600 = Color(0xFF7A5AC2)
}

object KColors {
    val bgApp = Palette.graphite50
    val bgSurface = Palette.white
    val bgSubtle = Palette.graphite100
    val bgBrand = Palette.yellow400
    val bgBrandPressed = Palette.yellow500
    val bgBrandSoft = Palette.yellow100
    val bgInverse = Palette.graphite900
    val textPrimary = Palette.graphite900
    val textSecondary = Palette.graphite600
    val textOnBrand = Palette.graphite900
    val textOnInverse = Palette.white
    val textLink = Palette.blue600
    val textDanger = Palette.red600
    val borderDefault = Palette.graphite200
    val borderStrong = Palette.graphite300
    val borderFocus = Palette.graphite900
    val iconDefault = Palette.graphite600
    val iconStrong = Palette.graphite900
    val iconOnInverse = Palette.white
    val iconDanger = Palette.red600
    val statusAvailable = Palette.green600
    val statusAvailableSoft = Palette.green100
    val statusIssued = Palette.blue600
    val statusIssuedSoft = Palette.blue100
    val statusCheck = Palette.violet600
    val statusCheckSoft = Palette.violet100
    val statusRepair = Palette.orange600
    val statusRepairSoft = Palette.orange100
    val statusDanger = Palette.red600
    val statusDangerSoft = Palette.red100
    val statusOff = Palette.graphite500
    val statusOffSoft = Palette.graphite100
}

object KSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
}

object KShapes {
    val sm = RoundedCornerShape(8.dp)
    val md = RoundedCornerShape(12.dp)
    val lg = RoundedCornerShape(16.dp)
    val xl = RoundedCornerShape(24.dp)
    val full = RoundedCornerShape(50)
}

private fun font(file: String, weight: FontWeight) = Font(
    identity = file,
    data = KColors::class.java.classLoader.getResourceAsStream("fonts/$file")!!.use { it.readBytes() },
    weight = weight,
)

object KFonts {
    val geologica = FontFamily(font("Geologica-Medium.ttf", FontWeight.Medium), font("Geologica-SemiBold.ttf", FontWeight.SemiBold))
    val golos = FontFamily(
        font("GolosText-Regular.ttf", FontWeight.Normal),
        font("GolosText-Medium.ttf", FontWeight.Medium),
        font("GolosText-SemiBold.ttf", FontWeight.SemiBold),
    )
}

/** 11 текстовых стилей — как в Figma. */
object KType {
    private fun g(w: FontWeight, size: Int, lh: Int, ls: Double) =
        TextStyle(fontFamily = KFonts.geologica, fontWeight = w, fontSize = size.sp, lineHeight = lh.sp, letterSpacing = ls.em, color = KColors.textPrimary)
    private fun t(w: FontWeight, size: Int, lh: Int, ls: Double = 0.0) =
        TextStyle(fontFamily = KFonts.golos, fontWeight = w, fontSize = size.sp, lineHeight = lh.sp, letterSpacing = ls.em, color = KColors.textPrimary)

    val terminalTitle = g(FontWeight.SemiBold, 48, 56, -0.02)
    val terminalButton = g(FontWeight.Medium, 28, 34, -0.01)
    val display = g(FontWeight.SemiBold, 40, 46, -0.02)
    val h1 = g(FontWeight.SemiBold, 28, 34, -0.015)
    val h2 = g(FontWeight.Medium, 22, 28, -0.01)
    val subtitle = t(FontWeight.SemiBold, 17, 24)
    val body = t(FontWeight.Normal, 16, 24)
    val small = t(FontWeight.Normal, 14, 20)
    val smallStrong = t(FontWeight.Medium, 14, 20)
    val caption = t(FontWeight.Medium, 12, 16, 0.02)
    val button = t(FontWeight.SemiBold, 15, 20)
}

object KapterkaTheme {
    val colors = KColors
    val spacing = KSpacing
    val shapes = KShapes
    val type = KType
}
