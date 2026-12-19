package ru.kapterka.android

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import ru.kapterka.android.ui.SheetHost
import ru.kapterka.client.Api
import ru.kapterka.client.ApiFailure
import ru.kapterka.shared.*

/** Экраны поверх вкладок (открываются кнопкой и закрываются «Назад»). */
sealed interface Route {
    data object StaffLogin : Route
    data object Connect : Route
    // Сотрудник
    data class Scan(val mode: ScanMode) : Route
    data object Take : Route
    data class Return(val preselect: Long? = null) : Route
    data class Done(val title: String, val details: String, val lines: List<Pair<String, String>>) : Route
    data class ConsumableTakeRoute(val itemId: Long) : Route
    // Кладовщик и администратор
    data class Asset(val id: Long) : Route
    data object AddAsset : Route
    data class InventoryRun(val id: Long) : Route
    data object Inventories : Route
    data object Repairs : Route
    data object Consumables : Route
    data object Moves : Route
    data object Employees : Route
    data object Reports : Route
    data object Acceptance : Route
}

enum class ScanMode { Take, Return, Consumable, Asset, Inventory, Invite }

enum class Mode { Welcome, Employee, Staff }

class AppState(context: Context) {
    private val prefs = context.getSharedPreferences("kapterka", Context.MODE_PRIVATE)
    val api = Api(prefs.getString("server", "") ?: "")
    val sheet = SheetHost()

    var mode by mutableStateOf(Mode.Welcome)
    var tab by mutableStateOf("home")
    val stack = mutableStateListOf<Route>()
    var toast by mutableStateOf<String?>(null)
    var refresh by mutableIntStateOf(0)

    // Сотрудник: токен телефона и корзина «взять»
    var empToken by mutableStateOf(prefs.getString("empToken", null))
    var employee by mutableStateOf<UserDto?>(null)
    val cart = mutableStateListOf<AssetDto>()
    var inventoryId by mutableStateOf<Long?>(null)

    // Персонал
    var session by mutableStateOf<Session?>(null)
    val isAdmin get() = session?.user?.role == Role.ADMIN

    init {
        val staffToken = prefs.getString("staffToken", null)
        when {
            empToken != null -> { mode = Mode.Employee; tab = "mine" }
            staffToken != null -> { api.token = staffToken; mode = Mode.Staff; tab = "home" }
        }
    }

    val top: Route? get() = stack.lastOrNull()
    fun push(r: Route) { stack.add(r) }
    fun pop(): Boolean { if (stack.isEmpty()) return false; stack.removeAt(stack.lastIndex); return true }
    fun resetTo(t: String) { stack.clear(); tab = t }
    fun notify(msg: String) { toast = msg }
    fun changed() { refresh++ }

    var serverUrl: String
        get() = api.baseUrl
        set(v) { api.baseUrl = v.trim().trimEnd('/'); prefs.edit().putString("server", api.baseUrl).apply() }

    fun employeeSignedIn(s: EmployeeSession) {
        empToken = s.token; employee = s.employee
        prefs.edit().putString("empToken", s.token).remove("staffToken").apply()
        stack.clear(); mode = Mode.Employee; tab = "mine"
    }

    fun staffSignedIn(s: Session) {
        session = s; api.token = s.token
        prefs.edit().putString("staffToken", s.token).remove("empToken").apply()
        stack.clear(); mode = Mode.Staff; tab = "home"
    }

    fun logout() {
        prefs.edit().remove("staffToken").remove("empToken").apply()
        api.token = null; empToken = null; session = null; employee = null; cart.clear(); stack.clear()
        mode = Mode.Welcome
    }
}

/** Данные экрана с сервера: data / error / loading и reload(). */
class Loader<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var version by mutableIntStateOf(0)
    fun reload() { version++ }
}

@Composable
fun <T> load(vararg keys: Any?, block: suspend () -> T): Loader<T> {
    val l = remember(*keys) { Loader<T>() }
    LaunchedEffect(l, l.version) {
        l.loading = true
        try { l.data = block(); l.error = null }
        catch (e: CancellationException) { throw e }
        catch (e: ApiFailure) { l.error = e.message }
        catch (e: Exception) { l.error = e.message ?: "Неизвестная ошибка" }
        l.loading = false
    }
    return l
}

suspend fun AppState.act(onError: (String) -> Unit = { notify(it) }, block: suspend () -> Unit) {
    try { block() }
    catch (e: CancellationException) { throw e }
    catch (e: ApiFailure) { if (e.unauthorized) { logout(); notify("Сессия истекла — войдите заново") } else onError(e.message ?: "Ошибка") }
    catch (e: Exception) { onError(e.message ?: "Ошибка") }
}
