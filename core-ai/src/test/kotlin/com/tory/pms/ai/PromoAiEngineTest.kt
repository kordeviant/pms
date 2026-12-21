package com.tory.pms.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PromoAiEngineTest {

    private fun loadBundledEngine(): PromoAiEngine {
        val modelFile = File("../app/src/main/assets/pms_ai_model.bin")
        assertTrue("Model asset must exist at ${modelFile.absolutePath}", modelFile.exists())
        return modelFile.inputStream().use { PromoAiEngine.load(it) }
    }

    @Test
    fun generalizesToUnseenPersianSlangExpiryAndRejectsClockTrap() {
        val ai = loadBundledEngine()

        // Unseen casual phrasings NOT hardcoded in ActiveWindowResolver regex
        val a = ai.analyze("کدتون تا اخر شب قابل استفادس")
        assertEquals("SAME_DAY", a.expiryIntent.label)
        assertTrue("expected high confidence, got ${a.expiryIntent.confidence}", a.expiryIntent.confidence > 0.5f)

        val b = ai.analyze("کد تخفیف خرید امروز شما فعال شد فرصت استفاده تا ساعتی دیگه")
        assertEquals("SAME_DAY", b.expiryIntent.label)

        val c = ai.analyze("اعتبار کدتون تموم میشه فردا شب")
        assertEquals("TOMORROW", c.expiryIntent.label)

        val d = ai.analyze("حداکثر تا آخر هفته برای خرید اقدام کنید")
        assertEquals("WEEKDAY", d.expiryIntent.label)

        // Real regression trap: "راس ساعت 12 دیجی‌کالا" MUST be NO_EXPIRY
        val trap = ai.analyze("راس ساعت ۱۲ دیجی‌کالا منتظرتیم کد تخفیف ویژه")
        assertEquals("NO_EXPIRY", trap.expiryIntent.label)
        assertEquals("SHOPPING", trap.category.label)

        // Non-promo OTP rejection
        val otp = ai.analyze("کد ورود به اسنپ: 482910")
        assertTrue("OTP promo prob should be low, got ${otp.isPromoProb}", otp.isPromoProb < 0.35f)
    }

    @Test
    fun classifiesCategoriesAccurately() {
        val ai = loadBundledEngine()
        assertEquals("TRAVEL", ai.analyze("بلیت قطار و پرواز ارزان‌تر با کد تخفیف").category.label)
        assertEquals("FOOD", ai.analyze("سفارش پیتزا و فست‌فود با کد هدیه").category.label)
        assertEquals("RIDE", ai.analyze("برای سفر اولت با اسنپ تخفیف ویژه داری").category.label)
        assertEquals("FINTECH", ai.analyze("خرید اقساطی طلای دیجیتال با دیجی پی").category.label)
        assertEquals("SUPERMARKET", ai.analyze("تخفیف نان و خواربار و ارسال رایگان سوپرمارکت").category.label)
    }
}
