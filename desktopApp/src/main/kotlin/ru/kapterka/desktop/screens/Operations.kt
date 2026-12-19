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
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.data.ApiFailure
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.data.Label
import ru.kapterka.desktop.data.Labels
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.*
import java.time.LocalDate

// ======================= Перемещения =======================

@Composable
fun MovesScreen(state: AppState, onScan: () -> Unit) {
    val journal = load(state.refresh) { state.api.moves() }
    var picking by remember { mutableStateOf(false) }
    TopBar(state, "Перемещения", "Журнал переводов между складами, объектами и машинами", onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Единицы у сотрудников переместить нельзя — сначала их возвращают.", KType.small, KColors.textSecondary, Modifier.weight(1f))
            KButton("Новое перемещение", { picking = true }, icon = KIcons.move)
        }
        journal.error?.let { ErrorBanner(it) }
        KCard(padding = 8.dp, gap = 0.dp) {
            if (journal.loading && journal.data == null) Loading()
            if (journal.data?.isEmpty() == true) EmptyState(KIcons.move, "Перемещений пока не было", "Здесь появится каждая единица, переведённая на другой склад или объект.")
            journal.data.orEmpty().forEachIndexed { i, e ->
                if (i > 0) Divider()
                HoverRow({ state.openAsset(e.assetId) }) {
                    IconCircle(KIcons.move, KColors.bgSubtle, 40.dp)
                    Column(Modifier.weight(1f)) {
                        T("${e.assetName} · ${e.inv}", KType.smallStrong, maxLines = 1)
                        T(e.text.removePrefix("Перемещена: "), KType.small, KColors.textSecondary, maxLines = 1)
                    }
                    T(Fmt.short(e.actorName), KType.small, modifier = Modifier.width(160.dp))
                    T(Fmt.when_(e.at), KType.small, KColors.textSecondary, Modifier.width(140.dp))
                }
            }
        }
    }
    if (picking) PickAndMoveDialog(state, { picking = false }) { picking = false; state.changed() }
}

@Composable
private fun PickAndMoveDialog(state: AppState, onDismiss: () -> Unit, onDone: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var loc by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val assets = load(Unit) { state.api.assets() }
    val locs = load(Unit) { state.api.locations() }
    val launch = rememberLauncher(state)
    val shown = assets.data.orEmpty().filter { it.status != AssetStatus.ISSUED && (q.isBlank() || it.name.contains(q, true) || it.inv.contains(q, true)) }
    Modal("Новое перемещение", onDismiss, 720.dp) {
        SearchField(q, { q = it }, "Найти единицу по названию или номеру")
        Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(KShapes.md).border(1.dp, KColors.borderDefault, KShapes.md)) {
            shown.take(40).forEach { a ->
                HoverRow({ selected = if (a.id in selected) selected - a.id else selected + a.id }) {
                    KCheckbox(a.id in selected) { on -> selected = if (on) selected + a.id else selected - a.id }
                    T(a.name, KType.smallStrong, modifier = Modifier.weight(1f), maxLines = 1)
                    T(a.inv, KType.caption, KColors.textSecondary)
                    T(a.locationName, KType.small, KColors.textSecondary, Modifier.width(200.dp), 1)
                }
            }
        }
        SelectField("Куда", locs.data.orEmpty().map { it.id to "${it.name} · ${it.kind}" }, loc, { loc = it })
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton(if (selected.isEmpty()) "Выберите единицы" else "Переместить ${Fmt.unitsAcc(selected.size)}", {
                launch {
                    try { val r = state.api.move(MoveRequest(selected.toList(), loc!!)); state.notify(r.message); onDone() }
                    catch (e: ApiFailure) { error = e.message }
                }
            }, icon = KIcons.move, enabled = selected.isNotEmpty() && loc != null)
        }
    }
}

// ======================= Ремонт и ТО =======================

@Composable
fun RepairScreen(state: AppState, onScan: () -> Unit) {
    val data = load(state.refresh) { state.api.repairs() }
    var tab by remember { mutableStateOf(0) }
    var finishing by remember { mutableStateOf<RepairDto?>(null) }
    var planning by remember { mutableStateOf<AssetDto?>(null) }
    val d = data.data
    TopBar(state, "Ремонт и ТО", d?.let { "В ремонте: ${it.active.size} · затраты за год: ${Fmt.money(it.costThisYear)}" }, onScan)
    Body {
        data.error?.let { ErrorBanner(it) }
        if (d == null) { if (data.loading) Loading(); return@Body }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KpiTile("В ремонте сейчас", d.active.size.toString(), if (d.active.isEmpty()) "всё исправно" else "взять нельзя", Modifier.weight(1f))
            val soon = d.plan.count { it.serviceSoon }
            KpiTile("ТО в ближайшие 7 дней", soon.toString(), "${d.plan.size} в плане обслуживания", Modifier.weight(1f))
            KpiTile("Затраты на ремонт", Fmt.moneyShort(d.costThisYear), "с начала года", Modifier.weight(1f))
        }
        Segmented(listOf("В ремонте · ${d.active.size}", "План ТО · ${d.plan.size}", "История · ${d.history.size}"), tab) { tab = it }
        when (tab) {
            0 -> {
                if (d.active.isEmpty()) EmptyState(KIcons.wrench, "В ремонте ничего нет", "Отправить в ремонт можно из карточки единицы или при приёмке возврата.")
                d.active.forEach { r ->
                    KCard(padding = 16.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            IconCircle(KIcons.wrench, KColors.statusRepairSoft, 48.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                T("${r.asset.name} · ${r.asset.inv}", KType.subtitle, modifier = Modifier.clickable { state.openAsset(r.asset.id) }.hand())
                                T("«${r.reason}»" + (if (r.contractor.isNotBlank()) " · ${r.contractor}" else ""), KType.small)
                                T("С ${Fmt.when_(r.startedAt)} · отправил ${Fmt.short(r.startedBy)}" + (r.expectedDate?.let { " · ожидаем ${Fmt.date(it)}" } ?: ""), KType.caption, KColors.textSecondary)
                                if (r.asset.writeOffPending) Chip("Ждёт решения о списании", KColors.statusDanger, KColors.statusDangerSoft)
                            }
                            if (!r.asset.writeOffPending) KButton("Завершить ремонт", { finishing = r }, icon = KIcons.check)
                        }
                    }
                }
            }
            1 -> KCard(padding = 8.dp, gap = 0.dp) {
                if (d.plan.isEmpty()) EmptyState(KIcons.calendar, "План обслуживания пуст", "Укажите дату следующего ТО в карточке единицы — она появится здесь, а за неделю — на главной.")
                d.plan.forEachIndexed { i, a ->
                    if (i > 0) Divider()
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        IconCircle(KIcons.calendar, if (a.serviceSoon) KColors.statusRepairSoft else KColors.bgSubtle, 40.dp)
                        Column(Modifier.weight(1f).clickable { state.openAsset(a.id) }.hand()) {
                            T(a.name, KType.smallStrong, maxLines = 1); T("${a.inv} · ${a.locationName}", KType.caption, KColors.textSecondary)
                        }
                        T(Fmt.date(a.nextServiceDate), KType.smallStrong, if (a.serviceSoon) KColors.textDanger else KColors.textPrimary, Modifier.width(110.dp))
                        if (a.serviceSoon) ServiceChip() else Spacer(Modifier.width(96.dp))
                        KButton("На ТО", { planning = a }, style = BtnStyle.Secondary, icon = KIcons.wrench, enabled = a.status == AssetStatus.AVAILABLE)
                    }
                }
            }
            else -> KCard(padding = 8.dp, gap = 0.dp) {
                if (d.history.isEmpty()) EmptyState(KIcons.history, "Завершённых ремонтов нет", "Здесь будут работы и их стоимость.")
                d.history.forEachIndexed { i, r ->
                    if (i > 0) Divider()
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f)) {
                            T("${r.asset.name} · ${r.asset.inv}", KType.smallStrong, maxLines = 1)
                            T("«${r.reason}» → ${r.work.ifBlank { "—" }}", KType.small, KColors.textSecondary, maxLines = 2)
                        }
                        T(Fmt.when_(r.finishedAt!!), KType.small, KColors.textSecondary, Modifier.width(140.dp))
                        T(Fmt.money(r.cost), KType.smallStrong.copy(textAlign = TextAlign.End), modifier = Modifier.width(110.dp))
                    }
                }
            }
        }
    }
    finishing?.let { r -> FinishRepairDialog(state, r, { finishing = null }) { finishing = null; state.changed() } }
    planning?.let { a -> StartRepairDialog(state, a, planned = true, { planning = null }) { planning = null; state.changed() } }
}

@Composable
fun Segmented(items: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    Row(Modifier.clip(KShapes.full).background(KColors.bgSubtle).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { i, t ->
            Box(
                Modifier.clip(KShapes.full).background(if (i == selected) KColors.bgSurface else KColors.bgSubtle)
                    .clickable { onSelect(i) }.hand().padding(horizontal = 16.dp, vertical = 8.dp),
            ) { T(t, KType.smallStrong, if (i == selected) KColors.textPrimary else KColors.textSecondary) }
        }
    }

@Composable
fun StartRepairDialog(state: AppState, a: AssetDto, planned: Boolean, onDismiss: () -> Unit, onDone: () -> Unit) {
    var reason by remember { mutableStateOf(if (planned) "Плановое ТО" else "") }
    var contractor by remember { mutableStateOf("") }
    var expected by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal(if (planned) "Плановое обслуживание" else "Отправить в ремонт", onDismiss, 560.dp) {
        T("${a.name} · ${a.inv}", KType.subtitle)
        TextInput(if (planned) "Что делаем" else "Что случилось", reason, { reason = it }, placeholder = if (planned) "Плановое ТО, поверка" else "Не держит патрон")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Исполнитель", contractor, { contractor = it }, Modifier.weight(1f), placeholder = "Сервис или своими силами")
            TextInput("Ожидаем к", expected, { expected = it }, Modifier.weight(1f), placeholder = "ДД.ММ.ГГГГ")
        }
        T("Пока единица в ремонте, её нельзя взять на терминале.", KType.small, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton("Отправить", {
                launch {
                    try {
                        state.api.startRepair(RepairStart(a.id, reason, contractor, Fmt.parseDate(expected), planned))
                        state.notify("${a.name} — в ремонте"); onDone()
                    } catch (e: ApiFailure) { error = e.message }
                }
            }, icon = KIcons.wrench, enabled = reason.isNotBlank())
        }
    }
}

@Composable
private fun FinishRepairDialog(state: AppState, r: RepairDto, onDismiss: () -> Unit, onDone: () -> Unit) {
    var fixed by remember { mutableStateOf(true) }
    var work by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    var next by remember { mutableStateOf(if (r.planned) LocalDate.now().plusMonths(6).let { Fmt.date(it.toString()) } else "") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal("Завершить ремонт", onDismiss, 600.dp) {
        T("${r.asset.name} · ${r.asset.inv}", KType.subtitle)
        T("Причина: «${r.reason}»", KType.small, KColors.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Choice("Исправна", "Вернётся на склад", fixed, Modifier.weight(1f)) { fixed = true }
            Choice("Ремонт невозможен", "Уйдёт на списание", !fixed, Modifier.weight(1f)) { fixed = false }
        }
        TextInput(if (fixed) "Что сделано" else "Почему нельзя починить", work, { work = it }, placeholder = if (fixed) "Заменён патрон" else "Треснул корпус редуктора")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Стоимость, ₽", cost, { v -> cost = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = "0")
            if (fixed) TextInput("Следующее ТО", next, { next = it }, Modifier.weight(1f), placeholder = "ДД.ММ.ГГГГ") else Spacer(Modifier.weight(1f))
        }
        if (!fixed) T(if (state.isAdmin) "Вы администратор — единица будет списана сразу." else "Заявка на списание уйдёт администратору. До его решения единица остаётся «В ремонте».", KType.small, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton(if (fixed) "Готово, на склад" else "Передать на списание", {
                launch {
                    try {
                        val res = state.api.finishRepair(RepairFinish(r.id, work, cost.toLongOrNull() ?: 0, if (fixed) Fmt.parseDate(next) else null, fixed))
                        state.notify(res.message); onDone()
                    } catch (e: ApiFailure) { error = e.message }
                }
            }, style = if (fixed) BtnStyle.Primary else BtnStyle.Danger, icon = KIcons.check, enabled = work.isNotBlank())
        }
    }
}

@Composable
fun Choice(title: String, hint: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(
    modifier.clip(KShapes.lg).background(if (selected) KColors.bgBrandSoft else KColors.bgSurface)
        .border(if (selected) 2.dp else 1.dp, if (selected) KColors.borderFocus else KColors.borderDefault, KShapes.lg)
        .clickable(onClick = onClick).hand().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
) { T(title, KType.subtitle); T(hint, KType.small, KColors.textSecondary) }

// ======================= Списание =======================

@Composable
fun WriteOffDialog(state: AppState, a: AssetDto, onDismiss: () -> Unit, onDone: () -> Unit) {
    var reason by remember { mutableStateOf(WriteOffReason.WEAR) }
    var comment by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal("Списание", onDismiss, 600.dp) {
        T("${a.name} · ${a.inv} · ${Fmt.money(a.cost)}", KType.subtitle)
        T("Причина", KType.smallStrong)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WriteOffReason.entries.forEach { r ->
                val sel = r == reason
                Box(
                    Modifier.clip(KShapes.full).background(if (sel) KColors.bgInverse else KColors.bgSurface)
                        .border(1.dp, if (sel) KColors.bgInverse else KColors.borderDefault, KShapes.full)
                        .clickable { reason = r }.hand().padding(horizontal = 16.dp, vertical = 10.dp),
                ) { T(r.title, KType.button, if (sel) KColors.textOnInverse else KColors.textPrimary) }
            }
        }
        TextInput("Что случилось", comment, { comment = it }, placeholder = "Треснула ступень, восстановить нельзя",
            hint = if (reason == WriteOffReason.WEAR) "Для износа можно не заполнять" else "Обязательно — попадёт в историю и акт", singleLine = false)
        T(if (state.isAdmin) "Вы администратор — единица будет списана сразу." else "Списание утверждает администратор: до его решения единица остаётся в учёте с пометкой «На списании» и её нельзя взять.",
            KType.small, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton(if (state.isAdmin) "Списать" else "Отправить на утверждение", {
                launch {
                    try { val r = state.api.requestWriteOff(WriteOffRequest(a.id, reason, comment)); state.notify(r.message); onDone() }
                    catch (e: ApiFailure) { error = e.message }
                }
            }, style = BtnStyle.Danger, icon = KIcons.close)
        }
    }
}

// ======================= Расходники =======================

@Composable
fun ConsumablesScreen(state: AppState, onScan: () -> Unit) {
    val items = load(state.refresh) { state.api.consumables() }
    val moves = load(state.refresh) { state.api.consumableMoves() }
    val locs = load(state.refresh) { state.api.locations() }
    var adding by remember { mutableStateOf(false) }
    var stocking by remember { mutableStateOf<ConsumableDto?>(null) }
    val list = items.data.orEmpty()
    TopBar(state, "Расходники", items.data?.let { "${it.size} позиций · на складе на ${Fmt.moneyShort(it.sumOf { k -> k.qty * k.price })}" }, onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Учёт по количеству. Наклейка с QR — на ячейке: сотрудник сканирует её на терминале и указывает, сколько взял.", KType.small, KColors.textSecondary, Modifier.weight(1f))
            KButton("Наклейки ячеек", { Labels.save(list.map { Label(it.code, it.name, "${it.locationName} · ячейка расходников") }, "Ячейки") },
                style = BtnStyle.Secondary, icon = KIcons.printer, enabled = list.isNotEmpty())
            KButton("Новая позиция", { adding = true }, icon = KIcons.plus)
        }
        items.error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg)) {
                Row(Modifier.fillMaxWidth().background(KColors.bgSubtle).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    T("Наименование", KType.caption, KColors.textSecondary, Modifier.weight(1f))
                    T("Остаток", KType.caption, KColors.textSecondary, Modifier.width(150.dp))
                    T("Минимум", KType.caption, KColors.textSecondary, Modifier.width(90.dp))
                    T("Цена", KType.caption.copy(textAlign = TextAlign.End), KColors.textSecondary, Modifier.width(80.dp))
                    Spacer(Modifier.width(112.dp))
                }
                if (items.loading && items.data == null) Loading()
                if (items.data?.isEmpty() == true) EmptyState(KIcons.layers, "Расходников пока нет", "Добавьте диски, свёрла, перчатки — всё, что тратится и не возвращается.")
                list.forEach { k ->
                    Divider()
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f)) { T(k.name, KType.smallStrong, maxLines = 1); T(k.locationName, KType.caption, KColors.textSecondary) }
                        Row(Modifier.width(150.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            T("${k.qty} ${k.unit}", KType.smallStrong, if (k.low) KColors.textDanger else KColors.textPrimary)
                            if (k.low) Chip("Мало", KColors.statusDanger, KColors.statusDangerSoft)
                        }
                        T("${k.minQty} ${k.unit}", KType.small, KColors.textSecondary, Modifier.width(90.dp))
                        T(Fmt.money(k.price), KType.small.copy(textAlign = TextAlign.End), modifier = Modifier.width(80.dp))
                        KButton("Приход", { stocking = k }, Modifier.width(112.dp), style = BtnStyle.Secondary)
                    }
                }
            }
            KCard(Modifier.width(360.dp)) {
                T("Движение", KType.h2)
                if (moves.data?.isEmpty() == true) T("Пока пусто.", KType.small, KColors.textSecondary)
                moves.data.orEmpty().take(12).forEach { m ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        T((if (m.delta > 0) "+" else "") + m.delta, KType.smallStrong, if (m.delta > 0) KColors.statusAvailable else KColors.textPrimary, Modifier.width(56.dp))
                        Column(Modifier.weight(1f)) {
                            T(m.itemName, KType.smallStrong, maxLines = 1)
                            T(m.note.ifBlank { Fmt.short(m.userName) }, KType.small, KColors.textSecondary, maxLines = 2)
                            T(Fmt.when_(m.at), KType.caption, KColors.textSecondary)
                        }
                    }
                }
            }
        }
    }
    if (adding) AddConsumableDialog(state, locs.data.orEmpty(), { adding = false }) { adding = false; state.changed() }
    stocking?.let { k -> StockInDialog(state, k, { stocking = null }) { stocking = null; state.changed() } }
}

@Composable
private fun AddConsumableDialog(state: AppState, locs: List<LocationDto>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("шт") }
    var loc by remember { mutableStateOf(locs.firstOrNull { it.kind == "Склад" }?.id ?: locs.firstOrNull()?.id) }
    var qty by remember { mutableStateOf("") }
    var min by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal("Новая позиция", onDismiss, 600.dp) {
        TextInput("Название", name, { name = it }, placeholder = "Диски отрезные 125 мм")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SelectField("Единица", listOf("шт", "пар", "уп.", "м", "кг", "л", "бал.").map { it to it }, unit, { unit = it }, Modifier.weight(1f))
            SelectField("Где хранится", locs.map { it.id to it.name }, loc, { loc = it }, Modifier.weight(2f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Остаток сейчас", qty, { v -> qty = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = "0")
            TextInput("Минимум", min, { v -> min = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = "0", hint = "Ниже — напомним купить")
            TextInput("Цена за единицу, ₽", price, { v -> price = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = "0")
        }
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton("Добавить", {
                launch {
                    try {
                        state.api.addConsumable(ConsumableInput(name, unit, loc ?: 0, qty.toIntOrNull() ?: 0, min.toIntOrNull() ?: 0, price.toLongOrNull() ?: 0))
                        state.notify("Позиция добавлена. Напечатайте наклейку на ячейку."); onDone()
                    } catch (e: ApiFailure) { error = e.message }
                }
            }, icon = KIcons.check, enabled = name.isNotBlank())
        }
    }
}

@Composable
private fun StockInDialog(state: AppState, k: ConsumableDto, onDismiss: () -> Unit, onDone: () -> Unit) {
    var qty by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal("Приход", onDismiss, 520.dp) {
        T("${k.name} · сейчас ${k.qty} ${k.unit}", KType.subtitle)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextInput("Сколько пришло, ${k.unit}", qty, { v -> qty = v.filter { it.isDigit() } }, Modifier.weight(1f))
            TextInput("Новая цена, ₽", price, { v -> price = v.filter { it.isDigit() } }, Modifier.weight(1f), placeholder = Fmt.money(k.price), hint = "Если не изменилась — оставьте пустым")
        }
        TextInput("Комментарий", note, { note = it }, placeholder = "Накладная № 123")
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton("Оформить приход", {
                launch {
                    try {
                        val r = state.api.stockIn(StockIn(k.id, qty.toIntOrNull() ?: 0, price.toLongOrNull(), note))
                        state.notify("${r.name}: теперь ${r.qty} ${r.unit}"); onDone()
                    } catch (e: ApiFailure) { error = e.message }
                }
            }, icon = KIcons.plus, enabled = (qty.toIntOrNull() ?: 0) > 0)
        }
    }
}
