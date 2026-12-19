package ru.kapterka.android.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.kapterka.android.*
import ru.kapterka.android.ui.*
import ru.kapterka.shared.Invite
import ru.kapterka.shared.LoginRequest

/** М1 · Вход: сотрудник подключает телефон по QR, персонал — логином. */
@Composable
fun WelcomeScreen(state: AppState) {
    Column(Modifier.fillMaxSize().background(KColors.bgBrand).statusBarsPadding().navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Logo(onYellow = true)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Всё хозяйство под присмотром", KType.display)
            T("Инструмент, техника и спецодежда — где каждая единица и у кого она.", KType.body)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            KButton("Я сотрудник — подключить телефон", { state.push(Route.Connect) }, Modifier.fillMaxWidth(), style = BtnStyle.Dark, icon = KIcons.scan)
            KButton("Я кладовщик или администратор", { state.push(Route.StaffLogin) }, Modifier.fillMaxWidth(), style = BtnStyle.Secondary)
        }
    }
}

@Composable
fun StaffLoginScreen(state: AppState) {
    var server by remember { mutableStateOf(state.serverUrl.ifBlank { "http://10.0.2.2:8080" }) }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val submit = {
        busy = true; error = null
        scope.launch {
            state.serverUrl = server
            state.act({ error = it }) { state.staffSignedIn(state.api.login(LoginRequest(login.trim(), password))) }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().background(KColors.bgApp).statusBarsPadding().imePadding().verticalScroll(rememberScrollState())) {
        TopBar("Вход", onBack = { state.pop() })
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            T("Для кладовщика и администратора. Сотрудники подключают телефон по QR-коду от кладовщика.", KType.small, KColors.textSecondary)
            TextInput("Адрес сервера", server, { server = it }, placeholder = "https://cloud.kapterka.ru")
            TextInput("Логин", login, { login = it })
            TextInput("Пароль", password, { password = it }, password = true, onDone = { submit() })
            error?.let { ErrorBanner(it) }
            KButton(if (busy) "Входим…" else "Войти", { submit() }, Modifier.fillMaxWidth(), enabled = !busy && login.isNotBlank() && password.isNotEmpty())
        }
    }
}

/** Подключение телефона сотрудника: скан QR-приглашения (или ввод кода вручную). */
@Composable
fun ConnectScreen(state: AppState) {
    var error by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    var server by remember { mutableStateOf(state.serverUrl.ifBlank { "http://10.0.2.2:8080" }) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun connect(srv: String, c: String) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            state.serverUrl = srv
            state.act({ error = it }) { state.employeeSignedIn(state.api.deviceLogin(c)) }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().background(KColors.bgInverse)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CameraScanner(Modifier.fillMaxSize()) { text ->
                val p = Invite.parse(text)
                if (p != null) connect(p.first, p.second) else error = "Это не QR-приглашение. Попросите кладовщика открыть «Подключить телефон»."
            }
            Row(Modifier.statusBarsPadding().padding(8.dp)) {
                Box(Modifier.size(48.dp).clickable { state.pop() }, contentAlignment = androidx.compose.ui.Alignment.Center) { Ico(KIcons.close, 28.dp, KColors.iconOnInverse) }
            }
        }
        Column(Modifier.fillMaxWidth().background(KColors.bgSurface).navigationBarsPadding().imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T(if (busy) "Подключаем…" else "Отсканируйте QR-код приглашения", KType.subtitle)
            T("Его показывает кладовщик: «Сотрудники» → ваша карточка → «Подключить телефон». Код действует 24 часа.", KType.small, KColors.textSecondary)
            error?.let { ErrorBanner(it) }
            if (manual) {
                TextInput("Адрес сервера", server, { server = it })
                TextInput("Код приглашения", code, { code = it.uppercase() }, placeholder = "ABCD234567", onDone = { connect(server, code) })
                KButton("Подключить", { connect(server, code) }, Modifier.fillMaxWidth(), enabled = code.length >= 8 && !busy)
            } else KButton("Ввести код вручную", { manual = true }, Modifier.fillMaxWidth(), style = BtnStyle.Secondary)
        }
    }
}
