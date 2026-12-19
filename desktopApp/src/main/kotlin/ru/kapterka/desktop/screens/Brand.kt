package ru.kapterka.desktop.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.theme.Palette
import ru.kapterka.desktop.ui.T

/** Знак «Каптёрки»: домик-кладовая с гайкой. Векторный, как в Figma. */
object Brand {
    private fun ImageVector.Builder.mark(main: Color, cut: Color, second: Color) {
        addPath(addPathNodes("M48 15L81 42V81H15V42Z"), fill = SolidColor(main), stroke = SolidColor(main), strokeLineWidth = 14f, strokeLineJoin = StrokeJoin.Round)
        addPath(addPathNodes("M48 40L61 47.5V62.5L48 70L35 62.5V47.5Z"), fill = SolidColor(cut), stroke = SolidColor(cut), strokeLineWidth = 5f, strokeLineJoin = StrokeJoin.Round)
        addPath(addPathNodes("M41 55a7 7 0 1 0 14 0a7 7 0 1 0 -14 0"), fill = SolidColor(second))
    }

    fun mark(main: Color, cut: Color, second: Color) =
        ImageVector.Builder("mark", 96.dp, 96.dp, 96f, 96f).apply { mark(main, cut, second) }.build()

    val onLight = mark(Palette.graphite900, Palette.white, Palette.yellow400)
    val onYellow = mark(Palette.graphite900, Palette.yellow400, Palette.graphite900)
    val onDark = mark(Palette.yellow400, Palette.graphite900, Palette.yellow400)

    val appIcon = ImageVector.Builder("appIcon", 96.dp, 96.dp, 96f, 96f).apply {
        addPath(addPathNodes("M22 0h52a22 22 0 0 1 22 22v52a22 22 0 0 1-22 22H22A22 22 0 0 1 0 74V22A22 22 0 0 1 22 0z"), fill = SolidColor(Palette.yellow400))
        group(scaleX = 0.78f, scaleY = 0.78f, pivotX = 48f, pivotY = 50f) { mark(Palette.graphite900, Palette.yellow400, Palette.graphite900) }
    }.build()
}

@Composable
fun Logo(size: Dp = 32.dp, onYellow: Boolean = false, text: TextStyle = KType.h2) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(size * 0.35f)) {
        Image(if (onYellow) Brand.onYellow else Brand.onLight, null, Modifier.size(size))
        T("Каптёрка", text)
    }
