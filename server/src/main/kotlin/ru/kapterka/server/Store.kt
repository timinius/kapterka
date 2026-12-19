package ru.kapterka.server

import kotlinx.serialization.json.Json
import ru.kapterka.shared.*
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Бизнес-логика учёта. Каждый метод — одна транзакция; все запросы ограничены организацией вызывающего. */
class Store(private val db: Db, private val tokens: Tokens, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private val zone = ZoneId.systemDefault()
    private val dayTime = DateTimeFormatter.ofPattern("dd.MM в HH:mm")
    private val day = DateTimeFormatter.ofPattern("dd.MM")

    // ---------------- Организация и вход ----------------

    fun health() = db.tx { HealthDto(APP_NAME, API_VERSION, one("SELECT COUNT(*) c FROM orgs") { it.getInt("c") } ?: 0) }

    fun register(r: RegisterRequest): Session = db.tx {
        val orgName = r.orgName.trim()
        val login = r.login.trim().lowercase()
        if (orgName.length < 2) badRequest("Укажите название организации")
        if (r.adminName.trim().length < 2) badRequest("Укажите имя администратора")
        if (login.length < 3) badRequest("Логин — не короче 3 символов")
        if (r.password.length < 6) badRequest("Пароль — не короче 6 символов")
        if (one("SELECT id FROM users WHERE login = ?", login) { it.getLong(1) } != null) conflict("Логин «$login» уже занят")
        val orgId = insert("INSERT INTO orgs(name, plan_code, created_at) VALUES (?, ?, ?)", orgName, r.plan, clock())
        val adminId = insert(
            "INSERT INTO users(org_id, name, role_code, job_title, login, pass_hash) VALUES (?, ?, ?, ?, ?, ?)",
            orgId, r.adminName.trim(), Role.ADMIN, "Руководитель", login, Passwords.hash(r.password),
        )
        insert("INSERT INTO locations(org_id, name, kind) VALUES (?, ?, ?)", orgId, "Основной склад", "Склад")
        DEFAULT_CATEGORIES.forEach { (name, kind, fields) ->
            insert("INSERT INTO categories(org_id, name, kind, fields) VALUES (?, ?, ?, ?)", orgId, name, kind, fields.joinToString("\n"))
        }
        session(adminId)
    }

    fun login(r: LoginRequest): Session = db.tx {
        val row = one("SELECT id, pass_hash, role_code, active FROM users WHERE login = ?", r.login.trim().lowercase()) {
            Triple(it.getLong("id"), it.getString("pass_hash"), it.getBoolean("active"))
        }
        if (row == null || !row.third || !Passwords.verify(r.password, row.second)) badRequest("Неверный логин или пароль")
        session(row.first)
    }

    fun me(c: Caller): Session = db.tx { session(c.userId) }

    private fun Connection.session(userId: Long): Session {
        val user = userDto(userId)
        val org = one("SELECT o.id, o.name, o.plan_code FROM orgs o JOIN users u ON u.org_id = o.id WHERE u.id = ?", userId) {
            OrgDto(it.getLong("id"), it.getString("name"), Plan.valueOf(it.getString("plan_code")))
        }!!
        if (user.role == Role.EMPLOYEE) forbidden("Сотрудники работают на терминале склада, вход в рабочее место — у кладовщика и администратора")
        return Session(tokens.staff(user.id, org.id, user.role), user, org)
    }

    private fun Connection.userDto(userId: Long): UserDto =
        one("SELECT id, name, role_code, job_title FROM users WHERE id = ?", userId) {
            UserDto(it.getLong("id"), it.getString("name"), Role.valueOf(it.getString("role_code")), it.getString("job_title"))
        } ?: notFound("Пользователь не найден")

    // ---------------- Справочники ----------------

    fun locations(c: Caller) = db.tx {
        list("SELECT id, name, kind FROM locations WHERE org_id = ? ORDER BY id", c.orgId) {
            LocationDto(it.getLong("id"), it.getString("name"), it.getString("kind"))
        }
    }

    fun addLocation(c: Caller, i: LocationInput) = db.tx {
        if (i.name.isBlank()) badRequest("Укажите название места")
        val id = insert("INSERT INTO locations(org_id, name, kind) VALUES (?, ?, ?)", c.orgId, i.name.trim(), i.kind.ifBlank { "Склад" })
        LocationDto(id, i.name.trim(), i.kind.ifBlank { "Склад" })
    }

    fun categories(c: Caller) = db.tx {
        list("SELECT id, name, kind, fields FROM categories WHERE org_id = ? ORDER BY name", c.orgId) {
            CategoryDto(it.getLong("id"), it.getString("name"), AssetKind.valueOf(it.getString("kind")), it.getString("fields").lines().filter(String::isNotBlank))
        }
    }

    fun addCategory(c: Caller, i: CategoryInput) = db.tx {
        if (i.name.isBlank()) badRequest("Укажите название категории")
        val fields = i.fields.map(String::trim).filter(String::isNotEmpty)
        val id = insert("INSERT INTO categories(org_id, name, kind, fields) VALUES (?, ?, ?, ?)", c.orgId, i.name.trim(), i.kind, fields.joinToString("\n"))
        CategoryDto(id, i.name.trim(), i.kind, fields)
    }

    fun employees(c: Caller) = db.tx {
        list(
            """SELECT u.id, u.name, u.role_code, u.job_title, u.login, u.pin_hash,
                 (SELECT COUNT(*) FROM assets a WHERE a.holder_id = u.id AND a.status IN ('ISSUED','CHECK')) cnt,
                 (SELECT COALESCE(SUM(a.cost),0) FROM assets a WHERE a.holder_id = u.id AND a.status IN ('ISSUED','CHECK')) sm
               FROM users u WHERE u.org_id = ? AND u.active ORDER BY u.name""", c.orgId,
        ) {
            EmployeeDto(
                it.getLong("id"), it.getString("name"), Role.valueOf(it.getString("role_code")), it.getString("job_title"),
                it.getString("login"), Codes.badgeCode(it.getLong("id")), it.getString("pin_hash") != null, it.getInt("cnt"), it.getLong("sm"),
            )
        }
    }

    fun addEmployee(c: Caller, i: EmployeeInput): EmployeeDto {
        if (c.role != Role.ADMIN) forbidden("Сотрудников добавляет администратор")
        val newId = db.tx {
            if (i.name.trim().length < 2) badRequest("Укажите имя сотрудника")
            val plan = orgPlan(c.orgId)
            PlanLimits.employees(plan)?.let { limit ->
                val now = one("SELECT COUNT(*) c FROM users WHERE org_id = ? AND active", c.orgId) { it.getInt("c") } ?: 0
                if (now >= limit) conflict("Тариф «${plan.title}» — до $limit сотрудников. Перейдите на «Бизнес» в «Настройках».")
            }
            val login = i.login?.trim()?.lowercase()?.ifEmpty { null }
            if (i.role != Role.EMPLOYEE) {
                if (login == null || login.length < 3) badRequest("Для входа в рабочее место нужен логин не короче 3 символов")
                if ((i.password ?: "").length < 6) badRequest("Пароль — не короче 6 символов")
                if (one("SELECT id FROM users WHERE login = ?", login) { it.getLong(1) } != null) conflict("Логин «$login» уже занят")
            }
            val pin = i.pin?.trim()?.ifEmpty { null }
            if (pin != null) checkPin(c.orgId, pin)
            insert(
                "INSERT INTO users(org_id, name, role_code, job_title, login, pass_hash, pin_hash) VALUES (?, ?, ?, ?, ?, ?, ?)",
                c.orgId, i.name.trim(), i.role, i.position.trim(),
                if (i.role == Role.EMPLOYEE) null else login,
                if (i.role == Role.EMPLOYEE) null else Passwords.hash(i.password!!),
                pin?.let(Passwords::hashPin),
            )
        }
        return employees(c).first { it.id == newId }
    }

    private fun Connection.checkPin(orgId: Long, pin: String) {
        if (pin.length != 4 || !pin.all(Char::isDigit)) badRequest("PIN-код — ровно 4 цифры")
        val taken = list("SELECT pin_hash FROM users WHERE org_id = ? AND pin_hash IS NOT NULL", orgId) { it.getString(1) }
            .any { Passwords.verify(pin, it) }
        if (taken) conflict("Такой PIN-код уже у другого сотрудника — придумайте другой")
    }

    // ---------------- Единицы учёта ----------------

    private val assetSelect = """
        SELECT a.*, c.name cat_name, c.kind cat_kind, l.name loc_name, u.name holder_name,
          (SELECT r.reason FROM repairs r WHERE r.asset_id = a.id AND r.finished_at IS NULL ORDER BY r.id DESC LIMIT 1) repair_reason,
          (SELECT COUNT(*) FROM writeoffs w WHERE w.asset_id = a.id AND w.decision = 'PENDING') wo_pending,
          (SELECT MAX(t.id) FROM attachments t WHERE t.asset_id = a.id AND t.kind = 'photo') photo_id
        FROM assets a
        JOIN categories c ON c.id = a.category_id
        JOIN locations l ON l.id = a.location_id
        LEFT JOIN users u ON u.id = a.holder_id
    """.trimIndent()

    private fun ResultSet.asset(): AssetDto {
        val inv = getInt("inv_no")
        val status = AssetStatus.valueOf(getString("status"))
        val due = longOrNull("due_at")
        val next = getString("next_service")
        return AssetDto(
            id = getLong("id"), inv = Codes.invText(inv), code = Codes.assetCode(inv), name = getString("name"),
            model = getString("model"), serial = getString("serial_no"), categoryId = getLong("category_id"),
            categoryName = getString("cat_name"), kind = AssetKind.valueOf(getString("cat_kind")), status = status,
            locationId = getLong("location_id"), locationName = getString("loc_name"),
            holderId = longOrNull("holder_id"), holderName = getString("holder_name"), cost = getLong("cost"),
            purchaseDate = getString("purchase_date"), warrantyUntil = getString("warranty_until"), nextServiceDate = next,
            issuedAt = longOrNull("issued_at"), dueAt = due,
            overdue = status == AssetStatus.ISSUED && due != null && due < clock(),
            serviceSoon = next != null && status != AssetStatus.WRITTEN_OFF &&
                runCatching { !LocalDate.parse(next).isAfter(today().plusDays(7)) }.getOrDefault(false),
            extra = runCatching { json.decodeFromString<Map<String, String>>(getString("extra")) }.getOrDefault(emptyMap()),
            note = getString("note"),
            repairReason = getString("repair_reason"),
            writeOffPending = getInt("wo_pending") > 0,
            photoId = longOrNull("photo_id"),
        )
    }

    private fun today() = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()

    fun assets(c: Caller, q: String?, status: AssetStatus?, categoryId: Long?, locationId: Long?): List<AssetDto> = db.tx {
        val where = StringBuilder(" WHERE a.org_id = ? AND a.status <> 'WRITTEN_OFF'")
        val params = mutableListOf<Any?>(c.orgId)
        if (status != null) { where.append(" AND a.status = ?"); params += status }
        if (categoryId != null) { where.append(" AND a.category_id = ?"); params += categoryId }
        if (locationId != null) { where.append(" AND a.location_id = ?"); params += locationId }
        val all = list("$assetSelect$where ORDER BY a.inv_no", *params.toTypedArray()) { it.asset() }
        val query = q?.trim().orEmpty()
        if (query.isEmpty()) all else {
            val inv = Codes.parseInv(query)
            all.filter { a ->
                a.name.contains(query, true) || a.model.contains(query, true) || a.serial.contains(query, true) ||
                    (a.holderName?.contains(query, true) ?: false) || (inv != null && a.inv == Codes.invText(inv))
            }
        }
    }

    fun asset(c: Caller, id: Long): AssetDto = db.tx { assetById(c.orgId, id) }

    private fun Connection.assetById(orgId: Long, id: Long): AssetDto =
        one("$assetSelect WHERE a.org_id = ? AND a.id = ?", orgId, id) { it.asset() } ?: notFound("Единица не найдена")

    private fun Connection.assetByInv(orgId: Long, inv: Int): AssetDto? =
        one("$assetSelect WHERE a.org_id = ? AND a.inv_no = ?", orgId, inv) { it.asset() }

    fun addAssets(c: Caller, i: AssetInput): List<AssetDto> = db.tx {
        if (i.name.isBlank()) badRequest("Укажите название")
        if (i.count !in 1..100) badRequest("За один раз можно добавить от 1 до 100 одинаковых единиц")
        val plan = orgPlan(c.orgId)
        PlanLimits.assets(plan)?.let { limit ->
            val now = one("SELECT COUNT(*) c FROM assets WHERE org_id = ? AND status <> 'WRITTEN_OFF'", c.orgId) { it.getInt("c") } ?: 0
            if (now + i.count > limit) conflict("Тариф «${plan.title}» — до $limit единиц, сейчас $now. Перейдите на «Бизнес» в «Настройках».")
        }
        if (one("SELECT id FROM categories WHERE id = ? AND org_id = ?", i.categoryId, c.orgId) { it.getLong(1) } == null) badRequest("Выберите категорию")
        if (one("SELECT id FROM locations WHERE id = ? AND org_id = ?", i.locationId, c.orgId) { it.getLong(1) } == null) badRequest("Выберите место хранения")
        listOf(i.purchaseDate, i.warrantyUntil, i.nextServiceDate).filterNotNull().forEach {
            if (runCatching { LocalDate.parse(it) }.isFailure) badRequest("Дата «$it» указана неверно — нужен формат ГГГГ-ММ-ДД")
        }
        var next = (one("SELECT MAX(inv_no) m FROM assets WHERE org_id = ?", c.orgId) { it.getInt("m") } ?: 0) + 1
        val extra = json.encodeToString(i.extra.filterValues { it.isNotBlank() })
        (1..i.count).map {
            val id = insert(
                """INSERT INTO assets(org_id, inv_no, name, model, serial_no, category_id, location_id, status, cost,
                     purchase_date, warranty_until, next_service, extra, note, created_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                c.orgId, next++, i.name.trim(), i.model.trim(), if (i.count == 1) i.serial.trim() else "", i.categoryId, i.locationId,
                AssetStatus.AVAILABLE, i.cost, i.purchaseDate, i.warrantyUntil, i.nextServiceDate, extra, i.note.trim(), clock(),
            )
            event(c.orgId, id, EventType.CREATED, c.userId, "Добавлена в учёт")
            assetById(c.orgId, id)
        }
    }

    fun move(c: Caller, r: MoveRequest): OperationResult = db.tx {
        val loc = one("SELECT name FROM locations WHERE id = ? AND org_id = ?", r.locationId, c.orgId) { it.getString(1) } ?: badRequest("Выберите место")
        val moved = r.assetIds.map { id ->
            val a = assetById(c.orgId, id)
            if (a.status == AssetStatus.ISSUED) conflict("${a.name} (${a.inv}) сейчас у сотрудника — переместить можно после возврата")
            exec("UPDATE assets SET location_id = ? WHERE id = ?", r.locationId, id)
            event(c.orgId, id, EventType.MOVED, c.userId, "Перемещена: ${a.locationName} → $loc")
            assetById(c.orgId, id)
        }
        OperationResult(moved, "Перемещено: ${moved.size} ${units(moved.size)} → $loc")
    }

    // ---------------- История ----------------

    private val eventSelect = """
        SELECT e.id, e.asset_id, e.ev_type, e.message, e.created_at, a.name a_name, a.inv_no, COALESCE(u.name, 'Система') actor
        FROM events e JOIN assets a ON a.id = e.asset_id LEFT JOIN users u ON u.id = e.actor_id
    """.trimIndent()

    private fun ResultSet.event() = EventDto(
        getLong("id"), getLong("asset_id"), getString("a_name"), Codes.invText(getInt("inv_no")),
        EventType.valueOf(getString("ev_type")), getString("actor"), getString("message"), getLong("created_at"),
    )

    fun history(c: Caller, assetId: Long) = db.tx {
        list("$eventSelect WHERE e.org_id = ? AND e.asset_id = ? ORDER BY e.created_at DESC, e.id DESC", c.orgId, assetId) { it.event() }
    }

    private fun Connection.event(orgId: Long, assetId: Long, type: EventType, actorId: Long?, message: String) {
        insert(
            "INSERT INTO events(org_id, asset_id, ev_type, actor_id, message, created_at) VALUES (?, ?, ?, ?, ?, ?)",
            orgId, assetId, type, actorId, message, clock(),
        )
    }

    // ---------------- Главная ----------------

    fun dashboard(c: Caller): DashboardDto {
        val all = assets(c, null, null, null, null)
        return db.tx {
            val pending = one("SELECT COUNT(*) c FROM pending_returns p JOIN assets a ON a.id = p.asset_id WHERE a.org_id = ?", c.orgId) { it.getInt("c") } ?: 0
            val issued = all.filter { it.status == AssetStatus.ISSUED || it.status == AssetStatus.CHECK }
            val overdue = all.filter { it.overdue }
            val attention = buildList {
                if (pending > 0) {
                    val last = one(
                        "SELECT u.name, p.returned_at FROM pending_returns p JOIN users u ON u.id = p.returned_by JOIN assets a ON a.id = p.asset_id WHERE a.org_id = ? ORDER BY p.returned_at DESC",
                        c.orgId,
                    ) { "Последний вернул ${short(it.getString(1))} ${fmtDayTime(it.getLong(2))}" }
                    add(AttentionDto("acceptance", "${pending} ${plural(pending, "возврат ждёт", "возврата ждут", "возвратов ждут")} проверки", last ?: ""))
                }
                overdue.forEach { add(AttentionDto("overdue", "Просрочен возврат: ${it.name}", "${short(it.holderName ?: "")} · должен был вернуть ${fmtDay(it.dueAt!!)}", it.id)) }
                all.filter { it.serviceSoon && it.status != AssetStatus.REPAIR }.forEach {
                    add(AttentionDto("service", "${it.name}: обслуживание ${daysUntil(it.nextServiceDate!!)}", "${it.inv} · плановое ТО или поверка", it.id))
                }
                writeOffList(c.orgId, true).forEach {
                    add(AttentionDto("writeoff", "Списание ждёт утверждения: ${it.asset.name}", "${it.reason.title} · оформил ${short(it.requestedBy)}", it.asset.id))
                }
                consumableList(c.orgId).filter { it.low }.forEach {
                    add(AttentionDto("stock", "Заканчивается: ${it.name}", "Осталось ${it.qty} ${it.unit}, минимум — ${it.minQty}"))
                }
                val ppeDue = ppeList(c.orgId, null, false).filter { it.dueSoon || it.overdue }
                if (ppeDue.isNotEmpty()) {
                    val people = ppeDue.map { it.userId }.distinct().size
                    val nearest = ppeDue.minOf { it.dueDate }
                    add(AttentionDto("ppe", "Подходит срок замены спецодежды",
                        "$people ${plural(people, "сотрудник", "сотрудника", "сотрудников")} · ближайшая замена до ${LocalDate.parse(nearest).format(day)}"))
                }
            }
            val lowStock = consumableList(c.orgId).count { it.low }
            val woPending = one("SELECT COUNT(*) c FROM writeoffs WHERE org_id = ? AND decision = 'PENDING'", c.orgId) { it.getInt("c") } ?: 0
            val events = list("$eventSelect WHERE e.org_id = ? ORDER BY e.created_at DESC, e.id DESC LIMIT 8", c.orgId) { it.event() }
            DashboardDto(
                total = all.size, totalCost = all.sumOf { it.cost }, issued = issued.size,
                issuedPeople = issued.mapNotNull { it.holderId }.distinct().size,
                repair = all.count { it.status == AssetStatus.REPAIR }, overdue = overdue.size,
                overdueCost = overdue.sumOf { it.cost }, pendingReturns = pending, attention = attention, events = events,
                lowStock = lowStock, writeOffsPending = woPending,
            )
        }
    }

    // ---------------- Терминал ----------------

    fun identify(c: Caller, r: IdentifyRequest): EmployeeSession = db.tx {
        val code = r.code.trim()
        val badgeId = Codes.parseBadge(code)
        val userId = if (badgeId != null) {
            one("SELECT id FROM users WHERE id = ? AND org_id = ? AND active", badgeId, c.orgId) { it.getLong(1) }
                ?: badRequest("Бейдж не найден. Возможно, он от другой организации — обратитесь к кладовщику.")
        } else {
            if (code.length != 4 || !code.all(Char::isDigit)) badRequest("Введите 4 цифры PIN-кода или приложите бейдж")
            list("SELECT id, pin_hash FROM users WHERE org_id = ? AND active AND pin_hash IS NOT NULL", c.orgId) { it.getLong(1) to it.getString(2) }
                .firstOrNull { Passwords.verify(code, it.second) }?.first
                ?: badRequest("Неверный PIN-код. Попробуйте ещё раз или приложите бейдж.")
        }
        val user = userDto(userId)
        EmployeeSession(tokens.employee(user.id, c.orgId, user.role), user, mine(c.orgId, user.id), ppeList(c.orgId, user.id, false))
    }

    private fun Connection.mine(orgId: Long, userId: Long) =
        list("$assetSelect WHERE a.org_id = ? AND a.holder_id = ? AND a.status = 'ISSUED' ORDER BY a.due_at", orgId, userId) { it.asset() }

    fun mine(c: Caller) = db.tx { mine(c.orgId, c.userId) }

    fun lookup(c: Caller, r: LookupRequest): ScanResult = db.tx {
        if (Codes.parseCell(r.code) != null) return@tx ScanResult(ok = false, problem = "Это наклейка ячейки с расходниками", hint = "Расходники берут через плитку «Расходники» в меню.")
        if (Codes.parseBadge(r.code) != null) return@tx ScanResult(ok = false, problem = "Это бейдж сотрудника, а не инструмент", hint = "Отсканируйте наклейку на инструменте.")
        val inv = Codes.parseInv(r.code) ?: return@tx ScanResult(ok = false, problem = "Не удалось прочитать код «${r.code}»", hint = "Отсканируйте QR-код ещё раз или введите номер с наклейки.")
        val a = assetByInv(c.orgId, inv)
            ?: return@tx ScanResult(ok = false, problem = "Единица ${Codes.invText(inv)} не найдена", hint = "Проверьте номер на наклейке или обратитесь к кладовщику.")
        val mineNow = a.holderId == c.userId && a.status == AssetStatus.ISSUED
        if (r.purpose == "return") {
            return@tx if (mineNow) ScanResult(a, ok = true)
            else ScanResult(a, ok = false, problem = "${a.name} · ${a.inv} не числится за вами", hint = when (a.status) {
                AssetStatus.ISSUED -> "Она числится за: ${short(a.holderName ?: "")}. Сдать её может только он сам."
                AssetStatus.CHECK -> "Её уже вернули — она ждёт проверки кладовщиком."
                else -> "Она уже на складе — возвращать ничего не нужно."
            })
        }
        when {
            a.status == AssetStatus.AVAILABLE && !a.writeOffPending -> ScanResult(a, ok = true)
            mineNow -> ScanResult(a, ok = false, problem = "${a.name} уже числится за вами", hint = "Чтобы сдать её, вернитесь в меню и выберите «Вернуть».")
            else -> {
                val reason = if (a.writeOffPending) "оформлена на списание" else when (a.status) {
                    AssetStatus.ISSUED -> "сейчас у сотрудника ${short(a.holderName ?: "")}" + (a.dueAt?.let { ", вернёт до ${fmtDayTime(it)}" } ?: "")
                    AssetStatus.REPAIR -> "сейчас в ремонте" + (a.repairReason?.let { ": «$it»" } ?: "")
                    AssetStatus.CHECK -> "ждёт проверки кладовщиком после возврата"
                    AssetStatus.WRITTEN_OFF -> "списана"
                    else -> "недоступна"
                }
                // Замена — свободная единица того же типа: совпадает первое слово названия («Перфоратор …»).
                val type = a.name.substringBefore(' ').lowercase()
                val alt = list(
                    "$assetSelect WHERE a.org_id = ? AND a.category_id = ? AND a.status = 'AVAILABLE' AND a.id <> ? ORDER BY a.inv_no",
                    c.orgId, a.categoryId, a.id,
                ) { it.asset() }.firstOrNull { it.name.substringBefore(' ').lowercase() == type }
                ScanResult(
                    a, ok = false, problem = "${a.name} · ${a.inv} $reason",
                    hint = alt?.let { "Возьмите другую — свободна единица «${it.name}», ${it.inv}." }
                        ?: if (a.status == AssetStatus.CHECK) "Попросите кладовщика принять её — это займёт минуту." else "Свободной замены сейчас нет — обратитесь к кладовщику.",
                )
            }
        }
    }

    fun take(c: Caller, r: TakeRequest): OperationResult = db.tx {
        if (r.assetIds.isEmpty()) badRequest("Отсканируйте хотя бы одну единицу")
        if (r.dueAt <= clock()) badRequest("Срок возврата должен быть в будущем")
        val loc = one("SELECT name FROM locations WHERE id = ? AND org_id = ?", r.locationId, c.orgId) { it.getString(1) } ?: badRequest("Выберите объект")
        val who = userDto(c.userId).name
        val taken = r.assetIds.distinct().map { id ->
            val a = assetById(c.orgId, id)
            if (a.status != AssetStatus.AVAILABLE || a.writeOffPending) conflict("${a.name} (${a.inv}) уже недоступна — её только что взяли или отправили в ремонт")
            exec("UPDATE assets SET status = ?, holder_id = ?, location_id = ?, issued_at = ?, due_at = ? WHERE id = ?",
                AssetStatus.ISSUED, c.userId, r.locationId, clock(), r.dueAt, id)
            event(c.orgId, id, EventType.ISSUED, c.userId, "Взял ${short(who)} → $loc, вернуть до ${fmtDayTime(r.dueAt)}")
            assetById(c.orgId, id)
        }
        OperationResult(taken, "Выдано ${taken.size} ${units(taken.size)}")
    }

    fun giveBack(c: Caller, r: ReturnRequest): OperationResult = db.tx {
        if (r.assetIds.isEmpty()) badRequest("Выберите, что возвращаете")
        if (r.condition == Condition.ISSUES && r.comment.isBlank()) badRequest("Коротко опишите, что не так — кладовщику будет проще")
        val photo = r.photoBase64?.let { b64 -> runCatching { java.util.Base64.getDecoder().decode(b64) }.getOrElse { badRequest("Фото повреждено") } }
        if (photo != null && photo.size > MAX_FILE) badRequest("Фото больше 10 МБ")
        val who = userDto(c.userId).name
        val returned = r.assetIds.distinct().map { id ->
            val a = assetById(c.orgId, id)
            if (a.holderId != c.userId || a.status != AssetStatus.ISSUED) conflict("${a.name} (${a.inv}) не числится за вами")
            exec("UPDATE assets SET status = ? WHERE id = ?", AssetStatus.CHECK, id)
            exec("INSERT INTO pending_returns(asset_id, returned_by, returned_at, cond, note) VALUES (?, ?, ?, ?, ?)",
                id, c.userId, clock(), r.condition, r.comment.trim())
            if (photo != null) insert(
                "INSERT INTO attachments(org_id, asset_id, kind, name, mime, size, data, created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                c.orgId, id, "doc", "Фото замечания при возврате.jpg", "image/jpeg", photo.size.toLong(), photo, clock(), c.userId,
            )
            event(c.orgId, id, EventType.RETURNED, c.userId,
                "Вернул ${short(who)}: " + if (r.condition == Condition.OK) "исправна" else "есть замечания — «${r.comment.trim()}»")
            assetById(c.orgId, id)
        }
        OperationResult(returned, "Возвращено ${returned.size} ${units(returned.size)}. Кладовщик проверит и примет.")
    }

    // ---------------- Приёмка ----------------

    fun pending(c: Caller): List<PendingReturnDto> = db.tx {
        list(
            """SELECT p.asset_id, p.returned_by, p.returned_at, p.cond, p.note, u.name who
               FROM pending_returns p JOIN assets a ON a.id = p.asset_id JOIN users u ON u.id = p.returned_by
               WHERE a.org_id = ? ORDER BY CASE WHEN p.cond = 'ISSUES' THEN 0 ELSE 1 END, p.returned_at DESC""", c.orgId,
        ) { listOf(it.getLong(1), it.getLong(2), it.getLong(3), it.getString(4), it.getString(5), it.getString(6)) }
            .map { row ->
                PendingReturnDto(assetById(c.orgId, row[0] as Long), row[1] as Long, row[5] as String, row[2] as Long,
                    Condition.valueOf(row[3] as String), row[4] as String)
            }
    }

    fun accept(c: Caller, r: AcceptRequest): OperationResult = db.tx {
        val a = assetById(c.orgId, r.assetId)
        val p = one("SELECT cond, note FROM pending_returns WHERE asset_id = ?", a.id) { it.getString(1) to it.getString(2) }
            ?: conflict("${a.name} уже принята")
        val warehouse = one("SELECT id, name FROM locations WHERE org_id = ? AND kind = 'Склад' ORDER BY id", c.orgId) { it.getLong(1) to it.getString(2) }
            ?: one("SELECT id, name FROM locations WHERE org_id = ? ORDER BY id", c.orgId) { it.getLong(1) to it.getString(2) }!!
        exec("DELETE FROM pending_returns WHERE asset_id = ?", a.id)
        if (r.toRepair) {
            val reason = r.comment.ifBlank { p.second }.ifBlank { "Неисправность при приёмке" }
            exec("UPDATE assets SET location_id = ? WHERE id = ?", warehouse.first, a.id)
            openRepair(c.orgId, a.id, reason, "", false, null, c.userId)
            OperationResult(listOf(assetById(c.orgId, a.id)), "${a.name} отправлена в ремонт")
        } else {
            exec("UPDATE assets SET status = ?, holder_id = NULL, issued_at = NULL, due_at = NULL, location_id = ? WHERE id = ?",
                AssetStatus.AVAILABLE, warehouse.first, a.id)
            event(c.orgId, a.id, EventType.ACCEPTED, c.userId, "Принята на склад: ${warehouse.second}")
            OperationResult(listOf(assetById(c.orgId, a.id)), "${a.name} принята на склад")
        }
    }

    // ---------------- Перемещения ----------------

    fun moves(c: Caller): List<EventDto> = db.tx {
        list("$eventSelect WHERE e.org_id = ? AND e.ev_type = 'MOVED' ORDER BY e.created_at DESC, e.id DESC LIMIT 200", c.orgId) { it.event() }
    }

    // ---------------- Ремонт и ТО ----------------

    private fun Connection.openRepair(orgId: Long, assetId: Long, reason: String, contractor: String, planned: Boolean, expected: String?, actor: Long) {
        insert(
            "INSERT INTO repairs(org_id, asset_id, reason, contractor, planned, started_at, started_by, expected_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            orgId, assetId, reason, contractor, planned, clock(), actor, expected,
        )
        exec("UPDATE assets SET status = ?, holder_id = NULL, issued_at = NULL, due_at = NULL WHERE id = ?", AssetStatus.REPAIR, assetId)
        event(orgId, assetId, EventType.TO_REPAIR, actor,
            (if (planned) "Отправлена на плановое ТО" else "Отправлена в ремонт") + ": «$reason»" + (if (contractor.isNotBlank()) " · $contractor" else ""))
    }

    fun repairs(c: Caller): RepairsDto {
        val plan = assets(c, null, null, null, null).filter { it.nextServiceDate != null && it.status != AssetStatus.REPAIR }
            .sortedBy { it.nextServiceDate }
        return db.tx {
            val ids = list("SELECT id FROM repairs WHERE org_id = ? ORDER BY started_at DESC, id DESC LIMIT 60", c.orgId) { it.getLong(1) }
            val all = ids.map { repairById(c.orgId, it) }
            val yearStart = today().withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
            RepairsDto(
                active = all.filter { it.finishedAt == null },
                history = all.filter { it.finishedAt != null }.take(30),
                plan = plan,
                costThisYear = one("SELECT COALESCE(SUM(cost),0) s FROM repairs WHERE org_id = ? AND finished_at >= ?", c.orgId, yearStart) { it.getLong("s") } ?: 0,
            )
        }
    }

    private fun Connection.repairById(orgId: Long, id: Long): RepairDto {
        val row = one("SELECT r.id, r.asset_id, r.reason, r.contractor, r.planned, r.started_at, r.expected_date, r.finished_at, r.work, r.cost, COALESCE(u.name, 'Система') who FROM repairs r LEFT JOIN users u ON u.id = r.started_by WHERE r.id = ? AND r.org_id = ?", id, orgId) { rs ->
            listOf(rs.getLong("asset_id"), rs.getString("reason"), rs.getString("contractor"), rs.getBoolean("planned"), rs.getLong("started_at"),
                rs.getString("expected_date"), rs.longOrNull("finished_at"), rs.getString("work"), rs.getLong("cost"), rs.getString("who"))
        } ?: notFound("Ремонт не найден")
        return RepairDto(
            id = id, asset = assetById(orgId, row[0] as Long), reason = row[1] as String, contractor = row[2] as String,
            planned = row[3] as Boolean, startedAt = row[4] as Long, expectedDate = row[5] as String?, finishedAt = row[6] as Long?,
            work = row[7] as String, cost = row[8] as Long, startedBy = row[9] as String,
        )
    }

    fun startRepair(c: Caller, r: RepairStart): RepairDto = db.tx {
        val a = assetById(c.orgId, r.assetId)
        if (r.reason.isBlank()) badRequest("Укажите причину ремонта или вид обслуживания")
        if (a.status != AssetStatus.AVAILABLE) conflict(when (a.status) {
            AssetStatus.ISSUED -> "${a.name} сейчас у сотрудника — сначала её нужно вернуть"
            AssetStatus.CHECK -> "${a.name} ждёт приёмки — отправьте её в ремонт из «Приёмки»"
            AssetStatus.REPAIR -> "${a.name} уже в ремонте"
            else -> "${a.name} списана"
        })
        r.expectedDate?.let { if (runCatching { LocalDate.parse(it) }.isFailure) badRequest("Дата «$it» указана неверно") }
        openRepair(c.orgId, a.id, r.reason.trim(), r.contractor.trim(), r.planned, r.expectedDate, c.userId)
        val id = one("SELECT MAX(id) m FROM repairs WHERE asset_id = ?", a.id) { it.getLong("m") }!!
        repairById(c.orgId, id)
    }

    fun finishRepair(c: Caller, f: RepairFinish): OperationResult = db.tx {
        val r = repairById(c.orgId, f.repairId)
        if (r.finishedAt != null) conflict("Этот ремонт уже завершён")
        if (f.work.isBlank()) badRequest(if (f.fixed) "Коротко опишите, что сделано" else "Опишите, почему ремонт невозможен")
        if (f.cost < 0) badRequest("Стоимость не может быть отрицательной")
        f.nextServiceDate?.let { if (runCatching { LocalDate.parse(it) }.isFailure) badRequest("Дата следующего ТО указана неверно") }
        val costText = if (f.cost > 0) " · ${f.cost} ₽" else ""
        if (f.fixed) {
            exec("UPDATE repairs SET finished_at = ?, work = ?, cost = ? WHERE id = ?", clock(), f.work.trim(), f.cost, r.id)
            val warehouse = one("SELECT id FROM locations WHERE org_id = ? AND kind = 'Склад' ORDER BY id", c.orgId) { it.getLong(1) } ?: r.asset.locationId
            exec("UPDATE assets SET status = ?, location_id = ?, next_service = COALESCE(?, next_service) WHERE id = ?",
                AssetStatus.AVAILABLE, warehouse, f.nextServiceDate, r.asset.id)
            event(c.orgId, r.asset.id, EventType.REPAIRED, c.userId, "Ремонт завершён: ${f.work.trim()}$costText")
            OperationResult(listOf(assetById(c.orgId, r.asset.id)), "${r.asset.name} снова в наличии")
        } else {
            // Ремонт остаётся открытым (единица «В ремонте»), пока администратор не утвердит списание.
            exec("UPDATE repairs SET work = ?, cost = ? WHERE id = ?", f.work.trim(), f.cost, r.id)
            event(c.orgId, r.asset.id, EventType.REPAIRED, c.userId, "Ремонт невозможен: ${f.work.trim()}$costText")
            createWriteOff(c, r.asset, WriteOffReason.BREAKDOWN, f.work.trim())
            OperationResult(listOf(assetById(c.orgId, r.asset.id)),
                if (c.role == Role.ADMIN) "${r.asset.name} списана" else "Заявка на списание отправлена администратору")
        }
    }

    // ---------------- Списание ----------------

    private fun Connection.createWriteOff(c: Caller, a: AssetDto, reason: WriteOffReason, comment: String) {
        if (one("SELECT id FROM writeoffs WHERE asset_id = ? AND decision = 'PENDING'", a.id) { it.getLong(1) } != null)
            conflict("Заявка на списание «${a.name}» уже ждёт решения администратора")
        val id = insert(
            "INSERT INTO writeoffs(org_id, asset_id, reason, note, requested_by, requested_at, decision) VALUES (?, ?, ?, ?, ?, ?, ?)",
            c.orgId, a.id, reason, comment, c.userId, clock(), Decision.PENDING,
        )
        event(c.orgId, a.id, EventType.WRITE_OFF_REQUESTED, c.userId, "Оформлена на списание: ${reason.title}" + (if (comment.isNotBlank()) " — «$comment»" else ""))
        // Администратор сам себе заявку не утверждает — его решение и есть утверждение.
        if (c.role == Role.ADMIN) decide(c, id, true, "")
    }

    fun requestWriteOff(c: Caller, r: WriteOffRequest): OperationResult = db.tx {
        val a = assetById(c.orgId, r.assetId)
        if (a.status == AssetStatus.WRITTEN_OFF) conflict("${a.name} уже списана")
        if (a.status == AssetStatus.ISSUED && r.reason != WriteOffReason.LOSS) conflict("${a.name} сейчас у сотрудника — сначала её нужно вернуть. Если она утеряна, выберите причину «Утеря».")
        if (r.reason != WriteOffReason.WEAR && r.comment.isBlank()) badRequest("Коротко опишите, что случилось — это попадёт в акт списания")
        createWriteOff(c, a, r.reason, r.comment.trim())
        OperationResult(listOf(assetById(c.orgId, a.id)),
            if (c.role == Role.ADMIN) "${a.name} списана" else "Заявка на списание отправлена администратору")
    }

    private fun Connection.decide(c: Caller, id: Long, approve: Boolean, comment: String) {
        val row = one("SELECT asset_id, reason, note, decision FROM writeoffs WHERE id = ? AND org_id = ?", id, c.orgId) { rs ->
            listOf(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4))
        } ?: notFound("Заявка не найдена")
        if (row[3] != Decision.PENDING.name) conflict("По этой заявке уже есть решение")
        val assetId = row[0] as Long
        val reason = WriteOffReason.valueOf(row[1] as String)
        exec("UPDATE writeoffs SET decision = ?, decided_by = ?, decided_at = ? WHERE id = ?",
            if (approve) Decision.APPROVED else Decision.REJECTED, c.userId, clock(), id)
        if (approve) {
            exec("UPDATE assets SET status = ?, holder_id = NULL, issued_at = NULL, due_at = NULL WHERE id = ?", AssetStatus.WRITTEN_OFF, assetId)
            exec("UPDATE repairs SET finished_at = ?, work = CASE WHEN work = '' THEN 'Списана' ELSE work END WHERE asset_id = ? AND finished_at IS NULL", clock(), assetId)
            exec("DELETE FROM pending_returns WHERE asset_id = ?", assetId)
            event(c.orgId, assetId, EventType.WRITTEN_OFF, c.userId, "Списана: ${reason.title}" + ((row[2] as String).takeIf { it.isNotBlank() }?.let { " — «$it»" } ?: ""))
        } else {
            event(c.orgId, assetId, EventType.WRITE_OFF_REJECTED, c.userId, "Списание отклонено" + (if (comment.isNotBlank()) ": «$comment»" else ""))
        }
    }

    fun decideWriteOff(c: Caller, d: WriteOffDecision): OperationResult {
        if (c.role != Role.ADMIN) forbidden("Списание утверждает администратор")
        return db.tx {
            decide(c, d.id, d.approve, d.comment.trim())
            val assetId = one("SELECT asset_id FROM writeoffs WHERE id = ?", d.id) { it.getLong(1) }!!
            val a = assetById(c.orgId, assetId)
            OperationResult(listOf(a), if (d.approve) "${a.name} списана" else "Списание отклонено — ${a.name} остаётся в учёте")
        }
    }

    private fun Connection.writeOffList(orgId: Long, onlyPending: Boolean): List<WriteOffDto> =
        list(
            """SELECT w.id, w.asset_id, w.reason, w.note, w.requested_at, w.decision, w.decided_at, ru.name req, du.name dec
               FROM writeoffs w JOIN users ru ON ru.id = w.requested_by LEFT JOIN users du ON du.id = w.decided_by
               WHERE w.org_id = ?${if (onlyPending) " AND w.decision = 'PENDING'" else ""} ORDER BY w.requested_at DESC LIMIT 100""", orgId,
        ) { rs ->
            listOf(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getString(6), rs.longOrNull("decided_at"), rs.getString("req"), rs.getString("dec"))
        }.map { r ->
            WriteOffDto(r[0] as Long, assetById(orgId, r[1] as Long), WriteOffReason.valueOf(r[2] as String), r[3] as String, r[7] as String,
                r[4] as Long, Decision.valueOf(r[5] as String), r[8] as String?, r[6] as Long?)
        }

    fun writeOffs(c: Caller, onlyPending: Boolean) = db.tx { writeOffList(c.orgId, onlyPending) }

    // ---------------- Расходники ----------------

    private val consumableSelect = "SELECT k.*, l.name loc_name FROM consumables k JOIN locations l ON l.id = k.location_id"

    private fun ResultSet.consumable() = ConsumableDto(
        getLong("id"), Codes.cellCode(getLong("id")), getString("name"), getString("unit"), getLong("location_id"),
        getString("loc_name"), getInt("qty"), getInt("min_qty"), getLong("price"),
    )

    private fun Connection.consumableList(orgId: Long) =
        list("$consumableSelect WHERE k.org_id = ? ORDER BY k.name", orgId) { it.consumable() }

    private fun Connection.consumableById(orgId: Long, id: Long) =
        one("$consumableSelect WHERE k.org_id = ? AND k.id = ?", orgId, id) { it.consumable() } ?: notFound("Позиция не найдена")

    fun consumables(c: Caller) = db.tx { consumableList(c.orgId) }

    fun addConsumable(c: Caller, i: ConsumableInput): ConsumableDto = db.tx {
        if (i.name.isBlank()) badRequest("Укажите название")
        if (i.qty < 0 || i.minQty < 0 || i.price < 0) badRequest("Количество и цена не могут быть отрицательными")
        if (one("SELECT id FROM locations WHERE id = ? AND org_id = ?", i.locationId, c.orgId) { it.getLong(1) } == null) badRequest("Выберите место хранения")
        val id = insert("INSERT INTO consumables(org_id, name, unit, location_id, qty, min_qty, price) VALUES (?, ?, ?, ?, ?, ?, ?)",
            c.orgId, i.name.trim(), i.unit.trim().ifBlank { "шт" }, i.locationId, i.qty, i.minQty, i.price)
        if (i.qty > 0) consumableMove(c.orgId, id, i.qty, c.userId, null, "Начальный остаток")
        consumableById(c.orgId, id)
    }

    private fun Connection.consumableMove(orgId: Long, itemId: Long, delta: Int, userId: Long, locationId: Long?, note: String) {
        insert("INSERT INTO consumable_moves(org_id, item_id, delta, user_id, location_id, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
            orgId, itemId, delta, userId, locationId, note, clock())
    }

    fun stockIn(c: Caller, s: StockIn): ConsumableDto = db.tx {
        val k = consumableById(c.orgId, s.itemId)
        if (s.qty <= 0) badRequest("Укажите, сколько пришло")
        exec("UPDATE consumables SET qty = qty + ?, price = COALESCE(?, price) WHERE id = ?", s.qty, s.price, k.id)
        consumableMove(c.orgId, k.id, s.qty, c.userId, null, s.note.trim().ifBlank { "Приход" })
        consumableById(c.orgId, k.id)
    }

    fun consumableMoves(c: Caller, itemId: Long?) = db.tx {
        list(
            """SELECT m.id, m.item_id, k.name, k.unit, m.delta, COALESCE(u.name, 'Система') who, l.name loc, m.note, m.created_at
               FROM consumable_moves m JOIN consumables k ON k.id = m.item_id LEFT JOIN users u ON u.id = m.user_id LEFT JOIN locations l ON l.id = m.location_id
               WHERE m.org_id = ?${if (itemId != null) " AND m.item_id = $itemId" else ""} ORDER BY m.created_at DESC, m.id DESC LIMIT 50""", c.orgId,
        ) { rs ->
            ConsumableMoveDto(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getInt(5), rs.getString(6),
                rs.getString(7), rs.getString(8), rs.getLong(9))
        }
    }

    fun consumableLookup(c: Caller, code: String): ConsumableScan = db.tx {
        val id = Codes.parseCell(code)
            ?: return@tx ConsumableScan(ok = false, problem = if (Codes.parseInv(code) != null && Codes.parseBadge(code) == null) "Это наклейка инструмента, а не ячейки с расходниками" else "Не удалось прочитать код «$code»")
        val k = one("$consumableSelect WHERE k.org_id = ? AND k.id = ?", c.orgId, id) { it.consumable() }
            ?: return@tx ConsumableScan(ok = false, problem = "Ячейка не найдена — обратитесь к кладовщику")
        if (k.qty <= 0) ConsumableScan(k, ok = false, problem = "${k.name} закончились — сообщите кладовщику")
        else ConsumableScan(k, ok = true)
    }

    fun consumableTake(c: Caller, t: ConsumableTake): ConsumableDto = db.tx {
        val k = consumableById(c.orgId, t.itemId)
        if (t.qty <= 0) badRequest("Укажите количество")
        if (t.qty > k.qty) conflict("Осталось только ${k.qty} ${k.unit} — возьмите не больше")
        val loc = one("SELECT name FROM locations WHERE id = ? AND org_id = ?", t.locationId, c.orgId) { it.getString(1) } ?: badRequest("Выберите объект")
        exec("UPDATE consumables SET qty = qty - ? WHERE id = ?", t.qty, k.id)
        consumableMove(c.orgId, k.id, -t.qty, c.userId, t.locationId, "Взял ${short(userDto(c.userId).name)} → $loc")
        consumableById(c.orgId, k.id)
    }

    // ---------------- Телефон сотрудника ----------------

    private val inviteAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val random = java.security.SecureRandom()

    fun createInvite(c: Caller, employeeId: Long, r: InviteRequest): InviteDto = db.tx {
        val user = one("SELECT name, role_code FROM users WHERE id = ? AND org_id = ? AND active", employeeId, c.orgId) { it.getString(1) to it.getString(2) }
            ?: notFound("Сотрудник не найден")
        if (user.second != Role.EMPLOYEE.name) badRequest("Кладовщик и администратор входят в приложение по логину и паролю")
        if (!r.serverUrl.startsWith("http")) badRequest("Укажите адрес сервера, например http://192.168.1.10:8080")
        // Старые неиспользованные приглашения этого сотрудника больше не действуют
        exec("UPDATE device_invites SET used_at = ? WHERE user_id = ? AND used_at IS NULL", clock(), employeeId)
        val code = (1..10).map { inviteAlphabet[random.nextInt(inviteAlphabet.length)] }.joinToString("")
        val expires = clock() + 24 * 3_600_000L
        exec("INSERT INTO device_invites(code, org_id, user_id, created_by, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)",
            code, c.orgId, employeeId, c.userId, clock(), expires)
        InviteDto(code, Invite.payload(r.serverUrl, code), expires, user.first)
    }

    fun deviceLogin(r: DeviceLoginRequest): EmployeeSession = db.tx {
        val row = one("SELECT org_id, user_id, expires_at, used_at FROM device_invites WHERE code = ?", r.code.trim().uppercase()) { rs ->
            listOf(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.longOrNull("used_at"))
        } ?: badRequest("Приглашение не найдено. Попросите кладовщика показать новый QR-код.")
        if (row[3] != null) badRequest("Это приглашение уже использовано. Попросите кладовщика показать новый QR-код.")
        if ((row[2] as Long) < clock()) badRequest("Приглашение устарело — оно действует 24 часа. Попросите новый QR-код.")
        exec("UPDATE device_invites SET used_at = ? WHERE code = ?", clock(), r.code.trim().uppercase())
        val orgId = row[0] as Long; val userId = row[1] as Long
        val user = userDto(userId)
        EmployeeSession(tokens.device(userId, orgId, user.role), user, mine(orgId, userId), ppeList(orgId, userId, false))
    }

    /** Профиль сотрудника с телефона: кто он, что за ним числится, спецодежда. */
    fun employeeMe(c: Caller): EmployeeSession = db.tx {
        EmployeeSession("", userDto(c.userId), mine(c.orgId, c.userId), ppeList(c.orgId, c.userId, false))
    }

    // ---------------- Тарифы ----------------

    private fun Connection.orgPlan(orgId: Long): Plan =
        Plan.valueOf(one("SELECT plan_code FROM orgs WHERE id = ?", orgId) { it.getString(1) }!!)

    fun planInfo(c: Caller): PlanInfo = db.tx {
        val plan = orgPlan(c.orgId)
        PlanInfo(
            plan, PlanLimits.assets(plan), PlanLimits.employees(plan),
            one("SELECT COUNT(*) c FROM assets WHERE org_id = ? AND status <> 'WRITTEN_OFF'", c.orgId) { it.getInt("c") } ?: 0,
            one("SELECT COUNT(*) c FROM users WHERE org_id = ? AND active", c.orgId) { it.getInt("c") } ?: 0,
        )
    }

    fun changePlan(c: Caller, p: PlanChange): PlanInfo {
        if (c.role != Role.ADMIN) forbidden("Тариф меняет администратор")
        val info = planInfo(c)
        PlanLimits.assets(p.plan)?.let { if (info.assets > it) conflict("На тарифе «${p.plan.title}» — до $it единиц, а у вас ${info.assets}") }
        PlanLimits.employees(p.plan)?.let { if (info.employees > it) conflict("На тарифе «${p.plan.title}» — до $it сотрудников, а у вас ${info.employees}") }
        db.tx { exec("UPDATE orgs SET plan_code = ? WHERE id = ?", p.plan, c.orgId) }
        return planInfo(c)
    }

    // ---------------- Инвентаризация ----------------

    private fun Connection.inventoryById(orgId: Long, id: Long): InventoryDto {
        val head = one(
            """SELECT i.id, i.location_id, l.name loc, i.started_at, i.finished_at, u.name who
               FROM inventories i LEFT JOIN locations l ON l.id = i.location_id JOIN users u ON u.id = i.started_by
               WHERE i.id = ? AND i.org_id = ?""", id, orgId,
        ) { rs -> listOf(rs.getLong(1), rs.longOrNull("location_id"), rs.getString("loc"), rs.getLong("started_at"), rs.longOrNull("finished_at"), rs.getString("who")) }
            ?: notFound("Сверка не найдена")
        val items = list("SELECT asset_id, expected, found, found_at, resolution FROM inventory_items WHERE inventory_id = ?", id) { rs ->
            listOf(rs.getLong(1), rs.getBoolean(2), rs.getBoolean(3), rs.longOrNull("found_at"), rs.getString(5))
        }.map { r ->
            InventoryItemDto(assetById(orgId, r[0] as Long), r[1] as Boolean, r[2] as Boolean, r[3] as Long?, (r[4] as String?)?.let(InventoryResolution::valueOf))
        }.sortedWith(compareBy({ it.found }, { it.asset.name }))
        return InventoryDto(head[0] as Long, head[1] as Long?, (head[2] as String?) ?: "Все места", head[3] as Long, head[5] as String, head[4] as Long?, items)
    }

    fun inventories(c: Caller): List<InventoryDto> = db.tx {
        list("SELECT id FROM inventories WHERE org_id = ? ORDER BY started_at DESC LIMIT 30", c.orgId) { it.getLong(1) }.map { inventoryById(c.orgId, it) }
    }

    fun inventory(c: Caller, id: Long) = db.tx { inventoryById(c.orgId, id) }

    fun startInventory(c: Caller, s: InventoryStart): InventoryDto = db.tx {
        one("SELECT id FROM inventories WHERE org_id = ? AND finished_at IS NULL", c.orgId) { it.getLong(1) }?.let {
            conflict("Сверка уже идёт — завершите её, прежде чем начинать новую")
        }
        if (s.locationId != null && one("SELECT id FROM locations WHERE id = ? AND org_id = ?", s.locationId, c.orgId) { it.getLong(1) } == null) badRequest("Выберите место")
        val id = insert("INSERT INTO inventories(org_id, location_id, started_by, started_at) VALUES (?, ?, ?, ?)", c.orgId, s.locationId, c.userId, clock())
        val assets = list(
            "SELECT id FROM assets WHERE org_id = ? AND status <> 'WRITTEN_OFF'" + if (s.locationId != null) " AND location_id = ${s.locationId}" else "", c.orgId,
        ) { it.getLong(1) }
        assets.forEach { exec("INSERT INTO inventory_items(inventory_id, asset_id, expected, found) VALUES (?, ?, TRUE, FALSE)", id, it) }
        inventoryById(c.orgId, id)
    }

    fun inventoryScan(c: Caller, s: InventoryScan): InventoryScanResult = db.tx {
        val inv = inventoryById(c.orgId, s.inventoryId)
        if (inv.finishedAt != null) conflict("Эта сверка уже завершена")
        val num = Codes.parseInv(s.code)
        val a = if (Codes.parseBadge(s.code) != null || Codes.parseCell(s.code) != null || num == null) null else assetByInv(c.orgId, num)
        if (a == null || a.status == AssetStatus.WRITTEN_OFF) {
            return@tx InventoryScanResult(inv, if (a == null) "Код «${s.code}» не относится к единицам учёта" else "${a.name} уже списана — уберите её с полки", false)
        }
        val item = inv.items.firstOrNull { it.asset.id == a.id }
        val msg = when {
            item == null -> {
                exec("INSERT INTO inventory_items(inventory_id, asset_id, expected, found, found_at) VALUES (?, ?, FALSE, TRUE, ?)", inv.id, a.id, clock())
                "${a.name} · ${a.inv} числится в «${a.locationName}» — отмечена как лежащая не на своём месте"
            }
            item.found -> "${a.name} уже отмечена"
            else -> {
                exec("UPDATE inventory_items SET found = TRUE, found_at = ? WHERE inventory_id = ? AND asset_id = ?", clock(), inv.id, a.id)
                "Найдено: ${a.name} · ${a.inv}"
            }
        }
        InventoryScanResult(inventoryById(c.orgId, inv.id), msg, item == null || !item.found)
    }

    fun resolveInventory(c: Caller, r: InventoryResolve): InventoryDto = db.tx {
        val inv = inventoryById(c.orgId, r.inventoryId)
        if (inv.finishedAt != null) conflict("Эта сверка уже завершена")
        if (r.resolution == InventoryResolution.MOVE_HERE && inv.locationId == null) badRequest("При сверке всех мест перемещать некуда")
        if (exec("UPDATE inventory_items SET resolution = ? WHERE inventory_id = ? AND asset_id = ?", r.resolution, inv.id, r.assetId) == 0) notFound("Единицы нет в этой сверке")
        inventoryById(c.orgId, inv.id)
    }

    fun finishInventory(c: Caller, id: Long): InventoryDto = db.tx {
        val inv = inventoryById(c.orgId, id)
        if (inv.finishedAt != null) conflict("Эта сверка уже завершена")
        val open = (inv.missing + inv.misplaced).filter { it.resolution == null }
        if (open.isNotEmpty()) badRequest("Решите, что делать с расхождениями: осталось ${open.size}")
        inv.misplaced.forEach { it ->
            if (it.resolution == InventoryResolution.MOVE_HERE && inv.locationId != null && it.asset.status != AssetStatus.ISSUED) {
                exec("UPDATE assets SET location_id = ? WHERE id = ?", inv.locationId, it.asset.id)
                event(c.orgId, it.asset.id, EventType.MOVED, c.userId, "Перемещена: ${it.asset.locationName} → ${inv.locationName} (по итогам сверки)")
            }
        }
        inv.missing.forEach {
            when (it.resolution) {
                InventoryResolution.LOSS -> if (!it.asset.writeOffPending) createWriteOff(c, it.asset, WriteOffReason.LOSS, "Не найдена при инвентаризации (${inv.locationName})")
                else -> event(c.orgId, it.asset.id, EventType.INVENTORY_MISSING, c.userId, "Не найдена при сверке «${inv.locationName}», оставлена в учёте")
            }
        }
        exec("UPDATE inventories SET finished_at = ? WHERE id = ?", clock(), id)
        inventoryById(c.orgId, id)
    }

    // ---------------- Спецодежда и СИЗ ----------------

    private fun Connection.ppeList(orgId: Long, userId: Long?, history: Boolean): List<PpeDto> =
        list(
            """SELECT p.*, u.name who FROM ppe_issues p JOIN users u ON u.id = p.user_id
               WHERE p.org_id = ?${if (userId != null) " AND p.user_id = $userId" else ""} AND p.replaced_at IS ${if (history) "NOT NULL" else "NULL"}
               ORDER BY p.due_date""", orgId,
        ) { rs ->
            val due = LocalDate.parse(rs.getString("due_date"))
            PpeDto(
                rs.getLong("id"), rs.getLong("user_id"), rs.getString("who"), rs.getString("name"), rs.getString("size"),
                rs.getLong("issued_at"), rs.getInt("wear_months"), rs.getString("due_date"), rs.getLong("cost"), rs.longOrNull("replaced_at"),
                dueSoon = !history && !due.isBefore(today()) && !due.isAfter(today().plusDays(14)),
                overdue = !history && due.isBefore(today()),
            )
        }

    fun ppeAll(c: Caller) = db.tx { ppeList(c.orgId, null, false) }

    fun employeeCard(c: Caller, userId: Long): EmployeeCardDto {
        val emp = employees(c).firstOrNull { it.id == userId } ?: notFound("Сотрудник не найден")
        return db.tx {
            EmployeeCardDto(
                emp,
                list("$assetSelect WHERE a.org_id = ? AND a.holder_id = ? AND a.status IN ('ISSUED','CHECK') ORDER BY a.due_at", c.orgId, userId) { it.asset() },
                ppeList(c.orgId, userId, false),
                ppeList(c.orgId, userId, true),
            )
        }
    }

    fun issuePpe(c: Caller, i: PpeIssue): EmployeeCardDto {
        db.tx {
            if (i.name.isBlank()) badRequest("Укажите, что выдаёте")
            if (i.wearMonths !in 1..60) badRequest("Срок носки — от 1 до 60 месяцев")
            if (one("SELECT id FROM users WHERE id = ? AND org_id = ?", i.userId, c.orgId) { it.getLong(1) } == null) notFound("Сотрудник не найден")
            if (i.replacesId != null) {
                val n = exec("UPDATE ppe_issues SET replaced_at = ? WHERE id = ? AND user_id = ? AND replaced_at IS NULL", clock(), i.replacesId, i.userId)
                if (n == 0) conflict("Заменяемая вещь не найдена или уже заменена")
            }
            insert(
                "INSERT INTO ppe_issues(org_id, user_id, name, size, issued_at, issued_by, wear_months, due_date, cost) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                c.orgId, i.userId, i.name.trim(), i.size.trim(), clock(), c.userId, i.wearMonths, today().plusMonths(i.wearMonths.toLong()).toString(), i.cost,
            )
        }
        return employeeCard(c, i.userId)
    }

    // ---------------- Отчёты ----------------

    fun report(c: Caller, from: String, to: String): ReportDto {
        val f = runCatching { LocalDate.parse(from) }.getOrElse { badRequest("Неверная дата начала периода") }
        val t = runCatching { LocalDate.parse(to) }.getOrElse { badRequest("Неверная дата конца периода") }
        if (t.isBefore(f)) badRequest("Конец периода раньше начала")
        val fromMs = f.atStartOfDay(zone).toInstant().toEpochMilli()
        val toMs = t.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val all = assets(c, null, null, null, null)
        val repairsAll = repairs(c).history
        return db.tx {
            val byEmp = all.filter { it.holderId != null && (it.status == AssetStatus.ISSUED || it.status == AssetStatus.CHECK) }.groupBy { it.holderName ?: "" }
            val losses = writeOffList(c.orgId, false).filter { it.decision == Decision.APPROVED && (it.decidedAt ?: 0) in fromMs until toMs }
            val spent = list(
                """SELECT k.name, k.unit, k.price, -SUM(m.delta) q FROM consumable_moves m JOIN consumables k ON k.id = m.item_id
                   WHERE m.org_id = ? AND m.delta < 0 AND m.created_at >= ? AND m.created_at < ? GROUP BY k.name, k.unit, k.price ORDER BY q DESC""",
                c.orgId, fromMs, toMs,
            ) { rs -> ReportRow(rs.getString(1), rs.getInt("q"), rs.getInt("q") * rs.getLong("price"), rs.getString("unit")) }
            val rep = repairsAll.filter { (it.finishedAt ?: 0) in fromMs until toMs }
            ReportDto(
                from = f.toString(), to = t.toString(), totalCount = all.size, totalCost = all.sumOf { it.cost },
                byLocation = all.groupBy { it.locationName }.map { (k, v) -> ReportRow(k, v.size, v.sumOf { it.cost }) }.sortedByDescending { it.sum },
                byEmployee = byEmp.map { (k, v) ->
                    val od = v.count { it.overdue }
                    ReportRow(k, v.size, v.sumOf { it.cost }, if (od > 0) "просрочено: $od" else "")
                }.sortedByDescending { it.sum },
                overdue = all.filter { it.overdue },
                losses = losses, lossesCost = losses.sumOf { it.asset.cost },
                consumablesSpent = spent, consumablesCost = spent.sumOf { it.sum },
                repairs = rep, repairsCost = rep.sumOf { it.cost },
            )
        }
    }

    // ---------------- Фото и документы ----------------

    fun attachments(c: Caller, assetId: Long) = db.tx {
        assetById(c.orgId, assetId)
        list(
            "SELECT t.id, t.asset_id, t.kind, t.name, t.mime, t.size, t.created_at, COALESCE(u.name, '') who FROM attachments t LEFT JOIN users u ON u.id = t.created_by WHERE t.org_id = ? AND t.asset_id = ? ORDER BY t.created_at DESC",
            c.orgId, assetId,
        ) { rs -> AttachmentDto(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getLong(6), rs.getLong(7), rs.getString(8)) }
    }

    fun upload(c: Caller, assetId: Long, u: AttachmentUpload): AttachmentDto {
        val bytes = runCatching { java.util.Base64.getDecoder().decode(u.base64) }.getOrElse { badRequest("Файл повреждён") }
        if (bytes.isEmpty()) badRequest("Файл пустой")
        if (bytes.size > MAX_FILE) badRequest("Файл больше 10 МБ — уменьшите его или сохраните в другом формате")
        if (u.kind !in setOf("photo", "doc")) badRequest("Неизвестный тип файла")
        if (u.kind == "photo" && !u.mime.startsWith("image/")) badRequest("Для фото подойдут JPG или PNG")
        val id = db.tx {
            val a = assetById(c.orgId, assetId)
            val id = insert(
                "INSERT INTO attachments(org_id, asset_id, kind, name, mime, size, data, created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                c.orgId, a.id, u.kind, u.name.take(300), u.mime.take(100), bytes.size.toLong(), bytes, clock(), c.userId,
            )
            event(c.orgId, a.id, EventType.FILE_ADDED, c.userId, if (u.kind == "photo") "Добавлено фото" else "Добавлен документ «${u.name}»")
            id
        }
        return attachments(c, assetId).first { it.id == id }
    }

    fun attachmentData(c: Caller, id: Long): Triple<String, String, ByteArray> = db.tx {
        one("SELECT name, mime, data FROM attachments WHERE id = ? AND org_id = ?", id, c.orgId) { Triple(it.getString(1), it.getString(2), it.getBytes(3)) }
            ?: notFound("Файл не найден")
    }

    // ---------------- Форматирование ----------------

    private fun fmtDayTime(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).let { t ->
        when (t.toLocalDate()) {
            today() -> "сегодня в " + t.toLocalTime().toString().take(5)
            today().plusDays(1) -> "завтра в " + t.toLocalTime().toString().take(5)
            else -> dayTime.format(t)
        }
    }

    private fun fmtDay(ms: Long) = day.format(Instant.ofEpochMilli(ms).atZone(zone))

    private fun daysUntil(date: String): String {
        val d = java.time.temporal.ChronoUnit.DAYS.between(today(), LocalDate.parse(date)).toInt()
        return when {
            d < 0 -> "просрочено на ${-d} ${plural(-d, "день", "дня", "дней")}"
            d == 0 -> "сегодня"
            d == 1 -> "завтра"
            else -> "через $d ${plural(d, "день", "дня", "дней")}"
        }
    }

    companion object {
        const val MAX_FILE = 10 * 1024 * 1024
        val DEFAULT_CATEGORIES = listOf(
            Triple("Электроинструмент", AssetKind.TOOL, listOf("Мощность", "Комплект")),
            Triple("Ручной инструмент", AssetKind.TOOL, emptyList()),
            Triple("Измерительный инструмент", AssetKind.TOOL, listOf("Дата поверки")),
            Triple("Техника", AssetKind.VEHICLE, listOf("Моточасы")),
            Triple("Транспорт", AssetKind.VEHICLE, listOf("Госномер", "Пробег, км", "Страховка до")),
            Triple("Спецодежда и СИЗ", AssetKind.PPE, listOf("Размер")),
            Triple("Инвентарь", AssetKind.TOOL, emptyList()),
        )

        fun plural(n: Int, one: String, few: String, many: String): String {
            val m10 = n % 10
            val m100 = n % 100
            return when {
                m10 == 1 && m100 != 11 -> one
                m10 in 2..4 && m100 !in 12..14 -> few
                else -> many
            }
        }

        fun units(n: Int) = plural(n, "единица", "единицы", "единиц")

        /** «Смирнов Алексей Викторович» → «Смирнов А. В.» */
        fun short(name: String): String {
            val p = name.trim().split(Regex("\\s+"))
            return if (p.size < 2) name else p[0] + " " + p.drop(1).joinToString(" ") { it.first() + "." }
        }
    }
}
