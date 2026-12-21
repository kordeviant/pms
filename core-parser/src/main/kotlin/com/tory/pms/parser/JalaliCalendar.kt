package com.tory.pms.parser

/**
 * Pure-Kotlin, zero-dependency Jalali (Solar Hijri / Shamsi) <-> Gregorian date converter.
 * Based on the well-known 33-year cycle / astronomical equinox arithmetic (exact for 1200..1500 SH).
 */
object JalaliCalendar {

    data class Date(val year: Int, val month: Int, val day: Int)

    private val jalaliMonthLengths = intArrayOf(31, 31, 31, 31, 31, 31, 30, 30, 30, 30, 30, 29)
    private val gregorianMonthLengths = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

    fun isJalaliLeap(jYear: Int): Boolean {
        val breaks = intArrayOf(
            -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
            1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178
        )
        var jp = breaks[0]
        var jump = 0
        var leapJ = -14
        for (i in 1 until breaks.size) {
            val jm = breaks[i]
            jump = jm - jp
            if (jYear < jm) break
            leapJ += (jump / 33) * 8 + (jump % 33) / 4
            jp = jm
        }
        var n = jYear - jp
        leapJ += (n / 33) * 8 + ((n % 33) + 3) / 4
        if ((jump % 33) == 4 && jump - n == 4) leapJ++
        var leap = ((n + 1) % 33) - 1
        if (leap == -1) leap = 32
        val mod = leap % 4
        return if (mod == 0) {
            // Confirm against standard 33-year break remainder
            jalaliCalLeap(jYear)
        } else {
            false
        }
    }

    private fun jalaliCalLeap(jy: Int): Boolean {
        val gYear = jy + 621
        val r = jalaliToGregorian(jy, 12, 29)
        val nextDay = addDaysGregorian(r.year, r.month, r.day, 1)
        val back = gregorianToJalali(nextDay.year, nextDay.month, nextDay.day)
        return back.year == jy && back.month == 12 && back.day == 30 && gYear > 0
    }

    fun daysInJalaliMonth(jYear: Int, jMonth: Int): Int {
        if (jMonth in 1..11) return jalaliMonthLengths[jMonth - 1]
        if (jMonth == 12) return if (isGregorianNextEsfandLeap(jYear)) 30 else 29
        return 30
    }

    /**
     * Exact leap-year check via the Jalaali-JS / Kazem-Borkowski algorithm.
     */
    private fun isGregorianNextEsfandLeap(jy: Int): Boolean {
        val breaks = intArrayOf(
            -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
            1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178
        )
        var jp = breaks[0]
        var jump = 0
        for (i in 1 until breaks.size) {
            val jm = breaks[i]
            jump = jm - jp
            if (jy < jm) break
            jp = jm
        }
        var n = jy - jp
        if (jump - n < 6) n = n - jump + ((jump + 4) / 33) * 33
        var leap = (((n + 1) % 33) - 1) % 4
        if (leap == -1) leap = 4
        return leap == 0
    }

    fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Date {
        val gDayNo = gregorianToJdn(gy, gm, gd)
        return jdnToJalali(gDayNo)
    }

    fun jalaliToGregorian(jy: Int, jm: Int, jd: Int): Date {
        val jdn = jalaliToJdn(jy, jm, jd)
        return jdnToGregorian(jdn)
    }

    private fun gregorianToJdn(gy: Int, gm: Int, gd: Int): Int {
        val a = (14 - gm) / 12
        val y = gy + 4800 - a
        val m = gm + 12 * a - 3
        return gd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    }

    private fun jdnToGregorian(jdn: Int): Date {
        val a = jdn + 32044
        val b = (4 * a + 3) / 146097
        val c = a - (146097 * b) / 4
        val d = (4 * c + 3) / 1461
        val e = c - (1461 * d) / 4
        val m = (5 * e + 2) / 153
        val day = e - (153 * m + 2) / 5 + 1
        val month = m + 3 - 12 * (m / 10)
        val year = 100 * b + d - 4800 + (m / 10)
        return Date(year, month, day)
    }

    private fun jalaliToJdn(jy: Int, jm: Int, jd: Int): Int {
        val gy = jy + 621
        val march = jalaliMarchDay(jy)
        return gregorianToJdn(gy, 3, march) + (jm - 1) * 31 - (jm / 7) * (jm - 7) + jd - 1
    }

    private fun jdnToJalali(jdn: Int): Date {
        val g = jdnToGregorian(jdn)
        var jy = g.year - 621
        val march = jalaliMarchDay(jy)
        val jdn1f = gregorianToJdn(g.year, 3, march)
        var k = jdn - jdn1f
        if (k >= 0) {
            if (k <= 185) {
                val jm = 1 + k / 31
                val jd = (k % 31) + 1
                return Date(jy, jm, jd)
            } else {
                k -= 186
            }
        } else {
            jy -= 1
            k += 179
            if (isGregorianNextEsfandLeap(jy)) k += 1
        }
        val jm = 7 + k / 30
        val jd = (k % 30) + 1
        return Date(jy, jm, jd)
    }

    /** Day of March when Farvardin 1 falls in Gregorian year (jy + 621). */
    private fun jalaliMarchDay(jy: Int): Int {
        val breaks = intArrayOf(
            -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
            1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178
        )
        val gy = jy + 621
        var leapJ = -14
        var jp = breaks[0]
        var jump = 0
        for (i in 1 until breaks.size) {
            val jm = breaks[i]
            jump = jm - jp
            if (jy < jm) break
            leapJ += (jump / 33) * 8 + (jump % 33) / 4
            jp = jm
        }
        var n = jy - jp
        leapJ += (n / 33) * 8 + ((n % 33) + 3) / 4
        if ((jump % 33) == 4 && jump - n == 4) leapJ++
        val leapG = gy / 4 - ((gy / 100 + 1) * 3) / 4 - 150
        return 20 + leapJ - leapG
    }

    private fun isGregorianLeap(gy: Int): Boolean =
        (gy % 4 == 0 && gy % 100 != 0) || (gy % 400 == 0)

    private fun addDaysGregorian(gy: Int, gm: Int, gd: Int, delta: Int): Date {
        val jdn = gregorianToJdn(gy, gm, gd) + delta
        return jdnToGregorian(jdn)
    }

    fun isValidGregorian(gy: Int, gm: Int, gd: Int): Boolean {
        if (gm !in 1..12 || gd < 1) return false
        val maxD = if (gm == 2 && isGregorianLeap(gy)) 29 else gregorianMonthLengths[gm - 1]
        return gd <= maxD
    }
}
