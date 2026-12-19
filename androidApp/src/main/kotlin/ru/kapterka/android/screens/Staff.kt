package ru.kapterka.android.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.kapterka.android.*
import ru.kapterka.android.ui.*
import ru.kapterka.client.Fmt
import ru.kapterka.shared.*
import java.io.ByteArrayOutputStream
import java.time.LocalDate

private fun Bitmap.jpeg(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()

// ---------------- М7 · Главная ----------------

@Composable
fun HomeScreen(state: AppState) {
    val d = load(state.refresh) { state.api.dashboard() }
    val name = state.session?.user?.name?.split(' ')?.getOrNull(1) ?: ""
    Screen {
        TopBar("Добрый день, $name")
        Body {
            d.error?.let { Retry(it) { d.reload() } }
            val x = d.data ?: run { if (d.loading) Loading(); return@Body }
            listOf(listOf("Всего" to x.total, "Выдано" to x.issued), listOf("В ремонте" to x.repair, "Просрочено" to x.overdue)).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (k, v) ->
                        KCard(Modifier.weight(1f), gap = 2.dp) { T(k, KType.smallStrong, KColors.textSecondary); T(v.toString(), KType.h1, if (k == "Просрочено" && v > 0) KColors.textDanger else KColors.textPrimary) }
                    }
                }
            }
            T("Требует внимания", KType.subtitle)
            if (x.attention.isEmpty()) T("Всё в порядке.", KType.small, KColors.textSecondary)
            x.attention.forEach { a ->
                val (icon, bg) = when (a.kind) {
                    "acceptance" -> KIcons.inbox to KColors.statusCheckSoft; "overdue" -> KIcons.clock to KColors.statusDangerSoft
                    "stock" -> KIcons.layers to KColors.statusRepairSoft; "writeoff" -> KIcons.close to KColors.statusDangerSoft
                    "ppe" -> KIcons.user to KColors.statusIssuedSoft; else -> KIcons.wrench to KColors.statusRepairSoft
                }
                Row(
                    Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).clickable {
                        when (a.kind) {
                            "acceptance" -> if (state.isAdmin) state.push(Route.Acceptance) else state.tab = "accept"
                            "stock" -> state.push(Route.Consumables)
                            "ppe" -> state.push(Route.Employees)
                            "writeoff" -> if (state.isAdmin) state.tab = "approve" else a.assetId?.let { state.push(Route.Asset(it)) }
                            else -> a.assetId?.let { state.push(Route.Asset(it)) }
                        }
                    }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconCircle(icon, bg)
                    Column(Modifier.weight(1f)) { T(a.title, KType.smallStrong, maxLines = 2); T(a.subtitle, KType.caption, KColors.textSecondary, maxLines = 2) }
                    Ico(KIcons.chevronRight, 20.dp)
                }
            }
        }
    }
}

// ---------------- М8 · Каталог ----------------

@Composable
fun CatalogScreen(state: AppState) {
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) }
    val list = load(q, state.refresh) { state.api.assets(q) }
    val filters = listOf("Все", "В наличии", "Выдано", "В ремонте", "Просрочено")
    val shown = list.data.orEmpty().filter {
        when (filter) { 1 -> it.status == AssetStatus.AVAILABLE; 2 -> it.status == AssetStatus.ISSUED; 3 -> it.status == AssetStatus.REPAIR; 4 -> it.overdue; else -> true }
    }
    Box(Modifier.fillMaxSize()) {
        Screen {
            TopBar("Каталог")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInput("", q, { q = it }, placeholder = "Название или номер")
                Pills(filters.mapIndexed { i, f -> if (i == 0) "$f · ${list.data?.size ?: 0}" else f }, filter) { filter = it }
            }
            Body(10) {
                list.error?.let { Retry(it) { list.reload() } }
                if (list.loading && list.data == null) Loading()
                if (!list.loading && shown.isEmpty()) EmptyState(KIcons.catalog, "Ничего не нашлось", "Измените запрос или фильтр.")
                shown.forEach { a -> AssetRow(a, "${a.inv} · ${a.holderName?.let(Fmt::short) ?: a.locationName}", onClick = { state.push(Route.Asset(a.id)) }) }
                Spacer(Modifier.height(72.dp))
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).size(56.dp).shadow(6.dp, KShapes.lg).clip(KShapes.lg).background(KColors.bgBrand).clickable { state.push(Route.AddAsset) },
            contentAlignment = Alignment.Center,
        ) { Ico(KIcons.plus, 28.dp, KColors.iconStrong) }
    }
}

@Composable
fun AddAssetScreen(state: AppState) {
    val cats = load(Unit) { state.api.categories() }
    val locs = load(Unit) { state.api.locations() }
    var name by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf<Long?>(null) }
    var loc by remember { mutableStateOf<Long?>(null) }
    var cost by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { photo = it }
    LaunchedEffect(cats.data, locs.data) { if (cat == null) cat = cats.data?.firstOrNull()?.id; if (loc == null) loc = locs.data?.firstOrNull { it.kind == "Склад" }?.id }
    Screen {
        TopBar("Новая единица", onBack = { state.pop() })
        Body(16) {
            val p = photo
            Box(Modifier.fillMaxWidth().height(180.dp).clip(KShapes.xl).background(KColors.bgSubtle).clickable { camera.launch(null) }, contentAlignment = Alignment.Center) {
                if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Column(horizontalAlignment = Alignment.CenterHorizontally) { Ico(KIcons.scan, 40.dp); T("Сфотографировать", KType.smallStrong) }
            }
            TextInput("Название", name, { name = it }, placeholder = "Перфоратор Bosch GBH 2-26")
            SelectField(state.sheet, "Категория", cats.data.orEmpty().map { it.id to it.name }, cat) { cat = it }
            SelectField(state.sheet, "Место хранения", locs.data.orEmpty().map { it.id to it.name }, loc) { loc = it }
            TextInput("Стоимость, ₽", cost, { v -> cost = v.filter { it.isDigit() } }, number = true, placeholder = "0")
            T("Наклейку с QR-кодом напечатайте в ПК-версии — «Каталог» → «Печать меток».", KType.caption, KColors.textSecondary)
            error?.let { ErrorBanner(it) }
        }
        BottomAction {
            KButton("Добавить", {
                scope.launch {
                    state.act({ error = it }) {
                        val a = state.api.addAssets(AssetInput(name, categoryId = cat ?: 0, locationId = loc ?: 0, cost = cost.toLongOrNull() ?: 0)).single()
                        photo?.let { state.api.upload(a.id, "photo", "Фото.jpg", "image/jpeg", it.jpeg()) }
                        state.notify("Добавлено: ${a.inv}"); state.changed(); state.pop(); state.push(Route.Asset(a.id))
                    }
                }
            }, Modifier.fillMaxWidth(), icon = KIcons.check, enabled = name.isNotBlank())
        }
    }
}

// ---------------- М9 · Карточка единицы ----------------

@Composable
fun AssetScreen(state: AppState, id: Long) {
    val a = load(id, state.refresh) { state.api.asset(id) }
    val history = load(id, state.refresh) { state.api.history(id) }
    val img = load(a.data?.photoId) { a.data?.photoId?.let { pid -> state.api.download(pid).let { BitmapFactory.decodeByteArray(it, 0, it.size) } } }
    val locs = load(Unit) { state.api.locations() }
    val scope = rememberCoroutineScope()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bm ->
        if (bm != null) scope.launch { state.act { state.api.upload(id, "photo", "Фото.jpg", "image/jpeg", bm.jpeg()); state.notify("Фото добавлено"); state.changed() } }
    }
    val x = a.data
    Screen {
        TopBar(x?.inv ?: "", onBack = { state.pop() }, action = {
            Box(Modifier.size(48.dp).clickable {
                state.sheet.show {
                    Column {
                        T("Действия", KType.h2)
                        SheetRow("Сфотографировать") { state.sheet.hide(); camera.launch(null) }
                        if (x != null && x.status != AssetStatus.WRITTEN_OFF && !x.writeOffPending) SheetRow("Списать", "Причина и комментарий — утвердит администратор") { state.sheet.show { WriteOffSheet(state, x) } }
                    }
                }
            }, contentAlignment = Alignment.Center) { Ico(KIcons.more, 24.dp, KColors.iconStrong) }
        })
        Body {
            a.error?.let { Retry(it) { a.reload() } }
            if (x == null) { if (a.loading) Loading(); return@Body }
            Box(Modifier.fillMaxWidth().height(180.dp).clip(KShapes.xl).background(KColors.bgSubtle), contentAlignment = Alignment.Center) {
                val bm = img.data
                if (bm != null) Image(bm.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Ico(KIcons.catalog, 56.dp)
            }
            T(x.name, KType.h1)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { AssetChip(x); if (x.serviceSoon && x.status != AssetStatus.REPAIR) Chip("Скоро ТО", KColors.statusRepair, KColors.statusRepairSoft) }
            KCard(gap = 8.dp) {
                T("Сейчас", KType.subtitle)
                if (x.holderName != null && x.status in setOf(AssetStatus.ISSUED, AssetStatus.CHECK)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Avatar(x.holderName!!.split(' ').take(2).joinToString("") { it.take(1) }); T(x.holderName!!, KType.smallStrong) }
                    x.dueAt?.let { Line(KIcons.clock, (if (x.overdue) "Должен был вернуть " else "Вернуть до ") + Fmt.when_(it), x.overdue) }
                } else if (x.status == AssetStatus.REPAIR) Line(KIcons.wrench, "В ремонте" + (x.repairReason?.let { ": «$it»" } ?: ""))
                else Line(KIcons.check, if (x.writeOffPending) "Ждёт решения о списании" else "На месте, можно взять")
                Line(KIcons.place, x.locationName)
            }
            KCard(gap = 8.dp) {
                listOf("Категория" to x.categoryName, "Модель" to x.model.ifBlank { "—" }, "Стоимость" to Fmt.money(x.cost), "Следующее ТО" to Fmt.date(x.nextServiceDate)).forEach { (k, v) ->
                    Row { T(k, KType.small, KColors.textSecondary, Modifier.weight(1f)); T(v, KType.smallStrong) }
                }
                x.extra.forEach { (k, v) -> Row { T(k, KType.small, KColors.textSecondary, Modifier.weight(1f)); T(v, KType.smallStrong) } }
            }
            T("История", KType.subtitle)
            history.data.orEmpty().take(10).forEach { e -> Column { T(e.text, KType.small); T("${Fmt.when_(e.at)} · ${Fmt.short(e.actorName)}", KType.caption, KColors.textSecondary) } }
        }
        if (x != null && x.status != AssetStatus.WRITTEN_OFF) BottomAction {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KButton("Переместить", {
                    state.sheet.show {
                        Column {
                            T("Куда переместить", KType.h2)
                            locs.data.orEmpty().forEach { l -> SheetRow(l.name, l.kind) { state.sheet.hide(); scope.launch { state.act { val r = state.api.move(MoveRequest(listOf(x.id), l.id)); state.notify(r.message); state.changed() } } } }
                        }
                    }
                }, Modifier.weight(1f), style = BtnStyle.Secondary, icon = KIcons.move, enabled = x.status != AssetStatus.ISSUED)
                KButton("В ремонт", { state.sheet.show { RepairSheet(state, x) } }, Modifier.weight(1f), style = BtnStyle.Secondary, icon = KIcons.wrench,
                    enabled = x.status == AssetStatus.AVAILABLE && !x.writeOffPending)
            }
        }
    }
}

@Composable
private fun Line(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, danger: Boolean = false) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Ico(icon, 18.dp, if (danger) KColors.iconDanger else KColors.iconDefault); T(text, KType.small, if (danger) KColors.textDanger else KColors.textPrimary)
    }

@Composable
private fun RepairSheet(state: AppState, a: AssetDto) {
    var reason by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("В ремонт", KType.h2); T("${a.name} · ${a.inv}", KType.small, KColors.textSecondary)
        TextInput("Что случилось", reason, { reason = it }, placeholder = "Не держит патрон")
        KButton("Отправить", { scope.launch { state.act { state.api.startRepair(RepairStart(a.id, reason)); state.sheet.hide(); state.notify("Отправлено в ремонт"); state.changed() } } },
            Modifier.fillMaxWidth(), icon = KIcons.wrench, enabled = reason.isNotBlank())
    }
}

@Composable
private fun WriteOffSheet(state: AppState, a: AssetDto) {
    var reason by remember { mutableStateOf(0) }
    var comment by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("Списание", KType.h2); T("${a.name} · ${Fmt.money(a.cost)}", KType.small, KColors.textSecondary)
        Pills(WriteOffReason.entries.map { it.title }, reason) { reason = it }
        TextInput("Что случилось", comment, { comment = it }, singleLine = false)
        T(if (state.isAdmin) "Вы администратор — единица будет списана сразу." else "Списание утвердит администратор.", KType.caption, KColors.textSecondary)
        error?.let { ErrorBanner(it) }
        KButton(if (state.isAdmin) "Списать" else "На утверждение", {
            scope.launch { state.act({ error = it }) { val r = state.api.requestWriteOff(WriteOffRequest(a.id, WriteOffReason.entries[reason], comment)); state.sheet.hide(); state.notify(r.message); state.changed() } }
        }, Modifier.fillMaxWidth(), style = BtnStyle.Danger)
    }
}

// ---------------- М10 · Приёмка ----------------

@Composable
fun AcceptanceScreen(state: AppState, withBack: Boolean = false) {
    val items = load(state.refresh) { state.api.pending() }
    val scope = rememberCoroutineScope()
    Screen {
        TopBar("Приёмка · ${items.data?.size ?: 0}", onBack = if (withBack) ({ state.pop() }) else null)
        Body {
            items.error?.let { Retry(it) { items.reload() } }
            if (items.data?.isEmpty() == true) EmptyState(KIcons.inbox, "Всё принято", "Возвраты с телефонов и терминала появятся здесь.")
            items.data.orEmpty().forEach { p ->
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Thumb(48.dp); Column(Modifier.weight(1f)) { T(p.asset.name, KType.subtitle); T("вернул ${Fmt.short(p.returnedBy)} · ${Fmt.when_(p.returnedAt)}", KType.caption, KColors.textSecondary) }
                    }
                    val ok = p.condition == Condition.OK
                    Chip(if (ok) "Исправен" else "Есть замечания", if (ok) KColors.statusAvailable else KColors.statusRepair, if (ok) KColors.statusAvailableSoft else KColors.statusRepairSoft)
                    if (p.comment.isNotBlank()) T("«${p.comment}»", KType.small)
                    val accept = { repair: Boolean -> scope.launch { state.act { val r = state.api.accept(AcceptRequest(p.asset.id, repair)); state.notify(r.message); state.changed() } }; Unit }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KButton("В ремонт", { accept(true) }, Modifier.weight(1f), style = if (ok) BtnStyle.Secondary else BtnStyle.Primary, icon = KIcons.wrench, compact = true)
                        KButton("Принять", { accept(false) }, Modifier.weight(1f), style = if (ok) BtnStyle.Primary else BtnStyle.Secondary, icon = KIcons.check, compact = true)
                    }
                }
            }
        }
    }
}

// ---------------- М12 · Утвердить (администратор) ----------------

@Composable
fun ApproveScreen(state: AppState) {
    val items = load(state.refresh) { state.api.writeOffs(true) }
    val scope = rememberCoroutineScope()
    Screen {
        TopBar("Утвердить · ${items.data?.size ?: 0}")
        Body {
            items.error?.let { Retry(it) { items.reload() } }
            if (items.data?.isEmpty() == true) EmptyState(KIcons.check, "Заявок нет", "Здесь появятся заявки на списание от кладовщика.")
            items.data.orEmpty().forEach { w ->
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Thumb(48.dp); Column(Modifier.weight(1f)) { T(w.asset.name, KType.subtitle); T("${w.asset.inv} · ${Fmt.money(w.asset.cost)}", KType.caption, KColors.textSecondary) }
                    }
                    Chip(w.reason.title, KColors.statusDanger, KColors.statusDangerSoft)
                    if (w.comment.isNotBlank()) T("«${w.comment}»", KType.small)
                    T("Оформил ${Fmt.short(w.requestedBy)} · ${Fmt.when_(w.requestedAt)}", KType.caption, KColors.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KButton("Отклонить", { scope.launch { state.act { val r = state.api.decideWriteOff(WriteOffDecision(w.id, false)); state.notify(r.message); state.changed() } } }, Modifier.weight(1f), style = BtnStyle.Secondary, compact = true)
                        KButton("Списать", { scope.launch { state.act { val r = state.api.decideWriteOff(WriteOffDecision(w.id, true)); state.notify(r.message); state.changed() } } }, Modifier.weight(1f), style = BtnStyle.Danger, icon = KIcons.check, compact = true)
                    }
                }
            }
            T("Списание утверждает только администратор. Пока заявка ждёт решения, единицу нельзя взять.", KType.caption, KColors.textSecondary)
        }
    }
}

// ---------------- М13 · Ещё ----------------

@Composable
fun MoreScreen(state: AppState) {
    val counts = load(state.refresh) { state.api.dashboard() }
    val s = state.session
    Screen {
        TopBar("Ещё")
        Body {
            KCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Avatar(s?.user?.initials ?: "", 56.dp)
                    Column { T(s?.user?.name?.split(' ')?.take(2)?.joinToString(" ") ?: "", KType.subtitle); T("${s?.user?.role?.title ?: ""} · ${s?.org?.name ?: ""}", KType.caption, KColors.textSecondary) }
                }
            }
            Column(Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface)) {
                val items = buildList {
                    if (state.isAdmin) add(Triple("Приёмка", KIcons.inbox, Route.Acceptance to (counts.data?.pendingReturns ?: 0)))
                    add(Triple("Инвентаризация", KIcons.inventory, Route.Inventories to 0))
                    add(Triple("Ремонт и ТО", KIcons.wrench, Route.Repairs to (counts.data?.repair ?: 0)))
                    add(Triple("Расходники", KIcons.layers, Route.Consumables to (counts.data?.lowStock ?: 0)))
                    add(Triple("Перемещения", KIcons.move, Route.Moves to 0))
                    add(Triple("Сотрудники", KIcons.users, Route.Employees to 0))
                    add(Triple("Отчёты", KIcons.chart, Route.Reports to 0))
                }
                items.forEachIndexed { i, (t, ic, rc) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(KColors.borderDefault))
                    Row(
                        Modifier.fillMaxWidth().clickable { state.push(rc.first) }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Ico(ic, 22.dp); T(t, KType.body, modifier = Modifier.weight(1f))
                        if (rc.second > 0) Box(Modifier.clip(KShapes.full).background(KColors.bgInverse).padding(horizontal = 8.dp, vertical = 2.dp)) { T(rc.second.toString(), KType.caption, KColors.textOnInverse) }
                        Ico(KIcons.chevronRight, 18.dp)
                    }
                }
            }
            T("Наклейки, PDF-акты, Excel и настройки организации — в ПК-версии.", KType.caption, KColors.textSecondary)
            KButton("Выйти", { state.logout() }, style = BtnStyle.Ghost, icon = KIcons.logout)
        }
    }
}

// ---------------- Инвентаризация ----------------

@Composable
fun InventoriesScreen(state: AppState) {
    val list = load(state.refresh) { state.api.inventories() }
    val locs = load(Unit) { state.api.locations() }
    val scope = rememberCoroutineScope()
    Screen {
        TopBar("Инвентаризация", onBack = { state.pop() })
        Body {
            KButton("Новая сверка", {
                state.sheet.show {
                    Column {
                        T("Что проверяем", KType.h2)
                        (listOf<LocationDto?>(null) + locs.data.orEmpty()).forEach { l ->
                            SheetRow(l?.name ?: "Все места сразу") { state.sheet.hide(); scope.launch { state.act { val inv = state.api.startInventory(l?.id); state.changed(); state.push(Route.InventoryRun(inv.id)) } } }
                        }
                    }
                }
            }, Modifier.fillMaxWidth(), icon = KIcons.scan)
            list.error?.let { Retry(it) { list.reload() } }
            list.data.orEmpty().forEach { inv ->
                KCard(padding = 14.dp, gap = 4.dp, onClick = { state.push(Route.InventoryRun(inv.id)) }) {
                    T(inv.locationName, KType.smallStrong)
                    T("${Fmt.when_(inv.startedAt)} · найдено ${inv.foundCount} из ${inv.expectedCount}", KType.caption, KColors.textSecondary)
                    if (inv.finishedAt == null) Chip("Идёт", KColors.statusIssued, KColors.statusIssuedSoft)
                }
            }
        }
    }
}

@Composable
fun InventoryRunScreen(state: AppState, id: Long) {
    val inv = load(id, state.refresh) { state.api.inventory(id) }
    val scope = rememberCoroutineScope()
    val d = inv.data
    Screen {
        TopBar("Сверка · ${d?.locationName ?: ""}", onBack = { state.pop() })
        Body {
            inv.error?.let { Retry(it) { inv.reload() } }
            if (d == null) { Loading(); return@Body }
            val done = d.finishedAt != null
            KCard(gap = 8.dp) {
                Row { T("Найдено", KType.smallStrong, KColors.textSecondary, Modifier.weight(1f)); T("${d.foundCount} из ${d.expectedCount}", KType.h2) }
                val pct = if (d.expectedCount == 0) 0f else d.foundCount.toFloat() / d.expectedCount
                Box(Modifier.fillMaxWidth().height(10.dp).clip(KShapes.full).background(KColors.bgSubtle)) { Box(Modifier.fillMaxWidth(pct).fillMaxHeight().clip(KShapes.full).background(KColors.bgBrand)) }
                if (d.withEmployees.isNotEmpty()) T("У сотрудников: ${d.withEmployees.size} — недостачей не считаются", KType.caption, KColors.textSecondary)
            }
            if (!done) KButton("Сканировать", { state.inventoryId = id; state.push(Route.Scan(ScanMode.Inventory)) }, Modifier.fillMaxWidth(), style = BtnStyle.Dark, icon = KIcons.scan)
            if (d.missing.isNotEmpty() || d.misplaced.isNotEmpty()) T("Расхождения", KType.subtitle)
            (d.missing + d.misplaced).forEach { it ->
                KCard(padding = 14.dp, gap = 8.dp) {
                    T(it.asset.name, KType.smallStrong)
                    T(if (it.expected) "Не найдена · ${Fmt.money(it.asset.cost)}" else "Числится в «${it.asset.locationName}»", KType.caption, KColors.textDanger)
                    val opts = if (it.expected) listOf(InventoryResolution.KEEP, InventoryResolution.LOSS) else listOfNotNull(InventoryResolution.MOVE_HERE.takeIf { d.locationId != null }, InventoryResolution.KEEP)
                    Pills(opts.map { o -> o.title }, opts.indexOf(it.resolution).coerceAtLeast(-1)) { i ->
                        if (!done) scope.launch { state.act { state.api.inventoryResolve(InventoryResolve(d.id, it.asset.id, opts[i])); state.changed() } }
                    }
                }
            }
            T("Найдено", KType.subtitle)
            d.items.filter { it.found }.forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(KIcons.check, 18.dp, KColors.statusAvailable); T("${it.asset.name} · ${it.asset.inv}", KType.small) } }
        }
        if (d != null && d.finishedAt == null) BottomAction {
            val open = (d.missing + d.misplaced).count { it.resolution == null }
            KButton(if (open > 0) "Решите расхождения: $open" else "Завершить сверку", {
                scope.launch { state.act { state.api.finishInventory(id); state.notify("Сверка завершена. Ведомость — в ПК-версии."); state.changed() } }
            }, Modifier.fillMaxWidth(), icon = KIcons.check, enabled = open == 0)
        }
    }
}

// ---------------- Ремонт, расходники, перемещения, сотрудники, отчёты ----------------

@Composable
fun RepairsScreen(state: AppState) {
    val r = load(state.refresh) { state.api.repairs() }
    val scope = rememberCoroutineScope()
    Screen {
        TopBar("Ремонт и ТО", onBack = { state.pop() })
        Body {
            r.error?.let { Retry(it) { r.reload() } }
            val d = r.data ?: return@Body
            T("Затраты с начала года: ${Fmt.money(d.costThisYear)}", KType.small, KColors.textSecondary)
            T("В ремонте · ${d.active.size}", KType.subtitle)
            d.active.forEach { rp ->
                KCard(padding = 14.dp, gap = 6.dp) {
                    T(rp.asset.name, KType.smallStrong); T("«${rp.reason}» · с ${Fmt.when_(rp.startedAt)}", KType.caption, KColors.textSecondary)
                    if (!rp.asset.writeOffPending) KButton("Завершить ремонт", {
                        state.sheet.show {
                            var work by remember { mutableStateOf("") }; var cost by remember { mutableStateOf("") }
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                T("Завершить ремонт", KType.h2)
                                TextInput("Что сделано", work, { work = it }); TextInput("Стоимость, ₽", cost, { v -> cost = v.filter { it.isDigit() } }, number = true)
                                KButton("Готово, на склад", { scope.launch { state.act { val res = state.api.finishRepair(RepairFinish(rp.id, work, cost.toLongOrNull() ?: 0)); state.sheet.hide(); state.notify(res.message); state.changed() } } }, Modifier.fillMaxWidth(), enabled = work.isNotBlank())
                            }
                        }
                    }, compact = true, style = BtnStyle.Secondary)
                }
            }
            T("План ТО", KType.subtitle)
            d.plan.forEach { a -> AssetRow(a, "ТО ${Fmt.date(a.nextServiceDate)}", onClick = { state.push(Route.Asset(a.id)) }) }
        }
    }
}

@Composable
fun StaffConsumablesScreen(state: AppState) {
    val items = load(state.refresh) { state.api.consumables() }
    val scope = rememberCoroutineScope()
    Screen {
        TopBar("Расходники", onBack = { state.pop() })
        Body {
            items.error?.let { Retry(it) { items.reload() } }
            items.data.orEmpty().forEach { k ->
                KCard(padding = 14.dp, gap = 6.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { T(k.name, KType.smallStrong); T("${k.qty} ${k.unit} · минимум ${k.minQty}", KType.caption, if (k.low) KColors.textDanger else KColors.textSecondary) }
                        KButton("Приход", {
                            state.sheet.show {
                                var q by remember { mutableStateOf("") }
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    T("Приход · ${k.name}", KType.h2); TextInput("Сколько пришло, ${k.unit}", q, { v -> q = v.filter { it.isDigit() } }, number = true)
                                    KButton("Оформить", { scope.launch { state.act { val r = state.api.stockIn(StockIn(k.id, q.toIntOrNull() ?: 0)); state.sheet.hide(); state.notify("${r.name}: ${r.qty} ${r.unit}"); state.changed() } } }, Modifier.fillMaxWidth(), enabled = (q.toIntOrNull() ?: 0) > 0)
                                }
                            }
                        }, compact = true, style = BtnStyle.Secondary)
                    }
                }
            }
        }
    }
}

@Composable
fun MovesScreen(state: AppState) {
    val j = load(state.refresh) { state.api.moves() }
    Screen {
        TopBar("Перемещения", onBack = { state.pop() })
        Body {
            j.error?.let { Retry(it) { j.reload() } }
            if (j.data?.isEmpty() == true) EmptyState(KIcons.move, "Перемещений не было", "Переместить можно из карточки единицы.")
            j.data.orEmpty().forEach { e -> KCard(padding = 14.dp, gap = 2.dp, onClick = { state.push(Route.Asset(e.assetId)) }) { T("${e.assetName} · ${e.inv}", KType.smallStrong); T(e.text.removePrefix("Перемещена: "), KType.caption, KColors.textSecondary); T("${Fmt.when_(e.at)} · ${Fmt.short(e.actorName)}", KType.caption, KColors.textSecondary) } }
        }
    }
}

/** Сотрудники и подключение их телефонов по QR-приглашению. */
@Composable
fun EmployeesScreen(state: AppState) {
    val people = load(state.refresh) { state.api.employees() }
    val scope = rememberCoroutineScope()
    Screen {
        TopBar("Сотрудники", onBack = { state.pop() })
        Body {
            people.error?.let { Retry(it) { people.reload() } }
            people.data.orEmpty().forEach { e ->
                KCard(padding = 14.dp, gap = 6.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(e.name.split(' ').take(2).joinToString("") { it.take(1) })
                        Column(Modifier.weight(1f)) { T(e.name, KType.smallStrong); T(if (e.issuedCount > 0) "Числится: ${Fmt.units(e.issuedCount)}" else e.role.title, KType.caption, KColors.textSecondary) }
                    }
                    if (e.role == Role.EMPLOYEE) KButton("Подключить телефон", {
                        scope.launch {
                            state.act {
                                val inv = state.api.invite(e.id, state.serverUrl)
                                state.sheet.show {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        T("Подключение телефона", KType.h2); T(inv.employeeName, KType.small, KColors.textSecondary)
                                        QrCode(inv.payload, 240.dp)
                                        T("Код: ${inv.code}", KType.subtitle)
                                        T("Сотрудник открывает «Каптёрку» → «Я сотрудник» и сканирует этот код. Действует 24 часа и один раз.", KType.small, KColors.textSecondary)
                                    }
                                }
                            }
                        }
                    }, compact = true, style = BtnStyle.Secondary, icon = KIcons.scan)
                }
            }
        }
    }
}

@Composable
fun ReportsScreen(state: AppState) {
    val to = LocalDate.now(); val from = to.minusMonths(1).plusDays(1)
    val r = load(state.refresh) { state.api.report(from.toString(), to.toString()) }
    Screen {
        TopBar("Отчёт за месяц", onBack = { state.pop() })
        Body {
            r.error?.let { Retry(it) { r.reload() } }
            val d = r.data ?: return@Body
            listOf(listOf("Имущество" to Fmt.moneyShort(d.totalCost), "Потери" to Fmt.money(d.lossesCost)), listOf("Расходники" to Fmt.money(d.consumablesCost), "Ремонты" to Fmt.money(d.repairsCost))).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { (k, v) -> KCard(Modifier.weight(1f), gap = 2.dp) { T(k, KType.smallStrong, KColors.textSecondary); T(v, KType.h2) } } }
            }
            T("По местам", KType.subtitle)
            d.byLocation.forEach { Row { T(it.title, KType.small, modifier = Modifier.weight(1f)); T(Fmt.money(it.sum), KType.smallStrong) } }
            T("За сотрудниками", KType.subtitle)
            d.byEmployee.forEach { Row { T(Fmt.short(it.title) + if (it.note.isNotBlank()) " · ${it.note}" else "", KType.small, modifier = Modifier.weight(1f)); T(Fmt.money(it.sum), KType.smallStrong) } }
            T("Выгрузка в Excel и акты в PDF — в ПК-версии.", KType.caption, KColors.textSecondary)
        }
    }
}
