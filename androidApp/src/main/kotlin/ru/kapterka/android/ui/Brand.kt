package ru.kapterka.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private val markOnLight by lazy { mark(Color(0xFF1E1B16), Color(0xFFFFFFFF), Color(0xFFFFC21A)) }
private val markOnYellow by lazy { mark(Color(0xFF1E1B16), Color(0xFFFFC21A), Color(0xFF1E1B16)) }

/** Знак «Каптёрки»: домик-кладовая с гайкой. */
fun KIcons.brandMark(onYellow: Boolean): ImageVector = if (onYellow) markOnYellow else markOnLight

private fun mark(main: Color, cut: Color, second: Color) = ImageVector.Builder("mark", 96.dp, 96.dp, 96f, 96f).apply {
    addPath(addPathNodes("M48 15L81 42V81H15V42Z"), fill = SolidColor(main), stroke = SolidColor(main), strokeLineWidth = 14f, strokeLineJoin = StrokeJoin.Round)
    addPath(addPathNodes("M48 40L61 47.5V62.5L48 70L35 62.5V47.5Z"), fill = SolidColor(cut), stroke = SolidColor(cut), strokeLineWidth = 5f, strokeLineJoin = StrokeJoin.Round)
    addPath(addPathNodes("M41 55a7 7 0 1 0 14 0a7 7 0 1 0 -14 0"), fill = SolidColor(second))
}.build()
