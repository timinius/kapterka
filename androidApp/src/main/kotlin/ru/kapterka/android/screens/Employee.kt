package ru.kapterka.android.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.kapterka.android.*
import ru.kapterka.android.ui.*
import ru.kapterka.client.ApiFailure
import ru.kapterka.client.Fmt
import ru.kapterka.shared.*
import java.io.ByteArrayOutputStream
import java.time.LocalTime

@Composable
fun Screen(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().background(KColors.bgApp).statusBarsPadding(), content = content)

@Composable
fun ColumnScope.Body(gap: Int = 12, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(gap.dp), content = content,
)

@Composable
fun BottomAction(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().background(KColors.bgSurface).navigationBarsPadding().imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

// ---------------- М2 · Моё ----------------

@Composable
fun MineScreen(state: AppState) {
    val me = load(state.refresh) { state.api.employeeMe(state.empToken!!) }
    LaunchedEffect(me.data) { me.data?.let { state.employee = it.employee } }
    val d = me.data
    Screen {
        TopBar("Привет, ${d?.employee?.name?.split(' ')?.getOrNull(1) ?: ""}", action = { d?.let { Avatar(it.employee.initials) } })
        Body {
            me.error?.let { Retry(it) { me.reload() } }
            if (d == null) { if (me.loading) Loading(); return@Body }
            val overdue = d.mine.count { it.overdue }
            Column(Modifier.fillMaxWidth().clip(KShapes.xl).background(KColors.bgInverse).padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T("На вас числится", KType.smallStrong, KColors.textOnInverse)
                T(Fmt.units(d.mine.size), KType.display, KColors.textOnInverse)
                T(if (overdue > 0) "$overdue просрочено — верните сегодня" else if (d.mine.isEmpty()) "Возьмите инструмент через сканер" else "Сроки в порядке", KType.small, KColors.textOnInverse)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KButton("Взять", { state.cart.clear(); state.push(Route.Scan(ScanMode.Take)) }, Modifier.weight(1f), icon = KIcons.take)
                KButton("Вернуть", { state.push(Route.Return()) }, Modifier.weight(1f), style = BtnStyle.Secondary, icon = KIcons.giveBack, enabled = d.mine.isNotEmpty())
            }
            if (d.mine.isNotEmpty()) T("Инструмент", KType.subtitle)
            d.mine.forEach { a -> AssetRow(a, a.dueAt?.let { (if (a.overdue) "Должен был вернуть " else "Вернуть ") + Fmt.when_(it) } ?: a.inv, onClick = { state.push(Route.Return(a.id)) }) }
            if (d.ppe.isNotEmpty()) {
                T("Спецодежда", KType.subtitle)
                d.ppe.forEach { p ->
                    KCard(padding = 12.dp, gap = 2.dp) {
                        T(p.name + if (p.size.isNotBlank()) ", р. ${p.size}" else "", KType.smallStrong)
                        T("Носка до ${Fmt.date(p.dueDate)}" + if (p.dueSoon || p.overdue) " — скоро замена, подойдите к кладовщику" else "", KType.caption, if (p.dueSoon || p.overdue) KColors.textDanger else KColors.textSecondary)
                    }
                }
            }
        }
    }
}

// ---------------- М3 · Сканер ----------------

@Composable
fun ScanScreen(state: AppState, mode: ScanMode) {
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val emp = state.empToken
    fun handle(code: String) {
        if (busy) return
        busy = true
        scope.launch {
            state.act({ result = it to false }) {
                when (mode) {
                    ScanMode.Take -> {
                        val cell = Codes.parseCell(code)
                        if (cell != null) { state.pop(); state.push(Route.ConsumableTakeRoute(cell)); return@act }
                        val r = state.api.lookup(emp!!, code, "take")
                        val a = r.asset
                        when {
                            r.ok && a != null -> { if (state.cart.none { it.id == a.id }) state.cart += a; result = "${a.name} · ${a.inv} — в списке" to true }
                            a != null && a.holderId == state.employee?.id && a.status == AssetStatus.ISSUED -> { state.pop(); state.push(Route.Return(a.id)) }
                            else -> result = listOfNotNull(r.problem, r.hint).joinToString("\n") to false
                        }
                    }
                    ScanMode.Return -> {
                        val r = state.api.lookup(emp!!, code, "return")
                        if (r.ok && r.asset != null) { state.pop(); state.push(Route.Return(r.asset!!.id)) } else result = listOfNotNull(r.problem, r.hint).joinToString("\n") to false
                    }
                    ScanMode.Consumable -> {
                        val r = state.api.consumableLookup(emp!!, code)
                        if (r.ok && r.item != null) { state.pop(); state.push(Route.ConsumableTakeRoute(r.item!!.id)) } else result = (r.problem ?: "Не получилось") to false
                    }
                    ScanMode.Asset -> {
                        val inv = Codes.parseInv(code)
                        val a = if (Codes.parseBadge(code) == null && Codes.parseCell(code) == null && inv != null) state.api.assets(q = code).firstOrNull { it.code == Codes.assetCode(inv) } else null
                        if (a != null) { state.pop(); state.push(Route.Asset(a.id)) } else result = "Единица с кодом $code не найдена" to false
                    }
                    ScanMode.Inventory -> {
                        val r = state.api.inventoryScan(state.inventoryId!!, code)
                        result = r.message to r.ok; state.changed()
                    }
                    ScanMode.Invite -> {}
                }
            }
            busy = false
        }
    }
    val title = when (mode) {
        ScanMode.Take -> if (state.cart.isEmpty()) "Взять" else "Взять · ${state.cart.size} в списке"
        ScanMode.Return -> "Вернуть"; ScanMode.Consumable -> "Расходники"; ScanMode.Asset -> "Найти единицу"; ScanMode.Inventory -> "Сверка"; ScanMode.Invite -> ""
    }
    Column(Modifier.fillMaxSize().background(KColors.bgInverse)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CameraScanner(Modifier.fillMaxSize()) { handle(it) }
            Row(Modifier.statusBarsPadding().fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(KShapes.full).clickable { state.pop() }, contentAlignment = Alignment.Center) { Ico(KIcons.close, 28.dp, KColors.iconOnInverse) }
                T(title, KType.subtitle, KColors.textOnInverse, Modifier.weight(1f))
            }
            T("Наведите камеру на QR-код", KType.subtitle, KColors.textOnInverse, Modifier.align(Alignment.BottomCenter).padding(24.dp))
        }
        BottomAction {
            result?.let { (msg, ok) ->
                Row(Modifier.fillMaxWidth().clip(KShapes.lg).background(if (ok) KColors.statusAvailableSoft else KColors.statusDangerSoft).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Ico(if (ok) KIcons.check else KIcons.alert, 22.dp, if (ok) KColors.statusAvailable else KColors.iconDanger); T(msg, KType.small)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KButton("Ввести номер", {
                    state.sheet.show { ManualCode(state) { c -> state.sheet.hide(); handle(c) } }
                }, Modifier.weight(1f), style = BtnStyle.Secondary)
                if (mode == ScanMode.Take) KButton("Дальше · ${state.cart.size}", { state.push(Route.Take) }, Modifier.weight(1f), icon = KIcons.chevronRight, enabled = state.cart.isNotEmpty())
                if (mode == ScanMode.Inventory) KButton("Готово", { state.pop() }, Modifier.weight(1f), icon = KIcons.check)
            }
        }
    }
}

@Composable
fun ManualCode(state: AppState, onCode: (String) -> Unit) {
    var c by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("Номер с наклейки", KType.h2)
        TextInput("", c, { c = it }, placeholder = "Например, 482", number = true, onDone = { if (c.isNotBlank()) onCode(c) })
        KButton("Найти", { onCode(c) }, Modifier.fillMaxWidth(), enabled = c.isNotBlank())
    }
}

// ---------------- М4 · Взять ----------------

private enum class Due(val title: String) { TODAY("Сегодня, 18:00"), TOMORROW("Завтра"), WEEK("Неделя") }

@Composable
fun TakeScreen(state: AppState) {
    val locs = load(Unit) { state.api.empLocations(state.empToken!!) }
    var loc by remember { mutableStateOf<Long?>(null) }
    var due by remember { mutableStateOf(if (LocalTime.now().hour < 17) Due.TODAY else Due.TOMORROW) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(locs.data) { if (loc == null) loc = locs.data?.firstOrNull { it.kind == "Объект" }?.id ?: locs.data?.firstOrNull()?.id }
    Screen {
        TopBar("Взять ${Fmt.unitsAcc(state.cart.size)}", onBack = { state.pop() })
        Body {
            state.cart.toList().forEach { a -> AssetRow(a, a.inv, trailing = { Box(Modifier.size(40.dp).clickable { state.cart.remove(a) }, contentAlignment = Alignment.Center) { Ico(KIcons.close, 20.dp) } }) }
            KButton("Отсканировать ещё", { state.pop() }, Modifier.fillMaxWidth(), style = BtnStyle.Ghost, icon = KIcons.scan)
            SelectField(state.sheet, "Объект", locs.data.orEmpty().map { it.id to it.name }, loc) { loc = it }
            T("Вернуть до", KType.smallStrong)
            Pills(Due.entries.map { it.title }, due.ordinal) { due = Due.entries[it] }
            error?.let { ErrorBanner(it) }
        }
        BottomAction {
            KButton("Взять ${Fmt.unitsAcc(state.cart.size)}", {
                scope.launch {
                    state.act({ error = it }) {
                        val dueAt = when (due) { Due.TODAY -> Fmt.todayAt(18); Due.TOMORROW -> Fmt.todayAt(18, 1); Due.WEEK -> Fmt.todayAt(18, 7) }
                        val r = state.api.take(state.empToken!!, TakeRequest(state.cart.map { it.id }, loc!!, dueAt))
                        val ln = locs.data?.firstOrNull { it.id == loc }?.name ?: ""
                        state.cart.clear(); state.stack.clear(); state.changed()
                        state.push(Route.Done("Выдано ${Fmt.units(r.assets.size)}", "Вернуть до ${Fmt.when_(dueAt)} · $ln", r.assets.map { it.name to it.inv }))
                    }
                }
            }, Modifier.fillMaxWidth(), icon = KIcons.check, enabled = state.cart.isNotEmpty() && loc != null)
        }
    }
}

// ---------------- М5 · Вернуть ----------------

@Composable
fun ReturnScreen(state: AppState, preselect: Long?) {
    val mine = load(Unit) { state.api.mine(state.empToken!!) }
    val selected = remember { mutableStateListOf<Long>().apply { preselect?.let { add(it) } } }
    var issues by remember { mutableStateOf(false) }
    var comment by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { photo = it }
    Screen {
        TopBar("Вернуть", onBack = { state.pop() }, action = { Box(Modifier.size(48.dp).clickable { state.push(Route.Scan(ScanMode.Return)) }, contentAlignment = Alignment.Center) { Ico(KIcons.scan, 24.dp, KColors.iconStrong) } })
        Body {
            mine.error?.let { Retry(it) { mine.reload() } }
            mine.data.orEmpty().forEach { a ->
                val sel = a.id in selected
                Row(
                    Modifier.fillMaxWidth().clip(KShapes.lg).background(if (sel) KColors.bgBrandSoft else KColors.bgSurface)
                        .border(if (sel) 2.dp else 1.dp, if (sel) KColors.borderFocus else KColors.borderDefault, KShapes.lg)
                        .clickable { if (sel) selected.remove(a.id) else selected += a.id }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KCheckbox(sel)
                    Column(Modifier.weight(1f)) { T(a.name, KType.smallStrong); T(a.inv + (a.dueAt?.let { " · вернуть ${Fmt.when_(it)}" } ?: ""), KType.caption, if (a.overdue) KColors.textDanger else KColors.textSecondary) }
                }
            }
            if (mine.data?.isEmpty() == true) EmptyState(KIcons.check, "Ничего не числится", "Возвращать нечего.")
            T("Состояние", KType.subtitle)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(false to "Исправен", true to "Есть замечания").forEach { (v, t) ->
                    val sel = issues == v
                    Column(
                        Modifier.weight(1f).clip(KShapes.lg).background(if (sel) KColors.bgBrandSoft else KColors.bgSurface)
                            .border(if (sel) 2.dp else 1.dp, if (sel) KColors.borderFocus else KColors.borderDefault, KShapes.lg).clickable { issues = v }.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) { Ico(if (v) KIcons.alert else KIcons.check, 24.dp, KColors.iconStrong); T(t, KType.smallStrong) }
                }
            }
            if (issues) {
                TextInput("Что не так?", comment, { comment = it }, placeholder = "Не включается режим удара", singleLine = false)
                val p = photo
                if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxWidth().height(180.dp).clip(KShapes.lg), contentScale = ContentScale.Crop)
                KButton(if (p == null) "Добавить фото" else "Переснять", { camera.launch(null) }, Modifier.fillMaxWidth(), style = BtnStyle.Secondary, icon = KIcons.plus)
            }
            error?.let { ErrorBanner(it) }
        }
        BottomAction {
            KButton("Вернуть ${Fmt.unitsAcc(selected.size)}", {
                scope.launch {
                    state.act({ error = it }) {
                        val b64 = photo?.let { bm -> ByteArrayOutputStream().also { bm.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray() }
                            ?.let { java.util.Base64.getEncoder().encodeToString(it) }
                        val r = state.api.giveBack(state.empToken!!, ReturnRequest(selected.toList(), if (issues) Condition.ISSUES else Condition.OK, comment, if (issues) b64 else null))
                        state.stack.clear(); state.changed()
                        state.push(Route.Done("Возвращено ${Fmt.units(r.assets.size)}", "Кладовщик проверит и примет.", r.assets.map { it.name to it.inv }))
                    }
                }
            }, Modifier.fillMaxWidth(), style = BtnStyle.Dark, icon = KIcons.check, enabled = selected.isNotEmpty())
        }
    }
}

// ---------------- М6 · Готово ----------------

@Composable
fun DoneScreen(state: AppState, d: Route.Done) {
    Screen {
        Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
            Box(Modifier.size(112.dp).clip(KShapes.full).background(KColors.statusAvailableSoft), contentAlignment = Alignment.Center) { Ico(KIcons.check, 56.dp, KColors.statusAvailable) }
            T(d.title, KType.h1); T(d.details, KType.small, KColors.textSecondary)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                d.lines.forEach { (n, r) ->
                    Row(Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Thumb(40.dp); T(n, KType.smallStrong, modifier = Modifier.weight(1f)); T(r, KType.caption, KColors.textSecondary)
                    }
                }
            }
            KButton("На главную", { state.resetTo(if (state.mode == Mode.Employee) "mine" else "home") }, Modifier.fillMaxWidth(), style = BtnStyle.Secondary)
        }
    }
}

// ---------------- Расходники (сотрудник) ----------------

@Composable
fun EmpConsumablesScreen(state: AppState) {
    val items = load(state.refresh) { state.api.empConsumables(state.empToken!!) }
    Screen {
        TopBar("Расходники", action = { Box(Modifier.size(48.dp).clickable { state.push(Route.Scan(ScanMode.Consumable)) }, contentAlignment = Alignment.Center) { Ico(KIcons.scan, 24.dp, KColors.iconStrong) } })
        Body {
            T("Отсканируйте наклейку на ячейке или выберите позицию.", KType.small, KColors.textSecondary)
            items.error?.let { Retry(it) { items.reload() } }
            items.data.orEmpty().forEach { k ->
                KCard(padding = 14.dp, gap = 2.dp, onClick = if (k.qty > 0) ({ state.push(Route.ConsumableTakeRoute(k.id)) }) else null) {
                    T(k.name, KType.smallStrong); T(if (k.qty > 0) "Осталось ${k.qty} ${k.unit}" else "Закончились", KType.caption, if (k.qty > 0) KColors.textSecondary else KColors.textDanger)
                }
            }
        }
    }
}

@Composable
fun ConsumableTakeScreen(state: AppState, itemId: Long) {
    val items = load(Unit) { state.api.empConsumables(state.empToken!!) }
    val locs = load(Unit) { state.api.empLocations(state.empToken!!) }
    var qty by remember { mutableStateOf(1) }
    var loc by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(locs.data) { if (loc == null) loc = locs.data?.firstOrNull { it.kind == "Объект" }?.id ?: locs.data?.firstOrNull()?.id }
    val k = items.data?.firstOrNull { it.id == itemId }
    Screen {
        TopBar("Расходники", onBack = { state.pop() })
        Body(16) {
            if (k == null) { if (items.loading) Loading() else ErrorBanner("Позиция не найдена"); return@Body }
            T(k.name, KType.h2); T("На складе: ${k.qty} ${k.unit}", KType.small, KColors.textSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KButton("−", { if (qty > 1) qty-- }, Modifier.width(72.dp), style = BtnStyle.Secondary, enabled = qty > 1)
                T("$qty ${k.unit}", KType.display, modifier = Modifier.weight(1f))
                KButton("+", { if (qty < k.qty) qty++ }, Modifier.width(72.dp), enabled = qty < k.qty)
            }
            SelectField(state.sheet, "Объект", locs.data.orEmpty().map { it.id to it.name }, loc) { loc = it }
            error?.let { ErrorBanner(it) }
        }
        BottomAction {
            KButton(if (k == null) "Взять" else "Взять $qty ${k.unit}", {
                val item = k ?: return@KButton
                scope.launch {
                    state.act({ error = it }) {
                        val left = state.api.consumableTake(state.empToken!!, ConsumableTake(item.id, qty, loc!!))
                        state.stack.clear(); state.changed()
                        state.push(Route.Done("Взято $qty ${item.unit}", "Расход записан на вас", listOf(item.name to "осталось ${left.qty}")))
                    }
                }
            }, Modifier.fillMaxWidth(), icon = KIcons.check, enabled = k != null && loc != null)
        }
    }
}

// ---------------- Профиль ----------------

@Composable
fun ProfileScreen(state: AppState) {
    val u = state.employee
    Screen {
        TopBar("Профиль")
        Body(16) {
            KCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Avatar(u?.initials ?: "", 56.dp)
                    Column { T(u?.name ?: "", KType.subtitle); T(u?.position?.ifBlank { null } ?: "Сотрудник", KType.small, KColors.textSecondary) }
                }
            }
            KCard(gap = 4.dp) { T("Сервер", KType.smallStrong); T(state.serverUrl, KType.small, KColors.textSecondary) }
            T("Телефон привязан к вашей учётной записи. Если телефон сменился или потерялся — отвяжите его и попросите кладовщика выдать новый QR-код.", KType.small, KColors.textSecondary)
            KButton("Отвязать телефон", { state.logout() }, Modifier.fillMaxWidth(), style = BtnStyle.Danger, icon = KIcons.logout)
        }
    }
}
