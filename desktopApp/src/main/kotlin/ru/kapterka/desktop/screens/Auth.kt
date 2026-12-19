package ru.kapterka.desktop.screens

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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.Screen
import ru.kapterka.desktop.act
import ru.kapterka.desktop.data.Prefs
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.LoginRequest
import ru.kapterka.shared.Plan
import ru.kapterka.shared.RegisterRequest

/** Каркас экранов входа: жёлтая панель с брендом слева, форма справа. */
@Composable
private fun AuthFrame(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(520.dp).fillMaxHeight().background(KColors.bgBrand).padding(48.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Logo(44.dp, onYellow = true)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                T("Учёт инструмента и оборудования", KType.subtitle, KColors.textOnBrand)
                T("Всё хозяйство под присмотром", KType.terminalTitle, KColors.textOnBrand)
                T("Где каждая единица, у кого она и в каком состоянии — на одном экране.", KType.body, KColors.textOnBrand)
            }
            T("Облако или собственный сервер — приложение одно и то же.", KType.smallStrong, KColors.textOnBrand)
        }
        Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
            Column(Modifier.width(440.dp).padding(vertical = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                T(title, KType.h1)
                T(subtitle, KType.body, KColors.textSecondary)
                content()
            }
        }
    }
}

@Composable
fun ConnectScreen(state: AppState) {
    var url by remember { mutableStateOf(Prefs.serverUrl.ifBlank { "http://localhost:8080" }) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val connect: () -> Unit = {
        busy = true; error = null
        scope.launch {
            state.api.baseUrl = url.trim().trimEnd('/')
            state.act({ error = it }) {
                state.api.health()
                Prefs.serverUrl = state.api.baseUrl
                state.screen = Screen.Login
            }
            busy = false
        }
    }
    AuthFrame("Подключение к серверу", "Укажите адрес сервера «Каптёрки». Это нужно сделать один раз.") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionCard("Облако «Каптёрки»", "Адрес из письма о подписке. Сервер и резервные копии — наша забота.")
            OptionCard("Сервер вашей организации", "Адрес компьютера в вашей сети, где установлен сервер, например http://192.168.1.10:8080.")
        }
        TextInput("Адрес сервера", url, { url = it }, placeholder = "http://localhost:8080", onSubmit = connect)
        error?.let { ErrorBanner(it) }
        KButton(if (busy) "Проверяем…" else "Подключиться", connect, Modifier.fillMaxWidth(), enabled = !busy && url.isNotBlank())
    }
}

@Composable
private fun OptionCard(title: String, text: String) = Column(
    Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.bgSurface).border(1.dp, KColors.borderDefault, KShapes.lg).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) { T(title, KType.smallStrong); T(text, KType.small, KColors.textSecondary) }

@Composable
fun LoginScreen(state: AppState) {
    var login by remember { mutableStateOf(Prefs.lastLogin) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val submit: () -> Unit = {
        busy = true; error = null
        scope.launch {
            state.act({ error = it }) {
                val s = state.api.login(LoginRequest(login.trim(), password))
                Prefs.lastLogin = login.trim()
                state.signedIn(s)
            }
            busy = false
        }
    }
    AuthFrame("Вход", "Для кладовщика и администратора. Сотрудники входят на терминале склада по PIN-коду или бейджу.") {
        TextInput("Логин", login, { login = it }, onSubmit = submit)
        TextInput("Пароль", password, { password = it }, password = true, onSubmit = submit)
        error?.let { ErrorBanner(it) }
        KButton(if (busy) "Входим…" else "Войти", submit, Modifier.fillMaxWidth(), enabled = !busy && login.isNotBlank() && password.isNotEmpty())
        Divider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Новая организация?", KType.small, KColors.textSecondary)
            T("Зарегистрировать", KType.smallStrong, KColors.textLink, Modifier.clickable { state.screen = Screen.Register }.hand())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Сервер: ${state.api.baseUrl}", KType.small, KColors.textSecondary)
            T("Изменить", KType.smallStrong, KColors.textLink, Modifier.clickable { state.screen = Screen.Connect }.hand())
        }
    }
}

@Composable
fun RegisterScreen(state: AppState) {
    var org by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf(Plan.START) }
    var name by remember { mutableStateOf("") }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val submit: () -> Unit = {
        busy = true; error = null
        scope.launch {
            state.act({ error = it }) {
                val s = state.api.register(RegisterRequest(org.trim(), plan, name.trim(), login.trim(), password))
                Prefs.lastLogin = login.trim()
                state.signedIn(s)
                state.notify("Организация создана. Добавьте места хранения и сотрудников в «Настройках» и «Сотрудниках».")
            }
            busy = false
        }
    }
    AuthFrame("Регистрация организации", "Создадим учётную запись организации и администратора. Склад и типовые категории добавятся сами.") {
        TextInput("Название организации", org, { org = it }, placeholder = "ООО «Ромашка»")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Тариф", KType.smallStrong)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Plan.entries.forEach { p ->
                    val sel = p == plan
                    Box(
                        Modifier.clip(KShapes.full).background(if (sel) KColors.bgInverse else KColors.bgSurface)
                            .border(1.dp, if (sel) KColors.bgInverse else KColors.borderDefault, KShapes.full)
                            .clickable { plan = p }.hand().padding(horizontal = 16.dp, vertical = 10.dp),
                    ) { T(p.title, KType.button, if (sel) KColors.textOnInverse else KColors.textPrimary) }
                }
            }
            T("В учебной версии тариф только запоминается — оплата не проводится.", KType.caption, KColors.textSecondary)
        }
        TextInput("Ваше имя", name, { name = it }, placeholder = "Фамилия Имя Отчество")
        TextInput("Логин", login, { login = it }, hint = "Латиницей, не короче 3 символов")
        TextInput("Пароль", password, { password = it }, password = true, hint = "Не короче 6 символов", onSubmit = submit)
        error?.let { ErrorBanner(it) }
        KButton(if (busy) "Создаём…" else "Создать организацию", submit, Modifier.fillMaxWidth(), enabled = !busy)
        KButton("Назад ко входу", { state.screen = Screen.Login }, Modifier.fillMaxWidth(), style = BtnStyle.Ghost)
    }
}
