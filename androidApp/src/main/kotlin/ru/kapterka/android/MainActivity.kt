package ru.kapterka.android

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.kapterka.android.screens.*
import ru.kapterka.android.ui.*
import ru.kapterka.shared.LoginRequest

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state = AppState(applicationContext)
        setContent { App(state) }
        debugLogin(intent)
        addOnNewIntentListener { debugLogin(it) }
    }

    /**
     * Только в отладочной сборке: вход по параметрам запуска — нужен, чтобы снимать экраны в эмуляторе без ручного ввода.
     * adb shell am start -n ru.kapterka.android/.MainActivity --es server http://10.0.2.2:8080 --es login … --es password …
     * (или --es invite КОД для телефона сотрудника; --es tab catalog — открыть вкладку; --es logout 1 — выйти).
     */
    private fun debugLogin(i: Intent) {
        if (!BuildConfig.DEBUG) return
        val server = i.getStringExtra("server")
        Log.i("Kapterka", "debug start: server=$server login=${i.getStringExtra("login")} invite=${i.getStringExtra("invite") != null}")
        if (i.getStringExtra("logout") != null) state.logout()
        val log = { m: String -> Log.w("Kapterka", m); state.notify(m) }
        lifecycleScope.launch {
            if (server != null) state.serverUrl = server
            i.getStringExtra("login")?.let { l -> state.act(log) { state.staffSignedIn(state.api.login(LoginRequest(l, i.getStringExtra("password") ?: ""))) } }
            i.getStringExtra("invite")?.let { c -> state.act(log) { state.employeeSignedIn(state.api.deviceLogin(c)) } }
            i.getStringExtra("tab")?.let { state.resetTo(it) }
        }
    }
}

@Composable
fun App(state: AppState) {
    // После перезапуска приложения восстанавливаем профиль по сохранённому токену.
    LaunchedEffect(state.mode) {
        when (state.mode) {
            Mode.Staff -> if (state.session == null) state.act { state.session = state.api.me() }
            Mode.Employee -> if (state.employee == null) state.act { state.employee = state.api.employeeMe(state.empToken!!).employee }
            Mode.Welcome -> {}
        }
    }
    BackHandler(enabled = state.sheet.content != null || state.stack.isNotEmpty()) {
        if (state.sheet.content != null) state.sheet.hide() else state.pop()
    }
    Box(Modifier.fillMaxSize().background(KColors.bgApp)) {
        val top = state.top
        when {
            top != null -> RouteScreen(state, top)
            state.mode == Mode.Welcome -> WelcomeScreen(state)
            else -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { TabScreen(state) }
                BottomTabs(tabs(state), state.tab) { key ->
                    if (key == "scan") state.push(Route.Scan(if (state.mode == Mode.Employee) ScanMode.Take else ScanMode.Asset))
                    else state.tab = key
                }
            }
        }
        SheetLayer(state.sheet)
        Toast(state)
    }
}

private fun tabs(state: AppState): List<Tab> = if (state.mode == Mode.Employee) listOf(
    Tab("mine", "Моё", KIcons.home),
    Tab("scan", "Скан", KIcons.scan),
    Tab("consumables", "Расходники", KIcons.layers),
    Tab("profile", "Профиль", KIcons.user),
) else listOf(
    Tab("home", "Главная", KIcons.home),
    Tab("catalog", "Каталог", KIcons.catalog),
    Tab("scan", "Скан", KIcons.scan),
    if (state.isAdmin) Tab("approve", "Утвердить", KIcons.check) else Tab("accept", "Приёмка", KIcons.inbox),
    Tab("more", "Ещё", KIcons.more),
)

@Composable
private fun TabScreen(state: AppState) {
    if (state.mode == Mode.Employee) when (state.tab) {
        "consumables" -> EmpConsumablesScreen(state)
        "profile" -> ProfileScreen(state)
        else -> MineScreen(state)
    } else when (state.tab) {
        "catalog" -> CatalogScreen(state)
        "accept" -> AcceptanceScreen(state)
        "approve" -> ApproveScreen(state)
        "more" -> MoreScreen(state)
        else -> HomeScreen(state)
    }
}

@Composable
private fun RouteScreen(state: AppState, r: Route) = when (r) {
    Route.StaffLogin -> StaffLoginScreen(state)
    Route.Connect -> ConnectScreen(state)
    is Route.Scan -> ScanScreen(state, r.mode)
    Route.Take -> TakeScreen(state)
    is Route.Return -> ReturnScreen(state, r.preselect)
    is Route.Done -> DoneScreen(state, r)
    is Route.ConsumableTakeRoute -> ConsumableTakeScreen(state, r.itemId)
    is Route.Asset -> key(r.id) { AssetScreen(state, r.id) }
    Route.AddAsset -> AddAssetScreen(state)
    is Route.InventoryRun -> InventoryRunScreen(state, r.id)
    Route.Inventories -> InventoriesScreen(state)
    Route.Repairs -> RepairsScreen(state)
    Route.Consumables -> StaffConsumablesScreen(state)
    Route.Moves -> MovesScreen(state)
    Route.Employees -> EmployeesScreen(state)
    Route.Reports -> ReportsScreen(state)
    Route.Acceptance -> AcceptanceScreen(state, withBack = true)
}

/** Короткое сообщение внизу экрана, исчезает через 3 секунды. */
@Composable
private fun BoxScope.Toast(state: AppState) {
    val msg = state.toast
    LaunchedEffect(msg) { if (msg != null) { delay(3000); state.toast = null } }
    AnimatedVisibility(msg != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 96.dp), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.clip(KShapes.lg).background(KColors.bgInverse).padding(horizontal = 16.dp, vertical = 12.dp)) {
            T(msg ?: "", KType.small, KColors.textOnInverse)
        }
    }
}
