package ru.kapterka.desktop.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.kapterka.desktop.*
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.Codes

@Composable
fun Workplace(state: AppState) {
    val scope = rememberCoroutineScope()
    var scanOpen by remember { mutableStateOf(false) }

    // Скан наклейки в любом разделе — открыть карточку единицы.
    LaunchedEffect(Unit) {
        state.scans.collect { code ->
            scanOpen = false
            state.inventoryScanner?.let { it(code); return@collect }
            if (Codes.parseBadge(code) != null) { state.notify("Это бейдж сотрудника. Его сканируют на терминале склада."); return@collect }
            state.act {
                val inv = Codes.parseInv(code)
                val found = state.api.assets(q = code).firstOrNull { inv != null && it.code == Codes.assetCode(inv) }
                if (found != null) state.openAsset(found.id) else state.notify("Единица с кодом $code не найдена")
            }
        }
    }

    Row(Modifier.fillMaxSize()) {
        Sidebar(state)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val id = state.assetId
            val empId = state.employeeId
            when {
                id != null -> AssetScreen(state, id, onScan = { scanOpen = true })
                empId != null -> EmployeeScreen(state, empId) { scanOpen = true }
                else -> when (state.section) {
                    Section.HOME -> DashboardScreen(state) { scanOpen = true }
                    Section.CATALOG -> CatalogScreen(state) { scanOpen = true }
                    Section.ACCEPTANCE -> AcceptanceScreen(state) { scanOpen = true }
                    Section.EMPLOYEES -> EmployeesScreen(state) { scanOpen = true }
                    Section.SETTINGS -> SettingsScreen(state) { scanOpen = true }
                    Section.MOVES -> MovesScreen(state) { scanOpen = true }
                    Section.REPAIR -> RepairScreen(state) { scanOpen = true }
                    Section.CONSUMABLES -> ConsumablesScreen(state) { scanOpen = true }
                    Section.INVENTORY -> InventoryScreen(state) { scanOpen = true }
                    Section.REPORTS -> ReportsScreen(state) { scanOpen = true }
                    else -> PlannedScreen(state, state.section) { scanOpen = true }
                }
            }
        }
    }
    if (scanOpen) Modal("Сканирование", { scanOpen = false }, 460.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(KIcons.scan, KColors.bgBrandSoft, 64.dp)
            T("Поднесите QR-код наклейки к сканеру — карточка единицы откроется сама.", KType.body)
        }
        T("Сканер работает на любом экране, эту кнопку нажимать не обязательно. Нет сканера — введите номер в поиске сверху.", KType.small, KColors.textSecondary)
    }
}

@Composable
private fun Sidebar(state: AppState) {
    val counts = load(state.section, state.assetId, state.refresh) { state.api.dashboard() }
    val s = state.session ?: return
    Column(
        Modifier.width(264.dp).fillMaxHeight().background(KColors.bgSurface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.padding(8.dp)) { Logo(32.dp) }
        Column(Modifier.fillMaxWidth().clip(KShapes.md).background(KColors.bgSubtle).padding(12.dp)) {
            T(s.org.name, KType.smallStrong, maxLines = 1)
            T("Тариф «${s.org.plan.title}»", KType.caption, KColors.textSecondary)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Section.entries.forEach { sec ->
                val counter = when (sec) {
                    Section.ACCEPTANCE -> counts.data?.pendingReturns ?: 0
                    Section.REPAIR -> counts.data?.repair ?: 0
                    Section.CONSUMABLES -> counts.data?.lowStock ?: 0
                    else -> 0
                }
                NavItem(sec.icon, sec.title, state.section == sec && state.assetId == null || (sec == Section.CATALOG && state.assetId != null), counter) { state.open(sec) }
            }
        }
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(s.user.initials)
            Column(Modifier.weight(1f)) {
                T(Fmt.short(s.user.name), KType.smallStrong, maxLines = 1)
                T(s.user.role.title, KType.caption, KColors.textSecondary)
            }
            IconButton(KIcons.logout, { state.logout() }, 36.dp, KColors.iconDefault, bordered = false)
        }
    }
    Box(Modifier.width(1.dp).fillMaxHeight().background(KColors.borderDefault))
}

/** Верхняя панель раздела: заголовок, поиск, уведомления, «Сканировать». */
@Composable
fun TopBar(state: AppState, title: String, subtitle: String?, onScan: () -> Unit) {
    var q by remember { mutableStateOf("") }
    Column {
        Row(
            Modifier.fillMaxWidth().background(KColors.bgSurface).padding(horizontal = 32.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                T(title, KType.h1, maxLines = 1)
                if (subtitle != null) T(subtitle, KType.small, KColors.textSecondary, maxLines = 1)
            }
            SearchField(q, { q = it }, "Найти или отсканировать…", Modifier.width(360.dp)) {
                if (q.isNotBlank()) { state.catalogQuery = q.trim(); state.open(Section.CATALOG); q = "" }
            }
            IconButton(KIcons.bell, { state.open(Section.HOME) })
            KButton("Сканировать", onScan, style = BtnStyle.Dark, icon = KIcons.scan)
        }
        Divider()
    }
}

/** Прокручиваемая рабочая область под верхней панелью. */
@Composable
fun Body(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
    verticalArrangement = Arrangement.spacedBy(24.dp), content = content,
)

/** Разделы следующих очередей: честно показываем, что появится и когда. */
@Composable
private fun PlannedScreen(state: AppState, section: Section, onScan: () -> Unit) {
    TopBar(state, section.title, null, onScan)
    val text = when (section) {
        Section.MOVES -> "Перевод единиц между складами, объектами и машинами с журналом перемещений. Уже сейчас переместить можно из «Каталога»: отметьте строки и нажмите «Переместить»."
        Section.REPAIR -> "Что в ремонте сейчас, план обслуживания, поверок и страховок, стоимость ремонтов. Уже сейчас в ремонт можно отправить при приёмке возврата."
        Section.CONSUMABLES -> "Остатки по местам, приход и расход, минимальные остатки и напоминание, когда пора закупать."
        Section.INVENTORY -> "Сверка по месту: сканируете всё, что видите, программа показывает расхождения и формирует ведомость."
        Section.REPORTS -> "Стоимость по местам и сотрудникам, просрочки и потери за период, выгрузка в Excel и акты в PDF."
        else -> ""
    }
    Body {
        EmptyState(section.icon, "Раздел появится в ${if (section.queue == 2) "следующей" else "третьей"} очереди", text)
    }
}

/** Небольшая обёртка: запуск корутины из обработчика клика. */
@Composable
fun rememberLauncher(state: AppState): (suspend () -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    return { block -> scope.launch { state.act { block() } } }
}
