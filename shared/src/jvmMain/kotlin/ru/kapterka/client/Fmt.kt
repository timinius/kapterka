package ru.kapterka.client

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

object Fmt {
    private val zone = ZoneId.systemDefault()
    private val dmy = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val dm = DateTimeFormatter.ofPattern("dd.MM")
    private val hm = DateTimeFormatter.ofPattern("HH:mm")

    /** 14900 → «14 900 ₽» */
    fun money(v: Long): String = "%,d".format(v).replace(',', ' ').replace(' ', ' ') + " ₽"

    /** 3 400 000 → «3,4 млн ₽» */
    fun moneyShort(v: Long): String = when {
        v >= 1_000_000 -> "%.1f млн ₽".format(v / 1_000_000.0).replace('.', ',')
        v >= 10_000 -> "%.0f тыс. ₽".format(v / 1_000.0)
        else -> money(v)
    }

    fun when_(ms: Long): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        val today = LocalDate.now(zone)
        return when (t.toLocalDate()) {
            today -> "сегодня, " + hm.format(t)
            today.minusDays(1) -> "вчера, " + hm.format(t)
            today.plusDays(1) -> "завтра, " + hm.format(t)
            else -> dm.format(t) + ", " + hm.format(t)
        }
    }

    /** Точная дата для документов: «14.11.2026 18:00» (в актах «сегодня» через неделю ничего не значит). */
    fun abs(ms: Long): String = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(Instant.ofEpochMilli(ms).atZone(zone))

    fun time(ms: Long): String = hm.format(Instant.ofEpochMilli(ms).atZone(zone))

    /** ISO «2027-02-03» → «03.02.2027» */
    fun date(iso: String?): String = iso?.let { runCatching { dmy.format(LocalDate.parse(it)) }.getOrDefault(it) } ?: "—"

    /** Ввод «03.02.2027» → ISO или null; бросает понятную ошибку, если формат неверный. */
    fun parseDate(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return null
        return try { LocalDate.parse(s, dmy).toString() } catch (e: DateTimeParseException) {
            throw ApiFailure("Дата «$s» указана неверно — нужен формат ДД.ММ.ГГГГ")
        }
    }

    fun todayAt(hour: Int, plusDays: Long = 0): Long =
        LocalDate.now(zone).plusDays(plusDays).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    fun endOfDay(date: LocalDate): Long = date.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

    fun parseDue(input: String): Long = try { endOfDay(LocalDate.parse(input.trim(), dmy)) } catch (e: DateTimeParseException) {
        throw ApiFailure("Дату возврата укажите в формате ДД.ММ.ГГГГ")
    }

    fun plural(n: Int, one: String, few: String, many: String): String {
        val m10 = n % 10; val m100 = n % 100
        return when { m10 == 1 && m100 != 11 -> one; m10 in 2..4 && m100 !in 12..14 -> few; else -> many }
    }

    fun units(n: Int) = "$n " + plural(n, "единица", "единицы", "единиц")

    /** Винительный падеж для кнопок: «Взять 1 единицу», «Вернуть 3 единицы». */
    fun unitsAcc(n: Int) = "$n " + plural(n, "единицу", "единицы", "единиц")

    fun short(name: String): String {
        val p = name.trim().split(Regex("\\s+"))
        return if (p.size < 2) name else p[0] + " " + p.drop(1).joinToString(" ") { it.first() + "." }
    }
}
