package ru.kapterka.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.shared.AssetStatus

// ---------- Текст ----------

@Composable
fun T(
    text: String, style: TextStyle = KType.body, color: Color = KColors.textPrimary,
    modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE,
) = BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Ico(icon: ImageVector, size: Dp = 20.dp, color: Color = KColors.iconDefault, modifier: Modifier = Modifier) =
    Image(icon, null, modifier.size(size), colorFilter = ColorFilter.tint(color))

fun Modifier.hand() = pointerHoverIcon(PointerIcon.Hand)

// ---------- Кнопка ----------

enum class BtnStyle { Primary, Dark, Secondary, Ghost, Danger }
enum class BtnSize { M, L }

@Composable
fun KButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: BtnStyle = BtnStyle.Primary,
    size: BtnSize = BtnSize.M, icon: ImageVector? = null, enabled: Boolean = true,
) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val (bg, fg, border) = when (style) {
        BtnStyle.Primary -> Triple(if (pressed) KColors.bgBrandPressed else KColors.bgBrand, KColors.textOnBrand, null)
        BtnStyle.Dark -> Triple(KColors.bgInverse, KColors.textOnInverse, null)
        BtnStyle.Secondary -> Triple(KColors.bgSurface, KColors.textPrimary, KColors.borderDefault)
        BtnStyle.Ghost -> Triple(Color.Transparent, KColors.textPrimary, null)
        BtnStyle.Danger -> Triple(KColors.statusDangerSoft, KColors.textDanger, null)
    }
    val shown = when {
        !enabled -> bg
        hovered && style == BtnStyle.Ghost -> KColors.bgSubtle
        hovered && style == BtnStyle.Dark -> lerp(bg, Color.White, 0.12f)
        hovered -> lerp(bg, Color.Black, 0.05f)
        else -> bg
    }
    val l = size == BtnSize.L
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(KShapes.full)
            .background(shown)
            .then(if (border != null) Modifier.border(1.dp, border, KShapes.full) else Modifier)
            .hoverable(src)
            .clickable(src, null, enabled = enabled, onClick = onClick)
            .hand()
            .padding(horizontal = if (l) 32.dp else 22.dp, vertical = if (l) 22.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (l) 12.dp else 8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Ico(icon, if (l) 28.dp else 20.dp, fg)
        T(text, if (l) KType.terminalButton else KType.button, fg, maxLines = 1)
    }
}

@Composable
fun IconButton(icon: ImageVector, onClick: () -> Unit, size: Dp = 44.dp, tint: Color = KColors.iconStrong, bordered: Boolean = true) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Box(
        Modifier.size(size).clip(KShapes.full)
            .background(if (hovered) KColors.bgSubtle else if (bordered) KColors.bgSurface else Color.Transparent)
            .then(if (bordered) Modifier.border(1.dp, KColors.borderDefault, KShapes.full) else Modifier)
            .hoverable(src).clickable(src, null, onClick = onClick).hand(),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, 20.dp, tint) }
}

// ---------- Статусы ----------

fun statusColors(s: AssetStatus): Pair<Color, Color> = when (s) {
    AssetStatus.AVAILABLE -> KColors.statusAvailable to KColors.statusAvailableSoft
    AssetStatus.ISSUED -> KColors.statusIssued to KColors.statusIssuedSoft
    AssetStatus.CHECK -> KColors.statusCheck to KColors.statusCheckSoft
    AssetStatus.REPAIR -> KColors.statusRepair to KColors.statusRepairSoft
    AssetStatus.WRITTEN_OFF -> KColors.statusOff to KColors.statusOffSoft
}

@Composable
fun Chip(text: String, dot: Color, soft: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(KShapes.full).background(soft).padding(start = 8.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(KShapes.full).background(dot))
        T(text, KType.smallStrong, maxLines = 1)
    }
}

@Composable
fun StatusChip(s: AssetStatus) { val (d, b) = statusColors(s); Chip(s.title, d, b) }

@Composable
fun OverdueChip() = Chip("Просрочен", KColors.statusDanger, KColors.statusDangerSoft)

@Composable
fun ServiceChip() = Chip("Скоро ТО", KColors.statusRepair, KColors.statusRepairSoft)

// ---------- Поля ввода ----------

@Composable
private fun InputBox(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier, leading: ImageVector?,
    password: Boolean, onSubmit: (() -> Unit)?, singleLine: Boolean = true, minHeight: Dp = 48.dp,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value, onChange,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        textStyle = KType.body.copy(color = KColors.textPrimary),
        singleLine = singleLine,
        cursorBrush = SolidColor(KColors.textPrimary),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Go else ImeAction.Default),
        keyboardActions = KeyboardActions(onGo = { onSubmit?.invoke() }),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = minHeight).clip(KShapes.md).background(KColors.bgSurface)
                    .border(if (focused) 2.dp else 1.dp, if (focused) KColors.borderFocus else KColors.borderDefault, KShapes.md)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (leading != null) Ico(leading, 20.dp)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) T(placeholder, KType.body, KColors.textSecondary, maxLines = 1)
                    inner()
                }
            }
        },
    )
}

/** Запуск действия по Enter для однострочных полей. */
fun Modifier.onEnter(action: (() -> Unit)?): Modifier = if (action == null) this else this.onPreviewKeyEvent { e ->
    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && (e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter)) { action(); true } else false
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onSubmit: (() -> Unit)? = null) =
    InputBox(value, onChange, placeholder, modifier.onEnter(onSubmit), KIcons.search, false, onSubmit)

@Composable
fun TextInput(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    password: Boolean = false, hint: String? = null, onSubmit: (() -> Unit)? = null, singleLine: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(label, KType.smallStrong)
        InputBox(value, onChange, placeholder, Modifier.fillMaxWidth().onEnter(if (singleLine) onSubmit else null), null, password, onSubmit, singleLine, if (singleLine) 48.dp else 96.dp)
        if (hint != null) T(hint, KType.caption, KColors.textSecondary)
    }
}

/** Поле-список: подпись сверху, значение и шеврон. */
@Composable
fun <K> SelectField(
    label: String, options: List<Pair<K, String>>, selected: K?, onSelect: (K) -> Unit,
    modifier: Modifier = Modifier, placeholder: String = "Выберите",
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(label, KType.smallStrong)
        Dropdown(options, onSelect) { open ->
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(KShapes.md).background(KColors.bgSurface)
                    .border(if (open) 2.dp else 1.dp, if (open) KColors.borderFocus else KColors.borderDefault, KShapes.md)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val text = options.firstOrNull { it.first == selected }?.second
                T(text ?: placeholder, KType.body, if (text == null) KColors.textSecondary else KColors.textPrimary, Modifier.weight(1f), 1)
                Ico(KIcons.chevronDown, 20.dp)
            }
        }
    }
}

/** Фильтр-«таблетка» в панели инструментов. */
@Composable
fun <K> FilterPill(title: String, options: List<Pair<K?, String>>, selected: K?, onSelect: (K?) -> Unit) {
    Dropdown(options, onSelect) { _ ->
        Row(
            Modifier.clip(KShapes.full).background(if (selected != null) KColors.bgBrandSoft else KColors.bgSurface)
                .border(1.dp, KColors.borderDefault, KShapes.full).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            T("$title: " + (options.firstOrNull { it.first == selected }?.second ?: "все"), KType.smallStrong, maxLines = 1)
            Ico(KIcons.chevronDown, 16.dp)
        }
    }
}

@Composable
fun <K> Dropdown(options: List<Pair<K, String>>, onSelect: (K) -> Unit, anchor: @Composable (open: Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var height by remember { mutableStateOf(0) }
    Box(Modifier.onGloballyPositioned { height = it.size.height }.clickable { open = !open }.hand()) {
        anchor(open)
        if (open) {
            Popup(offset = IntOffset(0, height + 6), onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                Column(
                    Modifier.widthIn(min = 220.dp, max = 420.dp).heightIn(max = 360.dp).clip(KShapes.md).background(KColors.bgSurface)
                        .border(1.dp, KColors.borderDefault, KShapes.md).verticalScroll(rememberScrollState()).padding(6.dp),
                ) {
                    options.forEach { (k, v) ->
                        HoverRow(onClick = { onSelect(k); open = false }) { T(v, KType.small, maxLines = 1) }
                    }
                }
            }
        }
    }
}

@Composable
fun HoverRow(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Row(
        modifier.fillMaxWidth().clip(KShapes.sm).background(if (hovered) KColors.bgSubtle else Color.Transparent)
            .hoverable(src).clickable(src, null, onClick = onClick).hand().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

// ---------- Навигация, плитки, мелочи ----------

@Composable
fun NavItem(icon: ImageVector, title: String, active: Boolean, counter: Int = 0, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().clip(KShapes.md)
            .background(if (active) KColors.bgBrandSoft else if (hovered) KColors.bgSubtle else Color.Transparent)
            .hoverable(src).clickable(src, null, onClick = onClick).hand().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Ico(icon, 20.dp, if (active) KColors.iconStrong else KColors.iconDefault)
        T(title, KType.smallStrong, if (active) KColors.textPrimary else KColors.textSecondary, Modifier.weight(1f), 1)
        if (counter > 0) Box(Modifier.clip(KShapes.full).background(KColors.bgInverse).padding(horizontal = 8.dp, vertical = 2.dp)) {
            T(counter.toString(), KType.caption, KColors.textOnInverse)
        }
    }
}

@Composable
fun KCard(modifier: Modifier = Modifier, padding: Dp = 24.dp, gap: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(
        modifier.clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg).padding(padding),
        verticalArrangement = Arrangement.spacedBy(gap), content = content,
    )

@Composable
fun KpiTile(title: String, value: String, note: String, modifier: Modifier = Modifier) = KCard(modifier, gap = 8.dp) {
    T(title, KType.smallStrong, KColors.textSecondary)
    T(value, KType.display)
    T(note, KType.small, KColors.textSecondary, maxLines = 1)
}

@Composable
fun Avatar(initials: String, size: Dp = 32.dp) = Box(
    Modifier.size(size).clip(KShapes.full).background(KColors.bgBrandSoft), contentAlignment = Alignment.Center,
) { T(initials, if (size > 40.dp) KType.h2 else KType.caption) }

@Composable
fun KCheckbox(checked: Boolean, onChange: (Boolean) -> Unit) = Box(
    Modifier.size(20.dp).clip(KShapes.sm)
        .background(if (checked) KColors.bgInverse else KColors.bgSurface)
        .then(if (checked) Modifier else Modifier.border(1.5.dp, KColors.borderStrong, KShapes.sm))
        .clickable { onChange(!checked) }.hand(),
    contentAlignment = Alignment.Center,
) { if (checked) Ico(KIcons.check, 14.dp, KColors.iconOnInverse) }

@Composable
fun Thumb(size: Dp = 40.dp) = Box(
    Modifier.size(size).clip(KShapes.md).background(KColors.bgSubtle), contentAlignment = Alignment.Center,
) { Ico(KIcons.catalog, size * 0.45f) }

@Composable
fun IconCircle(icon: ImageVector, bg: Color, size: Dp = 44.dp, iconColor: Color = KColors.iconStrong) = Box(
    Modifier.size(size).clip(KShapes.full).background(bg), contentAlignment = Alignment.Center,
) { Ico(icon, size * 0.45f, iconColor) }

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(KColors.borderDefault))

@Composable
fun ErrorBanner(text: String, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.statusDangerSoft).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Ico(KIcons.alert, 22.dp, KColors.iconDanger)
    T(text, KType.small)
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) = Column(
    modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    IconCircle(icon, KColors.bgBrandSoft, 72.dp)
    T(title, KType.h2)
    T(text, KType.body, KColors.textSecondary, Modifier.widthIn(max = 520.dp))
    action?.invoke()
}

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
    T("Загрузка…", KType.body, KColors.textSecondary)
}

/** Модальное окно поверх всего окна приложения. */
@Composable
fun Modal(title: String, onDismiss: () -> Unit, width: Dp = 520.dp, content: @Composable ColumnScope.() -> Unit) {
    Popup(alignment = Alignment.Center, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Box(Modifier.fillMaxSize().background(Color(0x661E1B16)).clickable(remember { MutableInteractionSource() }, null) { onDismiss() }, contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(width).heightIn(max = 760.dp).clip(KShapes.xl).background(KColors.bgSurface)
                    .clickable(remember { MutableInteractionSource() }, null) {}.verticalScroll(rememberScrollState()).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(title, KType.h1, modifier = Modifier.weight(1f))
                    IconButton(KIcons.close, onDismiss, 40.dp, bordered = false)
                }
                content()
            }
        }
    }
}

/** QR-код из цифрового кода единицы или бейджа. */
@Composable
fun QrCode(code: String, size: Dp, modifier: Modifier = Modifier) {
    val matrix = remember(code) {
        QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    }
    Canvas(modifier.size(size).background(Color.White)) {
        val cell = this.size.width / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix.get(x, y)) drawRect(KColors.textPrimary, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
