package ru.kapterka.desktop.dev

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import ru.kapterka.desktop.*
import ru.kapterka.shared.LoginRequest
import ru.kapterka.shared.OperationResult
import java.io.File

/**
 * Снимки экранов настоящего приложения без окна: экраны рисуются в PNG с данными с работающего сервера.
 * Нужен запущенный сервер с демо-данными. Запуск: gradlew :desktopApp:screenshots
 * Аргументы: [папка для PNG] [адрес сервера] [логин] [пароль] [PIN сотрудника]
 */
fun main(args: Array<String>) {
    fixUnixDomainTmpDir()
    val out = File(args.getOrElse(0) { "build/screenshots" }).apply { mkdirs() }
    val state = AppState()
    state.api.baseUrl = args.getOrElse(1) { "http://localhost:8080" }
    val login = args.getOrElse(2) { "sklad" }
    val password = args.getOrElse(3) { "demo1234" }
    val pin = args.getOrElse(4) { "1111" }

    fun shot(name: String, width: Int = 1440, height: Int = 900, setup: () -> Unit = {}, afterStart: () -> Unit = {}) {
        setup()
        val scene = ImageComposeScene(width, height, Density(1f)) { App(state) }
        repeat(6) { scene.render(System.nanoTime()); Thread.sleep(250) }
        afterStart()
        repeat(12) { scene.render(System.nanoTime()); Thread.sleep(250) }
        val img = scene.render(System.nanoTime())
        File(out, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        println("Снимок: $name.png")
    }

    state.screen = Screen.Connect
    shot("00-podklyuchenie")
    state.screen = Screen.Login
    shot("01-vhod")

    val session = runBlocking { state.api.login(LoginRequest(login, password)) }
    state.signedIn(session)
    shot("02-glavnaya", setup = { state.open(Section.HOME) })
    shot("03-katalog", setup = { state.open(Section.CATALOG) })
    val firstIssued = runBlocking { state.api.assets() }.first { it.holderId != null && it.extra.isNotEmpty() }
    shot("04-kartochka", setup = { state.openAsset(firstIssued.id) })
    shot("05-priyomka", setup = { state.open(Section.ACCEPTANCE) })
    shot("06-sotrudniki", setup = { state.open(Section.EMPLOYEES) })
    shot("07-nastroyki", setup = { state.open(Section.SETTINGS) })
    shot("08-inventarizaciya", setup = { state.open(Section.INVENTORY) })
    shot("19-otchyoty", setup = { state.open(Section.REPORTS) })
    val people = runBlocking { state.api.employees() }
    val kuz = people.first { it.name.startsWith("Кузнецов") }
    val smirnov = people.first { it.name.startsWith("Смирнов") }
    shot("20-sotrudnik-siz", setup = { state.openEmployee(kuz.id) })
    shot("22-podklyuchit-telefon", setup = { state.openEmployee(smirnov.id); state.phoneInvite = true })

    // Образцы документов: PDF-акты (+ первая страница в PNG для проверки) и Excel
    val orgName = session.org.name
    val card = runBlocking { state.api.employeeCard(smirnov.id) }
    val pastInv = runBlocking { state.api.inventories() }.first()
    val rep = runBlocking { state.api.report(java.time.LocalDate.now().minusMonths(1).toString(), java.time.LocalDate.now().toString()) }
    val docs = File(out, "docs").apply { mkdirs() }
    fun pdf(name: String, block: (File) -> Unit) {
        val f = File(docs, "$name.pdf"); block(f)
        org.apache.pdfbox.Loader.loadPDF(f).use { d ->
            val img = org.apache.pdfbox.rendering.PDFRenderer(d).renderImageWithDPI(0, 80f)
            javax.imageio.ImageIO.write(img, "png", File(out, "doc-$name.png"))
        }
        println("Документ: $name.pdf")
    }
    pdf("akt-zakrepleniya") { f ->
        ru.kapterka.desktop.data.Docs.write(f, "Акт о закреплении имущества", orgName,
            listOf("Сотрудник" to card.employee.name, "Должность" to card.employee.position),
            listOf(
                ru.kapterka.desktop.data.DocTable(listOf("Инв. номер", "Наименование", "Объект", "Вернуть до", "Стоимость"), listOf(0.14f, 0.36f, 0.20f, 0.16f, 0.14f),
                    card.assets.map { listOf(it.inv, it.name, it.locationName, it.dueAt?.let(ru.kapterka.desktop.data.Fmt::abs) ?: "", ru.kapterka.desktop.data.Fmt.money(it.cost)) }, setOf(4), "Инструмент и оборудование"),
                ru.kapterka.desktop.data.DocTable(listOf("Наименование", "Размер", "Носка до", "Стоимость"), listOf(0.46f, 0.14f, 0.26f, 0.14f),
                    card.ppe.map { listOf(it.name, it.size, ru.kapterka.desktop.data.Fmt.date(it.dueDate), ru.kapterka.desktop.data.Fmt.money(it.cost)) }, setOf(3), "Спецодежда и СИЗ"),
            ),
            listOf("Итого: ${ru.kapterka.desktop.data.Fmt.money(card.assets.sumOf { it.cost } + card.ppe.sumOf { it.cost })}"), listOf("Сотрудник", "Кладовщик"),
            "Сотрудник несёт ответственность за сохранность перечисленного имущества.")
    }
    pdf("vedomost") { f ->
        ru.kapterka.desktop.data.Docs.write(f, "Инвентаризационная ведомость", orgName, listOf("Место" to pastInv.locationName),
            listOf(ru.kapterka.desktop.data.DocTable(listOf("Инв. номер", "Наименование", "Наличие", "Стоимость"), listOf(0.16f, 0.50f, 0.16f, 0.18f),
                pastInv.items.map { listOf(it.asset.inv, it.asset.name, if (it.found) "есть" else "нет", ru.kapterka.desktop.data.Fmt.money(it.asset.cost)) }, setOf(3))),
            listOf("По учёту: ${pastInv.expectedCount}, найдено: ${pastInv.foundCount}"), listOf("Председатель комиссии", "Материально ответственное лицо"), null)
    }
    ru.kapterka.desktop.data.Excel.write(File(docs, "otchyot.xlsx"), listOf(
        ru.kapterka.desktop.data.Sheet("По местам", listOf("Место", "Единиц", "Сумма, ₽"), rep.byLocation.map { listOf(it.title, it.count, it.sum) }),
    ))
    println("Документ: otchyot.xlsx")
    val welder = runBlocking { state.api.assets() }.firstOrNull { it.writeOffPending }
    if (welder != null) shot("09-kartochka-spisanie", setup = { state.openAsset(welder.id) })
    shot("15-peremescheniya", setup = { state.open(Section.MOVES) })
    shot("16-remont", setup = { state.open(Section.REPAIR) })
    shot("17-rashodniki", setup = { state.open(Section.CONSUMABLES) })

    // Терминал (1280×800)
    state.startTerminal()
    shot("10-terminal-vhod", 1280, 800)
    val emp = runBlocking { state.api.identify(pin) }
    state.emp = emp
    shot("11-terminal-menyu", 1280, 800, setup = { state.touch(); state.term = TermStep.Menu })
    val free = runBlocking { state.api.assets() }.filter { it.status == ru.kapterka.shared.AssetStatus.AVAILABLE && !it.writeOffPending }
    val busy = runBlocking { state.api.assets() }.first { it.status == ru.kapterka.shared.AssetStatus.REPAIR }
    shot("12-terminal-vzyat", 1280, 800, setup = { state.touch(); state.term = TermStep.Take }) {
        free.take(2).forEach { state.scans.tryEmit(it.code) }
        Thread.sleep(400)
        state.scans.tryEmit(busy.code)
    }
    shot("13-terminal-vernut", 1280, 800, setup = { state.touch(); state.term = TermStep.Return }) {
        emp.mine.firstOrNull()?.let { state.scans.tryEmit(it.code) }
    }
    shot("14-terminal-gotovo", 1280, 800, setup = {
        state.touch()
        state.term = TermStep.Done("Готово! Выдано 2 единицы", "Вернуть до сегодня, 18:00 · Объект «Ленина, 12»", OperationResult(free.take(2), "Выдано").doneLines())
    })
    val cons = runBlocking { state.api.consumables() }.first { it.qty > 0 }
    // Идущая сверка (создаётся на демо-сервере): один скан найденного
    state.screen = Screen.Work
    state.emp = null
    val lenina = runBlocking { state.api.locations() }.first { it.name.contains("Ленина") }
    val invRun = runCatching { runBlocking { state.api.startInventory(lenina.id) } }.getOrNull()
    if (invRun != null) {
        shot("21-sverka", setup = { state.open(Section.INVENTORY) }) {
            invRun.items.firstOrNull { it.asset.status != ru.kapterka.shared.AssetStatus.ISSUED }?.let { state.scans.tryEmit(it.asset.code) }
        }
    }
    state.startTerminal(); state.emp = emp
    shot("18-terminal-rashodniki", 1280, 800, setup = { state.touch(); state.term = TermStep.Consumables() }) {
        state.scans.tryEmit(cons.code)
    }
    println("Готово: ${out.absolutePath}")
    kotlin.system.exitProcess(0)
}
