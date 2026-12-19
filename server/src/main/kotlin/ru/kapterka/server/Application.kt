package ru.kapterka.server

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import ru.kapterka.shared.*
import java.io.File
import java.security.SecureRandom
import java.util.HexFormat

/** Настройки сервера берутся из переменных окружения — так удобно и в облаке, и на сервере клиента. */
data class AppConfig(
    val port: Int = env("KAPTERKA_PORT")?.toIntOrNull() ?: 8080,
    val dbUrl: String = env("KAPTERKA_DB_URL") ?: "jdbc:h2:file:./data/kapterka;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
    val dbUser: String = env("KAPTERKA_DB_USER") ?: "sa",
    val dbPassword: String = env("KAPTERKA_DB_PASSWORD") ?: "",
    val jwtSecret: String = env("KAPTERKA_JWT_SECRET") ?: persistentSecret(),
    val demo: Boolean = env("KAPTERKA_DEMO")?.toBooleanStrictOrNull() ?: true,
)

private fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

/** Секрет для подписи токенов: создаётся один раз и хранится рядом с базой. */
private fun persistentSecret(): String {
    val f = File("data/jwt.secret")
    if (f.exists()) return f.readText().trim()
    f.parentFile.mkdirs()
    val s = HexFormat.of().formatHex(ByteArray(32).also(SecureRandom()::nextBytes))
    f.writeText(s)
    return s
}

/**
 * Java на Windows создаёт служебный сокет-файл во временной папке. Если в пути есть кириллица
 * (учётная запись «Никита»), сетевые функции падают с «Unable to establish loopback connection».
 * Перенаправляем служебную папку в путь без кириллицы. Вызывать до любой сетевой операции.
 */
fun fixUnixDomainTmpDir() {
    if (System.getProperty("jdk.net.unixdomain.tmpdir") != null) return
    if (!System.getProperty("os.name").startsWith("Windows")) return
    val tmp = System.getProperty("java.io.tmpdir")
    if (tmp.all { it.code < 128 } && !tmp.contains('~')) return
    val dir = File(System.getenv("PUBLIC") ?: "C:\\Users\\Public", "kapterka-tmp").apply { mkdirs() }
    System.setProperty("jdk.net.unixdomain.tmpdir", dir.absolutePath)
}

fun main() {
    fixUnixDomainTmpDir()
    val config = AppConfig()
    val log = LoggerFactory.getLogger("Kapterka")
    log.info("База: {}", config.dbUrl.substringBefore(';'))
    embeddedServer(Netty, port = config.port) { module(config) }.start(wait = true)
}

fun Application.module(config: AppConfig) {
    val db = Db(config.dbUrl, config.dbUser, config.dbPassword).also { it.migrate() }
    val tokens = Tokens(config.jwtSecret)
    val store = Store(db, tokens)
    if (config.demo) DemoData.seedIfEmpty(db)
    monitor.subscribe(io.ktor.server.application.ApplicationStopped) { db.close() }

    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
    install(CallLogging)
    install(StatusPages) {
        exception<ApiException> { call, e -> call.respond(e.status, ApiError(e.message)) }
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ApiError("Неверный запрос: проверьте заполненные поля")) }
        exception<Throwable> { call, e ->
            this@module.environment.log.error("Ошибка сервера", e)
            call.respond(HttpStatusCode.InternalServerError, ApiError("Ошибка на сервере. Попробуйте ещё раз."))
        }
    }
    install(Authentication) {
        jwt {
            verifier(tokens.verifier)
            validate { cred -> if (cred.payload.getClaim("uid").asLong() != null) JWTPrincipal(cred.payload) else null }
            challenge { _, _ -> call.respond(HttpStatusCode.Unauthorized, ApiError("Сессия истекла — войдите заново")) }
        }
    }

    routing {
        route("/api") {
            get("/health") { call.respond(store.health()) }
            post("/auth/register") { call.respond(store.register(call.receive())) }
            post("/auth/login") { call.respond(store.login(call.receive())) }
            post("/auth/device") { call.respond(store.deviceLogin(call.receive())) }

            authenticate {
                get("/me") { call.respond(store.me(call.staff(*Role.entries.toTypedArray()))) }

                get("/locations") { call.respond(store.locations(call.staff())) }
                post("/locations") { call.respond(store.addLocation(call.staff(), call.receive())) }
                get("/categories") { call.respond(store.categories(call.staff())) }
                post("/categories") { call.respond(store.addCategory(call.staff(), call.receive())) }
                get("/employees") { call.respond(store.employees(call.staff())) }
                post("/employees") { call.respond(store.addEmployee(call.staff(Role.ADMIN), call.receive())) }

                get("/assets") {
                    val p = call.request.queryParameters
                    call.respond(store.assets(
                        call.staff(), p["q"], p["status"]?.let { AssetStatus.valueOf(it) },
                        p["categoryId"]?.toLongOrNull(), p["locationId"]?.toLongOrNull(),
                    ))
                }
                post("/assets") { call.respond(store.addAssets(call.staff(), call.receive())) }
                get("/assets/{id}") { call.respond(store.asset(call.staff(), call.idParam())) }
                get("/assets/{id}/history") { call.respond(store.history(call.staff(), call.idParam())) }
                post("/assets/move") { call.respond(store.move(call.staff(), call.receive())) }

                get("/dashboard") { call.respond(store.dashboard(call.staff())) }

                get("/acceptance") { call.respond(store.pending(call.staff())) }
                post("/acceptance") { call.respond(store.accept(call.staff(), call.receive())) }

                get("/moves") { call.respond(store.moves(call.staff())) }

                get("/repairs") { call.respond(store.repairs(call.staff())) }
                post("/repairs/start") { call.respond(store.startRepair(call.staff(), call.receive())) }
                post("/repairs/finish") { call.respond(store.finishRepair(call.staff(), call.receive())) }

                get("/writeoffs") { call.respond(store.writeOffs(call.staff(), call.request.queryParameters["pending"] == "true")) }
                post("/writeoffs") { call.respond(store.requestWriteOff(call.staff(), call.receive())) }
                post("/writeoffs/decide") { call.respond(store.decideWriteOff(call.staff(), call.receive())) }

                get("/consumables") { call.respond(store.consumables(call.staff())) }
                post("/consumables") { call.respond(store.addConsumable(call.staff(), call.receive())) }
                post("/consumables/stock-in") { call.respond(store.stockIn(call.staff(), call.receive())) }
                get("/consumables/moves") { call.respond(store.consumableMoves(call.staff(), call.request.queryParameters["itemId"]?.toLongOrNull())) }
                post("/terminal/consumable-lookup") { call.respond(store.consumableLookup(call.terminalEmployee(), call.receive<LookupRequest>().code)) }
                post("/terminal/consumable-take") { call.respond(store.consumableTake(call.terminalEmployee(), call.receive())) }

                get("/plan") { call.respond(store.planInfo(call.staff())) }
                post("/plan") { call.respond(store.changePlan(call.staff(), call.receive())) }

                get("/inventories") { call.respond(store.inventories(call.staff())) }
                get("/inventories/{id}") { call.respond(store.inventory(call.staff(), call.idParam())) }
                post("/inventories") { call.respond(store.startInventory(call.staff(), call.receive())) }
                post("/inventories/scan") { call.respond(store.inventoryScan(call.staff(), call.receive())) }
                post("/inventories/resolve") { call.respond(store.resolveInventory(call.staff(), call.receive())) }
                post("/inventories/{id}/finish") { call.respond(store.finishInventory(call.staff(), call.idParam())) }

                get("/ppe") { call.respond(store.ppeAll(call.staff())) }
                post("/ppe") { call.respond(store.issuePpe(call.staff(), call.receive())) }
                get("/employees/{id}") { call.respond(store.employeeCard(call.staff(), call.idParam())) }
                post("/employees/{id}/invite") { call.respond(store.createInvite(call.staff(), call.idParam(), call.receive())) }

                // Сотрудник со своего телефона (тот же «emp»-токен, что у терминала, но долгий)
                get("/terminal/me") { call.respond(store.employeeMe(call.terminalEmployee())) }
                get("/terminal/locations") { call.respond(store.locations(call.terminalEmployee())) }
                get("/terminal/consumables") { call.respond(store.consumables(call.terminalEmployee())) }

                get("/reports") {
                    val p = call.request.queryParameters
                    call.respond(store.report(call.staff(), p["from"] ?: badRequest("Укажите период"), p["to"] ?: badRequest("Укажите период")))
                }

                get("/assets/{id}/attachments") { call.respond(store.attachments(call.staff(), call.idParam())) }
                post("/assets/{id}/attachments") { call.respond(store.upload(call.staff(), call.idParam(), call.receive())) }
                get("/attachments/{id}") {
                    val (name, mime, data) = store.attachmentData(call.staff(), call.idParam())
                    call.response.headers.append("Content-Disposition", "inline; filename*=UTF-8''" + java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20"))
                    call.respondBytes(data, io.ktor.http.ContentType.parse(mime))
                }

                // Терминал: сначала кладовщик запускает режим терминала (его токен), затем сотрудник входит по PIN/бейджу.
                post("/terminal/identify") { call.respond(store.identify(call.staff(), call.receive())) }
                get("/terminal/mine") { call.respond(store.mine(call.terminalEmployee())) }
                post("/terminal/lookup") { call.respond(store.lookup(call.terminalEmployee(), call.receive())) }
                post("/terminal/take") { call.respond(store.take(call.terminalEmployee(), call.receive())) }
                post("/terminal/return") { call.respond(store.giveBack(call.terminalEmployee(), call.receive())) }
            }
        }
    }
}

private fun io.ktor.server.application.ApplicationCall.idParam(): Long =
    parameters["id"]?.toLongOrNull() ?: badRequest("Неверный номер")
