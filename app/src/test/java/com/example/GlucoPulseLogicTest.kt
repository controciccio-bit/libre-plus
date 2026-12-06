package com.example

import com.example.ai.AiConnectionSource
import com.example.ai.FoodInsulinAiAdvisor
import com.example.data.BolusCalculator
import com.example.data.GlucoseUnit
import com.example.data.GlycemicCurveEstimator
import com.example.data.PenRoundingStep
import com.example.data.TherapySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoPulseLogicTest {

    @Test
    fun calculateReference_roundsToHalfUnitCorrectly() {
        val settings = TherapySettings(
            carbRatioGramsPerUnit = 10.0,
            correctionFactorMgDlPerUnit = 50.0,
            targetGlucoseMgDl = 110,
            roundingStep = PenRoundingStep.HALF
        )
        // 58g / 10 = 5.8 U; (160 - 110) / 50 = 1.0 U; total = 6.8 -> 7.0 U
        val estimate = BolusCalculator.calculateReference(
            carbsGrams = 58.0,
            currentGlucoseMgDl = 160,
            settings = settings
        )
        assertEquals(5.8, estimate.mealUnits, 0.01)
        assertEquals(1.0, estimate.correctionUnits, 0.01)
        assertEquals(7.0, estimate.totalRoundedUnits, 0.01)
    }

    @Test
    fun calculateReference_roundsToWholeUnitWhenConfigured() {
        val settings = TherapySettings(
            carbRatioGramsPerUnit = 12.0,
            correctionFactorMgDlPerUnit = 40.0,
            targetGlucoseMgDl = 100,
            roundingStep = PenRoundingStep.ONE
        )
        // 30g / 12 = 2.5 U; no glucose -> 2.5 rounded to 1.0 step -> 3.0 U
        val estimate = BolusCalculator.calculateReference(
            carbsGrams = 30.0,
            currentGlucoseMgDl = null,
            settings = settings
        )
        assertEquals(2.5, estimate.mealUnits, 0.01)
        assertEquals(0.0, estimate.correctionUnits, 0.01)
        assertEquals(3.0, estimate.totalRoundedUnits, 0.01)
    }

    @Test
    fun calculateReference_appliesHypoSafetyReductionBelow70() {
        val settings = TherapySettings(
            carbRatioGramsPerUnit = 10.0,
            correctionFactorMgDlPerUnit = 50.0,
            targetGlucoseMgDl = 110,
            roundingStep = PenRoundingStep.HALF
        )
        // 30g / 10 = 3.0 U; hypo < 70 applies -0.5 U safety margin -> 2.5 U
        val estimate = BolusCalculator.calculateReference(
            carbsGrams = 30.0,
            currentGlucoseMgDl = 64,
            settings = settings
        )
        assertEquals(3.0, estimate.mealUnits, 0.01)
        assertEquals(0.0, estimate.correctionUnits, 0.01)
        assertEquals(2.5, estimate.totalRoundedUnits, 0.01)
    }

    @Test
    fun parseGlucoseInputToMgDl_handlesBothUnitsAndInvalidInputs() {
        assertEquals(145, BolusCalculator.parseGlucoseInputToMgDl("145", GlucoseUnit.MG_DL))
        assertEquals(180, BolusCalculator.parseGlucoseInputToMgDl("10.0", GlucoseUnit.MMOL_L))
        assertEquals(144, BolusCalculator.parseGlucoseInputToMgDl("8,0", GlucoseUnit.MMOL_L))
        assertNull(BolusCalculator.parseGlucoseInputToMgDl("", GlucoseUnit.MG_DL))
        assertNull(BolusCalculator.parseGlucoseInputToMgDl("5", GlucoseUnit.MG_DL))
        assertNull(BolusCalculator.parseGlucoseInputToMgDl("abc", GlucoseUnit.MG_DL))
    }

    @Test
    fun buildFallbackCurve_peaksEarlierForRapidoThanLento() {
        val fastCurve = GlycemicCurveEstimator.buildFallbackCurve(
            carbsGrams = 60,
            baselineMgDl = 100,
            speedLabel = "Rapido"
        )
        val slowCurve = GlycemicCurveEstimator.buildFallbackCurve(
            carbsGrams = 60,
            baselineMgDl = 100,
            speedLabel = "Lento"
        )
        assertEquals(7, fastCurve.size)
        assertEquals(100, fastCurve.first().predictedGlucoseMgDl)
        val fastPeakMin = fastCurve.maxBy { it.predictedGlucoseMgDl }.minutesAfterMeal
        val slowPeakMin = slowCurve.maxBy { it.predictedGlucoseMgDl }.minutesAfterMeal
        assertTrue("Expected fast curve ($fastPeakMin) to peak earlier than slow ($slowPeakMin)", fastPeakMin < slowPeakMin)
    }

    @Test
    fun resolveEffectiveApiKey_prefersUserKeyAndIgnoresPlaceholder() {
        assertEquals("AIzaTestKey123", FoodInsulinAiAdvisor.resolveEffectiveApiKey("  AIzaTestKey123  "))
        assertEquals("", FoodInsulinAiAdvisor.resolveEffectiveApiKey("GEMINI_API_KEY_DEFAULT_VALUE"))
    }

    @Test
    fun resolveConnectionConfig_prioritizesProxyAndNormalizesUrl() {
        assertEquals(
            "https://my-proxy.a.run.app",
            FoodInsulinAiAdvisor.normalizeProxyUrl("  https://my-proxy.a.run.app/analyze-meal/  ")
        )
        assertEquals("", FoodInsulinAiAdvisor.normalizeProxyUrl("GEMINI_PROXY_URL_DEFAULT_VALUE"))

        val proxyConfig = FoodInsulinAiAdvisor.resolveConnectionConfig(
            customProxyUrl = "https://my-proxy.a.run.app/",
            customProxyToken = "  secret-tok ",
            customApiKey = "AIzaShouldBeLowerPriority"
        )
        assertEquals(AiConnectionSource.CUSTOM_PROXY, proxyConfig.source)
        assertEquals("https://my-proxy.a.run.app", proxyConfig.proxyUrl)
        assertEquals("secret-tok", proxyConfig.proxyToken)

        val defaultBuildConfig = FoodInsulinAiAdvisor.resolveConnectionConfig(
            customProxyUrl = "",
            customProxyToken = "",
            customApiKey = ""
        )
        assertEquals(AiConnectionSource.BUILD_PROXY, defaultBuildConfig.source)
        assertEquals("https://libre-plus.onrender.com", defaultBuildConfig.proxyUrl)
    }
}
