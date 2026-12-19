package ru.kapterka.desktop.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.data.ApiFailure
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.data.Label
import ru.kapterka.desktop.data.Labels
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.*

// ---------------- Сотрудники ----------------

@Composable
fun EmployeesScreen(state: AppState, onScan: () -> Unit) {
    val people = load(state.refresh) { state.api.employees() }
    var adding by remember { mutableStateOf(false) }
    val list = people.data.orEmpty()
    TopBar(state, "Сотрудники", "${list.size} ${Fmt.plural(list.size, "человек", "человека", "человек")}", onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Бейдж — наклейка с личным QR-кодом. С ним сотрудник входит на терминале одним сканом, без PIN-кода.", KType.small, KColors.textSecondary, Modifier.weight(1f))
            KButton("Печать бейджей", {
                val emps = list.filter { it.role == Role.EMPLOYEE }
                Labels.save(emps.map { Label(it.badgeCode, Fmt.short(it.name), it.position.ifBlank { "Сотрудник" } + " · бейдж для терминала") }, "Бейджи")
            }, style = BtnStyle.Secondary, icon = KIcons.printer, enabled = list.any { it.role == Role.EMPLOYEE })
            if (state.isAdmin) KButton("Добавить сотрудника", { adding = true }, icon = KIcons.plus)
        }
        people.error?.let { ErrorBanner(it) }
        KCard(padding = 8.dp, gap = 0.dp) {
            if (people.loading && people.data == null) Loading()
            list.forEachIndexed { i, e ->
                if (i > 0) Divider()
                HoverRow({ state.openEmployee(e.id) }) {
                    Avatar(e.name.split(' ').take(2).joinToString("") { it.take(1) }, 40.dp)
                    Column(Modifier.weight(1f)) {
                        T(e.name, KType.subtitle)
                        T(listOf(e.role.title, e.position).filter { it.isNotBlank() }.distinct().joinToString(" · "), KType.small, KColors.textSecondary)
                    }
                    Column(Modifier.width(220.dp)) {
                        T(if (e.issuedCount == 0) "Ничего не числится" else "Числится: ${Fmt.units(e.issuedCount)}", KType.smallStrong)
                        if (e.issuedCount > 0) T("на ${Fmt.money(e.issuedCost)}", KType.small, KColors.textSecondary)
                    }
                    Column(Modifier.width(220.dp)) {
                        T(when { e.login != null -> "Вход: ${e.login}"; e.hasPin -> "PIN-код задан"; else -> "PIN-код не задан" }, KType.small)
                        T("Бейдж: ${e.badgeCode}", KType.caption, KColors.textSecondary)
                    }
                }
            }
        }
    }
    if (adding) AddEmployeeDialog(state, { adding = false }) { adding = false; state.changed() }
}

@Composable
private fun AddEmployeeDialog(state: AppState, onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(Role.EMPLOYEE) }
    var position by remember { mutableStateOf("") }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val launch = rememberLauncher(state)
    Modal("Новый сотрудник", onDismiss, 600.dp) {
        TextInput("ФИО", name, { name = it }, placeholder = "Смирнов Алексей Викторович")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SelectField("Роль", Role.entries.map { it to it.title }, role, { role = it }, Modifier.weight(1f))
            TextInput("Должность", position, { position = it }, Modifier.weight(1f), placeholder = "Монтажник")
        }
        if (role != Role.EMPLOYEE) {
            T("Кладовщик и администратор входят в рабочее место по логину и паролю.", KType.small, KColors.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextInput("Логин", login, { login = it }, Modifier.weight(1f))
                TextInput("Пароль", password, { password = it }, Modifier.weight(1f), password = true, hint = "Не короче 6 символов")
            }
        }
        TextInput("PIN-код для терминала", pin, { v -> pin = v.filter { it.isDigit() }.take(4) }, password = true,
            hint = "4 цифры. Можно не задавать — тогда вход на терминале только по бейджу.")
        error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
            KButton("Отмена", onDismiss, style = BtnStyle.Secondary)
            KButton("Добавить", {
                launch {
                    try {
                        val e = state.api.addEmployee(EmployeeInput(name, role, position, login.ifBlank { null }, password.ifBlank { null }, pin.ifBlank { null }))
                        state.notify("${Fmt.short(e.name)} добавлен. Код бейджа: ${e.badgeCode}")
                        onDone()
                    } catch (e: ApiFailure) { error = e.message }
                }
            }, icon = KIcons.check, enabled = name.isNotBlank())
        }
    }
}

// ---------------- Настройки ----------------

@Composable
fun SettingsScreen(state: AppState, onScan: () -> Unit) {
    val locs = load(state.refresh) { state.api.locations() }
    val cats = load(state.refresh) { state.api.categories() }
    val launch = rememberLauncher(state)
    TopBar(state, "Настройки", state.session?.org?.name, onScan)
    Body {
        PlanCard(state)
        KCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IconCircle(KIcons.scan, KColors.bgBrandSoft, 56.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T("Режим терминала", KType.h2)
                    T("Компьютер на складе превращается в терминал самообслуживания: сотрудники входят по PIN-коду или бейджу, берут и возвращают инструмент сами. Выйти из режима можно только с вашим паролем.", KType.small, KColors.textSecondary)
                }
                KButton("Запустить терминал", { state.startTerminal() }, style = BtnStyle.Dark, icon = KIcons.scan)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            var locName by remember { mutableStateOf("") }
            var locKind by remember { mutableStateOf("Объект") }
            KCard(Modifier.weight(1f)) {
                T("Места хранения и объекты", KType.h2)
                locs.data.orEmpty().forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Ico(KIcons.place, 20.dp); T(l.name, KType.smallStrong, modifier = Modifier.weight(1f)); T(l.kind, KType.small, KColors.textSecondary)
                    }
                }
                Divider()
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextInput("Новое место", locName, { locName = it }, Modifier.weight(1f), placeholder = "Объект «Садовая, 3»")
                    SelectField("Тип", listOf("Склад", "Объект", "Машина", "Сервис").map { it to it }, locKind, { locKind = it }, Modifier.width(150.dp))
                    KButton("Добавить", {
                        launch { state.api.addLocation(LocationInput(locName, locKind)); locName = ""; state.changed() }
                    }, enabled = locName.isNotBlank())
                }
            }
            var catName by remember { mutableStateOf("") }
            var catKind by remember { mutableStateOf(AssetKind.TOOL) }
            var catFields by remember { mutableStateOf("") }
            KCard(Modifier.weight(1f)) {
                T("Категории", KType.h2)
                cats.data.orEmpty().forEach { c ->
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { T(c.name, KType.smallStrong, modifier = Modifier.weight(1f)); T(c.kind.title, KType.small, KColors.textSecondary) }
                        if (c.fields.isNotEmpty()) T("Поля: " + c.fields.joinToString(", "), KType.caption, KColors.textSecondary)
                    }
                }
                Divider()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextInput("Новая категория", catName, { catName = it }, Modifier.weight(1f), placeholder = "Леса и опалубка")
                    SelectField("Вид учёта", AssetKind.entries.map { it to it.title }, catKind, { catKind = it }, Modifier.weight(1f))
                }
                TextInput("Свои поля через запятую", catFields, { catFields = it }, placeholder = "Высота, Вес", hint = "Появятся в карточке каждой единицы этой категории")
                KButton("Добавить категорию", {
                    launch { state.api.addCategory(CategoryInput(catName, catKind, catFields.split(','))); catName = ""; catFields = ""; state.changed() }
                }, enabled = catName.isNotBlank())
            }
        }
    }
}
