package ru.kapterka.desktop.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.data.Label
import ru.kapterka.desktop.data.Labels
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.*

private val COLS = listOf("Категория" to 150.dp, "Место" to 180.dp, "У кого" to 140.dp, "Статус" to 130.dp, "Стоимость" to 110.dp)

fun AssetDto.label() = Label(code, inv, listOf(name, model).filter { it.isNotBlank() }.joinToString(" · "))

@Composable
fun CatalogScreen(state: AppState, onScan: () -> Unit) {
    var query by remember { mutableStateOf(state.catalogQuery) }
    var debounced by remember { mutableStateOf(query) }
    var category by remember { mutableStateOf<Long?>(null) }
    var location by remember { mutableStateOf<Long?>(null) }
    var status by remember { mutableStateOf<AssetStatus?>(null) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var adding by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    val launch = rememberLauncher(state)
    LaunchedEffect(query) { delay(250); debounced = query; state.catalogQuery = query }

    val cats = load(state.refresh) { state.api.categories() }
    val locs = load(state.refresh) { state.api.locations() }
    val assets = load(debounced, category, location, status, state.refresh) { state.api.assets(debounced, status, category, location) }
    val list = assets.data.orEmpty()

    TopBar(state, "Каталог", assets.data?.let { "${Fmt.units(it.size)} на ${Fmt.moneyShort(it.sumOf { a -> a.cost })}" }, onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchField(query, { query = it }, "Название, номер, модель или сотрудник", Modifier.width(340.dp))
            FilterPill("Категория", listOf<Pair<Long?, String>>(null to "Все") + cats.data.orEmpty().map { it.id to it.name }, category) { category = it }
            FilterPill("Место", listOf<Pair<Long?, String>>(null to "Все") + locs.data.orEmpty().map { it.id to it.name }, location) { location = it }
            FilterPill("Статус", listOf<Pair<AssetStatus?, String>>(null to "Все") + AssetStatus.entries.filter { it != AssetStatus.WRITTEN_OFF }.map { it to it.title }, status) { status = it }
            Spacer(Modifier.weight(1f))
            KButton("Excel", { exportCatalog(list) }, style = BtnStyle.Secondary, icon = KIcons.download, enabled = list.isNotEmpty())
            KButton("Добавить единицу", { adding = true }, icon = KIcons.plus)
        }
        if (selected.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(KShapes.md).background(KColors.bgInverse).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                T("Выбрано: ${Fmt.units(selected.size)}", KType.smallStrong, KColors.textOnInverse, Modifier.weight(1f))
                InverseAction("Печать меток", KIcons.printer) {
                    val items = list.filter { it.id in selected }
                    Labels.save(items.map { it.label() }, "Метки_${items.size}")
                }
                InverseAction("Переместить", KIcons.move) { moving = true }
                InverseAction("Снять выбор", KIcons.close) { selected = emptySet() }
            }
        }
        assets.error?.let { ErrorBanner(it) }
        Column(Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg)) {
            Row(
                Modifier.fillMaxWidth().background(KColors.bgSubtle).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                KCheckbox(list.isNotEmpty() && selected.size == list.size) { all -> selected = if (all) list.map { it.id }.toSet() else emptySet() }
                T("Наименование", KType.caption, KColors.textSecondary, Modifier.weight(1f))
                COLS.forEach { (t, w) -> T(t, KType.caption.copy(textAlign = if (t == "Стоимость") TextAlign.End else TextAlign.Start), KColors.textSecondary, Modifier.width(w)) }
            }
            if (assets.loading && assets.data == null) Loading()
            if (!assets.loading && list.isEmpty()) {
                EmptyState(KIcons.catalog, if (debounced.isBlank() && category == null && location == null && status == null) "Каталог пуст" else "Ничего не нашлось",
                    if (debounced.isBlank() && category == null && location == null && status == null) "Добавьте первую единицу — инструмент, технику или спецодежду. Наклейку с QR-кодом можно будет сразу напечатать."
                    else "Попробуйте изменить запрос или сбросить фильтры.")
            }
            list.forEach { a ->
                CatalogRow(a, a.id in selected, { on -> selected = if (on) selected + a.id else selected - a.id }) { state.openAsset(a.id) }
            }
        }
    }

    if (adding) AddAssetDialog(state, cats.data.orEmpty(), locs.data.orEmpty(), { adding = false }) { created ->
        adding = false
        state.changed()
        state.notify("Добавлено: ${Fmt.units(created.size)}. Напечатайте наклейки, чтобы единицы можно было сканировать.")
        selected = created.map { it.id }.toSet()
    }
    if (moving) MoveDialog(state, locs.data.orEmpty(), selected.toList(), { moving = false }) {
        moving = false; selected = emptySet(); state.changed()
    }
}

@Composable
private fun InverseAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Row(
        Modifier.clip(KShapes.full).background(if (hovered) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .hoverable(src).clickable(src, null, onClick = onClick).hand().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { Ico(icon, 20.dp, KColors.iconOnInverse); T(text, KType.button, KColors.textOnInverse) }
}

@Composable
private fun CatalogRow(a: AssetDto, checked: Boolean, onCheck: (Boolean) -> Unit, onOpen: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Column {
        Divider()
        Row(
            Modifier.fillMaxWidth().background(if (checked) KColors.bgBrandSoft else if (hovered) KColors.bgApp else Color.Transparent)
                .hoverable(src).clickable(src, null, onClick = onOpen).hand().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            KCheckbox(checked, onCheck)
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Thumb(40.dp)
                Column {
                    T(a.name, KType.smallStrong, maxLines = 1)
                    T(a.inv, KType.caption, KColors.textSecondary)
                }
            }
            Cell(a.categoryName, COLS[0].second)
            Cell(a.locationName, COLS[1].second)
            Cell(a.holderName?.let(Fmt::short) ?: "—", COLS[2].second)
            Box(Modifier.width(COLS[3].second)) { if (a.overdue) OverdueChip() else StatusChip(a.status) }
            T(Fmt.money(a.cost), KType.small.copy(textAlign = TextAlign.End), modifier = Modifier.width(COLS[4].second), maxLines = 1)
        }
    }
}

@Composable
private fun Cell(text: String, w: Dp) = T(text, KType.small, modifier = Modifier.width(w), maxLines = 2)

@Composable
fun AddAssetDialog(state: AppState, cats: List<CategoryDto>, locs: List<LocationDto>, onDismiss: () -> Unit, onDone: (List<AssetDto>) -> Unit) {
    var name by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var serial by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf(cats.firstOrNull()?.id) }
    var loc by remember { mutableStateOf(locs.firstOrNull()?.id) }
    var cost by remember { mutableStateOf("") }
    var count by remember { mutableStateOf("1") }
    var purchase by remember { mutableStateOf("") }
    var warranty by remember { mutableStateOf("") }
    var service by remember { mutableStateOf("") }
    val extra = remember { mutableStateMapOf<String, String>() }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    val fields = cats.firstOrNull { it.id == cat }?.fields.orEmpty()

    Modal("Новая единица", onDismiss, 680.dp) {
        TextInput("Название", name, { name = it }, placeholder = "Перфоратор Bosch GBH 2-26")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SelectField("Категория", cats.map { it.id to it.name }, cat, { cat = it }, Modifier.weight(1f))
            SelectField("Место хранения", locs.map { it.id to it.name }, loc, { loc = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Модель", model, { model = it }, Modifier.weight(1f))
            TextInput("Серийный номер", serial, { serial = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Стоимость, ₽", cost, { v -> cost = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = "0")
            TextInput("Сколько одинаковых", count, { v -> count = v.filter { it.isDigit() }.take(3) }, Modifier.weight(1f), hint = "Каждая получит свой номер и наклейку")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Дата покупки", purchase, { purchase = it }, Modifier.weight(1f), placeholder = "ДД.ММ.ГГГГ")
            TextInput("Гарантия до", warranty, { warranty = it }, Modifier.weight(1f), placeholder = "ДД.ММ.ГГГГ")
            TextInput("Следующее ТО", service, { service = it }, Modifier.weight(1f), placeholder = "ДД.ММ.ГГГГ")
        }
        if (fields.isNotEmpty()) {
            T("Поля категории", KType.subtitle)
            fields.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { f -> TextInput(f, extra[f] ?: "", { extra[f] = it }, Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton("Добавить", {
                error = null
                launch {
                    try {
                        val created = state.api.addAssets(AssetInput(
                            name = name, model = model, serial = serial, categoryId = cat ?: 0, locationId = loc ?: 0,
                            cost = cost.toLongOrNull() ?: 0, purchaseDate = Fmt.parseDate(purchase), warrantyUntil = Fmt.parseDate(warranty),
                            nextServiceDate = Fmt.parseDate(service), extra = extra.filterKeys { it in fields }, count = count.toIntOrNull() ?: 1,
                        ))
                        onDone(created)
                    } catch (e: ru.kapterka.desktop.data.ApiFailure) { error = e.message }
                }
            }, icon = KIcons.check, enabled = name.isNotBlank())
        }
    }
}

@Composable
fun MoveDialog(state: AppState, locs: List<LocationDto>, ids: List<Long>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var loc by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal("Переместить ${Fmt.units(ids.size)}", onDismiss) {
        SelectField("Куда", locs.map { it.id to "${it.name} · ${it.kind}" }, loc, { loc = it })
        T("Единицы, которые сейчас у сотрудников, переместить нельзя — сначала их нужно вернуть.", KType.small, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton("Переместить", {
                launch {
                    try { val r = state.api.move(MoveRequest(ids, loc!!)); state.notify(r.message); onDone() }
                    catch (e: ru.kapterka.desktop.data.ApiFailure) { error = e.message }
                }
            }, icon = KIcons.move, enabled = loc != null)
        }
    }
}
