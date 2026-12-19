package ru.kapterka.android.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ru.kapterka.android.R

/** Токены — те же имена, что в Figma и ПК-версии (KapterkaTheme.colors.bgBrand и т. д.). */
object KColors {
    val bgApp = Color(0xFFFAF7F1)
    val bgSurface = Color(0xFFFFFFFF)
    val bgSubtle = Color(0xFFF1ECE2)
    val bgBrand = Color(0xFFFFC21A)
    val bgBrandPressed = Color(0xFFE5A800)
    val bgBrandSoft = Color(0xFFFFF1C2)
    val bgInverse = Color(0xFF1E1B16)
    val textPrimary = Color(0xFF1E1B16)
    val textSecondary = Color(0xFF6F675C)
    val textOnInverse = Color(0xFFFFFFFF)
    val textLink = Color(0xFF2F6690)
    val textDanger = Color(0xFFD92D20)
    val borderDefault = Color(0xFFEAE4D8)
    val borderStrong = Color(0xFFB3AA9C)
    val borderFocus = Color(0xFF1E1B16)
    val iconDefault = Color(0xFF6F675C)
    val iconStrong = Color(0xFF1E1B16)
    val iconOnInverse = Color(0xFFFFFFFF)
    val iconDanger = Color(0xFFD92D20)
    val statusAvailable = Color(0xFF2F9E44)
    val statusAvailableSoft = Color(0xFFE3F3E6)
    val statusIssued = Color(0xFF2F6690)
    val statusIssuedSoft = Color(0xFFE3EDF5)
    val statusCheck = Color(0xFF7A5AC2)
    val statusCheckSoft = Color(0xFFECE6F7)
    val statusRepair = Color(0xFFF08C00)
    val statusRepairSoft = Color(0xFFFDEBD0)
    val statusDanger = Color(0xFFD92D20)
    val statusDangerSoft = Color(0xFFFBE3E1)
    val statusOff = Color(0xFF7A7267)
    val statusOffSoft = Color(0xFFF1ECE2)
}

object KShapes {
    val sm = RoundedCornerShape(8.dp)
    val md = RoundedCornerShape(12.dp)
    val lg = RoundedCornerShape(16.dp)
    val xl = RoundedCornerShape(24.dp)
    val full = RoundedCornerShape(50)
}

object KFonts {
    val geologica = FontFamily(Font(R.font.geologica_medium, FontWeight.Medium), Font(R.font.geologica_semibold, FontWeight.SemiBold))
    val golos = FontFamily(Font(R.font.golos_regular, FontWeight.Normal), Font(R.font.golos_medium, FontWeight.Medium), Font(R.font.golos_semibold, FontWeight.SemiBold))
}

/** Текстовые стили из Figma (страница «04 · Дизайн-система»). */
object KType {
    private fun g(w: FontWeight, size: Int, lh: Int, ls: Double) =
        TextStyle(fontFamily = KFonts.geologica, fontWeight = w, fontSize = size.sp, lineHeight = lh.sp, letterSpacing = ls.em, color = KColors.textPrimary)
    private fun t(w: FontWeight, size: Int, lh: Int, ls: Double = 0.0) =
        TextStyle(fontFamily = KFonts.golos, fontWeight = w, fontSize = size.sp, lineHeight = lh.sp, letterSpacing = ls.em, color = KColors.textPrimary)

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
