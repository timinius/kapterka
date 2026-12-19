package ru.kapterka.desktop.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.kapterka.desktop.*
import ru.kapterka.desktop.data.ApiFailure
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.data.Prefs
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.*
import java.time.LocalDate
import java.time.LocalTime

/** Терминал склада: самообслуживание сотрудников на общем ПК. */
@Composable
fun Terminal(state: AppState) {
    // Отсканированное и выбранное живёт здесь, чтобы «Готово» могло показать итог.
    val takeList = remember { mutableStateListOf<AssetDto>() }
    val returnIds = remember { mutableStateListOf<Long>() }
    LaunchedEffect(state.emp) { if (state.emp == null) { takeList.clear(); returnIds.clear() } }

    when (val step = state.term) {
        TermStep.Login -> TerminalLogin(state)
        TermStep.Menu -> TerminalMenu(state, takeList, returnIds)
        TermStep.Take -> TerminalTake(state, takeList)
        TermStep.Return -> TerminalReturn(state, returnIds)
        is TermStep.Consumables -> TerminalConsumables(state, step.preselectedId)
        is TermStep.Done -> TerminalDone(state, step)
    }
}

/** Автовыход: если никто не трогает терминал — выходим из учётной записи сотрудника. */
@Composable
private fun rememberIdleSeconds(state: AppState, limitSec: Int): Int {
    var left by remember { mutableStateOf(limitSec) }
    LaunchedEffect(Unit) {
        while (true) {
            left = limitSec - ((System.currentTimeMillis() - state.lastActivity) / 1000).toInt()
            if (left <= 0) { state.endEmployee(); break }
            delay(500)
        }
    }
    return left.coerceAtLeast(0)
}

@Composable
private fun EmpHeader(state: AppState, idleLeft: Int, back: (() -> Unit)? = null) {
    val emp = state.emp?.employee ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val compact = back != null
        if (back != null) KButton("Назад", back, style = BtnStyle.Ghost, icon = KIcons.back)
        Avatar(emp.initials, if (compact) 44.dp else 56.dp)
        Column(Modifier.weight(1f)) {
            T(emp.name.split(' ').take(2).joinToString(" "), if (compact) KType.h2 else KType.h1, maxLines = 1)
            T(emp.position.ifBlank { emp.role.title }, if (compact) KType.small else KType.body, KColors.textSecondary, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ico(KIcons.clock, 20.dp); T("Выход через $idleLeft с", KType.smallStrong, KColors.textSecondary)
        }
        KButton("Выйти", { state.endEmployee() }, style = BtnStyle.Secondary, icon = KIcons.logout)
    }
}

// ---------------- 1. Вход ----------------

@Composable
private fun TerminalLogin(state: AppState) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var exitOpen by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(LocalTime.now()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(10_000) } }

    fun identify(code: String) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val s = state.api.identify(code)
                state.emp = s; state.touch(); state.term = TermStep.Menu
            } catch (e: ApiFailure) { error = e.message; pin = "" }
            busy = false
        }
    }
    LaunchedEffect(Unit) { state.scans.collect { identify(it) } }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(560.dp).fillMaxHeight().background(KColors.bgBrand).padding(48.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Logo(44.dp, onYellow = true)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                T("Терминал склада · ${state.session?.org?.name ?: ""}", KType.subtitle, KColors.textOnBrand)
                T("Приложите бейдж или введите PIN", KType.terminalTitle, KColors.textOnBrand)
                T("Бейдж — карточка с вашим QR-кодом. PIN-код выдаёт кладовщик.", KType.body, KColors.textOnBrand)
            }
            Column {
                T(now.toString().take(5), KType.display, KColors.textOnBrand)
                T(Fmt.date(LocalDate.now().toString()), KType.smallStrong, KColors.textOnBrand)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
                T(if (busy) "Проверяем…" else "Введите PIN-код", KType.h1)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(4) { i ->
                        Box(Modifier.size(20.dp).clip(KShapes.full)
                            .then(if (i < pin.length) Modifier.background(KColors.bgInverse) else Modifier.border(2.dp, KColors.borderStrong, KShapes.full)))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("del", "0", "ok")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { k ->
                                PadKey(k, primary = k == "ok", enabled = !busy) {
                                    when (k) {
                                        "del" -> pin = pin.dropLast(1)
                                        "ok" -> if (pin.length == 4) identify(pin)
                                        else -> if (pin.length < 4) { pin += k; if (pin.length == 4) identify(pin) }
                                    }
                                }
                            }
                        }
                    }
                }
                error?.let { ErrorBanner(it, Modifier.widthIn(max = 420.dp)) } ?: T("Забыли PIN-код? Обратитесь к кладовщику.", KType.small, KColors.textSecondary)
            }
            T("Выйти из режима терминала", KType.caption, KColors.textSecondary,
                Modifier.align(Alignment.TopEnd).padding(24.dp).clickable { exitOpen = true }.hand())
        }
    }
    if (exitOpen) ExitTerminalDialog(state) { exitOpen = false }
}

@Composable
private fun PadKey(k: String, primary: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val bg = if (primary) KColors.bgBrand else KColors.bgSurface
    Box(
        Modifier.size(128.dp, 80.dp).alpha(if (enabled) 1f else 0.5f).clip(KShapes.lg)
            .background(if (hovered) lerp(bg, Color.Black, 0.05f) else bg)
            .then(if (primary) Modifier else Modifier.border(1.dp, KColors.borderDefault, KShapes.lg))
            .hoverable(src).clickable(src, null, enabled = enabled, onClick = onClick).hand(),
        contentAlignment = Alignment.Center,
    ) {
        when (k) {
            "del" -> Ico(KIcons.backspace, 32.dp, KColors.iconStrong)
            "ok" -> Ico(KIcons.check, 32.dp, KColors.iconStrong)
            else -> T(k, KType.terminalButton)
        }
    }
}

@Composable
private fun ExitTerminalDialog(state: AppState, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val submit: () -> Unit = {
        scope.launch {
            try {
                val s = state.api.login(LoginRequest(Prefs.lastLogin, password))
                state.signedIn(s)
            } catch (e: ApiFailure) { error = "Неверный пароль" }
        }
    }
    Modal("Выход из режима терминала", onDismiss, 480.dp) {
        T("Чтобы сотрудники не попали в рабочее место, введите пароль учётной записи «${Prefs.lastLogin}».", KType.body, KColors.textSecondary)
        TextInput("Пароль", password, { password = it }, password = true, onSubmit = submit)
        error?.let { ErrorBanner(it) }
        KButton("Выйти из режима терминала", submit, Modifier.fillMaxWidth(), style = BtnStyle.Dark, enabled = password.isNotEmpty())
    }
}

// ---------------- 2. Меню ----------------

@Composable
private fun TerminalMenu(state: AppState, takeList: MutableList<AssetDto>, returnIds: MutableList<Long>) {
    val emp = state.emp ?: return
    val idle = rememberIdleSeconds(state, 30)
    var problem by remember { mutableStateOf<ScanResult?>(null) }
    val scope = rememberCoroutineScope()
    val mine = load(Unit) { state.api.mine(emp.token) }.data ?: emp.mine

    // Скан прямо из меню: своё — вернуть, свободное — взять.
    LaunchedEffect(Unit) {
        state.scans.collect { code ->
            Codes.parseCell(code)?.let { state.term = TermStep.Consumables(it); return@collect }
            scope.launch {
                state.act({ problem = ScanResult(ok = false, problem = it) }) {
                    val r = state.api.lookup(emp.token, code, "take")
                    val a = r.asset
                    when {
                        r.ok && a != null -> { if (takeList.none { it.id == a.id }) takeList += a; state.term = TermStep.Take }
                        a != null && a.holderId == emp.employee.id && a.status == AssetStatus.ISSUED -> { if (a.id !in returnIds) returnIds += a.id; state.term = TermStep.Return }
                        else -> problem = r
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
        EmpHeader(state, idle)
        T("Что нужно сделать?", KType.terminalTitle)
        problem?.let { ProblemCard(it) { problem = null } }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            MenuTile("Взять", "Инструмент и оборудование", KIcons.take, KColors.bgBrand, KColors.textOnBrand, KColors.bgSurface, Modifier.weight(1f)) { state.term = TermStep.Take }
            MenuTile("Вернуть", if (mine.isEmpty()) "За вами ничего не числится" else "${Fmt.units(mine.size)} ${Fmt.plural(mine.size, "числится", "числятся", "числятся")} за вами",
                KIcons.giveBack, KColors.bgInverse, KColors.textOnInverse, KColors.bgBrand, Modifier.weight(1f), enabled = mine.isNotEmpty()) { state.term = TermStep.Return }
            MenuTile("Расходники", "Диски, свёрла, перчатки", KIcons.layers, KColors.bgSurface, KColors.textPrimary, KColors.bgBrandSoft, Modifier.weight(1f), bordered = true) { state.term = TermStep.Consumables() }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ico(KIcons.scan, 20.dp); T("Можно сразу отсканировать инструмент или ячейку с расходниками — терминал сам поймёт, что делать.", KType.small, KColors.textSecondary)
        }
        if (mine.isNotEmpty() || emp.ppe.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                T("На вас числится", KType.subtitle)
                if (mine.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    mine.take(3).forEach { a -> MineCard(a, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(3 - mine.take(3).size) { Spacer(Modifier.weight(1f)) }
                }
                if (mine.size > 3) T("и ещё ${mine.size - 3}", KType.small, KColors.textSecondary)
                if (emp.ppe.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Ico(KIcons.user, 18.dp)
                    T("Спецодежда: " + emp.ppe.joinToString(" · ") { "${it.name} — до ${Fmt.date(it.dueDate)}" }, KType.small,
                        if (emp.ppe.any { it.dueSoon || it.overdue }) KColors.textDanger else KColors.textSecondary, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun MenuTile(
    title: String, subtitle: String, icon: ImageVector, bg: Color, fg: Color, iconBg: Color, modifier: Modifier,
    enabled: Boolean = true, bordered: Boolean = false, onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    Column(
        modifier.height(280.dp).alpha(if (enabled) 1f else 0.55f).clip(KShapes.xl)
            .background(if (hovered && enabled) lerp(bg, if (bg == KColors.bgInverse) Color.White else Color.Black, 0.06f) else bg)
            .then(if (bordered) Modifier.border(1.dp, KColors.borderDefault, KShapes.xl) else Modifier)
            .hoverable(src).clickable(src, null, enabled = enabled, onClick = onClick).hand().padding(32.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        IconCircle(icon, iconBg, 72.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(title, KType.display, fg)
            T(subtitle, KType.body, fg)
        }
    }
}

@Composable
private fun MineCard(a: AssetDto, modifier: Modifier) = Row(
    modifier.clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Thumb(48.dp)
    Column(Modifier.weight(1f)) {
        T(a.name, KType.smallStrong, maxLines = 2)
        a.dueAt?.let { T((if (a.overdue) "Должен был вернуть " else "Вернуть ") + Fmt.when_(it), KType.small, if (a.overdue) KColors.textDanger else KColors.textSecondary) }
    }
    if (a.overdue) OverdueChip() else StatusChip(a.status)
}

@Composable
private fun ProblemCard(r: ScanResult, onClose: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.statusDangerSoft).padding(20.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Ico(KIcons.alert, 28.dp, KColors.iconDanger)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        T(r.problem ?: "Не получилось", KType.subtitle)
        r.hint?.let { T(it, KType.small) }
    }
    IconButton(KIcons.close, onClose, 40.dp, bordered = false)
}

// ---------------- 3. Взять ----------------

private enum class Due(val title: String) { TODAY("Сегодня, 18:00"), TOMORROW("Завтра, 18:00"), WEEK("Через неделю"), OTHER("Другая дата") }

@Composable
private fun TerminalTake(state: AppState, list: MutableList<AssetDto>) {
    val emp = state.emp ?: return
    val idle = rememberIdleSeconds(state, 90)
    val locs = load(Unit) { state.api.locations() }
    var location by remember { mutableStateOf<Long?>(null) }
    var due by remember { mutableStateOf(if (LocalTime.now().hour < 17) Due.TODAY else Due.TOMORROW) }
    var otherDate by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<ScanResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(locs.data) { if (location == null) location = locs.data?.firstOrNull { it.kind == "Объект" }?.id ?: locs.data?.firstOrNull()?.id }

    fun scan(code: String) {
        scope.launch {
            state.act({ problem = ScanResult(ok = false, problem = it) }) {
                val r = state.api.lookup(emp.token, code, "take")
                val a = r.asset
                if (r.ok && a != null) {
                    if (list.none { it.id == a.id }) list += a
                    problem = null
                } else problem = r
            }
        }
    }
    LaunchedEffect(Unit) { state.scans.collect { manual = ""; scan(it) } }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            EmpHeader(state, idle) { state.term = TermStep.Menu }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Взять инструмент", KType.terminalTitle)
                T("Отсканируйте QR-код на всём, что берёте. Можно несколько подряд.", KType.body, KColors.textSecondary)
            }
            Row(
                Modifier.fillMaxWidth().clip(KShapes.xl).background(KColors.bgSurface).border(2.dp, KColors.borderStrong, KShapes.xl).padding(24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Box(Modifier.size(72.dp).clip(KShapes.lg).background(KColors.bgBrandSoft), contentAlignment = Alignment.Center) { Ico(KIcons.scan, 36.dp, KColors.iconStrong) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("Поднесите QR-код к сканеру", KType.h2)
                    T("Нет наклейки — введите номер, например 482:", KType.small, KColors.textSecondary)
                    SearchField(manual, { manual = it }, "Номер с наклейки", Modifier.width(320.dp)) { if (manual.isNotBlank()) { scan(manual); manual = "" } }
                }
            }
            problem?.let { ProblemCard(it) { problem = null } }
            if (list.isNotEmpty()) {
                T("Отсканировано: ${list.size}", KType.subtitle)
                list.toList().forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Thumb(48.dp)
                        Column(Modifier.weight(1f)) { T(a.name, KType.subtitle); T("${a.inv} · ${a.categoryName}", KType.small, KColors.textSecondary) }
                        StatusChip(a.status)
                        IconButton(KIcons.close, { list.remove(a) }, 40.dp, KColors.iconDefault, bordered = false)
                    }
                }
            }
        }
        Column(
            Modifier.width(480.dp).fillMaxHeight().background(KColors.bgSurface).padding(48.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            T("Куда и на сколько", KType.h1)
            SelectField("Объект", locs.data.orEmpty().map { it.id to it.name }, location, { location = it })
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Вернуть до", KType.smallStrong)
                FlowRowCompat {
                    Due.entries.forEach { d ->
                        val disabled = d == Due.TODAY && LocalTime.now().hour >= 18
                        val sel = due == d
                        Box(
                            Modifier.alpha(if (disabled) 0.4f else 1f).clip(KShapes.full).background(if (sel) KColors.bgInverse else KColors.bgSurface)
                                .border(1.dp, if (sel) KColors.bgInverse else KColors.borderDefault, KShapes.full)
                                .clickable(enabled = !disabled) { due = d }.hand().padding(horizontal = 16.dp, vertical = 12.dp),
                        ) { T(d.title, KType.button, if (sel) KColors.textOnInverse else KColors.textPrimary) }
                    }
                }
                if (due == Due.OTHER) TextInput("Дата", otherDate, { otherDate = it }, placeholder = "ДД.ММ.ГГГГ")
            }
            Spacer(Modifier.weight(1f))
            error?.let { ErrorBanner(it) }
            if (list.isNotEmpty()) T("${Fmt.units(list.size)} будут числиться за вами.", KType.small, KColors.textSecondary)
            KButton(if (list.isEmpty()) "Отсканируйте инструмент" else "Взять ${Fmt.unitsAcc(list.size)}", {
                busy = true; error = null
                scope.launch {
                    try {
                        val dueAt = when (due) {
                            Due.TODAY -> Fmt.todayAt(18); Due.TOMORROW -> Fmt.todayAt(18, 1); Due.WEEK -> Fmt.todayAt(18, 7)
                            Due.OTHER -> Fmt.parseDue(otherDate)
                        }
                        val r = state.api.take(emp.token, TakeRequest(list.map { it.id }, location!!, dueAt))
                        val locName = locs.data?.firstOrNull { it.id == location }?.name ?: ""
                        list.clear()
                        state.term = TermStep.Done("Готово! Выдано ${Fmt.units(r.assets.size)}", "Вернуть до ${Fmt.when_(dueAt)} · $locName", r.doneLines())
                    } catch (e: ApiFailure) { error = e.message }
                    busy = false
                }
            }, Modifier.fillMaxWidth(), size = BtnSize.L, icon = KIcons.check, enabled = list.isNotEmpty() && location != null && !busy)
        }
    }
}

/** Простой перенос строк для «таблеток» (без экспериментальных API). */
@Composable
private fun FlowRowCompat(content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        var x = 0; var y = 0; var rowH = 0
        val pos = placeables.map { p ->
            if (x > 0 && x + p.width > constraints.maxWidth) { x = 0; y += rowH + gap; rowH = 0 }
            val at = x to y
            x += p.width + gap; rowH = maxOf(rowH, p.height)
            at
        }
        layout(constraints.maxWidth, y + rowH) { placeables.forEachIndexed { i, p -> p.place(pos[i].first, pos[i].second) } }
    }
}

// ---------------- 4. Вернуть ----------------

@Composable
private fun TerminalReturn(state: AppState, selected: MutableList<Long>) {
    val emp = state.emp ?: return
    val idle = rememberIdleSeconds(state, 90)
    val mine = load(Unit) { state.api.mine(emp.token) }
    var condition by remember { mutableStateOf(Condition.OK) }
    var comment by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<ScanResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        state.scans.collect { code ->
            scope.launch {
                state.act({ problem = ScanResult(ok = false, problem = it) }) {
                    val r = state.api.lookup(emp.token, code, "return")
                    val a = r.asset
                    if (r.ok && a != null) { if (a.id !in selected) selected += a.id; problem = null } else problem = r
                }
            }
        }
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            EmpHeader(state, idle) { state.term = TermStep.Menu }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Вернуть инструмент", KType.terminalTitle)
                T("Отметьте, что сдаёте, или просто отсканируйте наклейки.", KType.body, KColors.textSecondary)
            }
            problem?.let { ProblemCard(it) { problem = null } }
            mine.error?.let { ErrorBanner(it) }
            mine.data.orEmpty().forEach { a ->
                val sel = a.id in selected
                Row(
                    Modifier.fillMaxWidth().clip(KShapes.lg).background(if (sel) KColors.bgBrandSoft else KColors.bgSurface)
                        .border(if (sel) 2.dp else 1.dp, if (sel) KColors.borderFocus else KColors.borderDefault, KShapes.lg)
                        .clickable { if (sel) selected.remove(a.id) else selected += a.id }.hand().padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    KCheckbox(sel) { if (it) selected += a.id else selected.remove(a.id) }
                    Thumb(48.dp)
                    Column(Modifier.weight(1f)) {
                        T(a.name, KType.subtitle)
                        T(a.inv + (a.dueAt?.let { " · вернуть ${Fmt.when_(it)}" } ?: ""), KType.small, if (a.overdue) KColors.textDanger else KColors.textSecondary)
                    }
                    if (a.overdue) OverdueChip() else StatusChip(a.status)
                }
            }
            if (mine.data?.isEmpty() == true) EmptyState(KIcons.check, "За вами ничего не числится", "Возвращать нечего.")
        }
        Column(Modifier.width(480.dp).fillMaxHeight().background(KColors.bgSurface).padding(48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            T("Состояние", KType.h1)
            listOf(Condition.OK to "Всё работает, комплект полный", Condition.ISSUES to "Сломалось, не хватает деталей или что-то не так").forEach { (c, hint) ->
                val sel = condition == c
                Row(
                    Modifier.fillMaxWidth().clip(KShapes.lg).background(if (sel) KColors.bgBrandSoft else KColors.bgSurface)
                        .border(if (sel) 2.dp else 1.dp, if (sel) KColors.borderFocus else KColors.borderDefault, KShapes.lg)
                        .clickable { condition = c }.hand().padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    IconCircle(if (c == Condition.OK) KIcons.check else KIcons.alert, if (c == Condition.OK) KColors.statusAvailableSoft else KColors.statusRepairSoft)
                    Column { T(c.title, KType.subtitle); T(hint, KType.small, KColors.textSecondary) }
                }
            }
            if (condition == Condition.ISSUES) TextInput("Что не так?", comment, { comment = it }, placeholder = "Например: не включается режим удара", singleLine = false)
            Spacer(Modifier.weight(1f))
            error?.let { ErrorBanner(it) }
            T("Кладовщик проверит и примет. До этого единицы числятся за вами.", KType.small, KColors.textSecondary)
            KButton(if (selected.isEmpty()) "Выберите, что сдаёте" else "Вернуть ${Fmt.unitsAcc(selected.size)}", {
                busy = true; error = null
                scope.launch {
                    try {
                        val r = state.api.giveBack(emp.token, ReturnRequest(selected.toList(), condition, comment))
                        selected.clear()
                        state.term = TermStep.Done("Готово! Возвращено ${Fmt.units(r.assets.size)}",
                            (if (condition == Condition.OK) "Отмечено: исправно" else "Отмечено: есть замечания") + ". Кладовщик проверит и примет.", r.doneLines())
                    } catch (e: ApiFailure) { error = e.message }
                    busy = false
                }
            }, Modifier.fillMaxWidth(), size = BtnSize.L, style = BtnStyle.Dark, icon = KIcons.giveBack, enabled = selected.isNotEmpty() && !busy)
        }
    }
}

// ---------------- 5. Расходники ----------------

@Composable
private fun TerminalConsumables(state: AppState, preselectedId: Long?) {
    val emp = state.emp ?: return
    val idle = rememberIdleSeconds(state, 90)
    val items = load(Unit) { state.api.consumables() }
    val locs = load(Unit) { state.api.locations() }
    var selectedId by remember { mutableStateOf(preselectedId) }
    var qty by remember { mutableStateOf(1) }
    var location by remember { mutableStateOf<Long?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(locs.data) { if (location == null) location = locs.data?.firstOrNull { it.kind == "Объект" }?.id ?: locs.data?.firstOrNull()?.id }
    LaunchedEffect(Unit) {
        state.scans.collect { code ->
            scope.launch {
                state.act({ problem = it }) {
                    val r = state.api.consumableLookup(emp.token, code)
                    if (r.ok && r.item != null) { selectedId = r.item!!.id; qty = 1; problem = null } else problem = r.problem
                }
            }
        }
    }
    val item = items.data?.firstOrNull { it.id == selectedId }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            EmpHeader(state, idle) { state.term = TermStep.Menu }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Расходники", KType.terminalTitle)
                T("Отсканируйте наклейку на ячейке или выберите позицию.", KType.body, KColors.textSecondary)
            }
            problem?.let { ProblemCard(ScanResult(ok = false, problem = it)) { problem = null } }
            FlowRowCompat {
                items.data.orEmpty().forEach { k ->
                    val sel = k.id == selectedId
                    val empty = k.qty <= 0
                    Column(
                        Modifier.width(250.dp).alpha(if (empty) 0.5f else 1f).clip(KShapes.lg)
                            .background(if (sel) KColors.bgBrandSoft else KColors.bgSurface)
                            .border(if (sel) 2.dp else 1.dp, if (sel) KColors.borderFocus else KColors.borderDefault, KShapes.lg)
                            .clickable(enabled = !empty) { selectedId = k.id; qty = 1 }.hand().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        T(k.name, KType.subtitle, maxLines = 2)
                        T(if (empty) "Закончились" else "Осталось ${k.qty} ${k.unit}", KType.small, if (empty) KColors.textDanger else KColors.textSecondary)
                    }
                }
            }
        }
        Column(Modifier.width(480.dp).fillMaxHeight().background(KColors.bgSurface).padding(48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            T("Сколько и куда", KType.h1)
            if (item == null) T("Сначала выберите позицию слева или отсканируйте ячейку.", KType.body, KColors.textSecondary)
            else {
                T(item.name, KType.h2)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PadKey("−", false, qty > 1) { qty-- }
                    T("$qty ${item.unit}", KType.terminalTitle, modifier = Modifier.widthIn(min = 120.dp))
                    PadKey("+", true, qty < item.qty) { qty++ }
                }
                T("На складе: ${item.qty} ${item.unit}", KType.small, KColors.textSecondary)
            }
            SelectField("Объект", locs.data.orEmpty().map { it.id to it.name }, location, { location = it })
            Spacer(Modifier.weight(1f))
            KButton(if (item == null) "Выберите позицию" else "Взять $qty ${item.unit}", {
                val k = item ?: return@KButton
                busy = true
                scope.launch {
                    try {
                        val left = state.api.consumableTake(emp.token, ConsumableTake(k.id, qty, location!!))
                        val locName = locs.data?.firstOrNull { it.id == location }?.name ?: ""
                        state.term = TermStep.Done("Готово! Взято $qty ${k.unit}", "Расход записан на вас · $locName",
                            listOf(DoneLine(k.name, "осталось ${left.qty} ${left.unit}")))
                    } catch (e: ApiFailure) { problem = e.message }
                    busy = false
                }
            }, Modifier.fillMaxWidth(), size = BtnSize.L, icon = KIcons.check, enabled = item != null && location != null && !busy)
        }
    }
}

// ---------------- 6. Готово ----------------

@Composable
private fun TerminalDone(state: AppState, step: TermStep.Done) {
    var left by remember { mutableStateOf(5) }
    LaunchedEffect(step) { while (left > 0) { delay(1000); left-- }; state.endEmployee() }
    Column(Modifier.fillMaxSize().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically)) {
        Box(Modifier.size(128.dp).clip(KShapes.full).background(KColors.statusAvailableSoft), contentAlignment = Alignment.Center) {
            Ico(KIcons.check, 64.dp, KColors.statusAvailable)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T(step.title, KType.terminalTitle)
            T(step.details, KType.body, KColors.textSecondary)
        }
        Column(Modifier.width(640.dp).clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg).padding(8.dp)) {
            step.lines.forEach { l ->
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Thumb(40.dp); T(l.name, KType.subtitle, modifier = Modifier.weight(1f), maxLines = 1); T(l.right, KType.smallStrong, KColors.textSecondary)
                    l.status?.let { StatusChip(it) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KButton("Ещё действие", {
                state.term = TermStep.Menu
                state.touch()
            }, style = BtnStyle.Secondary, size = BtnSize.L)
            KButton("Выйти сейчас", { state.endEmployee() }, style = BtnStyle.Dark, size = BtnSize.L, icon = KIcons.logout)
        }
        T("Терминал выйдет из учётной записи через $left с", KType.smallStrong, KColors.textSecondary)
    }
}
