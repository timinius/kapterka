package ru.kapterka.desktop.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.act
import ru.kapterka.desktop.data.*
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.*
import java.time.LocalDate

// ======================= Печатные документы =======================

object Acts {
    fun writeOff(org: String, w: WriteOffDto) = Docs.save(
        "Акт_списания_${w.asset.inv}", "Акт списания", org,
        listOf(
            "Дата" to (w.decidedAt?.let(Fmt::abs) ?: "—"),
            "Причина" to w.reason.title,
            "Оформил" to Fmt.short(w.requestedBy),
            "Утвердил" to (w.decidedBy?.let(Fmt::short) ?: "—"),
        ),
        listOf(DocTable(
            listOf("Инв. номер", "Наименование", "Модель", "Категория", "Стоимость"), listOf(0.14f, 0.36f, 0.18f, 0.18f, 0.14f),
            listOf(listOf(w.asset.inv, w.asset.name, w.asset.model, w.asset.categoryName, Fmt.money(w.asset.cost))), right = setOf(4),
        )),
        totals = listOf("Итого списано на сумму: ${Fmt.money(w.asset.cost)}"),
        signatures = listOf("Кладовщик", "Руководитель"),
        note = if (w.comment.isNotBlank()) "Обстоятельства: ${w.comment}" else null,
    )

    fun inventory(org: String, inv: InventoryDto) {
        val rows = inv.items.filter { it.expected }.map {
            listOf(it.asset.inv, it.asset.name, if (it.asset.status == AssetStatus.ISSUED) "у сотрудника" else if (it.found) "есть" else "нет",
                it.resolution?.title ?: "", Fmt.money(it.asset.cost))
        }
        val mis = inv.misplaced.map { listOf(it.asset.inv, it.asset.name, it.asset.locationName, it.resolution?.title ?: "", Fmt.money(it.asset.cost)) }
        Docs.save(
            "Инвентаризационная_ведомость_${Fmt.date(LocalDate.now().toString())}", "Инвентаризационная ведомость", org,
            listOf(
                "Место" to inv.locationName, "Начата" to Fmt.when_(inv.startedAt),
                "Завершена" to (inv.finishedAt?.let(Fmt::abs) ?: "не завершена"), "Провёл" to Fmt.short(inv.startedBy),
            ),
            listOf(
                DocTable(listOf("Инв. номер", "Наименование", "Наличие", "Решение", "Стоимость"), listOf(0.14f, 0.40f, 0.14f, 0.18f, 0.14f), rows, setOf(4), "По учёту в этом месте"),
                DocTable(listOf("Инв. номер", "Наименование", "Числится в", "Решение", "Стоимость"), listOf(0.14f, 0.34f, 0.20f, 0.18f, 0.14f), mis, setOf(4), "Найдено, но числится в другом месте"),
            ),
            totals = listOf(
                "По учёту: ${inv.expectedCount}, найдено: ${inv.foundCount}, не найдено: ${inv.missing.size}, у сотрудников: ${inv.withEmployees.size}",
                "Недостача на сумму: ${Fmt.money(inv.missing.sumOf { it.asset.cost })}",
            ),
            signatures = listOf("Председатель комиссии", "Член комиссии", "Материально ответственное лицо"),
        )
    }

    fun assignment(org: String, card: EmployeeCardDto) = Docs.save(
        "Акт_закрепления_${card.employee.name.substringBefore(' ')}", "Акт о закреплении имущества", org,
        listOf("Сотрудник" to card.employee.name, "Должность" to card.employee.position.ifBlank { card.employee.role.title }, "Дата" to Fmt.date(LocalDate.now().toString())),
        listOf(
            DocTable(listOf("Инв. номер", "Наименование", "Объект", "Вернуть до", "Стоимость"), listOf(0.14f, 0.36f, 0.20f, 0.16f, 0.14f),
                card.assets.map { listOf(it.inv, it.name, it.locationName, it.dueAt?.let(Fmt::abs) ?: "", Fmt.money(it.cost)) }, setOf(4), "Инструмент и оборудование"),
            DocTable(listOf("Наименование", "Размер", "Выдано", "Носка до", "Стоимость"), listOf(0.36f, 0.14f, 0.18f, 0.18f, 0.14f),
                card.ppe.map { listOf(it.name, it.size, Fmt.date(java.time.Instant.ofEpochMilli(it.issuedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()), Fmt.date(it.dueDate), Fmt.money(it.cost)) },
                setOf(4), "Спецодежда и СИЗ"),
        ),
        totals = listOf("Итого за сотрудником: ${Fmt.money(card.assets.sumOf { it.cost } + card.ppe.sumOf { it.cost })}"),
        signatures = listOf("Сотрудник", "Кладовщик"),
        note = "Сотрудник несёт ответственность за сохранность перечисленного имущества и обязуется вернуть его в исправном состоянии в указанные сроки.",
    )
}

// ======================= Инвентаризация =======================

@Composable
fun InventoryScreen(state: AppState, onScan: () -> Unit) {
    val list = load(state.refresh) { state.api.inventories() }
    val locs = load(state.refresh) { state.api.locations() }
    var openId by remember { mutableStateOf<Long?>(null) }
    var starting by remember { mutableStateOf(false) }
    val active = list.data?.firstOrNull { it.finishedAt == null }
    LaunchedEffect(active?.id) { if (active != null && openId == null) openId = active.id }

    val id = openId
    if (id != null) { InventoryRun(state, id, onScan) { openId = null; state.changed() }; return }

    TopBar(state, "Инвентаризация", "Сверка: сканируете всё, что видите, — программа показывает расхождения", onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Во время сверки сканер отмечает найденное. Единицы у сотрудников показываются отдельно и недостачей не считаются.", KType.small, KColors.textSecondary, Modifier.weight(1f))
            KButton("Новая сверка", { starting = true }, icon = KIcons.inventory)
        }
        list.error?.let { ErrorBanner(it) }
        KCard(padding = 8.dp, gap = 0.dp) {
            if (list.data?.isEmpty() == true) EmptyState(KIcons.inventory, "Сверок ещё не было", "Начните с одного места — например, основного склада.")
            list.data.orEmpty().forEachIndexed { i, inv ->
                if (i > 0) Divider()
                HoverRow({ openId = inv.id }) {
                    IconCircle(KIcons.inventory, if (inv.finishedAt == null) KColors.bgBrandSoft else KColors.bgSubtle, 40.dp)
                    Column(Modifier.weight(1f)) {
                        T(inv.locationName, KType.smallStrong)
                        T("${Fmt.when_(inv.startedAt)} · ${Fmt.short(inv.startedBy)}", KType.caption, KColors.textSecondary)
                    }
                    T("найдено ${inv.foundCount} из ${inv.expectedCount}", KType.small, modifier = Modifier.width(180.dp))
                    if (inv.finishedAt == null) Chip("Идёт", KColors.statusIssued, KColors.statusIssuedSoft)
                    else if (inv.missing.isEmpty() && inv.misplaced.isEmpty()) Chip("Без расхождений", KColors.statusAvailable, KColors.statusAvailableSoft)
                    else Chip("Расхождений: ${inv.missing.size + inv.misplaced.size}", KColors.statusDanger, KColors.statusDangerSoft)
                }
            }
        }
    }
    if (starting) {
        var loc by remember { mutableStateOf<Long?>(locs.data?.firstOrNull()?.id) }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        Modal("Новая сверка", { starting = false }, 520.dp) {
            SelectField("Что проверяем", listOf<Pair<Long?, String>>(null to "Все места сразу") + locs.data.orEmpty().map { it.id to it.name }, loc, { loc = it })
            T("Программа запомнит, что должно быть в этом месте по учёту. Дальше сканируйте всё, что видите.", KType.small, KColors.textSecondary)
            error?.let { ErrorBanner(it) }
            KButton("Начать сверку", {
                scope.launch { state.act({ error = it }) { val inv = state.api.startInventory(loc); starting = false; openId = inv.id } }
            }, Modifier.fillMaxWidth(), icon = KIcons.scan)
        }
    }
}

@Composable
private fun InventoryRun(state: AppState, id: Long, onScan: () -> Unit, onBack: () -> Unit) {
    var inv by remember { mutableStateOf<InventoryDto?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var manual by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) { state.act { inv = state.api.inventory(id) } }
    fun scan(code: String) = scope.launch { state.act({ message = it to false }) { val r = state.api.inventoryScan(id, code); inv = r.inventory; message = r.message to r.ok } }
    val done = inv?.finishedAt != null
    // Пока сверка идёт, сканер отмечает найденное (а не открывает карточку).
    LaunchedEffect(id, done) { if (!done) state.inventoryScanner = { scan(it) } else state.inventoryScanner = null }
    DisposableEffect(Unit) { onDispose { state.inventoryScanner = null } }

    val d = inv
    TopBar(state, "Сверка: ${d?.locationName ?: "…"}", d?.let { "Найдено ${it.foundCount} из ${it.expectedCount}" + if (done) " · завершена" else " · сканируйте всё, что видите" }, onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.clickable { onBack() }.hand()) {
            Ico(KIcons.back, 18.dp, KColors.iconStrong); T("Ко всем сверкам", KType.smallStrong)
        }
        if (d == null) { Loading(); return@Body }
        if (!done) {
            KCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    IconCircle(KIcons.scan, KColors.bgBrandSoft, 56.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        T("Сканируйте наклейки по порядку, полка за полкой", KType.subtitle)
                        val pct = if (d.expectedCount == 0) 0f else d.foundCount.toFloat() / d.expectedCount
                        Box(Modifier.fillMaxWidth().height(10.dp).clip(KShapes.full).background(KColors.bgSubtle)) {
                            Box(Modifier.fillMaxWidth(pct).fillMaxHeight().clip(KShapes.full).background(KColors.bgBrand))
                        }
                    }
                    SearchField(manual, { manual = it }, "Номер вручную", Modifier.width(220.dp)) { if (manual.isNotBlank()) { scan(manual); manual = "" } }
                }
                message?.let { (m, ok) -> Chip(m, if (ok) KColors.statusAvailable else KColors.statusRepair, if (ok) KColors.statusAvailableSoft else KColors.statusRepairSoft) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (d.missing.isNotEmpty() || d.misplaced.isNotEmpty()) KCard(gap = 8.dp) {
                    T(if (done) "Расхождения и решения" else "Расхождения — решите, что с ними делать", KType.h2)
                    d.missing.forEach { Discrepancy(state, d, it, done, "Не найдена") { inv = it } }
                    d.misplaced.forEach { Discrepancy(state, d, it, done, "Числится в «${it.asset.locationName}»") { inv = it } }
                }
                KCard(padding = 8.dp, gap = 0.dp) {
                    Box(Modifier.padding(16.dp)) { T("По учёту здесь: ${d.items.count { it.expected }}" + if (d.withEmployees.isNotEmpty()) " · у сотрудников ${d.withEmployees.size}" else "", KType.h2) }
                    d.items.filter { it.expected }.forEach { item ->
                        Divider()
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val issued = item.asset.status == AssetStatus.ISSUED
                            Ico(if (item.found) KIcons.check else if (issued) KIcons.user else KIcons.clock, 20.dp,
                                if (item.found) KColors.statusAvailable else KColors.iconDefault)
                            T(item.asset.name, KType.smallStrong, modifier = Modifier.weight(1f), maxLines = 1)
                            T(item.asset.inv, KType.caption, KColors.textSecondary)
                            T(when { item.found -> "найдена"; issued -> "у ${Fmt.short(item.asset.holderName ?: "")}"; else -> "не отмечена" },
                                KType.small, if (item.found) KColors.statusAvailable else KColors.textSecondary, Modifier.width(150.dp))
                        }
                    }
                }
            }
            KCard(Modifier.width(320.dp)) {
                T("Итог", KType.h2)
                Stat("По учёту", d.expectedCount.toString())
                Stat("Найдено", d.foundCount.toString())
                Stat("Не найдено", d.missing.size.toString(), d.missing.isNotEmpty())
                Stat("Не на своём месте", d.misplaced.size.toString(), d.misplaced.isNotEmpty())
                Stat("У сотрудников", d.withEmployees.size.toString())
                Divider()
                KButton("Ведомость в PDF", { Acts.inventory(state.session?.org?.name ?: "", d) }, Modifier.fillMaxWidth(), style = BtnStyle.Secondary, icon = KIcons.printer)
                if (!done) {
                    val open = (d.missing + d.misplaced).count { it.resolution == null }
                    if (open > 0) T("Чтобы завершить, решите ${open} ${Fmt.plural(open, "расхождение", "расхождения", "расхождений")}.", KType.small, KColors.textSecondary)
                    KButton("Завершить сверку", {
                        scope.launch { state.act { inv = state.api.finishInventory(id); state.notify("Сверка завершена. Решения применены."); state.changed() } }
                    }, Modifier.fillMaxWidth(), icon = KIcons.check, enabled = open == 0)
                }
            }
        }
    }
}

@Composable
private fun Stat(k: String, v: String, warn: Boolean = false) = Row {
    T(k, KType.small, KColors.textSecondary, Modifier.weight(1f)); T(v, KType.smallStrong, if (warn) KColors.textDanger else KColors.textPrimary)
}

@Composable
private fun Discrepancy(state: AppState, inv: InventoryDto, item: InventoryItemDto, done: Boolean, what: String, onChange: (InventoryDto) -> Unit) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().clip(KShapes.md).background(KColors.bgApp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            T("${item.asset.name} · ${item.asset.inv}", KType.smallStrong, maxLines = 1)
            T("$what · ${Fmt.money(item.asset.cost)}", KType.small, KColors.textSecondary)
        }
        val options = if (item.expected) listOf(InventoryResolution.KEEP, InventoryResolution.LOSS)
            else listOfNotNull(InventoryResolution.MOVE_HERE.takeIf { inv.locationId != null }, InventoryResolution.KEEP)
        options.forEach { r ->
            val sel = item.resolution == r
            Box(
                Modifier.clip(KShapes.full).background(if (sel) KColors.bgInverse else KColors.bgSurface)
                    .border(1.dp, if (sel) KColors.bgInverse else KColors.borderDefault, KShapes.full)
                    .clickable(enabled = !done) { scope.launch { state.act { onChange(state.api.inventoryResolve(InventoryResolve(inv.id, item.asset.id, r))) } } }
                    .hand().padding(horizontal = 12.dp, vertical = 8.dp),
            ) { T(r.title, KType.smallStrong, if (sel) KColors.textOnInverse else KColors.textPrimary) }
        }
    }
}

// ======================= Отчёты =======================

private enum class Period(val title: String) { MONTH("Месяц"), QUARTER("Квартал"), YEAR("Год") }

@Composable
fun ReportsScreen(state: AppState, onScan: () -> Unit) {
    var period by remember { mutableStateOf(Period.MONTH) }
    val to = LocalDate.now()
    val from = when (period) { Period.MONTH -> to.minusMonths(1); Period.QUARTER -> to.minusMonths(3); Period.YEAR -> to.minusYears(1) }.plusDays(1)
    val rep = load(period, state.refresh) { state.api.report(from.toString(), to.toString()) }
    val org = state.session?.org?.name ?: ""
    TopBar(state, "Отчёты", "${Fmt.date(from.toString())} — ${Fmt.date(to.toString())}", onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Segmented(Period.entries.map { it.title }, period.ordinal) { period = Period.entries[it] }
            Spacer(Modifier.weight(1f))
            KButton("Выгрузить в Excel", { rep.data?.let { exportReport(org, it) } }, style = BtnStyle.Secondary, icon = KIcons.download, enabled = rep.data != null)
        }
        rep.error?.let { ErrorBanner(it) }
        val r = rep.data ?: run { if (rep.loading) Loading(); return@Body }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KpiTile("Имущество сейчас", Fmt.moneyShort(r.totalCost), "${Fmt.units(r.totalCount)}", Modifier.weight(1f))
            KpiTile("Потери за период", Fmt.money(r.lossesCost), "${r.losses.size} ${Fmt.plural(r.losses.size, "списание", "списания", "списаний")}", Modifier.weight(1f))
            KpiTile("Расходники", Fmt.money(r.consumablesCost), "израсходовано за период", Modifier.weight(1f))
            KpiTile("Ремонты", Fmt.money(r.repairsCost), "${r.repairs.size} завершено", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ReportTable("Стоимость по местам", listOf("Место", "Единиц", "Сумма"), r.byLocation.map { listOf(it.title, it.count.toString(), Fmt.money(it.sum)) }, Modifier.weight(1f))
            ReportTable("За сотрудниками", listOf("Сотрудник", "Единиц", "Сумма"), r.byEmployee.map { listOf(Fmt.short(it.title) + (if (it.note.isNotBlank()) " · ${it.note}" else ""), it.count.toString(), Fmt.money(it.sum)) }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ReportTable("Просрочки сейчас", listOf("Единица", "У кого", "Сумма"), r.overdue.map { listOf("${it.name} · ${it.inv}", Fmt.short(it.holderName ?: ""), Fmt.money(it.cost)) }, Modifier.weight(1f))
            ReportTable("Расход расходников", listOf("Позиция", "Кол-во", "Сумма"), r.consumablesSpent.map { listOf(it.title, "${it.count} ${it.note}", Fmt.money(it.sum)) }, Modifier.weight(1f))
        }
        KCard {
            T("Потери: списания за период", KType.h2)
            if (r.losses.isEmpty()) T("Списаний не было.", KType.small, KColors.textSecondary)
            r.losses.forEach { w ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        T("${w.asset.name} · ${w.asset.inv}", KType.smallStrong)
                        T("${w.reason.title}${if (w.comment.isNotBlank()) " — ${w.comment}" else ""} · ${w.decidedAt?.let(Fmt::abs) ?: ""}", KType.small, KColors.textSecondary, maxLines = 1)
                    }
                    T(Fmt.money(w.asset.cost), KType.smallStrong)
                    KButton("Акт", { Acts.writeOff(org, w) }, style = BtnStyle.Secondary, icon = KIcons.printer)
                }
            }
        }
    }
}

@Composable
private fun ReportTable(title: String, headers: List<String>, rows: List<List<String>>, modifier: Modifier) = KCard(modifier, gap = 10.dp) {
    T(title, KType.h2)
    Row { headers.forEachIndexed { i, h -> T(h, KType.caption.copy(textAlign = if (i > 0) TextAlign.End else TextAlign.Start), KColors.textSecondary, if (i == 0) Modifier.weight(1f) else Modifier.width(110.dp)) } }
    if (rows.isEmpty()) T("Нет данных за период.", KType.small, KColors.textSecondary)
    rows.forEach { r ->
        Divider()
        Row { r.forEachIndexed { i, c -> T(c, (if (i == 0) KType.small else KType.smallStrong).copy(textAlign = if (i > 0) TextAlign.End else TextAlign.Start), modifier = if (i == 0) Modifier.weight(1f) else Modifier.width(110.dp), maxLines = 1) } }
    }
}

private fun exportReport(org: String, r: ReportDto) = Excel.save("Отчёт_${r.from}_${r.to}", listOf(
    Sheet("По местам", listOf("Место", "Единиц", "Сумма, ₽"), r.byLocation.map { listOf(it.title, it.count, it.sum) }, listOf(36.0, 10.0, 14.0)),
    Sheet("По сотрудникам", listOf("Сотрудник", "Единиц", "Сумма, ₽", "Примечание"), r.byEmployee.map { listOf(it.title, it.count, it.sum, it.note) }, listOf(36.0, 10.0, 14.0, 18.0)),
    Sheet("Просрочки", listOf("Инв. номер", "Наименование", "У кого", "Вернуть до", "Стоимость, ₽"),
        r.overdue.map { listOf(it.inv, it.name, it.holderName, it.dueAt?.let(Fmt::abs), it.cost) }, listOf(12.0, 36.0, 28.0, 16.0, 14.0)),
    Sheet("Потери", listOf("Инв. номер", "Наименование", "Причина", "Комментарий", "Дата", "Стоимость, ₽"),
        r.losses.map { listOf(it.asset.inv, it.asset.name, it.reason.title, it.comment, it.decidedAt?.let(Fmt::abs), it.asset.cost) }, listOf(12.0, 36.0, 12.0, 36.0, 16.0, 14.0)),
    Sheet("Расходники", listOf("Позиция", "Количество", "Ед.", "Сумма, ₽"), r.consumablesSpent.map { listOf(it.title, it.count, it.note, it.sum) }, listOf(36.0, 12.0, 8.0, 14.0)),
    Sheet("Ремонты", listOf("Инв. номер", "Наименование", "Причина", "Работы", "Завершён", "Стоимость, ₽"),
        r.repairs.map { listOf(it.asset.inv, it.asset.name, it.reason, it.work, it.finishedAt?.let(Fmt::abs), it.cost) }, listOf(12.0, 32.0, 28.0, 32.0, 16.0, 14.0)),
))

fun exportCatalog(list: List<AssetDto>) = Excel.save("Каталог_${LocalDate.now()}", listOf(
    Sheet("Каталог", listOf("Инв. номер", "Наименование", "Модель", "Серийный №", "Категория", "Место", "Статус", "У кого", "Вернуть до", "Стоимость, ₽", "Следующее ТО"),
        list.map { listOf(it.inv, it.name, it.model, it.serial, it.categoryName, it.locationName, if (it.overdue) "Просрочен" else it.status.title, it.holderName, it.dueAt?.let(Fmt::abs), it.cost, it.nextServiceDate?.let(Fmt::date)) },
        listOf(12.0, 36.0, 18.0, 18.0, 22.0, 28.0, 14.0, 26.0, 16.0, 14.0, 14.0)),
))

// ======================= Карточка сотрудника и СИЗ =======================

@Composable
fun EmployeeScreen(state: AppState, id: Long, onScan: () -> Unit) {
    val card = load(id, state.refresh) { state.api.employeeCard(id) }
    var issuing by remember { mutableStateOf<PpeDto?>(null) }
    var issueNew by remember { mutableStateOf(false) }
    val c = card.data
    TopBar(state, c?.employee?.name ?: "Сотрудник", c?.let { listOf(it.employee.role.title, it.employee.position).filter { s -> s.isNotBlank() }.distinct().joinToString(" · ") }, onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.clickable { state.employeeId = null }.hand()) {
            Ico(KIcons.back, 18.dp, KColors.iconStrong); T("Ко всем сотрудникам", KType.smallStrong)
        }
        card.error?.let { ErrorBanner(it) }
        if (c == null) { if (card.loading) Loading(); return@Body }
        KCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Avatar(c.employee.name.split(' ').take(2).joinToString("") { it.take(1) }, 64.dp)
                Column(Modifier.weight(1f)) {
                    T(c.employee.name, KType.h1)
                    T("Числится: ${Fmt.units(c.assets.size)} и ${c.ppe.size} ${Fmt.plural(c.ppe.size, "вещь", "вещи", "вещей")} спецодежды · на ${Fmt.money(c.assets.sumOf { it.cost } + c.ppe.sumOf { it.cost })}", KType.small, KColors.textSecondary)
                    T("Бейдж: ${c.employee.badgeCode}" + if (c.employee.hasPin) " · PIN-код задан" else "", KType.caption, KColors.textSecondary)
                }
            }
            // Действия — отдельным рядом, чтобы ФИО не сжималось при узком окне
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KButton("Выдать СИЗ", { issueNew = true }, icon = KIcons.plus)
                KButton("Акт о закреплении", { Acts.assignment(state.session?.org?.name ?: "", c) }, style = BtnStyle.Secondary, icon = KIcons.printer)
                if (c.employee.role == Role.EMPLOYEE) KButton("Подключить телефон", { state.phoneInvite = true }, style = BtnStyle.Secondary, icon = KIcons.scan)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KCard(Modifier.weight(1.3f)) {
                T("Спецодежда и СИЗ", KType.h2)
                if (c.ppe.isEmpty()) T("Спецодежда не выдавалась.", KType.small, KColors.textSecondary)
                c.ppe.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            T(p.name + if (p.size.isNotBlank()) ", р. ${p.size}" else "", KType.smallStrong)
                            T("до ${Fmt.date(p.dueDate)} · ${p.wearMonths} мес.", KType.small, if (p.overdue || p.dueSoon) KColors.textDanger else KColors.textSecondary)
                        }
                        if (p.overdue) Chip("Срок вышел", KColors.statusDanger, KColors.statusDangerSoft) else if (p.dueSoon) Chip("Скоро замена", KColors.statusRepair, KColors.statusRepairSoft)
                        KButton("Заменить", { issuing = p }, style = BtnStyle.Secondary)
                    }
                }
                if (c.ppeHistory.isNotEmpty()) {
                    Divider(); T("Ранее выдавалось", KType.smallStrong, KColors.textSecondary)
                    c.ppeHistory.forEach { p -> T("${p.name}, р. ${p.size} · заменено ${p.replacedAt?.let(Fmt::abs) ?: ""}", KType.small, KColors.textSecondary) }
                }
            }
            KCard(Modifier.weight(1f)) {
                T("Инструмент и оборудование", KType.h2)
                if (c.assets.isEmpty()) T("Ничего не числится.", KType.small, KColors.textSecondary)
                c.assets.forEach { a ->
                    HoverRow({ state.openAsset(a.id) }) {
                        Column(Modifier.weight(1f)) {
                            T("${a.name} · ${a.inv}", KType.smallStrong, maxLines = 1)
                            a.dueAt?.let { T((if (a.overdue) "Должен был вернуть " else "Вернуть до ") + Fmt.when_(it), KType.small, if (a.overdue) KColors.textDanger else KColors.textSecondary) }
                        }
                        if (a.overdue) OverdueChip() else StatusChip(a.status)
                    }
                }
            }
        }
    }
    if (issueNew || issuing != null) PpeDialog(state, id, issuing, { issueNew = false; issuing = null }) { issueNew = false; issuing = null; state.changed() }
    if (state.phoneInvite) InviteDialog(state, id) { state.phoneInvite = false }
}

/**
 * QR-приглашение для телефона сотрудника. В QR зашит адрес сервера, поэтому он должен быть доступен с телефона:
 * «localhost» на ПК заменяется адресом компьютера в локальной сети.
 */
@Composable
private fun InviteDialog(state: AppState, userId: Long, onDismiss: () -> Unit) {
    val base = state.api.baseUrl
    val local = Regex("//(localhost|127\\.0\\.0\\.1)").containsMatchIn(base)
    var url by remember { mutableStateOf(if (local) lanAddress()?.let { base.replace(Regex("localhost|127\\.0\\.0\\.1"), it) } ?: base else base) }
    var invite by remember { mutableStateOf<InviteDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    val make = { launch { try { invite = state.api.invite(userId, url.trim().trimEnd('/')); error = null } catch (e: ApiFailure) { error = e.message } } }
    LaunchedEffect(Unit) { make() }
    Modal("Подключение телефона", onDismiss, 560.dp) {
        TextInput("Адрес сервера для телефона", url, { url = it })
        if (local) T("ПК подключён к серверу через localhost — телефону он недоступен. Подставлен адрес этого компьютера в локальной сети; телефон должен быть в той же Wi-Fi-сети.", KType.small, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        invite?.let { inv ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(inv.payload, 200.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(inv.employeeName, KType.h2)
                    T("Код: ${inv.code}", KType.subtitle)
                    T("Сотрудник ставит «Каптёрку» на Android, нажимает «Я сотрудник — подключить телефон» и наводит камеру на этот QR. Код действует 24 часа и срабатывает один раз.", KType.small, KColors.textSecondary)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Обновить QR", { make() }, style = BtnStyle.Secondary)
            KButton("Готово", onDismiss, icon = KIcons.check)
        }
    }
}

/** IPv4-адрес компьютера в локальной сети (192.168.x.x, 10.x.x.x …), если есть. */
private fun lanAddress(): String? = runCatching {
    // VPN-туннели и виртуальные адаптеры (VirtualBox, Hyper-V, WSL, Docker) телефону недоступны — пропускаем.
    val skip = Regex("tun|tap|vpn|virtual|vbox|vmware|hyper-v|vethernet|wsl|docker|bluetooth|loopback|pseudo", RegexOption.IGNORE_CASE)
    val wifi = Regex("wireless|wlan|wi-?fi|802\\.11", RegexOption.IGNORE_CASE)
    java.net.NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.isPointToPoint && !skip.containsMatchIn(it.name + " " + it.displayName) }
        .flatMap { n -> n.inetAddresses.toList().filter { it is java.net.Inet4Address && it.isSiteLocalAddress }.map { n to it } }
        // сначала Wi-Fi (телефон обычно в той же беспроводной сети), затем проводной Ethernet
        .sortedByDescending { (n, _) -> if (wifi.containsMatchIn(n.name + " " + n.displayName)) 2 else if (n.name.contains("eth", true)) 1 else 0 }
        .firstOrNull()?.second?.hostAddress
}.getOrNull()

@Composable
private fun PpeDialog(state: AppState, userId: Long, replaces: PpeDto?, onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf(replaces?.name ?: "") }
    var size by remember { mutableStateOf(replaces?.size ?: "") }
    var months by remember { mutableStateOf((replaces?.wearMonths ?: 12).toString()) }
    var cost by remember { mutableStateOf(replaces?.cost?.toString() ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal(if (replaces != null) "Замена спецодежды" else "Выдача спецодежды и СИЗ", onDismiss, 600.dp) {
        if (replaces != null) T("Старая вещь уйдёт в историю, новая — с новым сроком носки.", KType.small, KColors.textSecondary)
        TextInput("Что выдаём", name, { name = it }, placeholder = "Костюм рабочий летний")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Размер", size, { size = it }, Modifier.weight(1f), placeholder = "52")
            TextInput("Срок носки, мес.", months, { v -> months = v.filter { it.isDigit() }.take(2) }, Modifier.weight(1f))
            TextInput("Стоимость, ₽", cost, { v -> cost = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = "0")
        }
        T("За 14 дней до конца срока на главной появится напоминание о замене.", KType.small, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton(if (replaces != null) "Заменить" else "Выдать", {
                launch {
                    try { state.api.issuePpe(PpeIssue(userId, name, size, months.toIntOrNull() ?: 0, cost.toLongOrNull() ?: 0, replaces?.id)); state.notify("Выдано: $name"); onDone() }
                    catch (e: ApiFailure) { error = e.message }
                }
            }, icon = KIcons.check, enabled = name.isNotBlank())
        }
    }
}

// ======================= Тариф =======================

@Composable
fun PlanCard(state: AppState) {
    val info = load(state.refresh) { state.api.planInfo() }
    val scope = rememberCoroutineScope()
    val i = info.data ?: return
    KCard {
        T("Организация и тариф", KType.h2)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Plan.entries.forEach { p ->
                val sel = p == i.plan
                Column(
                    Modifier.weight(1f).clip(KShapes.lg).background(if (sel) KColors.bgBrandSoft else KColors.bgSurface)
                        .border(if (sel) 2.dp else 1.dp, if (sel) KColors.borderFocus else KColors.borderDefault, KShapes.lg).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    T(p.title + if (sel) " · ваш тариф" else "", KType.subtitle)
                    T(PlanLimits.price(p), KType.smallStrong)
                    T(PlanLimits.assets(p)?.let { "до $it единиц, до ${PlanLimits.employees(p)} сотрудников" } ?: "без ограничений", KType.small, KColors.textSecondary)
                    if (!sel && state.isAdmin) KButton("Перейти", {
                        scope.launch { state.act { state.api.changePlan(p); state.session = state.api.me().also { s -> state.api.token = s.token }; state.notify("Тариф изменён на «${p.title}»"); state.changed() } }
                    }, style = BtnStyle.Secondary)
                }
            }
        }
        T("Сейчас: ${Fmt.units(i.assets)}${i.assetLimit?.let { " из $it" } ?: ""}, сотрудников ${i.employees}${i.employeeLimit?.let { " из $it" } ?: ""}. В учебной версии оплата не проводится.", KType.small, KColors.textSecondary)
    }
}
