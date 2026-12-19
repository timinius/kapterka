package ru.kapterka.server

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import ru.kapterka.shared.Role
import java.security.SecureRandom
import java.util.Base64
import java.util.Date
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Пароли и PIN-коды хранятся только в виде хеша PBKDF2 с солью. */
object Passwords {
    private val random = SecureRandom()

    fun hash(secret: String, iterations: Int = 120_000): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val h = derive(secret, salt, iterations)
        val b64 = Base64.getEncoder()
        return "pbkdf2$$iterations$${b64.encodeToString(salt)}$${b64.encodeToString(h)}"
    }

    fun verify(secret: String, stored: String?): Boolean {
        if (stored == null) return false
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val b64 = Base64.getDecoder()
        val expected = b64.decode(parts[3])
        val actual = derive(secret, b64.decode(parts[2]), parts[1].toInt())
        return java.security.MessageDigest.isEqual(expected, actual)
    }

    /** PIN короткий, а проверять приходится по всем сотрудникам, поэтому итераций меньше. */
    fun hashPin(pin: String) = hash(pin, 10_000)

    private fun derive(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}

/** Кто выполняет запрос: данные из JWT-токена. */
data class Caller(val userId: Long, val orgId: Long, val role: Role, val kind: String)

class Tokens(secret: String) {
    val algorithm: Algorithm = Algorithm.HMAC256(secret)
    val verifier = JWT.require(algorithm).withIssuer(ISSUER).build()

    fun staff(userId: Long, orgId: Long, role: Role) = issue(userId, orgId, role, KIND_STAFF, 12 * 60)
    fun employee(userId: Long, orgId: Long, role: Role) = issue(userId, orgId, role, KIND_EMPLOYEE, 15)
    /** Токен привязанного телефона сотрудника: долгий, 90 дней. */
    fun device(userId: Long, orgId: Long, role: Role) = issue(userId, orgId, role, KIND_EMPLOYEE, 90L * 24 * 60)

    private fun issue(userId: Long, orgId: Long, role: Role, kind: String, minutes: Long): String =
        JWT.create()
            .withIssuer(ISSUER)
            .withClaim("uid", userId)
            .withClaim("org", orgId)
            .withClaim("role", role.name)
            .withClaim("kind", kind)
            .withExpiresAt(Date(System.currentTimeMillis() + minutes * 60_000))
            .sign(algorithm)

    companion object {
        const val ISSUER = "kapterka"
        const val KIND_STAFF = "staff"
        const val KIND_EMPLOYEE = "emp"
    }
}

class ApiException(val status: HttpStatusCode, override val message: String) : RuntimeException(message)

fun badRequest(message: String): Nothing = throw ApiException(HttpStatusCode.BadRequest, message)
fun notFound(message: String): Nothing = throw ApiException(HttpStatusCode.NotFound, message)
fun conflict(message: String): Nothing = throw ApiException(HttpStatusCode.Conflict, message)
fun forbidden(message: String = "Недостаточно прав для этого действия"): Nothing =
    throw ApiException(HttpStatusCode.Forbidden, message)

fun ApplicationCall.caller(): Caller {
    val p = principal<JWTPrincipal>() ?: throw ApiException(HttpStatusCode.Unauthorized, "Нужно войти заново")
    return Caller(
        userId = p.payload.getClaim("uid").asLong(),
        orgId = p.payload.getClaim("org").asLong(),
        role = Role.valueOf(p.payload.getClaim("role").asString()),
        kind = p.payload.getClaim("kind").asString(),
    )
}

/** Рабочее место: администратор или кладовщик. */
fun ApplicationCall.staff(vararg roles: Role = arrayOf(Role.ADMIN, Role.STOREKEEPER)): Caller {
    val c = caller()
    if (c.kind != Tokens.KIND_STAFF || c.role !in roles) forbidden()
    return c
}

/** Сотрудник, вошедший на терминале. */
fun ApplicationCall.terminalEmployee(): Caller {
    val c = caller()
    if (c.kind != Tokens.KIND_EMPLOYEE) forbidden("Сначала войдите на терминале по PIN-коду или бейджу")
    return c
}
