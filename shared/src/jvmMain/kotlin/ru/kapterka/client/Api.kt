package ru.kapterka.client

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import ru.kapterka.shared.*
import kotlin.coroutines.cancellation.CancellationException

/** Ошибка, которую можно показать пользователю как есть. */
class ApiFailure(message: String, val unauthorized: Boolean = false) : Exception(message)

/**
 * Клиент API сервера «Каптёрки» — один для ПК-приложения и Android.
 * Для облака и сервера организации меняется только адрес.
 */
class Api(baseUrl: String) {
    var baseUrl: String = baseUrl.trimEnd('/')
    var token: String? = null

    val http = HttpClient(OkHttp) {
        expectSuccess = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
        install(HttpTimeout) { requestTimeoutMillis = 20_000; connectTimeoutMillis = 6_000 }
    }

    suspend inline fun <reified T> call(block: () -> HttpResponse): T {
        val r = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiFailure("Нет связи с сервером $baseUrl. Проверьте адрес и интернет.")
        }
        if (!r.status.isSuccess()) {
            val msg = runCatching { r.body<ApiError>().message }.getOrNull() ?: "Сервер ответил ошибкой ${r.status.value}"
            throw ApiFailure(msg, r.status == HttpStatusCode.Unauthorized)
        }
        return r.body()
    }

    suspend inline fun <reified T> get(path: String, tok: String? = token, vararg params: Pair<String, Any?>): T = call {
        http.get(baseUrl + path) {
            tok?.let { bearerAuth(it) }
            params.forEach { (k, v) -> if (v != null) parameter(k, v) }
        }
    }

    suspend inline fun <reified T> post(path: String, body: Any, tok: String? = token): T = call {
        http.post(baseUrl + path) {
            contentType(ContentType.Application.Json)
            setBody(body)
            tok?.let { bearerAuth(it) }
        }
    }

    // --- Вход ---
    suspend fun health(): HealthDto = get("/api/health", null)
    suspend fun login(r: LoginRequest): Session = post("/api/auth/login", r, null)
    suspend fun register(r: RegisterRequest): Session = post("/api/auth/register", r, null)
    suspend fun deviceLogin(code: String): EmployeeSession = post("/api/auth/device", DeviceLoginRequest(code), null)
    suspend fun me(): Session = get("/api/me")

    // --- Рабочее место ---
    suspend fun dashboard(): DashboardDto = get("/api/dashboard")
    suspend fun locations(): List<LocationDto> = get("/api/locations")
    suspend fun addLocation(i: LocationInput): LocationDto = post("/api/locations", i)
    suspend fun categories(): List<CategoryDto> = get("/api/categories")
    suspend fun addCategory(i: CategoryInput): CategoryDto = post("/api/categories", i)
    suspend fun employees(): List<EmployeeDto> = get("/api/employees")
    suspend fun addEmployee(i: EmployeeInput): EmployeeDto = post("/api/employees", i)
    suspend fun invite(employeeId: Long, serverUrl: String): InviteDto = post("/api/employees/$employeeId/invite", InviteRequest(serverUrl))

    suspend fun assets(q: String? = null, status: AssetStatus? = null, categoryId: Long? = null, locationId: Long? = null): List<AssetDto> =
        get("/api/assets", token, "q" to q?.ifBlank { null }, "status" to status?.name, "categoryId" to categoryId, "locationId" to locationId)
    suspend fun asset(id: Long): AssetDto = get("/api/assets/$id")
    suspend fun history(id: Long): List<EventDto> = get("/api/assets/$id/history")
    suspend fun addAssets(i: AssetInput): List<AssetDto> = post("/api/assets", i)
    suspend fun move(r: MoveRequest): OperationResult = post("/api/assets/move", r)

    suspend fun pending(): List<PendingReturnDto> = get("/api/acceptance")
    suspend fun accept(r: AcceptRequest): OperationResult = post("/api/acceptance", r)

    suspend fun moves(): List<EventDto> = get("/api/moves")
    suspend fun repairs(): RepairsDto = get("/api/repairs")
    suspend fun startRepair(r: RepairStart): RepairDto = post("/api/repairs/start", r)
    suspend fun finishRepair(r: RepairFinish): OperationResult = post("/api/repairs/finish", r)
    suspend fun writeOffs(pending: Boolean): List<WriteOffDto> = get("/api/writeoffs", token, "pending" to pending)
    suspend fun writeOffsAll(): List<WriteOffDto> = get("/api/writeoffs", token)
    suspend fun requestWriteOff(r: WriteOffRequest): OperationResult = post("/api/writeoffs", r)
    suspend fun decideWriteOff(d: WriteOffDecision): OperationResult = post("/api/writeoffs/decide", d)
    suspend fun consumables(): List<ConsumableDto> = get("/api/consumables")
    suspend fun addConsumable(i: ConsumableInput): ConsumableDto = post("/api/consumables", i)
    suspend fun stockIn(s: StockIn): ConsumableDto = post("/api/consumables/stock-in", s)
    suspend fun consumableMoves(itemId: Long? = null): List<ConsumableMoveDto> = get("/api/consumables/moves", token, "itemId" to itemId)

    suspend fun planInfo(): PlanInfo = get("/api/plan")
    suspend fun changePlan(p: Plan): PlanInfo = post("/api/plan", PlanChange(p))
    suspend fun inventories(): List<InventoryDto> = get("/api/inventories")
    suspend fun inventory(id: Long): InventoryDto = get("/api/inventories/$id")
    suspend fun startInventory(locationId: Long?): InventoryDto = post("/api/inventories", InventoryStart(locationId))
    suspend fun inventoryScan(id: Long, code: String): InventoryScanResult = post("/api/inventories/scan", InventoryScan(id, code))
    suspend fun inventoryResolve(r: InventoryResolve): InventoryDto = post("/api/inventories/resolve", r)
    suspend fun finishInventory(id: Long): InventoryDto = post("/api/inventories/$id/finish", emptyMap<String, String>())
    suspend fun ppe(): List<PpeDto> = get("/api/ppe")
    suspend fun issuePpe(i: PpeIssue): EmployeeCardDto = post("/api/ppe", i)
    suspend fun employeeCard(id: Long): EmployeeCardDto = get("/api/employees/$id")
    suspend fun report(from: String, to: String): ReportDto = get("/api/reports", token, "from" to from, "to" to to)
    suspend fun attachments(assetId: Long): List<AttachmentDto> = get("/api/assets/$assetId/attachments")
    suspend fun upload(assetId: Long, kind: String, name: String, mime: String, bytes: ByteArray): AttachmentDto {
        if (bytes.size > 10 * 1024 * 1024) throw ApiFailure("Файл больше 10 МБ — уменьшите его или сохраните в другом формате")
        return post("/api/assets/$assetId/attachments", AttachmentUpload(kind, name, mime, java.util.Base64.getEncoder().encodeToString(bytes)))
    }
    suspend fun download(id: Long): ByteArray = call { http.get("$baseUrl/api/attachments/$id") { token?.let { bearerAuth(it) } } }

    // --- Сотрудник: терминал или свой телефон (emp-токен) ---
    suspend fun identify(code: String): EmployeeSession = post("/api/terminal/identify", IdentifyRequest(code))
    suspend fun employeeMe(emp: String): EmployeeSession = get("/api/terminal/me", emp)
    suspend fun empLocations(emp: String): List<LocationDto> = get("/api/terminal/locations", emp)
    suspend fun empConsumables(emp: String): List<ConsumableDto> = get("/api/terminal/consumables", emp)
    suspend fun lookup(emp: String, code: String, purpose: String): ScanResult = post("/api/terminal/lookup", LookupRequest(code, purpose), emp)
    suspend fun mine(emp: String): List<AssetDto> = get("/api/terminal/mine", emp)
    suspend fun take(emp: String, r: TakeRequest): OperationResult = post("/api/terminal/take", r, emp)
    suspend fun giveBack(emp: String, r: ReturnRequest): OperationResult = post("/api/terminal/return", r, emp)
    suspend fun consumableLookup(emp: String, code: String): ConsumableScan = post("/api/terminal/consumable-lookup", LookupRequest(code), emp)
    suspend fun consumableTake(emp: String, t: ConsumableTake): ConsumableDto = post("/api/terminal/consumable-take", t, emp)
}
