package com.tory.pms.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscountParserTest {

    private val testCatalog = MerchantCatalog.fromJson(
        """
        {
          "merchants": [
            {
              "id": "snapp",
              "displayName": "Snapp",
              "displayNameFa": "اسنپ",
              "packageNames": ["cab.snapp.passenger"],
              "senderPatterns": ["snapp", "10002000"],
              "keywords": ["اسنپ", "snapp"],
              "deepLink": "snapp://",
              "defaultCurrency": "TOMAN"
            },
            {
              "id": "digikala",
              "displayName": "Digikala",
              "displayNameFa": "دیجی‌کالا",
              "packageNames": ["com.digikala"],
              "senderPatterns": ["digikala"],
              "keywords": ["دیجی کالا", "دیجی‌کالا", "digikala"],
              "deepLink": "digikala://",
              "defaultCurrency": "TOMAN"
            },
            {
              "id": "okala",
              "displayName": "Okala",
              "displayNameFa": "اکالا",
              "packageNames": ["com.okala.app"],
              "senderPatterns": ["okala"],
              "keywords": ["اکالا", "okala"],
              "deepLink": "okala://",
              "defaultCurrency": "TOMAN"
            }
          ]
        }
        """.trimIndent()
    )

    private val parser = DiscountParser(testCatalog)
    private val nowMs = 1_766_300_000_000L

    @Test
    fun parsesPersianPercentPromoWithPersianDigits() {
        val sms = "اسنپ: ۴۰٪ تخفیف سفر تا سقف ۵۰ هزار تومان! کد تخفیف: SNP40X فقط امروز"
        val res = parser.parse("Snapp", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("snapp", res!!.merchantId)
        assertEquals("SNP40X", res.code)
        assertEquals(DiscountType.PERCENT, res.discountType)
        assertEquals(40L, res.discountValue)
        assertEquals(50_000L, res.maxCap)
        assertEquals("فقط امروز", res.rawExpiryText)
    }

    @Test
    fun parsesFixedThousandTomanDigikalaPromo() {
        val sms = "دیجی‌کالا: ۱۰۰ هزار تومان تخفیف خرید اول، حداقل خرید ۳۰۰ هزار تومان. کد: DIGI100K"
        val res = parser.parse("+98100055", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("digikala", res!!.merchantId)
        assertEquals("DIGI100K", res.code)
        assertEquals(DiscountType.FIXED_AMOUNT, res.discountType)
        assertEquals(100_000L, res.discountValue)
        assertEquals(300_000L, res.minOrder)
    }

    @Test
    fun parsesFreeDeliveryOkalaPromo() {
        val sms = "اکالا: ارسال رایگان سفارش امروز! کد تخفیف: OKFREE9"
        val res = parser.parse("Okala", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("okala", res!!.merchantId)
        assertEquals("OKFREE9", res.code)
        assertEquals(DiscountType.FREE_DELIVERY, res.discountType)
    }

    @Test
    fun rejectsOtpAndBankTransactions() {
        assertNull(parser.parse("Snapp", "کد ورود به اسنپ: 482910", nowMs, nowMs))
        assertNull(parser.parse("Bank", "برداشت مبلغ 500,000 ریال مانده 12,000,000 ریال", nowMs, nowMs))
        assertNull(parser.parse("Digikala", "Your verification code is 123456", nowMs, nowMs))
    }

    @Test
    fun deduplicationHashIsStableAcrossIdenticalPromos() {
        val a = parser.parse("Snapp", "اسنپ ۳۰% تخفیف کد: SAVE30", nowMs, nowMs)!!
        val b = parser.parse("Snapp", "تخفیف ۳۰ درصدی اسنپ با کد تخفیف: SAVE30", nowMs - 10_000, nowMs)!!
        assertEquals(a.dedupHash, b.dedupHash)
    }

    @Test
    fun scorerRanksHigherRecentDiscountFirst() {
        val hot = parser.parse("Snapp", "اسنپ ۵۰% تخفیف کد: HOT50", nowMs, nowMs)!!
        val oldSmall = parser.parse("Okala", "اکالا ۱۰% تخفیف کد: LOW10", nowMs - 10L * 86_400_000L, nowMs)!!
        assertTrue(hot.score > oldSmall.score)
    }
}
