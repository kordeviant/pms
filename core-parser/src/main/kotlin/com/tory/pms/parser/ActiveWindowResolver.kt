package com.tory.pms.parser

import java.util.Calendar
import java.util.TimeZone

enum class ExpiryConfidence {
    EXACT_DATE,
    RELATIVE_DURATION,
    WEEKDAY,
    SAME_DAY,
    UNKNOWN
}

data class ActiveWindow(
    val expiresAtMs: Long?,
    val confidence: ExpiryConfidence,
    val rawText: String?
) {
    fun isActive(nowMs: Long): Boolean = expiresAtMs == null || expiresAtMs >= nowMs
}

/**
 * Lightweight, 100% offline on-device temporal extractor (~5KB pure Kotlin, ~0.02ms/SMS).
 * Resolves Persian (Jalali), Gregorian, weekday, and relative expiry expressions relative to receivedAtMs.
 */
object ActiveWindowResolver {

    private val defaultTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Tehran")

    private val jalaliMonths = mapOf(
        "فروردین" to 1, "اردیبهشت" to 2, "خرداد" to 3, "تیر" to 4,
        "مرداد" to 5, "شهریور" to 6, "مهر" to 7, "آبان" to 8,
        "آذر" to 9, "دی" to 10, "بهمن" to 11, "اسفند" to 12
    )
    private val jalaliMonthsAlternation = jalaliMonths.keys.joinToString("|")

    private val gregorianMonths = mapOf(
        "jan" to 1, "january" to 1, "feb" to 2, "february" to 2, "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4, "may" to 5, "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7, "aug" to 8, "august" to 8, "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10, "nov" to 11, "november" to 11, "dec" to 12, "december" to 12
    )
    private val gregMonthsAlt = gregorianMonths.keys.joinToString("|")

    // Calendar.DAY_OF_WEEK constants: SUN=1, MON=2, TUE=3, WED=4, THU=5, FRI=6, SAT=7
    private val persianWeekdays = listOf(
        "یکشنبه" to Calendar.SUNDAY,
        "یک شنبه" to Calendar.SUNDAY,
        "دوشنبه" to Calendar.MONDAY,
        "دو شنبه" to Calendar.MONDAY,
        "سه شنبه" to Calendar.TUESDAY,
        "چهارشنبه" to Calendar.WEDNESDAY,
        "چهار شنبه" to Calendar.WEDNESDAY,
        "پنجشنبه" to Calendar.THURSDAY,
        "پنج شنبه" to Calendar.THURSDAY,
        "جمعه" to Calendar.FRIDAY,
        "شنبه" to Calendar.SATURDAY
    )

    private val timeOfDayRegex = Regex("""(?<!راس\s)ساعت\s*(\d{1,2})(?::(\d{2}))?""")

    // Explicit numeric Jalali/Gregorian: 1405/10/30, 05/10/30, 2026-12-31
    private val fullDateRegex = Regex(
        """(?:تا\s*(?:تاریخ\s*)?|اعتبار\s*[:：]?\s*(?:تا\s*)?|until\s+|expires?\s*[:：]?\s*)(\d{2,4})[/\-](\d{1,2})[/\-](\d{1,2})""",
        RegexOption.IGNORE_CASE
    )
    // Short numeric Jalali month/day or day/month: تا 10/30 or تا 30/10
    // Reject when followed by amount units so "تا 1/5 میلیون" is NEVER parsed as Farvardin 5!
    private val shortNumericDateRegex = Regex(
        """(?:تا\s*(?:تاریخ\s*)?|اعتبار\s*[:：]?\s*(?:تا\s*)?)(\d{1,2})[/\-](\d{1,2})(?![/\-\d])(?!\s*(?:میلیون|هزار|تومان|تومن|ریال|م\s*ت|درصد|%|percent))""",
        RegexOption.IGNORE_CASE
    )

    // Persian month-name: اعتبار: 14 اردیبهشت | تا 26 خرداد | تا پایان آذر
    // Strict negative lookahead (?![\p{L}\u200c]) prevents matching "دی" inside "دیجی‌کالا", "تیر" inside "تیرماه", etc.
    // Negative lookbehind prevents "ساعت 12 دیجی‌کالا" from being misread as a day-month date.
    private val jalaliNamedDayRegex = Regex(
        """(?<!ساعت\s)(?:تا\s*(?:تاریخ\s*)?|اعتبار\s*[:：]?\s*(?:تا\s*)?|فقط\s*تا\s*)(\d{1,2})\s*($jalaliMonthsAlternation)(?![\p{L}\u200c])(?:\s*(\d{2,4}))?"""
    )
    private val jalaliMonthEndRegex = Regex(
        """(?:تا\s*)?(?:پایان|آخر)\s*(?:ماه\s*)?($jalaliMonthsAlternation)(?![\p{L}\u200c])(?:\s*(\d{2,4}))?"""
    )

    // Gregorian named date: until 25 Dec | expires Dec 25, 2026
    private val gregDayMonthRegex = Regex(
        """(?:until|expires?|valid\s*(?:thru|through|until))\s*(\d{1,2})\s+($gregMonthsAlt)(?:\s*,?\s*(\d{4}))?""",
        RegexOption.IGNORE_CASE
    )
    private val gregMonthDayRegex = Regex(
        """(?:until|expires?|valid\s*(?:thru|through|until))\s*($gregMonthsAlt)\s+(\d{1,2})(?:\s*,?\s*(\d{4}))?""",
        RegexOption.IGNORE_CASE
    )

    // Relative duration: اعتبار تا 7 روز | 2 روز مهلت استفاده | تا 48 ساعت | valid for 3 days
    private val relDaysRegex = Regex(
        """(?:اعتبار\s*(?:تا|به\s*مدت)?\s*|تا\s*|فقط\s*|valid\s*for\s*)(\d{1,3})\s*(?:روز|days?)""",
        RegexOption.IGNORE_CASE
    )
    private val relDaysTrailingRegex = Regex("""(\d{1,3})\s*روز\s*(?:مهلت\s*استفاده|اعتبار|فرصت)""")
    private val relHoursRegex = Regex(
        """(?:اعتبار\s*(?:تا|به\s*مدت)?\s*|تا\s*|به\s*مدت\s*|valid\s*for\s*)(\d{1,3})\s*(?:ساعت|hours?|hrs?)""",
        RegexOption.IGNORE_CASE
    )
    private val relHoursTrailingRegex = Regex("""(\d{1,3})\s*ساعت\s*(?:مهلت\s*استفاده|اعتبار|فرصت)""")

    // Same-day / tomorrow / tonight
    private val dayAfterTomorrowRegex = Regex("""پس\s*فردا""")
    private val tomorrowRegex = Regex("""(?:تا\s*(?:\d{1,2}\s*شب\s*)?)?فردا(?:\s*شب)?|tomorrow""", RegexOption.IGNORE_CASE)
    private val todayRegex = Regex("""(?:فقط\s*)?(?:تا\s*)?(?:پایان|آخر)?\s*(?:امروز|امشب|شب)|today\s*only|tonight""", RegexOption.IGNORE_CASE)

    fun resolve(
        normalizedText: String,
        receivedAtMs: Long,
        timeZone: TimeZone = defaultTimeZone
    ): ActiveWindow {
        val raw = resolveInternal(normalizedText, receivedAtMs, timeZone)
        val exp = raw.expiresAtMs
        // Sanity guard: promotional SMS codes are never valid for >180 days or before the SMS arrived
        if (exp != null && (exp < receivedAtMs - 86_400_000L || exp > receivedAtMs + MAX_REASONABLE_TTL_MS)) {
            return ActiveWindow(null, ExpiryConfidence.UNKNOWN, null)
        }
        return raw
    }

    private const val MAX_REASONABLE_TTL_MS: Long = 180L * 86_400_000L

    /**
     * Converts a semantic intent predicted by the on-device ML model (:core-ai) into an exact epoch timestamp.
     * Used when free-form Persian slang isn't matched by deterministic calendar formats.
     */
    fun resolveFromIntent(
        intentLabel: String,
        receivedAtMs: Long,
        timeZone: TimeZone = defaultTimeZone
    ): ActiveWindow {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = receivedAtMs }
        return when (intentLabel) {
            "SAME_DAY" -> {
                setEndOfDay(cal, null, null)
                ActiveWindow(cal.timeInMillis, ExpiryConfidence.SAME_DAY, "AI: همان روز")
            }
            "TOMORROW" -> {
                cal.add(Calendar.DAY_OF_MONTH, 1)
                setEndOfDay(cal, null, null)
                ActiveWindow(cal.timeInMillis, ExpiryConfidence.SAME_DAY, "AI: تا فردا")
            }
            "RELATIVE_DAYS" -> {
                cal.add(Calendar.DAY_OF_MONTH, 3)
                setEndOfDay(cal, null, null)
                ActiveWindow(cal.timeInMillis, ExpiryConfidence.RELATIVE_DURATION, "AI: چند روز")
            }
            "WEEKDAY" -> {
                // End of current Persian week (Friday 23:59:59)
                val dow = cal.get(Calendar.DAY_OF_WEEK)
                val deltaToFriday = (Calendar.FRIDAY - dow + 7) % 7
                cal.add(Calendar.DAY_OF_MONTH, deltaToFriday)
                setEndOfDay(cal, null, null)
                ActiveWindow(cal.timeInMillis, ExpiryConfidence.WEEKDAY, "AI: تا پایان هفته")
            }
            else -> ActiveWindow(null, ExpiryConfidence.UNKNOWN, null)
        }
    }

    private fun resolveInternal(
        normalizedText: String,
        receivedAtMs: Long,
        timeZone: TimeZone
    ): ActiveWindow {
        val (overrideHour, overrideMin) = extractTimeOfDay(normalizedText)
        val recvCal = Calendar.getInstance(timeZone).apply { timeInMillis = receivedAtMs }
        val recvJalali = JalaliCalendar.gregorianToJalali(
            recvCal.get(Calendar.YEAR),
            recvCal.get(Calendar.MONTH) + 1,
            recvCal.get(Calendar.DAY_OF_MONTH)
        )

        // 1. Explicit full numeric date (Jalali or Gregorian)
        fullDateRegex.find(normalizedText)?.let { m ->
            var y = m.groupValues[1].toIntOrNull() ?: 0
            val p2 = m.groupValues[2].toIntOrNull() ?: 0
            val p3 = m.groupValues[3].toIntOrNull() ?: 0
            val ms = when {
                y in 1390..1500 -> endOfJalaliDay(y, p2, p3, overrideHour, overrideMin, timeZone)
                y in 0..99 -> endOfJalaliDay(1400 + y, p2, p3, overrideHour, overrideMin, timeZone)
                y in 2020..2100 -> endOfGregorianDay(y, p2, p3, overrideHour, overrideMin, timeZone)
                else -> null
            }
            if (ms != null) return ActiveWindow(ms, ExpiryConfidence.EXACT_DATE, m.value.trim())
        }

        // 2. Named Jalali day + month (e.g. "اعتبار: 14 اردیبهشت")
        jalaliNamedDayRegex.find(normalizedText)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: 0
            val month = jalaliMonths[m.groupValues[2]] ?: 0
            val yearToken = m.groupValues[3].toIntOrNull()
            val year = when {
                yearToken == null -> inferJalaliYear(recvJalali, month, day)
                yearToken < 100 -> 1400 + yearToken
                else -> yearToken
            }
            if (month in 1..12 && day in 1..JalaliCalendar.daysInJalaliMonth(year, month)) {
                val ms = endOfJalaliDay(year, month, day, overrideHour, overrideMin, timeZone)
                if (ms != null) return ActiveWindow(ms, ExpiryConfidence.EXACT_DATE, m.value.trim())
            }
        }

        // 3. End of Jalali month (e.g. "تا پایان آذر")
        jalaliMonthEndRegex.find(normalizedText)?.let { m ->
            val month = jalaliMonths[m.groupValues[1]] ?: 0
            val yearToken = m.groupValues[2].toIntOrNull()
            val year = when {
                yearToken == null -> inferJalaliYear(recvJalali, month, JalaliCalendar.daysInJalaliMonth(recvJalali.year, month))
                yearToken < 100 -> 1400 + yearToken
                else -> yearToken
            }
            val lastDay = JalaliCalendar.daysInJalaliMonth(year, month)
            val ms = endOfJalaliDay(year, month, lastDay, overrideHour, overrideMin, timeZone)
            if (ms != null) return ActiveWindow(ms, ExpiryConfidence.EXACT_DATE, m.value.trim())
        }

        // 4. Gregorian named date (for global/UAE/Oman flavor)
        gregDayMonthRegex.find(normalizedText)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: 0
            val month = gregorianMonths[m.groupValues[2].lowercase()] ?: 0
            val year = m.groupValues[3].toIntOrNull() ?: inferGregorianYear(recvCal, month, day)
            val ms = endOfGregorianDay(year, month, day, overrideHour, overrideMin, timeZone)
            if (ms != null) return ActiveWindow(ms, ExpiryConfidence.EXACT_DATE, m.value.trim())
        }
        gregMonthDayRegex.find(normalizedText)?.let { m ->
            val month = gregorianMonths[m.groupValues[1].lowercase()] ?: 0
            val day = m.groupValues[2].toIntOrNull() ?: 0
            val year = m.groupValues[3].toIntOrNull() ?: inferGregorianYear(recvCal, month, day)
            val ms = endOfGregorianDay(year, month, day, overrideHour, overrideMin, timeZone)
            if (ms != null) return ActiveWindow(ms, ExpiryConfidence.EXACT_DATE, m.value.trim())
        }

        // 5. Short numeric Jalali date (تا 10/30 or تا 30/10)
        shortNumericDateRegex.find(normalizedText)?.let { m ->
            val a = m.groupValues[1].toIntOrNull() ?: 0
            val b = m.groupValues[2].toIntOrNull() ?: 0
            val (month, day) = when {
                a in 1..12 && b in 1..31 -> a to b
                b in 1..12 && a in 1..31 -> b to a
                else -> 0 to 0
            }
            if (month in 1..12) {
                val year = inferJalaliYear(recvJalali, month, day)
                if (day in 1..JalaliCalendar.daysInJalaliMonth(year, month)) {
                    val ms = endOfJalaliDay(year, month, day, overrideHour, overrideMin, timeZone)
                    if (ms != null) return ActiveWindow(ms, ExpiryConfidence.EXACT_DATE, m.value.trim())
                }
            }
        }

        // 6. Relative hours (e.g. تا 48 ساعت)
        (relHoursRegex.find(normalizedText) ?: relHoursTrailingRegex.find(normalizedText))?.let { m ->
            val hours = m.groupValues[1].toLongOrNull() ?: 0L
            if (hours in 1..720) {
                return ActiveWindow(receivedAtMs + hours * 3_600_000L, ExpiryConfidence.RELATIVE_DURATION, m.value.trim())
            }
        }

        // 7. Relative days (e.g. اعتبار تا 7 روز | 2 روز مهلت استفاده)
        (relDaysRegex.find(normalizedText) ?: relDaysTrailingRegex.find(normalizedText))?.let { m ->
            val days = m.groupValues[1].toIntOrNull() ?: 0
            if (days in 1..365) {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = receivedAtMs
                    add(Calendar.DAY_OF_MONTH, days)
                    setEndOfDay(this, overrideHour, overrideMin)
                }
                return ActiveWindow(cal.timeInMillis, ExpiryConfidence.RELATIVE_DURATION, m.value.trim())
            }
        }

        // 8. Day after tomorrow / tomorrow / today
        dayAfterTomorrowRegex.find(normalizedText)?.let { m ->
            val cal = Calendar.getInstance(timeZone).apply {
                timeInMillis = receivedAtMs
                add(Calendar.DAY_OF_MONTH, 2)
                setEndOfDay(this, overrideHour, overrideMin)
            }
            return ActiveWindow(cal.timeInMillis, ExpiryConfidence.SAME_DAY, m.value.trim())
        }
        tomorrowRegex.find(normalizedText)?.let { m ->
            val cal = Calendar.getInstance(timeZone).apply {
                timeInMillis = receivedAtMs
                add(Calendar.DAY_OF_MONTH, 1)
                setEndOfDay(this, overrideHour, overrideMin)
            }
            return ActiveWindow(cal.timeInMillis, ExpiryConfidence.SAME_DAY, m.value.trim())
        }

        // 9. Persian weekday (checked before generic "today" when explicit weekday follows تا/فقط)
        for ((name, dow) in persianWeekdays) {
            val regex = Regex("""(?:تا\s*|فقط\s*تا\s*)?$name(?:\s*شب)?""")
            val match = regex.find(normalizedText)
            if (match != null && (normalizedText.contains("تا $name") || normalizedText.contains("فقط تا $name") || normalizedText.contains("$name شب"))) {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = receivedAtMs
                    val currentDow = get(Calendar.DAY_OF_WEEK)
                    var delta = (dow - currentDow + 7) % 7
                    if (delta == 0 && get(Calendar.HOUR_OF_DAY) >= 22) delta = 7
                    add(Calendar.DAY_OF_MONTH, delta)
                    setEndOfDay(this, overrideHour, overrideMin)
                }
                return ActiveWindow(cal.timeInMillis, ExpiryConfidence.WEEKDAY, match.value.trim())
            }
        }

        todayRegex.find(normalizedText)?.let { m ->
            val cal = Calendar.getInstance(timeZone).apply {
                timeInMillis = receivedAtMs
                setEndOfDay(this, overrideHour, overrideMin)
            }
            return ActiveWindow(cal.timeInMillis, ExpiryConfidence.SAME_DAY, m.value.trim())
        }

        return ActiveWindow(null, ExpiryConfidence.UNKNOWN, null)
    }

    private fun extractTimeOfDay(text: String): Pair<Int?, Int?> {
        val m = timeOfDayRegex.find(text) ?: return null to null
        val h = m.groupValues[1].toIntOrNull() ?: return null to null
        val min = m.groupValues[2].toIntOrNull() ?: 0
        return if (h in 0..23 && min in 0..59) h to min else null to null
    }

    private fun inferJalaliYear(recv: JalaliCalendar.Date, month: Int, day: Int): Int {
        // If mentioned month/day is more than 1 month behind received date, it wraps to next Jalali year
        val isFarBehind = (month < recv.month - 1) || (month == recv.month && day < recv.day - 2)
        return if (isFarBehind) recv.year + 1 else recv.year
    }

    private fun inferGregorianYear(recvCal: Calendar, month: Int, day: Int): Int {
        val recvYear = recvCal.get(Calendar.YEAR)
        val recvMonth = recvCal.get(Calendar.MONTH) + 1
        val recvDay = recvCal.get(Calendar.DAY_OF_MONTH)
        val isFarBehind = (month < recvMonth - 1) || (month == recvMonth && day < recvDay - 2)
        return if (isFarBehind) recvYear + 1 else recvYear
    }

    private fun endOfJalaliDay(
        jy: Int,
        jm: Int,
        jd: Int,
        hour: Int?,
        min: Int?,
        timeZone: TimeZone
    ): Long? {
        if (jm !in 1..12 || jd !in 1..JalaliCalendar.daysInJalaliMonth(jy, jm)) return null
        val g = JalaliCalendar.jalaliToGregorian(jy, jm, jd)
        return endOfGregorianDay(g.year, g.month, g.day, hour, min, timeZone)
    }

    private fun endOfGregorianDay(
        gy: Int,
        gm: Int,
        gd: Int,
        hour: Int?,
        min: Int?,
        timeZone: TimeZone
    ): Long? {
        if (!JalaliCalendar.isValidGregorian(gy, gm, gd)) return null
        val cal = Calendar.getInstance(timeZone).apply {
            set(Calendar.YEAR, gy)
            set(Calendar.MONTH, gm - 1)
            set(Calendar.DAY_OF_MONTH, gd)
            setEndOfDay(this, hour, min)
        }
        return cal.timeInMillis
    }

    private fun setEndOfDay(cal: Calendar, hour: Int?, min: Int?) {
        cal.set(Calendar.HOUR_OF_DAY, hour ?: 23)
        cal.set(Calendar.MINUTE, min ?: 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
    }
}
