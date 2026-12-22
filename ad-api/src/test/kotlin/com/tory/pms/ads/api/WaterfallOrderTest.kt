package com.tory.pms.ads.api

import org.junit.Assert.assertEquals
import org.junit.Test

class WaterfallOrderTest {

    @Test
    fun splitsFiftyFiftyByStableBucket() {
        val a = WaterfallOrder.decide(bucket = 49, adiveryFirstPercent = 50)
        assertEquals(WaterfallNetwork.ADIVERY, a.primary)
        assertEquals(WaterfallNetwork.TAPSELL_PLUS, a.secondary)
        assertEquals("adivery_first", a.groupName)

        val b = WaterfallOrder.decide(bucket = 50, adiveryFirstPercent = 50)
        assertEquals(WaterfallNetwork.TAPSELL_PLUS, b.primary)
        assertEquals(WaterfallNetwork.ADIVERY, b.secondary)
        assertEquals("tapsell_first", b.groupName)
    }

    @Test
    fun honorsZeroAndHundredOverrides() {
        assertEquals(WaterfallNetwork.TAPSELL_PLUS, WaterfallOrder.decide(bucket = 0, adiveryFirstPercent = 0).primary)
        assertEquals(WaterfallNetwork.ADIVERY, WaterfallOrder.decide(bucket = 99, adiveryFirstPercent = 100).primary)
    }

    @Test
    fun clampsOutOfRangePercentAndHandlesUnsetBucket() {
        assertEquals(WaterfallNetwork.ADIVERY, WaterfallOrder.decide(bucket = -1, adiveryFirstPercent = 50).primary)
        assertEquals(WaterfallNetwork.TAPSELL_PLUS, WaterfallOrder.decide(bucket = 10, adiveryFirstPercent = -20).primary)
        assertEquals(WaterfallNetwork.ADIVERY, WaterfallOrder.decide(bucket = 99, adiveryFirstPercent = 150).primary)
    }
}
