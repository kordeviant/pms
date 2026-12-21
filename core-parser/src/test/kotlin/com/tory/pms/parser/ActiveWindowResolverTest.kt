package com.tory.pms.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ActiveWindowResolverTest {

    private val tehran = TimeZone.getTimeZone("Asia/Tehran")

    private fun epochTehran(gy: Int, gm: Int, gd: Int, h: Int = 12, m: Int = 0): Long =
        Calendar.getInstance(tehran).apply {
            set(gy, gm - 1, gd, h, m, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun jalaliRoundTripAndLeapYearAccurate() {
        // 2026-12-21 == 1405/09/30 (Shab-e Yalda)
        val j = JalaliCalendar.gregorianToJalali(2026, 12, 21)
        assertEquals(JalaliCalendar.Date(1405, 9, 30), j)
        val g = JalaliCalendar.jalaliToGregorian(1405, 9, 30)
        assertEquals(JalaliCalendar.Date(2026, 12, 21), g)

        // 1403 was a leap year (Esfand 30 == 2025-03-20); 1404 was NOT
        assertEquals(30, JalaliCalendar.daysInJalaliMonth(1403, 12))
        assertEquals(29, JalaliCalendar.daysInJalaliMonth(1404, 12))
        assertEquals(JalaliCalendar.Date(2025, 3, 20), JalaliCalendar.jalaliToGregorian(1403, 12, 30))
    }

    @Test
    fun resolvesNamedJalaliDateAndChecksActiveState() {
        // Received 1405/09/30 (2026-12-21), expires "تا 2 دی" (1405/10/02 = 2026-12-23 23:59:59)
        val recv = epochTehran(2026, 12, 21, 10, 0)
        val win = ActiveWindowResolver.resolve("تخفیف تا 2 دی", recv, tehran)
        assertEquals(ExpiryConfidence.EXACT_DATE, win.confidence)
        assertNotNull(win.expiresAtMs)

        val inside = epochTehran(2026, 12, 23, 20, 0)
        val after = epochTehran(2026, 12, 24, 0, 1)
        assertTrue(win.isActive(inside))
        assertFalse(win.isActive(after))
    }

    @Test
    fun resolvesYearWrapForJalaliDate() {
        // Received 1405/12/25 (2027-03-16), expires "تا 10 فروردین" -> 1406/01/10 (2027-03-30)
        val recv = epochTehran(2027, 3, 16, 12, 0)
        val win = ActiveWindowResolver.resolve("کد تخفیف اعتبار: 10 فروردین", recv, tehran)
        assertNotNull(win.expiresAtMs)
        val cal = Calendar.getInstance(tehran).apply { timeInMillis = win.expiresAtMs!! }
        val jExp = JalaliCalendar.gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        assertEquals(JalaliCalendar.Date(1406, 1, 10), jExp)
    }

    @Test
    fun resolvesRelativeDaysAndHours() {
        val recv = epochTehran(2026, 12, 21, 14, 0)
        val d7 = ActiveWindowResolver.resolve("اعتبار تا 7 روز", recv, tehran)
        assertEquals(ExpiryConfidence.RELATIVE_DURATION, d7.confidence)
        assertTrue(d7.isActive(epochTehran(2026, 12, 28, 22, 0)))
        assertFalse(d7.isActive(epochTehran(2026, 12, 29, 0, 5)))

        val h48 = ActiveWindowResolver.resolve("تا 48 ساعت مهلت استفاده", recv, tehran)
        assertEquals(recv + 48L * 3_600_000L, h48.expiresAtMs)
    }

    @Test
    fun resolvesPersianWeekdayAndSameDayAndTimeOverride() {
        // 2026-12-21 is Monday; "تا چهارشنبه" -> 2026-12-23
        val recv = epochTehran(2026, 12, 21, 9, 0)
        val wed = ActiveWindowResolver.resolve("فقط تا چهارشنبه ساعت 18:30", recv, tehran)
        assertEquals(ExpiryConfidence.WEEKDAY, wed.confidence)
        val cal = Calendar.getInstance(tehran).apply { timeInMillis = wed.expiresAtMs!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(23, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(18, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))

        val tonight = ActiveWindowResolver.resolve("فقط تا امشب", recv, tehran)
        assertEquals(ExpiryConfidence.SAME_DAY, tonight.confidence)
        assertTrue(tonight.isActive(epochTehran(2026, 12, 21, 23, 0)))
        assertFalse(tonight.isActive(epochTehran(2026, 12, 22, 0, 1)))
    }

    @Test
    fun doesNotConfuseClockPlusDigikalaWithDeyMonth() {
        // Real regression: "ساعت 12 دیجی‌کالا" previously matched "12 دی"!
        val recv = epochTehran(2026, 11, 26, 21, 0)
        val win = ActiveWindowResolver.resolve("راس ساعت 12 دیجی‌کالا باش کد: DGK500", recv, tehran)
        assertNull(win.expiresAtMs)
        assertEquals(ExpiryConfidence.UNKNOWN, win.confidence)

        val endNight = ActiveWindowResolver.resolve("فقط تا آخر شب", recv, tehran)
        assertEquals(ExpiryConfidence.SAME_DAY, endNight.confidence)
        assertFalse(endNight.isActive(epochTehran(2026, 11, 27, 1, 0)))
    }

    @Test
    fun rejectsUnreasonablyFarFutureExpiryDates() {
        val recv = epochTehran(2026, 12, 21, 12, 0)
        // 2-digit bogus year token like "تا 60/10/10" (1460 SH == 2081 AD) must be rejected
        val bogus = ActiveWindowResolver.resolve("تخفیف تا 60/10/10", recv, tehran)
        assertNull(bogus.expiresAtMs)
        assertEquals(ExpiryConfidence.UNKNOWN, bogus.confidence)
    }

    @Test
    fun doesNotConfuseSlashDecimalAmountWithShamsiDate() {
        // Real regression: "تا ۱/۵ میلیون تخفیف" previously matched "1/5" as Farvardin 5!
        val recv = epochTehran(2026, 11, 18, 15, 40)
        val win = ActiveWindowResolver.resolve("۳۰٪ تخفیف تا ۱/۵ میلیون تخفیف مثبت سبز", recv, tehran)
        assertNull(win.expiresAtMs)
        assertEquals(ExpiryConfidence.UNKNOWN, win.confidence)
    }

    @Test
    fun returnsUnknownWhenNoDateExists() {
        val win = ActiveWindowResolver.resolve("تخفیف ویژه برای شما", epochTehran(2026, 12, 21), tehran)
        assertNull(win.expiresAtMs)
        assertEquals(ExpiryConfidence.UNKNOWN, win.confidence)
        assertTrue(win.isActive(epochTehran(2027, 1, 1)))
    }
}
