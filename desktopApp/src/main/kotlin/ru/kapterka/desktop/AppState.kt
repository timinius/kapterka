package ru.kapterka.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import ru.kapterka.desktop.data.Api
import ru.kapterka.desktop.data.ApiFailure
import ru.kapterka.desktop.data.Prefs
import ru.kapterka.desktop.ui.KIcons
import ru.kapterka.shared.AssetStatus
import ru.kapterka.shared.EmployeeSession
import ru.kapterka.shared.OperationResult
import ru.kapterka.shared.Role
import ru.kapterka.shared.Session

enum class Screen { Connect, Login, Register, Work, Terminal }

/** Разделы бокового меню. queue — в какой очереди разработки появится раздел (1 — уже работает). */
enum class Section(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val queue: Int, val adminOnly: Boolean = false) {
    HOME("Главная", KIcons.home, 1),
    CATALOG("Каталог", KIcons.catalog, 1),
    ACCEPTANCE("Приёмка", KIcons.inbox, 1),
    MOVES("Перемещения", KIcons.move, 1),
    REPAIR("Ремонт и ТО", KIcons.wrench, 1),
    INVENTORY("Инвентаризация", KIcons.inventory, 1),
    CONSUMABLES("Расходники", KIcons.layers, 1),
    EMPLOYEES("Сотрудники", KIcons.users, 1),
    REPORTS("Отчёты", KIcons.chart, 1),
    SETTINGS("Настройки", KIcons.settings, 1),
}

sealed interface TermStep {
    data object Login : TermStep
    data object Menu : TermStep
    data object Take : TermStep
    data object Return : TermStep
    data class Consumables(val preselectedId: Long? = null) : TermStep
    /** Итог операции: заголовок, пояснение и строки «название — номер/количество». */
    data class Done(val title: String, val details: String, val lines: List<DoneLine>) : TermStep
}

data class DoneLine(val name: String, val right: String, val status: AssetStatus? = null)

fun OperationResult.doneLines() = assets.map { DoneLine(it.name, it.inv, it.status) }

/** Всё состояние приложения в одном месте: экран, вход, выбранный раздел, режим терминала. */
class AppState {
    val api = Api(Prefs.serverUrl)
    var screen by mutableStateOf(if (Prefs.serverUrl.isBlank()) Screen.Connect else Screen.Login)
    var session by mutableStateOf<Session?>(null)
    var section by mutableStateOf(Section.HOME)
    var assetId by mutableStateOf<Long?>(null)
    var catalogQuery by mutableStateOf("")
    var toast by mutableStateOf<String?>(null)
    var refresh by mutableIntStateOf(0)

    // Терминал
    var term by mutableStateOf<TermStep>(TermStep.Login)
    var emp by mutableStateOf<EmployeeSession?>(null)
    var lastActivity by mutableLongStateOf(System.currentTimeMillis())

    /** Сканы с USB-сканера (код + Enter, набранные быстрее человека). */
    val scans = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val buffer = StringBuilder()
    private var lastKeyAt = 0L
    private var firstKeyAt = 0L

    val isAdmin get() = session?.user?.role == Role.ADMIN

    var employeeId by mutableStateOf<Long?>(null)
    /** Открыто окно «Подключить телефон» на карточке сотрудника. */
    var phoneInvite by mutableStateOf(false)
    /** Пока идёт сверка, сканы отмечают найденное, а не открывают карточку. */
    var inventoryScanner: ((String) -> Unit)? = null

    fun open(s: Section) { section = s; assetId = null; employeeId = null }
    fun openAsset(id: Long) { section = Section.CATALOG; assetId = id; employeeId = null }
    fun openEmployee(id: Long) { section = Section.EMPLOYEES; assetId = null; employeeId = id; phoneInvite = false }
    fun notify(msg: String) { toast = msg }
    fun touch() { lastActivity = System.currentTimeMillis() }
    fun changed() { refresh++ }

    fun signedIn(s: Session) {
        session = s
        api.token = s.token
        section = Section.HOME
        assetId = null
        screen = Screen.Work
    }

    fun logout() {
        session = null; api.token = null; emp = null; term = TermStep.Login
        screen = Screen.Login
    }

    fun startTerminal() { emp = null; term = TermStep.Login; screen = Screen.Terminal }
    fun endEmployee() { emp = null; term = TermStep.Login }

    /** Возвращает true, если клавиша была частью скана и её нужно «проглотить». */
    fun onKey(e: KeyEvent): Boolean {
        touch()
        if (e.type != KeyEventType.KeyDown) return false
        val now = System.currentTimeMillis()
        if (e.key == Key.Enter || e.key == Key.NumPadEnter) {
            val code = buffer.toString()
            val fast = code.length >= 4 && (lastKeyAt - firstKeyAt) <= code.length * 35L && now - lastKeyAt < 100
            buffer.clear()
            if (fast) { scans.tryEmit(code); return true }
            return false
        }
        val ch = e.utf16CodePoint.toChar()
        if (ch.isDigit()) {
            if (now - lastKeyAt > 100) { buffer.clear(); firstKeyAt = now }
            buffer.append(ch)
            lastKeyAt = now
        } else if (e.key != Key.ShiftLeft && e.key != Key.ShiftRight) buffer.clear()
        return false
    }
}

/** Загрузка данных с сервера для экрана: data / error / loading и reload(). */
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

/** Выполнить действие с сервером и показать понятную ошибку, если не вышло. */
suspend fun AppState.act(onError: (String) -> Unit = { notify(it) }, block: suspend () -> Unit) {
    try { block() }
    catch (e: CancellationException) { throw e }
    catch (e: ApiFailure) { if (e.unauthorized && screen == Screen.Work) logout(); onError(e.message ?: "Ошибка") }
    catch (e: Exception) { onError(e.message ?: "Ошибка") }
}
