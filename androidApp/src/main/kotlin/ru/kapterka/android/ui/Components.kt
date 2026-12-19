package ru.kapterka.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import ru.kapterka.shared.AssetDto
import ru.kapterka.shared.AssetStatus

@Composable
fun T(text: String, style: TextStyle = KType.body, color: Color = KColors.textPrimary, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Ico(icon: ImageVector, size: Dp = 24.dp, color: Color = KColors.iconDefault, modifier: Modifier = Modifier) =
    Image(icon, null, modifier.size(size), colorFilter = ColorFilter.tint(color))

enum class BtnStyle { Primary, Dark, Secondary, Ghost, Danger }

/** Кнопка: высота 52 dp — удобно попадать пальцем. */
@Composable
fun KButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: BtnStyle = BtnStyle.Primary, icon: ImageVector? = null, enabled: Boolean = true, compact: Boolean = false) {
    val (bg, fg, border) = when (style) {
        BtnStyle.Primary -> Triple(KColors.bgBrand, KColors.textPrimary, null)
        BtnStyle.Dark -> Triple(KColors.bgInverse, KColors.textOnInverse, null)
        BtnStyle.Secondary -> Triple(KColors.bgSurface, KColors.textPrimary, KColors.borderDefault)
        BtnStyle.Ghost -> Triple(Color.Transparent, KColors.textPrimary, null)
        BtnStyle.Danger -> Triple(KColors.statusDangerSoft, KColors.textDanger, null)
    }
    Row(
        modifier.alpha(if (enabled) 1f else 0.45f).heightIn(min = if (compact) 40.dp else 52.dp).clip(KShapes.full).background(bg)
            .then(if (border != null) Modifier.border(1.dp, border, KShapes.full) else Modifier)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (compact) 16.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Ico(icon, 20.dp, fg)
        T(text, KType.button, fg, maxLines = 1)
    }
}

fun statusColors(s: AssetStatus): Pair<Color, Color> = when (s) {
    AssetStatus.AVAILABLE -> KColors.statusAvailable to KColors.statusAvailableSoft
    AssetStatus.ISSUED -> KColors.statusIssued to KColors.statusIssuedSoft
    AssetStatus.CHECK -> KColors.statusCheck to KColors.statusCheckSoft
    AssetStatus.REPAIR -> KColors.statusRepair to KColors.statusRepairSoft
    AssetStatus.WRITTEN_OFF -> KColors.statusOff to KColors.statusOffSoft
}

@Composable
fun Chip(text: String, dot: Color, soft: Color) = Row(
    Modifier.clip(KShapes.full).background(soft).padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) { Box(Modifier.size(7.dp).clip(KShapes.full).background(dot)); T(text, KType.caption, maxLines = 1) }

@Composable
fun AssetChip(a: AssetDto) = when {
    a.overdue -> Chip("Просрочен", KColors.statusDanger, KColors.statusDangerSoft)
    a.writeOffPending -> Chip("На списании", KColors.statusDanger, KColors.statusDangerSoft)
    a.serviceSoon && a.status == AssetStatus.AVAILABLE -> Chip("Скоро ТО", KColors.statusRepair, KColors.statusRepairSoft)
    else -> { val (d, b) = statusColors(a.status); Chip(a.status.title, d, b) }
}

@Composable
fun KCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, gap: Dp = 12.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(padding),
    verticalArrangement = Arrangement.spacedBy(gap), content = content,
)

@Composable
fun Thumb(size: Dp = 44.dp) = Box(Modifier.size(size).clip(KShapes.md).background(KColors.bgSubtle), contentAlignment = Alignment.Center) { Ico(KIcons.catalog, size * 0.45f) }

@Composable
fun Avatar(initials: String, size: Dp = 36.dp) = Box(Modifier.size(size).clip(KShapes.full).background(KColors.bgBrandSoft), contentAlignment = Alignment.Center) {
    T(initials, if (size > 44.dp) KType.h2 else KType.caption)
}

@Composable
fun IconCircle(icon: ImageVector, bg: Color, size: Dp = 40.dp) = Box(Modifier.size(size).clip(KShapes.full).background(bg), contentAlignment = Alignment.Center) { Ico(icon, size * 0.5f, KColors.iconStrong) }

@Composable
fun AssetRow(a: AssetDto, sub: String = "${a.inv} · ${a.locationName}", onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = { AssetChip(a) }) =
    Row(
        Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumb()
        Column(Modifier.weight(1f)) { T(a.name, KType.smallStrong, maxLines = 2); T(sub, KType.caption, KColors.textSecondary, maxLines = 2) }
        trailing?.invoke()
    }

@Composable
fun KCheckbox(checked: Boolean) = Box(
    Modifier.size(22.dp).clip(KShapes.sm).background(if (checked) KColors.bgInverse else KColors.bgSurface)
        .then(if (checked) Modifier else Modifier.border(1.5.dp, KColors.borderStrong, KShapes.sm)),
    contentAlignment = Alignment.Center,
) { if (checked) Ico(KIcons.check, 14.dp, KColors.iconOnInverse) }

@Composable
fun TextInput(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    password: Boolean = false, number: Boolean = false, singleLine: Boolean = true, onDone: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label.isNotEmpty()) T(label, KType.smallStrong)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            textStyle = KType.body.copy(color = KColors.textPrimary), singleLine = singleLine, cursorBrush = SolidColor(KColors.textPrimary),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (password) KeyboardType.Password else KeyboardType.Text, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = if (singleLine) 52.dp else 96.dp).clip(KShapes.md).background(KColors.bgSurface)
                        .border(if (focused) 2.dp else 1.dp, if (focused) KColors.borderFocus else KColors.borderDefault, KShapes.md).padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                ) { if (value.isEmpty()) T(placeholder, KType.body, KColors.textSecondary, maxLines = 1); inner() }
            },
        )
    }
}

/** Поле-выбор: открывает шторку со списком вариантов. */
@Composable
fun <K> SelectField(state: SheetHost, label: String, options: List<Pair<K, String>>, selected: K?, onSelect: (K) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(label, KType.smallStrong)
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(KShapes.md).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.md)
                .clickable { state.show { Column { T(label, KType.h2); Spacer(Modifier.height(8.dp)); options.forEach { (k, v) -> SheetRow(v) { onSelect(k); state.hide() } } } } }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val t = options.firstOrNull { it.first == selected }?.second
            T(t ?: "Выберите", KType.body, if (t == null) KColors.textSecondary else KColors.textPrimary, Modifier.weight(1f), 1)
            Ico(KIcons.chevronDown, 20.dp)
        }
    }
}

@Composable
fun SheetRow(text: String, sub: String? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(KShapes.md).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) { Column(Modifier.weight(1f)) { T(text, KType.body); if (sub != null) T(sub, KType.caption, KColors.textSecondary) } }

@Composable
fun Pills(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEachIndexed { i, o ->
        val sel = i == selected
        Box(
            Modifier.clip(KShapes.full).background(if (sel) KColors.bgInverse else KColors.bgSurface).border(1.dp, if (sel) KColors.bgInverse else KColors.borderDefault, KShapes.full)
                .clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 9.dp),
        ) { T(o, KType.smallStrong, if (sel) KColors.textOnInverse else KColors.textPrimary, maxLines = 1) }
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (onBack != null) 4.dp else 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    if (onBack != null) Box(Modifier.size(48.dp).clip(KShapes.full).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Ico(KIcons.back, 24.dp, KColors.iconStrong) }
    T(title, if (onBack != null) KType.h2 else KType.h1, modifier = Modifier.weight(1f), maxLines = 1)
    action?.invoke()
}

data class Tab(val key: String, val title: String, val icon: ImageVector, val counter: Int = 0)

/** Нижнее меню: в центре — круглая кнопка сканера. */
@Composable
fun BottomTabs(tabs: List<Tab>, active: String, onSelect: (String) -> Unit) = Column(Modifier.fillMaxWidth().background(KColors.bgSurface)) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(KColors.borderDefault))
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
        tabs.forEach { t ->
            val sel = t.key == active
            Column(
                Modifier.weight(1f).clip(KShapes.md).clickable(remember { MutableInteractionSource() }, null) { onSelect(t.key) }.padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (t.key == "scan") {
                    Box(Modifier.size(52.dp).clip(KShapes.full).background(KColors.bgInverse), contentAlignment = Alignment.Center) { Ico(KIcons.scan, 26.dp, KColors.iconOnInverse) }
                } else {
                    Box(Modifier.size(56.dp, 32.dp).clip(KShapes.full).background(if (sel) KColors.bgBrandSoft else Color.Transparent), contentAlignment = Alignment.Center) {
                        Ico(t.icon, 24.dp, if (sel) KColors.iconStrong else KColors.iconDefault)
                        if (t.counter > 0) Box(Modifier.align(Alignment.TopEnd).padding(end = 6.dp).clip(KShapes.full).background(KColors.bgInverse).padding(horizontal = 5.dp)) {
                            T(t.counter.toString(), KType.caption.copy(fontSize = KType.caption.fontSize * 0.85f), KColors.textOnInverse)
                        }
                    }
                }
                T(t.title, KType.caption, if (sel) KColors.textPrimary else KColors.textSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
fun ErrorBanner(text: String) = Row(
    Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.statusDangerSoft).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) { Ico(KIcons.alert, 22.dp, KColors.iconDanger); T(text, KType.small) }

@Composable
fun Retry(text: String, onRetry: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    ErrorBanner(text); KButton("Повторить", onRetry, Modifier.fillMaxWidth(), style = BtnStyle.Secondary, icon = KIcons.history)
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String) = Column(
    Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
) { IconCircle(icon, KColors.bgBrandSoft, 64.dp); T(title, KType.subtitle); T(text, KType.small, KColors.textSecondary) }

@Composable
fun Loading() = Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { T("Загрузка…", KType.body, KColors.textSecondary) }

/** Нижняя шторка поверх экрана (выбор из списка, формы). */
class SheetHost {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    fun show(c: @Composable () -> Unit) { content = c }
    fun hide() { content = null }
}

@Composable
fun BoxScope.SheetLayer(host: SheetHost) {
    val c = host.content ?: return
    Box(Modifier.fillMaxSize().background(Color(0x661E1B16)).clickable(remember { MutableInteractionSource() }, null) { host.hide() })
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 640.dp).clip(KShapes.xl).background(KColors.bgSurface)
            .clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp, 4.dp).clip(KShapes.full).background(KColors.borderStrong)); Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth()) { c() }
    }
}

@Composable
fun QrCode(text: String, size: Dp) {
    val m = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1)) }
    Canvas(Modifier.size(size).background(Color.White)) {
        val cell = this.size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) drawRect(KColors.textPrimary, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
    }
}

@Composable
fun Logo(onYellow: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Image(KIcons.brandMark(onYellow), null, Modifier.size(40.dp)); T("Каптёрка", KType.h2)
}
