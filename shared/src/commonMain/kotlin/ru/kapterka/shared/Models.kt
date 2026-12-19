package ru.kapterka.shared

import kotlinx.serialization.Serializable

const val APP_NAME = "Каптёрка"
const val API_VERSION = 1

// ---------- Справочные перечисления ----------

@Serializable
enum class Role(val title: String) {
    ADMIN("Администратор"),
    STOREKEEPER("Кладовщик"),
    EMPLOYEE("Сотрудник"),
}

@Serializable
enum class AssetKind(val title: String) {
    TOOL("Инструмент и оборудование"),
    VEHICLE("Транспорт и техника"),
    CONSUMABLE("Расходники"),
    PPE("Спецодежда и СИЗ"),
}

/** Основной статус единицы. У единицы всегда ровно один статус. */
@Serializable
enum class AssetStatus(val title: String) {
    AVAILABLE("В наличии"),
    ISSUED("Выдано"),
    CHECK("На приёмке"),
    REPAIR("В ремонте"),
    WRITTEN_OFF("Списано"),
}

@Serializable
enum class Condition(val title: String) {
    OK("Исправен"),
    ISSUES("Есть замечания"),
}

@Serializable
enum class EventType {
    CREATED, ISSUED, RETURNED, ACCEPTED, TO_REPAIR, MOVED, EDITED,
    REPAIRED, WRITE_OFF_REQUESTED, WRITTEN_OFF, WRITE_OFF_REJECTED,
    INVENTORY_FOUND, INVENTORY_MISSING, FILE_ADDED,
}

@Serializable
enum class WriteOffReason(val title: String) {
    WEAR("Износ"),
    BREAKDOWN("Поломка"),
    LOSS("Утеря"),
    SALE("Продажа"),
}

@Serializable
enum class Decision { PENDING, APPROVED, REJECTED }

@Serializable
enum class Plan(val title: String) {
    START("Старт"),
    BUSINESS("Бизнес"),
    ON_PREMISE("Собственный сервер"),
}

// ---------- Вход и организация ----------

@Serializable
data class HealthDto(val name: String, val apiVersion: Int, val orgCount: Int)

@Serializable
data class RegisterRequest(
    val orgName: String,
    val plan: Plan,
    val adminName: String,
    val login: String,
    val password: String,
)

@Serializable
data class LoginRequest(val login: String, val password: String)

@Serializable
data class OrgDto(val id: Long, val name: String, val plan: Plan)

@Serializable
data class UserDto(
    val id: Long,
    val name: String,
    val role: Role,
    val position: String = "",
) {
    val initials: String
        get() = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
}

@Serializable
data class Session(val token: String, val user: UserDto, val org: OrgDto)

// ---------- Справочники ----------

@Serializable
data class LocationDto(val id: Long, val name: String, val kind: String)

@Serializable
data class LocationInput(val name: String, val kind: String)

@Serializable
data class CategoryDto(val id: Long, val name: String, val kind: AssetKind, val fields: List<String> = emptyList())

@Serializable
data class CategoryInput(val name: String, val kind: AssetKind, val fields: List<String> = emptyList())

@Serializable
data class EmployeeDto(
    val id: Long,
    val name: String,
    val role: Role,
    val position: String,
    val login: String?,
    val badgeCode: String,
    val hasPin: Boolean,
    val issuedCount: Int,
    val issuedCost: Long,
)

@Serializable
data class EmployeeInput(
    val name: String,
    val role: Role,
    val position: String = "",
    val login: String? = null,
    val password: String? = null,
    val pin: String? = null,
)

// ---------- Единицы учёта ----------

@Serializable
data class AssetDto(
    val id: Long,
    val inv: String,
    val code: String,
    val name: String,
    val model: String,
    val serial: String,
    val categoryId: Long,
    val categoryName: String,
    val kind: AssetKind,
    val status: AssetStatus,
    val locationId: Long,
    val locationName: String,
    val holderId: Long? = null,
    val holderName: String? = null,
    val cost: Long,
    val purchaseDate: String? = null,
    val warrantyUntil: String? = null,
    val nextServiceDate: String? = null,
    val issuedAt: Long? = null,
    val dueAt: Long? = null,
    val overdue: Boolean = false,
    val serviceSoon: Boolean = false,
    val extra: Map<String, String> = emptyMap(),
    val note: String = "",
    /** Причина текущего ремонта, если единица в ремонте. */
    val repairReason: String? = null,
    /** Есть заявка на списание, ждущая решения администратора. */
    val writeOffPending: Boolean = false,
    /** Последнее загруженное фото единицы. */
    val photoId: Long? = null,
)

@Serializable
data class AssetInput(
    val name: String,
    val model: String = "",
    val serial: String = "",
    val categoryId: Long,
    val locationId: Long,
    val cost: Long = 0,
    val purchaseDate: String? = null,
    val warrantyUntil: String? = null,
    val nextServiceDate: String? = null,
    val extra: Map<String, String> = emptyMap(),
    val note: String = "",
    val count: Int = 1,
)

@Serializable
data class EventDto(
    val id: Long,
    val assetId: Long,
    val assetName: String,
    val inv: String,
    val type: EventType,
    val actorName: String,
    val text: String,
    val at: Long,
)

// ---------- Главная ----------

@Serializable
data class AttentionDto(val kind: String, val title: String, val subtitle: String, val assetId: Long? = null)

@Serializable
data class DashboardDto(
    val total: Int,
    val totalCost: Long,
    val issued: Int,
    val issuedPeople: Int,
    val repair: Int,
    val overdue: Int,
    val overdueCost: Long,
    val pendingReturns: Int,
    val attention: List<AttentionDto>,
    val events: List<EventDto>,
    val lowStock: Int = 0,
    val writeOffsPending: Int = 0,
)

// ---------- Ремонт и ТО ----------

@Serializable
data class RepairDto(
    val id: Long,
    val asset: AssetDto,
    val reason: String,
    val contractor: String,
    val startedAt: Long,
    val startedBy: String,
    val expectedDate: String? = null,
    val finishedAt: Long? = null,
    val work: String = "",
    val cost: Long = 0,
    val planned: Boolean = false,
)

@Serializable
data class RepairStart(
    val assetId: Long,
    val reason: String,
    val contractor: String = "",
    val expectedDate: String? = null,
    val planned: Boolean = false,
)

@Serializable
data class RepairFinish(
    val repairId: Long,
    val work: String,
    val cost: Long = 0,
    val nextServiceDate: String? = null,
    /** false — ремонт невозможен: единица уходит на списание. */
    val fixed: Boolean = true,
)

@Serializable
data class RepairsDto(
    val active: List<RepairDto>,
    val history: List<RepairDto>,
    val plan: List<AssetDto>,
    val costThisYear: Long,
)

// ---------- Списание ----------

@Serializable
data class WriteOffRequest(val assetId: Long, val reason: WriteOffReason, val comment: String = "")

@Serializable
data class WriteOffDto(
    val id: Long,
    val asset: AssetDto,
    val reason: WriteOffReason,
    val comment: String,
    val requestedBy: String,
    val requestedAt: Long,
    val decision: Decision,
    val decidedBy: String? = null,
    val decidedAt: Long? = null,
)

@Serializable
data class WriteOffDecision(val id: Long, val approve: Boolean, val comment: String = "")

// ---------- Расходники ----------

@Serializable
data class ConsumableDto(
    val id: Long,
    val code: String,
    val name: String,
    val unit: String,
    val locationId: Long,
    val locationName: String,
    val qty: Int,
    val minQty: Int,
    val price: Long,
) {
    val low: Boolean get() = qty <= minQty
}

@Serializable
data class ConsumableInput(
    val name: String,
    val unit: String = "шт",
    val locationId: Long,
    val qty: Int = 0,
    val minQty: Int = 0,
    val price: Long = 0,
)

@Serializable
data class StockIn(val itemId: Long, val qty: Int, val price: Long? = null, val note: String = "")

@Serializable
data class ConsumableMoveDto(
    val id: Long,
    val itemId: Long,
    val itemName: String,
    val unit: String,
    val delta: Int,
    val userName: String,
    val locationName: String? = null,
    val note: String = "",
    val at: Long,
)

@Serializable
data class ConsumableScan(val item: ConsumableDto? = null, val ok: Boolean, val problem: String? = null)

@Serializable
data class ConsumableTake(val itemId: Long, val qty: Int, val locationId: Long)

// ---------- Инвентаризация ----------

@Serializable
enum class InventoryResolution(val title: String) {
    MOVE_HERE("Переместить сюда"),
    KEEP("Оставить как есть"),
    LOSS("Списать как утерю"),
}

@Serializable
data class InventoryItemDto(
    val asset: AssetDto,
    /** Ожидалась в этом месте по учёту. false — найдена здесь, но числится в другом. */
    val expected: Boolean,
    val found: Boolean,
    val foundAt: Long? = null,
    val resolution: InventoryResolution? = null,
)

@Serializable
data class InventoryDto(
    val id: Long,
    val locationId: Long?,
    val locationName: String,
    val startedAt: Long,
    val startedBy: String,
    val finishedAt: Long? = null,
    val items: List<InventoryItemDto> = emptyList(),
) {
    val expectedCount get() = items.count { it.expected && it.asset.status != AssetStatus.ISSUED }
    val foundCount get() = items.count { it.expected && it.found }
    val missing get() = items.filter { it.expected && !it.found && it.asset.status != AssetStatus.ISSUED }
    val misplaced get() = items.filter { !it.expected }
    val withEmployees get() = items.filter { it.expected && it.asset.status == AssetStatus.ISSUED }
}

@Serializable
data class InventoryStart(val locationId: Long? = null)

@Serializable
data class InventoryScan(val inventoryId: Long, val code: String)

@Serializable
data class InventoryScanResult(val inventory: InventoryDto, val message: String, val ok: Boolean)

@Serializable
data class InventoryResolve(val inventoryId: Long, val assetId: Long, val resolution: InventoryResolution)

// ---------- Спецодежда и СИЗ ----------

@Serializable
data class PpeDto(
    val id: Long,
    val userId: Long,
    val userName: String,
    val name: String,
    val size: String,
    val issuedAt: Long,
    val wearMonths: Int,
    val dueDate: String,
    val cost: Long,
    val replacedAt: Long? = null,
    val dueSoon: Boolean = false,
    val overdue: Boolean = false,
)

@Serializable
data class PpeIssue(val userId: Long, val name: String, val size: String, val wearMonths: Int, val cost: Long = 0, val replacesId: Long? = null)

@Serializable
data class EmployeeCardDto(val employee: EmployeeDto, val assets: List<AssetDto>, val ppe: List<PpeDto>, val ppeHistory: List<PpeDto>)

// ---------- Отчёты ----------

@Serializable
data class ReportRow(val title: String, val count: Int, val sum: Long, val note: String = "")

@Serializable
data class ReportDto(
    val from: String,
    val to: String,
    val totalCount: Int,
    val totalCost: Long,
    val byLocation: List<ReportRow>,
    val byEmployee: List<ReportRow>,
    val overdue: List<AssetDto>,
    val losses: List<WriteOffDto>,
    val lossesCost: Long,
    val consumablesSpent: List<ReportRow>,
    val consumablesCost: Long,
    val repairs: List<RepairDto>,
    val repairsCost: Long,
)

// ---------- Файлы ----------

@Serializable
data class AttachmentDto(val id: Long, val assetId: Long, val kind: String, val name: String, val mime: String, val size: Long, val at: Long, val by: String)

@Serializable
data class AttachmentUpload(val kind: String, val name: String, val mime: String, val base64: String)

// ---------- Тарифы ----------

@Serializable
data class PlanInfo(val plan: Plan, val assetLimit: Int?, val employeeLimit: Int?, val assets: Int, val employees: Int)

@Serializable
data class PlanChange(val plan: Plan)

object PlanLimits {
    /** null — без ограничений. */
    fun assets(p: Plan): Int? = if (p == Plan.START) 100 else null
    fun employees(p: Plan): Int? = if (p == Plan.START) 10 else null
    fun price(p: Plan): String = when (p) {
        Plan.START -> "990 ₽ в месяц"
        Plan.BUSINESS -> "2 900 ₽ в месяц"
        Plan.ON_PREMISE -> "разовая лицензия"
    }
}

// ---------- Терминал ----------

@Serializable
data class IdentifyRequest(val code: String)

@Serializable
data class EmployeeSession(val token: String, val employee: UserDto, val mine: List<AssetDto>, val ppe: List<PpeDto> = emptyList())

@Serializable
data class LookupRequest(val code: String, val purpose: String = "take")

/** Ответ на скан: либо единица, которую можно взять/вернуть, либо понятное объяснение, почему нельзя. */
@Serializable
data class ScanResult(val asset: AssetDto? = null, val ok: Boolean, val problem: String? = null, val hint: String? = null)

@Serializable
data class TakeRequest(val assetIds: List<Long>, val locationId: Long, val dueAt: Long)

@Serializable
data class ReturnRequest(
    val assetIds: List<Long>,
    val condition: Condition,
    val comment: String = "",
    /** Фото замечания с телефона (JPEG, base64) — сохраняется в документы единицы. */
    val photoBase64: String? = null,
)

// ---------- Подключение телефона сотрудника ----------

@Serializable
data class InviteRequest(val serverUrl: String)

/** Одноразовое приглашение: QR содержит payload = «KPT1|адрес сервера|код». */
@Serializable
data class InviteDto(val code: String, val payload: String, val expiresAt: Long, val employeeName: String)

@Serializable
data class DeviceLoginRequest(val code: String)

object Invite {
    const val PREFIX = "KPT1"
    fun payload(serverUrl: String, code: String) = "$PREFIX|${serverUrl.trimEnd('/')}|$code"
    /** «KPT1|http://host:8080|CODE» → (адрес, код) или null. */
    fun parse(text: String): Pair<String, String>? {
        val p = text.trim().split('|')
        return if (p.size == 3 && p[0] == PREFIX && p[1].startsWith("http") && p[2].length >= 8) p[1] to p[2] else null
    }
}

@Serializable
data class OperationResult(val assets: List<AssetDto>, val message: String)

// ---------- Приёмка ----------

@Serializable
data class PendingReturnDto(
    val asset: AssetDto,
    val returnedById: Long,
    val returnedBy: String,
    val returnedAt: Long,
    val condition: Condition,
    val comment: String,
)

@Serializable
data class AcceptRequest(val assetId: Long, val toRepair: Boolean, val comment: String = "")

@Serializable
data class MoveRequest(val assetIds: List<Long>, val locationId: Long)

@Serializable
data class ApiError(val message: String)

// ---------- Коды на наклейках ----------

/**
 * Коды в QR-метках — только цифры. USB-сканер «печатает» код как клавиатура,
 * и при русской раскладке латинские буквы превращаются в русские. Цифры от раскладки не зависят.
 * Единица: «1» + 8 цифр инвентарного номера. Бейдж сотрудника: «9» + 8 цифр.
 */
object Codes {
    fun assetCode(invNumber: Int) = "1" + invNumber.toString().padStart(8, '0')
    fun badgeCode(userId: Long) = "9" + userId.toString().padStart(8, '0')
    /** Ячейка с расходником: «2» + 8 цифр номера позиции. */
    fun cellCode(itemId: Long) = "2" + itemId.toString().padStart(8, '0')

    fun parseCell(input: String): Long? {
        val digits = input.trim()
        return if (digits.length == 9 && digits.startsWith("2") && digits.all { it.isDigit() }) digits.drop(1).toLongOrNull() else null
    }
    fun invText(invNumber: Int) = "ИНВ-" + invNumber.toString().padStart(5, '0')

    /** Из любого ввода («ИНВ-00482», «482», «100000482») достаёт номер единицы. */
    fun parseInv(input: String): Int? {
        val digits = input.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        return if (digits.length == 9 && digits.startsWith("1")) digits.drop(1).toIntOrNull() else digits.toIntOrNull()
    }

    fun parseBadge(input: String): Long? {
        val digits = input.trim()
        return if (digits.length == 9 && digits.startsWith("9") && digits.all { it.isDigit() }) digits.drop(1).toLongOrNull() else null
    }
}
