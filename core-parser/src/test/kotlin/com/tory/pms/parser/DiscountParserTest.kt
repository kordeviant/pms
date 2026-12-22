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
              "id": "snappfood",
              "displayName": "Snappfood",
              "displayNameFa": "اسنپ‌فود",
              "packageNames": ["cab.snapp.snappfood"],
              "senderPatterns": ["snappfood"],
              "keywords": ["اسنپ‌فود", "اسنپ فود", "snappfood"],
              "deepLink": "snappfood://",
              "defaultCurrency": "TOMAN"
            },
            {
              "id": "snapp",
              "displayName": "Snapp",
              "displayNameFa": "اسنپ",
              "packageNames": ["cab.snapp.passenger"],
              "senderPatterns": ["snapp", "1000951"],
              "keywords": ["اسنپ", "snapp"],
              "deepLink": "snapp://",
              "defaultCurrency": "TOMAN"
            },
            {
              "id": "digikala",
              "displayName": "Digikala",
              "displayNameFa": "دیجی‌کالا",
              "packageNames": ["com.digikala.firebolt"],
              "senderPatterns": ["digikala", "mydigikala", "5000333", "500036193"],
              "keywords": ["دیجی کالا", "دیجی‌کالا", "digikala"],
              "deepLink": "digikala://",
              "defaultCurrency": "TOMAN"
            },
            {
              "id": "okala",
              "displayName": "Okala",
              "displayNameFa": "اکالا",
              "packageNames": ["com.okala"],
              "senderPatterns": ["okala", "200054595"],
              "keywords": ["اکالا", "okala"],
              "deepLink": "okala://",
              "defaultCurrency": "TOMAN"
            },
            {
              "id": "technolife",
              "displayName": "TechnoLife",
              "displayNameFa": "تکنولایف",
              "packageNames": ["ir.technolife.app"],
              "senderPatterns": ["technolife"],
              "keywords": ["تکنولایف", "technolife"],
              "deepLink": "technolife://",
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
    fun parsesReversedPercentAndShamsiExpiry() {
        val sms = "٪۷۰ تخفیف وانت اسنپ! تا سقف ۱۵۰ هزار تومن کد: VNT70A اعتبار: ۱۴ اردیبهشت i.snapp.co/abc لغو ۱۱"
        val res = parser.parse("981000951", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("snapp", res!!.merchantId)
        assertEquals("VNT70A", res.code)
        assertEquals(DiscountType.PERCENT, res.discountType)
        assertEquals(70L, res.discountValue)
        assertEquals(150_000L, res.maxCap)
        assertEquals("اعتبار: 14 اردیبهشت", res.rawExpiryText)
    }

    @Test
    fun parsesOkalaWithPersianDiacritic() {
        val sms = "۶۰ هزار تومان کد تخفیف اُکالا+ارسال رایگان کد: OK60FREE حداقل خرید ۱۰۰ تا ۳روز Okala.ir/y لغو۱۱"
        val res = parser.parse("98200054595", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("okala", res!!.merchantId)
        assertEquals("OK60FREE", res.code)
        assertEquals(60_000L, res.discountValue)
    }

    @Test
    fun parsesDigikalaMultiUseAndShortMillionSlang() {
        val sms1 = "۱۲۰ هزار تومان تخفیف و ارسال رایگان کد دوبار مصرف ۶۰ تومانی: DGK2X60 فقط تا فردا سوپرمارکت دیجی‌کالا i.dgk.me/ab لغو:11"
        val r1 = parser.parse("+98500036193", sms1, nowMs, nowMs)
        assertNotNull(r1)
        assertEquals("digikala", r1!!.merchantId)
        assertEquals("DGK2X60", r1.code)
        assertEquals(120_000L, r1.discountValue)

        val sms2 = "پرفروش‌ها با ۵۰۰ تومن تخفیف کد TECH500 کف ۳م‌ت tech.ir/nk لغو 11"
        val r2 = parser.parse("TechnoLife", sms2, nowMs, nowMs)
        assertNotNull(r2)
        assertEquals("technolife", r2!!.merchantId)
        assertEquals("TECH500", r2.code)
        assertEquals(3_000_000L, r2.minOrder)
    }

    @Test
    fun parsesFixedThousandTomanDigikalaPromo() {
        val sms = "دیجی‌کالا: ۱۰۰ هزار تومان تخفیف خرید اول، حداقل خرید ۳۰۰ هزار تومان. کد: DIGI100K"
        val res = parser.parse("+985000333", sms, nowMs, nowMs)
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
    fun rejectsOtpAndBankSenders() {
        assertNull(parser.parse("Snapp", "کد ورود به اسنپ: 482910", nowMs, nowMs))
        assertNull(parser.parse("BankMelli", "تخفیف و برداشت مبلغ 500,000 ریال مانده 12,000,000 ریال کد: 1234", nowMs, nowMs))
        assertNull(parser.parse("Digikala", "Your verification code is 123456", nowMs, nowMs))
    }

    @Test
    fun deduplicationHashIsStableAcrossIdenticalPromos() {
        val a = parser.parse("Snapp", "اسنپ ۳۰% تخفیف کد: SAVE30", nowMs, nowMs)!!
        val b = parser.parse("Snapp", "تخفیف ۳۰ درصدی اسنپ با کد تخفیف: SAVE30", nowMs - 10_000, nowMs)!!
        assertEquals(a.dedupHash, b.dedupHash)
    }

    @Test
    fun prefersFixedPromoOverAmazingSaleHypePercent() {
        val sms = "۶۶۰ هزار تومان تخفیف سوپرمارکتی با ارسال رایگان تا ۹۹٪ تخفیف شگفت‌انگیز کد: DGK660 تا شنبه شب در سوپرمارکت دیجی‌کالا"
        val res = parser.parse("+98500033612", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("digikala", res!!.merchantId)
        assertEquals(DiscountType.FIXED_AMOUNT, res.discountType)
        assertEquals(660_000L, res.discountValue)
        assertNotNull(res.expiresAtMs)
    }

    @Test
    fun extractsCompanyFromMessageBodyEvenWhenSharedShortcodeDiffers() {
        // Sender 5000333 is listed on Digikala, but this message promotes Snappfood!
        val sms = "۵۰ هزار تومان تخفیف سفارش غذا از اسنپ‌فود با ارسال رایگان! کد: FOOD50A دوبار مصرف فقط امروز"
        val res = parser.parse("+985000333", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("snappfood", res!!.merchantId)
        assertEquals(PromoCategory.FOOD, res.category)
        assertTrue(res.freeDelivery)
        assertEquals(2, res.maxUses)
        assertTrue(res.scopeTags.contains("ارسال رایگان"))
        assertTrue(res.scopeTags.contains("2 بار مصرف"))
    }

    @Test
    fun infersUnknownBrandFromUrlDomainInsteadOfShortcode() {
        val sms = "تخفیف ۱۵۰ هزار تومانی خرید کتاب! کد: BOOK150 تا ۳ روز fidibo.com/x9 لغو11"
        val res = parser.parse("+982178761000", sms, nowMs, nowMs)
        assertNotNull(res)
        assertEquals("Fidibo", res!!.merchantName)
        assertEquals("url_domain", res.brandSource)
        assertEquals(PromoCategory.ENTERTAINMENT, res.category)
    }

    @Test
    fun classifiesTravelAndSupermarketCategoriesAccurately() {
        val flight = parser.parse("981000951", "۱۰۰ هزار تومان تخفیف بلیت پرواز داخلی با اسنپ! کد: FLY100A", nowMs, nowMs)!!
        assertEquals("snapp", flight.merchantId)
        assertEquals(PromoCategory.TRAVEL, flight.category)

        val market = parser.parse("+985000333", "تخفیف سوپرمارکت دیجی‌کالا با ارسال رایگان کد: MKT40X", nowMs, nowMs)!!
        assertEquals("digikala", market.merchantId)
        assertEquals(PromoCategory.SUPERMARKET, market.category)
    }

    @Test
    fun extractsPercentMaxCapWithSlashDecimalAndWithoutSaqf() {
        val sms1 = "۳۰٪ تخفیف محصولات داروخانه‌ای! تا ۱/۵ میلیون تخفیف کد درگاه دیجی‌پی: DGP30X"
        val r1 = parser.parse("+985000353924", sms1, nowMs, nowMs)
        assertNotNull(r1)
        assertEquals(DiscountType.PERCENT, r1!!.discountType)
        assertEquals(30L, r1.discountValue)
        assertEquals(1_500_000L, r1.maxCap)
        assertNull(r1.expiresAtMs)

        val sms2 = "10 درصد تخفیف تا 100 هزار تومان با حداقل خرید 700 هزار تومان کد تخفیف شما : DGK10A"
        val r2 = parser.parse("HAMRAHAVAL", sms2, nowMs, nowMs)
        assertNotNull(r2)
        assertEquals(DiscountType.PERCENT, r2!!.discountType)
        assertEquals(10L, r2.discountValue)
        assertEquals(100_000L, r2.maxCap)
        assertEquals(700_000L, r2.minOrder)
    }

    @Test
    fun threeMillionDealOutranksSmallerExpiringSoonDeal() {
        val big = parser.parse("TechnoLife", "تخفیف ۳ میلیون تومان کد: BIG3M", nowMs - 5L * 86_400_000L, nowMs)!!
        val smallUrgent = parser.parse("Snapp", "تخفیف ۵۰ هزار تومان کد: SML50K تا ۲ ساعت", nowMs, nowMs)!!
        assertTrue("Expected 3M (${big.score}) > 50K urgent (${smallUrgent.score})", big.score > smallUrgent.score)

        val oneM = parser.parse("TechnoLife", "تخفیف ۱ میلیون تومان کد: BIG1M", nowMs, nowMs)!!
        assertTrue("Expected 3M (${big.score}) > 1M (${oneM.score})", big.score > oneM.score)
    }

    @Test
    fun scorerRanksHigherRecentDiscountFirst() {
        val hot = parser.parse("Snapp", "اسنپ ۵۰% تخفیف کد: HOT50", nowMs, nowMs)!!
        val oldSmall = parser.parse("Okala", "اکالا ۱۰% تخفیف کد: LOW10", nowMs - 10L * 86_400_000L, nowMs)!!
        assertTrue(hot.score > oldSmall.score)
    }
}
