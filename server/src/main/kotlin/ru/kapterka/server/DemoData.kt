package ru.kapterka.server

import ru.kapterka.shared.AssetStatus
import ru.kapterka.shared.Condition
import ru.kapterka.shared.Decision
import ru.kapterka.shared.WriteOffReason
import ru.kapterka.shared.EventType
import ru.kapterka.shared.Plan
import ru.kapterka.shared.Role
import java.sql.Connection
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Демо-организация для показа и разработки. Создаётся, только если база пустая
 * и не задано KAPTERKA_DEMO=false.
 *
 * Учётные данные демо (только для учебной демонстрации):
 *   администратор — логин admin, пароль demo1234
 *   кладовщик     — логин sklad, пароль demo1234
 *   PIN-коды сотрудников на терминале: Смирнов — 1111, Петров — 2222, Кузнецов — 3333
 */
object DemoData {
    const val DEMO_PASSWORD = "demo1234"

    fun seedIfEmpty(db: Db) = db.tx {
        if ((one("SELECT COUNT(*) c FROM orgs") { it.getInt("c") } ?: 0) > 0) return@tx
        seed(this)
    }

    private fun seed(c: Connection) = with(c) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        fun at(daysAgo: Long, h: Int, m: Int) = today.minusDays(daysAgo).atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()

        val org = insert("INSERT INTO orgs(name, plan_code, created_at) VALUES (?, ?, ?)", "ООО «СтройМастер»", Plan.BUSINESS, at(60, 9, 0))
        fun user(name: String, role: Role, title: String, login: String? = null, pin: String? = null) = insert(
            "INSERT INTO users(org_id, name, role_code, job_title, login, pass_hash, pin_hash) VALUES (?, ?, ?, ?, ?, ?, ?)",
            org, name, role, title, login, login?.let { Passwords.hash(DEMO_PASSWORD) }, pin?.let(Passwords::hashPin),
        )
        val admin = user("Алексеева Дарья Сергеевна", Role.ADMIN, "Руководитель", "admin")
        val keeper = user("Иванова Мария Игоревна", Role.STOREKEEPER, "Кладовщик", "sklad")
        val smirnov = user("Смирнов Алексей Викторович", Role.EMPLOYEE, "Монтажник", pin = "1111")
        val petrov = user("Петров Кирилл Николаевич", Role.EMPLOYEE, "Электрик", pin = "2222")
        user("Кузнецов Олег Павлович", Role.EMPLOYEE, "Сварщик", pin = "3333")

        fun loc(name: String, kind: String) = insert("INSERT INTO locations(org_id, name, kind) VALUES (?, ?, ?)", org, name, kind)
        val store = loc("Склад на Промышленной", "Склад")
        val lenina = loc("Объект «Ленина, 12»", "Объект")
        val sadovaya = loc("Объект «Садовая, 3»", "Объект")
        val service = loc("Сервис «Мастер»", "Сервис")

        val cats = Store.DEFAULT_CATEGORIES.associate { (name, kind, fields) ->
            name to insert("INSERT INTO categories(org_id, name, kind, fields) VALUES (?, ?, ?, ?)", org, name, kind, fields.joinToString("\n"))
        }

        var inv = 0
        fun event(asset: Long, type: EventType, actor: Long, msg: String, time: Long) =
            insert("INSERT INTO events(org_id, asset_id, ev_type, actor_id, message, created_at) VALUES (?, ?, ?, ?, ?, ?)", org, asset, type, actor, msg, time)
        fun asset(
            name: String, model: String, cat: String, cost: Long, status: AssetStatus = AssetStatus.AVAILABLE, location: Long = store,
            holder: Long? = null, issuedAt: Long? = null, dueAt: Long? = null, serial: String = "", purchase: String? = null,
            warranty: String? = null, nextService: String? = null, extra: String = "{}", invNo: Int = ++inv,
        ): Long {
            inv = maxOf(inv, invNo)
            val id = insert(
                """INSERT INTO assets(org_id, inv_no, name, model, serial_no, category_id, location_id, holder_id, status, cost,
                     purchase_date, warranty_until, next_service, issued_at, due_at, extra, created_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                org, invNo, name, model, serial, cats.getValue(cat), location, holder, status, cost, purchase, warranty, nextService,
                issuedAt, dueAt, extra, at(45, 10, 0),
            )
            event(id, EventType.CREATED, keeper, "Добавлена в учёт", at(45, 10, 0))
            return id
        }

        // «Сегодня до 18:00»; если демо запускают вечером — через 2 часа, чтобы не появилось лишней просрочки
        val todayEvening = maxOf(today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), now + 2 * 3_600_000)
        val perf = asset("Перфоратор Bosch GBH 2-26", "GBH 2-26 DRE", "Электроинструмент", 14_900, AssetStatus.ISSUED, lenina, smirnov,
            at(0, 8, 31), todayEvening, "611253708-0042", "2025-02-03", "2027-02-03", today.plusDays(3).toString(),
            """{"Мощность":"800 Вт","Комплект":"Кейс, 3 бура, ограничитель"}""", invNo = 482)
        event(perf, EventType.ISSUED, smirnov, "Взял Смирнов А. В. → Объект «Ленина, 12», вернуть до сегодня в 18:00", at(0, 8, 31))

        val level = asset("Лазерный уровень ADA Cube", "Cube 360", "Измерительный инструмент", 8_200, AssetStatus.ISSUED, lenina, smirnov,
            at(5, 9, 10), at(2, 18, 0), invNo = 211)
        event(level, EventType.ISSUED, smirnov, "Взял Смирнов А. В. → Объект «Ленина, 12»", at(5, 9, 10))

        val drill = asset("Шуруповёрт Makita DDF485", "DDF485Z", "Электроинструмент", 18_500, AssetStatus.ISSUED, sadovaya, petrov,
            at(0, 16, 5), today.plusDays(2).atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), invNo = 390)
        event(drill, EventType.ISSUED, petrov, "Взял Петров К. Н. → Объект «Садовая, 3»", at(0, 16, 5))

        val gen = asset("Генератор Huter DY6500L", "DY6500L", "Техника", 62_000, nextService = today.plusDays(3).toString(),
            extra = """{"Моточасы":"296"}""", invNo = 45)
        event(gen, EventType.EDITED, admin, "Плановое ТО каждые 100 моточасов", at(10, 11, 0))

        val makita = asset("Перфоратор Makita HR2470", "HR2470", "Электроинструмент", 12_300, AssetStatus.REPAIR, service, invNo = 317)
        insert("INSERT INTO repairs(org_id, asset_id, reason, contractor, planned, started_at, started_by, expected_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            org, makita, "Не держит патрон", "Сервис «Мастер»", false, at(3, 15, 0), keeper, today.plusDays(7).toString())
        event(makita, EventType.TO_REPAIR, keeper, "Отправлена в ремонт: «Не держит патрон» · Сервис «Мастер»", at(3, 15, 0))

        // Возврат с замечанием — ждёт приёмки
        val grinder = asset("Болгарка Интерскол УШМ-125", "УШМ-125/1100Э", "Электроинструмент", 5_400, AssetStatus.CHECK, lenina, smirnov,
            at(1, 8, 0), at(0, 18, 0), invNo = 276)
        exec("INSERT INTO pending_returns(asset_id, returned_by, returned_at, cond, note) VALUES (?, ?, ?, ?, ?)",
            grinder, smirnov, minOf(now, at(0, 17, 42)), Condition.ISSUES, "Сильно греется, искрит щётка")
        event(grinder, EventType.RETURNED, smirnov, "Вернул Смирнов А. В.: есть замечания — «Сильно греется, искрит щётка»", minOf(now, at(0, 17, 42)))

        val ext = asset("Удлинитель на катушке, 30 м", "Союз УСС-130", "Инвентарь", 3_100, AssetStatus.CHECK, sadovaya, petrov,
            at(0, 9, 0), at(0, 18, 0), invNo = 127)
        exec("INSERT INTO pending_returns(asset_id, returned_by, returned_at, cond, note) VALUES (?, ?, ?, ?, ?)",
            ext, petrov, minOf(now, at(0, 17, 18)), Condition.OK, "")
        event(ext, EventType.RETURNED, petrov, "Вернул Петров К. Н.: исправна", minOf(now, at(0, 17, 18)))

        asset("Газель NEXT", "А 123 ВС 50", "Транспорт", 2_150_000, extra = """{"Госномер":"А 123 ВС 50","Пробег, км":"84 210"}""", invNo = 3)
        val ladder = asset("Стремянка алюминиевая, 7 ступеней", "", "Инвентарь", 6_700, invNo = 158)
        event(ladder, EventType.MOVED, keeper, "Перемещена: Объект «Садовая, 3» → Склад на Промышленной", at(2, 16, 40))
        event(gen, EventType.MOVED, keeper, "Перемещена: Объект «Ленина, 12» → Склад на Промышленной", at(6, 9, 30))
        asset("Перфоратор Bosch GBH 2-26", "GBH 2-26 DRE", "Электроинструмент", 14_900, invNo = 483,
            extra = """{"Мощность":"800 Вт"}""")
        asset("Шуруповёрт Makita DDF485", "DDF485Z", "Электроинструмент", 18_500, invNo = 391)
        asset("Набор ключей Jonnesway, 94 предмета", "S04H52494S", "Ручной инструмент", 9_800, invNo = 512)
        val welder = asset("Сварочный инвертор Ресанта САИ-250", "САИ-250", "Электроинструмент", 11_600, invNo = 230)
        // Заявка на списание от кладовщика — ждёт решения администратора
        exec("INSERT INTO writeoffs(org_id, asset_id, reason, note, requested_by, requested_at, decision) VALUES (?, ?, ?, ?, ?, ?, ?)",
            org, welder, WriteOffReason.WEAR, "Не держит дугу, ремонт дороже нового", keeper, at(1, 11, 20), Decision.PENDING)
        event(welder, EventType.WRITE_OFF_REQUESTED, keeper, "Оформлена на списание: Износ — «Не держит дугу, ремонт дороже нового»", at(1, 11, 20))

        // Прошлый ремонт — для истории и затрат
        val oldRepair = insert("INSERT INTO repairs(org_id, asset_id, reason, contractor, planned, started_at, started_by, finished_at, work, cost) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            org, gen, "Плановое ТО 200 моточасов", "Своими силами", true, at(30, 9, 0), keeper, at(29, 17, 0), "Замена масла и свечи", 1_850)
        event(gen, EventType.REPAIRED, keeper, "Ремонт завершён: Замена масла и свечи · 1850 ₽", at(29, 17, 0))
        check(oldRepair > 0)

        // Расходники: позиция «Диски отрезные» ниже минимума — появится напоминание
        // Приход + последующий расход должны сходиться с остатком
        fun cons(name: String, unit: String, qty: Int, min: Int, price: Long, spent: Int = 0): Long {
            val id = insert("INSERT INTO consumables(org_id, name, unit, location_id, qty, min_qty, price) VALUES (?, ?, ?, ?, ?, ?, ?)",
                org, name, unit, store, qty, min, price)
            insert("INSERT INTO consumable_moves(org_id, item_id, delta, user_id, note, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                org, id, qty + spent, keeper, "Приход", at(20, 10, 0))
            return id
        }
        val discs = cons("Диски отрезные по металлу 125 мм", "шт", 8, 20, 45, spent = 10)
        insert("INSERT INTO consumable_moves(org_id, item_id, delta, user_id, location_id, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
            org, discs, -10, petrov, sadovaya, "Взял Петров К. Н. → Объект «Садовая, 3»", at(0, 15, 12))
        cons("Свёрла по бетону 8 мм", "шт", 35, 10, 120)
        cons("Перчатки х/б с ПВХ", "пар", 120, 40, 35)
        cons("Саморезы по дереву 3,5×35", "шт", 1200, 500, 1)
        cons("Пена монтажная 750 мл", "бал.", 14, 6, 520)

        // Спецодежда и СИЗ: дата выдачи подобрана так, чтобы у двоих срок замены был в ближайшие 2 недели
        val kuznetsov = one("SELECT id FROM users WHERE org_id = ? AND name LIKE 'Кузнецов%'", org) { it.getLong(1) }!!
        fun ppe(user: Long, name: String, size: String, months: Int, dueInDays: Long, cost: Long) {
            val due = today.plusDays(dueInDays)
            val issued = due.minusMonths(months.toLong()).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            insert("INSERT INTO ppe_issues(org_id, user_id, name, size, issued_at, issued_by, wear_months, due_date, cost) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                org, user, name, size, issued, keeper, months, due.toString(), cost)
        }
        ppe(smirnov, "Куртка рабочая утеплённая", "52", 24, 480, 4_200)
        ppe(smirnov, "Ботинки рабочие с металлическим подноском", "43", 12, 120, 3_600)
        ppe(petrov, "Костюм рабочий летний", "50", 12, 10, 2_900)
        ppe(petrov, "Каска защитная", "универсальный", 24, 300, 650)
        ppe(kuznetsov, "Костюм сварщика брезентовый", "54", 12, 5, 5_400)
        ppe(kuznetsov, "Щиток сварщика", "универсальный", 24, 400, 1_100)

        // Прошлая инвентаризация склада — для истории
        val pastInventory = insert("INSERT INTO inventories(org_id, location_id, started_by, started_at, finished_at) VALUES (?, ?, ?, ?, ?)",
            org, store, keeper, at(14, 10, 0), at(14, 11, 5))
        list("SELECT id FROM assets WHERE org_id = ? AND location_id = ? AND status = 'AVAILABLE'", org, store) { it.getLong(1) }.forEach {
            exec("INSERT INTO inventory_items(inventory_id, asset_id, expected, found, found_at) VALUES (?, ?, TRUE, TRUE, ?)", pastInventory, it, at(14, 10, 30))
        }
        asset("Куртка рабочая утеплённая", "", "Спецодежда и СИЗ", 4_200, extra = """{"Размер":"52"}""", invNo = 601)
        asset("Лазерный уровень ADA Cube", "Cube 360", "Измерительный инструмент", 8_200, invNo = 212)
    }
}
