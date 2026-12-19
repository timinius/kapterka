package ru.kapterka.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import ru.kapterka.shared.*
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ServerTest {
    private fun config(demo: Boolean) = AppConfig(
        port = 0,
        dbUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        jwtSecret = "test-secret",
        demo = demo,
    )

    private fun ApplicationTestBuilder.json() = createClient { install(ContentNegotiation) { json() } }

    private suspend inline fun <reified T> HttpClient.postJson(url: String, body: Any, token: String? = null): T =
        post(url) { contentType(ContentType.Application.Json); setBody(body); token?.let { bearerAuth(it) } }.body()

    @Test
    fun `полный цикл - регистрация, добавление, выдача, возврат, приёмка`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()

        val s: Session = client.postJson("/api/auth/register", RegisterRequest("ООО Тест", Plan.START, "Админ Админов", "boss", "secret1"))
        assertEquals(Role.ADMIN, s.user.role)

        val cats: List<CategoryDto> = client.get("/api/categories") { bearerAuth(s.token) }.body()
        val locs: List<LocationDto> = client.get("/api/locations") { bearerAuth(s.token) }.body()
        val site: LocationDto = client.postJson("/api/locations", LocationInput("Объект «Тест»", "Объект"), s.token)

        val created: List<AssetDto> = client.postJson("/api/assets", AssetInput("Дрель", categoryId = cats.first().id, locationId = locs.first().id, cost = 5000, count = 2), s.token)
        assertEquals(listOf("ИНВ-00001", "ИНВ-00002"), created.map { it.inv })

        val emp: EmployeeDto = client.postJson("/api/employees", EmployeeInput("Сидоров Пётр", Role.EMPLOYEE, "Монтажник", pin = "4321"), s.token)
        assertTrue(emp.hasPin)

        // Терминал: вход по PIN, затем по бейджу
        val es: EmployeeSession = client.postJson("/api/terminal/identify", IdentifyRequest("4321"), s.token)
        assertEquals(emp.id, es.employee.id)
        val es2: EmployeeSession = client.postJson("/api/terminal/identify", IdentifyRequest(emp.badgeCode), s.token)
        assertEquals(emp.id, es2.employee.id)

        // Скан кода с наклейки (только цифры)
        val scan: ScanResult = client.postJson("/api/terminal/lookup", LookupRequest(created[0].code), es.token)
        assertTrue(scan.ok)

        val took: OperationResult = client.postJson("/api/terminal/take", TakeRequest(listOf(created[0].id), site.id, System.currentTimeMillis() + 3_600_000), es.token)
        assertEquals(AssetStatus.ISSUED, took.assets.single().status)

        // Вторая попытка взять ту же единицу — понятный отказ с подсказкой
        val again: ScanResult = client.postJson("/api/terminal/lookup", LookupRequest("ИНВ-00001"), es.token)
        assertFalse(again.ok)
        assertNotNull(again.problem)

        val back: OperationResult = client.postJson("/api/terminal/return", ReturnRequest(listOf(created[0].id), Condition.ISSUES, "Не включается"), es.token)
        assertEquals(AssetStatus.CHECK, back.assets.single().status)

        val pending: List<PendingReturnDto> = client.get("/api/acceptance") { bearerAuth(s.token) }.body()
        assertEquals("Не включается", pending.single().comment)

        val accepted: OperationResult = client.postJson("/api/acceptance", AcceptRequest(created[0].id, toRepair = true), s.token)
        assertEquals(AssetStatus.REPAIR, accepted.assets.single().status)

        val history: List<EventDto> = client.get("/api/assets/${created[0].id}/history") { bearerAuth(s.token) }.body()
        assertEquals(listOf(EventType.TO_REPAIR, EventType.RETURNED, EventType.ISSUED, EventType.CREATED), history.map { it.type })
    }

    @Test
    fun `организации не видят данные друг друга`() = testApplication {
        application { module(config(demo = true)) }
        val client = json()
        val demo: Session = client.postJson("/api/auth/login", LoginRequest("admin", DemoData.DEMO_PASSWORD))
        val other: Session = client.postJson("/api/auth/register", RegisterRequest("ИП Другой", Plan.START, "Иван Иванов", "other", "secret1"))

        val demoAssets: List<AssetDto> = client.get("/api/assets") { bearerAuth(demo.token) }.body()
        val otherAssets: List<AssetDto> = client.get("/api/assets") { bearerAuth(other.token) }.body()
        assertTrue(demoAssets.isNotEmpty())
        assertTrue(otherAssets.isEmpty())
        assertEquals(HttpStatusCode.NotFound, client.get("/api/assets/${demoAssets.first().id}") { bearerAuth(other.token) }.status)
    }

    @Test
    fun `демо-данные и сводка`() = testApplication {
        application { module(config(demo = true)) }
        val client = json()
        val s: Session = client.postJson("/api/auth/login", LoginRequest("sklad", DemoData.DEMO_PASSWORD))
        val d: DashboardDto = client.get("/api/dashboard") { bearerAuth(s.token) }.body()
        assertEquals(2, d.pendingReturns)
        assertEquals(1, d.overdue)
        assertTrue(d.attention.any { it.kind == "ppe" }, "напоминание о замене спецодежды")
        assertTrue(d.attention.any { it.kind == "service" })
    }

    @Test
    fun `неверный пароль и чужие права`() = testApplication {
        application { module(config(demo = true)) }
        val client = json()
        val bad = client.post("/api/auth/login") { contentType(ContentType.Application.Json); setBody(LoginRequest("admin", "wrong")) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val keeper: Session = client.postJson("/api/auth/login", LoginRequest("sklad", DemoData.DEMO_PASSWORD))
        val add = client.post("/api/employees") { contentType(ContentType.Application.Json); setBody(EmployeeInput("Новый Сотрудник", Role.EMPLOYEE)); bearerAuth(keeper.token) }
        assertEquals(HttpStatusCode.Forbidden, add.status)
    }

    /** Новая организация с одной единицей и местом-объектом. */
    private suspend fun HttpClient.setupOrg(login: String): Triple<Session, AssetDto, LocationDto> {
        val s: Session = postJson("/api/auth/register", RegisterRequest("ООО $login", Plan.START, "Админ Админов", login, "secret1"))
        val cats: List<CategoryDto> = get("/api/categories") { bearerAuth(s.token) }.body()
        val locs: List<LocationDto> = get("/api/locations") { bearerAuth(s.token) }.body()
        val site: LocationDto = postJson("/api/locations", LocationInput("Объект", "Объект"), s.token)
        val a: List<AssetDto> = postJson("/api/assets", AssetInput("Генератор", categoryId = cats.first().id, locationId = locs.first().id, cost = 50_000), s.token)
        return Triple(s, a.single(), site)
    }

    @Test
    fun `ремонт - отправка и завершение с затратами`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, asset, _) = client.setupOrg("rep")

        val r: RepairDto = client.postJson("/api/repairs/start", RepairStart(asset.id, "Плановое ТО", "Сервис", planned = true), s.token)
        assertEquals(AssetStatus.REPAIR, r.asset.status)
        assertEquals("Плановое ТО", r.asset.repairReason)

        // Отправить в ремонт второй раз нельзя
        val again = client.post("/api/repairs/start") { contentType(ContentType.Application.Json); setBody(RepairStart(asset.id, "Ещё раз")); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.Conflict, again.status)

        val done: OperationResult = client.postJson("/api/repairs/finish", RepairFinish(r.id, "Замена масла", 1500, "2027-05-01"), s.token)
        assertEquals(AssetStatus.AVAILABLE, done.assets.single().status)
        assertEquals("2027-05-01", done.assets.single().nextServiceDate)

        val all: RepairsDto = client.get("/api/repairs") { bearerAuth(s.token) }.body()
        assertTrue(all.active.isEmpty())
        assertEquals(1500, all.costThisYear)
        assertEquals("Замена масла", all.history.single().work)
    }

    @Test
    fun `списание - кладовщик оформляет, администратор утверждает`() = testApplication {
        application { module(config(demo = true)) }
        val client = json()
        val keeper: Session = client.postJson("/api/auth/login", LoginRequest("sklad", DemoData.DEMO_PASSWORD))
        val admin: Session = client.postJson("/api/auth/login", LoginRequest("admin", DemoData.DEMO_PASSWORD))
        val ladder = client.get("/api/assets?q=Стремянка") { bearerAuth(keeper.token) }.body<List<AssetDto>>().single()

        // Без описания причины (кроме износа) — нельзя
        val noComment = client.post("/api/writeoffs") { contentType(ContentType.Application.Json); setBody(WriteOffRequest(ladder.id, WriteOffReason.BREAKDOWN)); bearerAuth(keeper.token) }
        assertEquals(HttpStatusCode.BadRequest, noComment.status)

        val req: OperationResult = client.postJson("/api/writeoffs", WriteOffRequest(ladder.id, WriteOffReason.BREAKDOWN, "Треснула ступень"), keeper.token)
        assertTrue(req.assets.single().writeOffPending)

        // Сотрудник не может взять единицу на списании
        val emp: EmployeeSession = client.postJson("/api/terminal/identify", IdentifyRequest("2222"), keeper.token)
        val scan: ScanResult = client.postJson("/api/terminal/lookup", LookupRequest(ladder.code), emp.token)
        assertFalse(scan.ok)

        val pending: List<WriteOffDto> = client.get("/api/writeoffs?pending=true") { bearerAuth(keeper.token) }.body()
        val wo = pending.first { it.asset.id == ladder.id }
        val byKeeper = client.post("/api/writeoffs/decide") { contentType(ContentType.Application.Json); setBody(WriteOffDecision(wo.id, true)); bearerAuth(keeper.token) }
        assertEquals(HttpStatusCode.Forbidden, byKeeper.status)

        val ok: OperationResult = client.postJson("/api/writeoffs/decide", WriteOffDecision(wo.id, true), admin.token)
        assertEquals(AssetStatus.WRITTEN_OFF, ok.assets.single().status)
        val left: List<AssetDto> = client.get("/api/assets") { bearerAuth(keeper.token) }.body()
        assertTrue(left.none { it.id == ladder.id })
    }

    @Test
    fun `ремонт невозможен - уходит на списание`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (admin, asset, _) = client.setupOrg("woff")
        val keeper: EmployeeDto = client.postJson("/api/employees", EmployeeInput("Кладовщик Тестовый", Role.STOREKEEPER, login = "keeper2", password = "secret1"), admin.token)
        val ks: Session = client.postJson("/api/auth/login", LoginRequest(keeper.login!!, "secret1"))
        val r: RepairDto = client.postJson("/api/repairs/start", RepairStart(asset.id, "Не заводится"), ks.token)
        val res: OperationResult = client.postJson("/api/repairs/finish", RepairFinish(r.id, "Треснул блок цилиндров", 0, fixed = false), ks.token)
        assertEquals(AssetStatus.REPAIR, res.assets.single().status)
        assertTrue(res.assets.single().writeOffPending)
        val d: DashboardDto = client.get("/api/dashboard") { bearerAuth(admin.token) }.body()
        assertEquals(1, d.writeOffsPending)
        assertTrue(d.attention.any { it.kind == "writeoff" })
    }

    @Test
    fun `расходники - выдача на терминале, остаток и напоминание`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, _, site) = client.setupOrg("cons")
        val locs: List<LocationDto> = client.get("/api/locations") { bearerAuth(s.token) }.body()
        val item: ConsumableDto = client.postJson("/api/consumables", ConsumableInput("Диски 125 мм", "шт", locs.first().id, qty = 10, minQty = 5, price = 45), s.token)
        client.postJson<EmployeeDto>("/api/employees", EmployeeInput("Рабочий Тестовый", Role.EMPLOYEE, pin = "5555"), s.token)
        val emp: EmployeeSession = client.postJson("/api/terminal/identify", IdentifyRequest("5555"), s.token)

        val scan: ConsumableScan = client.postJson("/api/terminal/consumable-lookup", LookupRequest(item.code), emp.token)
        assertTrue(scan.ok)
        val toolScan: ConsumableScan = client.postJson("/api/terminal/consumable-lookup", LookupRequest("100000001"), emp.token)
        assertFalse(toolScan.ok)

        val after: ConsumableDto = client.postJson("/api/terminal/consumable-take", ConsumableTake(item.id, 6, site.id), emp.token)
        assertEquals(4, after.qty)
        assertTrue(after.low)
        val tooMuch = client.post("/api/terminal/consumable-take") { contentType(ContentType.Application.Json); setBody(ConsumableTake(item.id, 10, site.id)); bearerAuth(emp.token) }
        assertEquals(HttpStatusCode.Conflict, tooMuch.status)

        val d: DashboardDto = client.get("/api/dashboard") { bearerAuth(s.token) }.body()
        assertEquals(1, d.lowStock)
        assertTrue(d.attention.any { it.kind == "stock" })

        val restocked: ConsumableDto = client.postJson("/api/consumables/stock-in", StockIn(item.id, 20), s.token)
        assertEquals(24, restocked.qty)
        val moves: List<ConsumableMoveDto> = client.get("/api/consumables/moves") { bearerAuth(s.token) }.body()
        assertEquals(listOf(20, -6, 10), moves.map { it.delta })
    }

    @Test
    fun `журнал перемещений`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, asset, site) = client.setupOrg("move")
        client.postJson<OperationResult>("/api/assets/move", MoveRequest(listOf(asset.id), site.id), s.token)
        val journal: List<EventDto> = client.get("/api/moves") { bearerAuth(s.token) }.body()
        assertEquals(EventType.MOVED, journal.single().type)
        assertTrue(journal.single().text.contains("Объект"))
    }

    @Test
    fun `инвентаризация - найдено, чужое место, утеря`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, a, site) = client.setupOrg("inv")
        val cats: List<CategoryDto> = client.get("/api/categories") { bearerAuth(s.token) }.body()
        val store = client.get("/api/locations") { bearerAuth(s.token) }.body<List<LocationDto>>().first()
        val b = client.postJson<List<AssetDto>>("/api/assets", AssetInput("Болгарка", categoryId = cats.first().id, locationId = store.id, cost = 5000), s.token).single()
        val c = client.postJson<List<AssetDto>>("/api/assets", AssetInput("Уровень", categoryId = cats.first().id, locationId = site.id, cost = 3000), s.token).single()

        val inv: InventoryDto = client.postJson("/api/inventories", InventoryStart(store.id), s.token)
        assertEquals(2, inv.expectedCount)
        val second = client.post("/api/inventories") { contentType(ContentType.Application.Json); setBody(InventoryStart(null)); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.Conflict, second.status)

        val r1: InventoryScanResult = client.postJson("/api/inventories/scan", InventoryScan(inv.id, a.code), s.token)
        assertTrue(r1.ok); assertEquals(1, r1.inventory.foundCount)
        val r2: InventoryScanResult = client.postJson("/api/inventories/scan", InventoryScan(inv.id, c.code), s.token)
        assertEquals(1, r2.inventory.misplaced.size)

        val early = client.post("/api/inventories/${inv.id}/finish") { bearerAuth(s.token) }
        assertEquals(HttpStatusCode.BadRequest, early.status)

        client.postJson<InventoryDto>("/api/inventories/resolve", InventoryResolve(inv.id, b.id, InventoryResolution.LOSS), s.token)
        client.postJson<InventoryDto>("/api/inventories/resolve", InventoryResolve(inv.id, c.id, InventoryResolution.MOVE_HERE), s.token)
        val done: InventoryDto = client.post("/api/inventories/${inv.id}/finish") { bearerAuth(s.token) }.body()
        assertNotNull(done.finishedAt)

        // Администратор оформил утерю — списание сразу; «Уровень» перемещён на склад
        val left: List<AssetDto> = client.get("/api/assets") { bearerAuth(s.token) }.body()
        assertTrue(left.none { it.id == b.id })
        assertEquals(store.id, left.first { it.id == c.id }.locationId)
    }

    @Test
    fun `спецодежда - выдача и замена`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, _, _) = client.setupOrg("ppe")
        val emp: EmployeeDto = client.postJson("/api/employees", EmployeeInput("Иванов Иван", Role.EMPLOYEE, pin = "1212"), s.token)
        val card: EmployeeCardDto = client.postJson("/api/ppe", PpeIssue(emp.id, "Костюм рабочий", "50", 12, 2900), s.token)
        assertEquals(1, card.ppe.size)
        val replaced: EmployeeCardDto = client.postJson("/api/ppe", PpeIssue(emp.id, "Костюм рабочий", "52", 12, 3100, replacesId = card.ppe.single().id), s.token)
        assertEquals("52", replaced.ppe.single().size)
        assertEquals(1, replaced.ppeHistory.size)
        val term: EmployeeSession = client.postJson("/api/terminal/identify", IdentifyRequest("1212"), s.token)
        assertEquals(1, term.ppe.size)
        val bad = client.post("/api/ppe") { contentType(ContentType.Application.Json); setBody(PpeIssue(emp.id, "Каска", "", 0)); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test
    fun `отчёт за период`() = testApplication {
        application { module(config(demo = true)) }
        val client = json()
        val s: Session = client.postJson("/api/auth/login", LoginRequest("admin", DemoData.DEMO_PASSWORD))
        val today = java.time.LocalDate.now()
        val r: ReportDto = client.get("/api/reports?from=${today.minusDays(60)}&to=$today") { bearerAuth(s.token) }.body()
        assertTrue(r.byLocation.isNotEmpty())
        assertEquals(r.totalCost, r.byLocation.sumOf { it.sum })
        assertEquals(10, r.consumablesSpent.first { it.title.startsWith("Диски") }.count)
        assertEquals(1850, r.repairsCost)
        assertEquals(1, r.overdue.size)
    }

    @Test
    fun `фото и документы`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, a, _) = client.setupOrg("files")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val b64 = java.util.Base64.getEncoder().encodeToString(png)
        client.postJson<AttachmentDto>("/api/assets/${a.id}/attachments", AttachmentUpload("photo", "фото.png", "image/png", b64), s.token)
        val doc: AttachmentDto = client.postJson("/api/assets/${a.id}/attachments", AttachmentUpload("doc", "Паспорт.pdf", "application/pdf", b64), s.token)
        val asset: AssetDto = client.get("/api/assets/${a.id}") { bearerAuth(s.token) }.body()
        assertNotNull(asset.photoId)
        val back = client.get("/api/attachments/${doc.id}") { bearerAuth(s.token) }
        assertTrue(back.body<ByteArray>().contentEquals(png))
        val list: List<AttachmentDto> = client.get("/api/assets/${a.id}/attachments") { bearerAuth(s.token) }.body()
        assertEquals(2, list.size)
        val wrong = client.post("/api/assets/${a.id}/attachments") { contentType(ContentType.Application.Json); setBody(AttachmentUpload("photo", "x.pdf", "application/pdf", b64)); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.BadRequest, wrong.status)
    }

    @Test
    fun `лимиты тарифа`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, a, _) = client.setupOrg("plan")
        client.postJson<List<AssetDto>>("/api/assets", AssetInput("Молоток", categoryId = a.categoryId, locationId = a.locationId, count = 99), s.token)
        val over = client.post("/api/assets") { contentType(ContentType.Application.Json); setBody(AssetInput("Ещё", categoryId = a.categoryId, locationId = a.locationId)); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.Conflict, over.status)
        val up: PlanInfo = client.postJson("/api/plan", PlanChange(Plan.BUSINESS), s.token)
        assertEquals(null, up.assetLimit)
        client.postJson<List<AssetDto>>("/api/assets", AssetInput("Ещё", categoryId = a.categoryId, locationId = a.locationId), s.token)
        val down = client.post("/api/plan") { contentType(ContentType.Application.Json); setBody(PlanChange(Plan.START)); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.Conflict, down.status)
    }

    @Test
    fun `подключение телефона сотрудника по QR и возврат с фото`() = testApplication {
        application { module(config(demo = false)) }
        val client = json()
        val (s, a, site) = client.setupOrg("phone")
        val emp: EmployeeDto = client.postJson("/api/employees", EmployeeInput("Телефонов Иван", Role.EMPLOYEE), s.token)
        val inv: InviteDto = client.postJson("/api/employees/${emp.id}/invite", InviteRequest("http://10.0.2.2:8080"), s.token)
        assertEquals("http://10.0.2.2:8080" to inv.code, Invite.parse(inv.payload))

        val phone: EmployeeSession = client.postJson("/api/auth/device", DeviceLoginRequest(inv.code))
        assertEquals(emp.id, phone.employee.id)
        val reuse = client.post("/api/auth/device") { contentType(ContentType.Application.Json); setBody(DeviceLoginRequest(inv.code)) }
        assertEquals(HttpStatusCode.BadRequest, reuse.status)

        // С токеном телефона сотрудник берёт и возвращает с фото замечания
        val locs: List<LocationDto> = client.get("/api/terminal/locations") { bearerAuth(phone.token) }.body()
        assertTrue(locs.any { it.id == site.id })
        client.postJson<OperationResult>("/api/terminal/take", TakeRequest(listOf(a.id), site.id, System.currentTimeMillis() + 3_600_000), phone.token)
        val me: EmployeeSession = client.get("/api/terminal/me") { bearerAuth(phone.token) }.body()
        assertEquals(1, me.mine.size)
        val photo = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        client.postJson<OperationResult>("/api/terminal/return", ReturnRequest(listOf(a.id), Condition.ISSUES, "Треснул корпус", photo), phone.token)
        val files: List<AttachmentDto> = client.get("/api/assets/${a.id}/attachments") { bearerAuth(s.token) }.body()
        assertEquals("doc", files.single().kind)

        // Токен телефона не пускает в рабочее место; кладовщику приглашение не выдаётся
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/dashboard") { bearerAuth(phone.token) }.status)
        val keeper: EmployeeDto = client.postJson("/api/employees", EmployeeInput("Кладовщиков Пётр", Role.STOREKEEPER, login = "keeper9", password = "secret1"), s.token)
        val bad = client.post("/api/employees/${keeper.id}/invite") { contentType(ContentType.Application.Json); setBody(InviteRequest("http://x")); bearerAuth(s.token) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test
    fun `коды наклеек`() {
        assertEquals("200000007", Codes.cellCode(7))
        assertEquals(7L, Codes.parseCell("200000007"))
        assertEquals("100000482", Codes.assetCode(482))
        assertEquals(482, Codes.parseInv("100000482"))
        assertEquals(482, Codes.parseInv("ИНВ-00482"))
        assertEquals(482, Codes.parseInv("482"))
        assertEquals(7L, Codes.parseBadge("900000007"))
        assertEquals("Смирнов А. В.", Store.short("Смирнов Алексей Викторович"))
    }
}
