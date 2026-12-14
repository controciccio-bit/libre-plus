package com.example

import com.example.ai.AiConnectionSource
import com.example.ai.FoodInsulinAiAdvisor
import com.example.data.ActiveInsulinCalculator
import com.example.data.BolusCalculator
import com.example.data.CarbRatioSchedule
import com.example.data.DiaryTimestampHelper
import com.example.data.DoseCategory
import com.example.data.FirestoreCarbRatioSchedule
import com.example.data.FirestoreMealLog
import com.example.data.FirestoreTherapySettings
import com.example.data.GlucoseUnit
import com.example.data.GlycemicCurveEstimator
import com.example.data.MealLogEntity
import com.example.data.PenRoundingStep
import com.example.data.TherapySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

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
        assertEquals(
            FoodInsulinAiAdvisor.resolveEffectiveApiKey(""),
            FoodInsulinAiAdvisor.resolveEffectiveApiKey("GEMINI_API_KEY_DEFAULT_VALUE")
        )
    }

    @Test
    fun resolveConnectionConfig_usesFixedBuildProxyAndNormalizesUrl() {
        assertEquals(
            "https://my-proxy.a.run.app",
            FoodInsulinAiAdvisor.normalizeProxyUrl("  https://my-proxy.a.run.app/analyze-meal/  ")
        )
        assertEquals("", FoodInsulinAiAdvisor.normalizeProxyUrl("GEMINI_PROXY_URL_DEFAULT_VALUE"))

        val defaultBuildConfig = FoodInsulinAiAdvisor.resolveConnectionConfig()
        assertEquals(AiConnectionSource.BUILD_PROXY, defaultBuildConfig.source)
        assertEquals("https://libre-plus.onrender.com", defaultBuildConfig.proxyUrl)
    }

    @Test
    fun mergeUtcDateAndLocalTime_preservesSelectedCalendarDayAndHourMinute() {
        val utcMidnight = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.DECEMBER, 4)
        }.timeInMillis
        val romeTz = TimeZone.getTimeZone("Europe/Rome")

        val merged = DiaryTimestampHelper.mergeUtcDateAndLocalTime(
            utcDateMillis = utcMidnight,
            hourOfDay = 21,
            minute = 35,
            localTimeZone = romeTz
        )

        val resultCal = Calendar.getInstance(romeTz).apply { timeInMillis = merged }
        assertEquals(2026, resultCal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, resultCal.get(Calendar.MONTH))
        assertEquals(4, resultCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, resultCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(35, resultCal.get(Calendar.MINUTE))
        assertEquals(0, resultCal.get(Calendar.SECOND))
    }

    @Test
    fun activeInsulinCalculator_decaysMonotonicallyAndExcludesBasal() {
        assertEquals(1.0, ActiveInsulinCalculator.remainingFraction(0.0, 5), 0.001)
        assertEquals(0.0, ActiveInsulinCalculator.remainingFraction(300.0, 5), 0.001)

        val f60 = ActiveInsulinCalculator.remainingFraction(60.0, 5)
        val f150 = ActiveInsulinCalculator.remainingFraction(150.0, 5)
        assertTrue("Expected decay over time ($f60 -> $f150)", f60 in 0.5..0.95 && f150 in 0.1..f60)

        val now = 1_700_000_000_000L
        val logs = listOf(
            MealLogEntity(
                id = 1,
                title = "Pranzo",
                insulinUnits = 6.0,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = now - 60 * 60_000L
            ),
            MealLogEntity(
                id = 2,
                title = "Basale sera",
                insulinUnits = 18.0,
                category = DoseCategory.BASAL,
                timestampMillis = now - 60 * 60_000L
            ),
            MealLogEntity(
                id = 3,
                title = "Colazione scaduta",
                insulinUnits = 4.0,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = now - 360 * 60_000L
            )
        )

        val summary = ActiveInsulinCalculator.calculateSummary(
            logs = logs,
            nowMillis = now,
            durationHours = 5
        )
        assertEquals(1, summary.activeDoses.size)
        assertEquals(1L, summary.activeDoses.first().entry.id)
        assertEquals(6.0 * f60, summary.totalActiveUnits, 0.05)
        assertEquals(240L, summary.estimatedMinutesToZero)
        assertTrue(summary.projectionPoints.first().totalUnits > summary.projectionPoints.last().totalUnits)
    }

    @Test
    fun firestoreModels_mapSafelyWithUnknownEnumsAndStableIds() {
        val cloudLog = FirestoreMealLog(
            id = "doc_abc_123",
            userId = "uid_1",
            title = "Colazione",
            estimatedCarbsGrams = 45L,
            insulinUnits = 4.5,
            category = "UNKNOWN_FUTURE_CATEGORY",
            glucoseMgDl = 128L,
            usedCamera = true,
            note = "Cappuccino e fette",
            timestampMillis = 1_700_000_000_000L
        )
        val entity = cloudLog.toMealLogEntity()
        assertEquals("doc_abc_123", entity.cloudId)
        assertEquals(DoseCategory.MEAL_BOLUS, entity.category)
        assertEquals(45, entity.estimatedCarbsGrams)
        assertEquals(128, entity.glucoseMgDl)
        assertEquals(
            FirestoreMealLog.stableNumericId("doc_abc_123"),
            entity.id
        )

        val cloudSettings = FirestoreTherapySettings(
            id = "therapy",
            userId = "uid_1",
            glucoseUnit = "UNKNOWN_UNIT",
            carbRatioGramsPerUnit = 9.0,
            correctionFactorMgDlPerUnit = 40.0,
            targetGlucoseMgDl = 105L,
            roundingStep = "ONE",
            insulinDurationHours = 99L,
            carbRatioSchedules = listOf(
                FirestoreCarbRatioSchedule(
                    id = "s1",
                    label = "Colazione",
                    startMinutes = 360L,
                    endMinutes = 660L,
                    carbRatioGramsPerUnit = 7.5,
                    correctionFactorMgDlPerUnit = 35.0,
                    targetGlucoseMgDl = 100L
                ),
                FirestoreCarbRatioSchedule(
                    id = "invalid_empty",
                    label = "   ",
                    startMinutes = 0L,
                    endMinutes = 60L,
                    carbRatioGramsPerUnit = 10.0
                )
            )
        )
        val mappedSettings = cloudSettings.toTherapySettings()
        assertEquals(GlucoseUnit.MG_DL, mappedSettings.glucoseUnit)
        assertEquals(PenRoundingStep.ONE, mappedSettings.roundingStep)
        assertEquals(6, mappedSettings.insulinDurationHours)
        assertEquals(105, mappedSettings.targetGlucoseMgDl)
        assertEquals(1, mappedSettings.carbRatioSchedules.size)
        assertEquals("Colazione", mappedSettings.carbRatioSchedules.first().label)
        assertEquals(7.5, mappedSettings.carbRatioSchedules.first().carbRatioGramsPerUnit, 0.001)
        assertEquals(35.0, mappedSettings.carbRatioSchedules.first().correctionFactorMgDlPerUnit ?: 0.0, 0.001)
        assertEquals(100, mappedSettings.carbRatioSchedules.first().targetGlucoseMgDl)
    }

    @Test
    fun carbRatioSchedules_resolveActiveDayAndOvernightSlotsAndFallback() {
        val romeTz = TimeZone.getTimeZone("Europe/Rome")
        val settings = TherapySettings(
            carbRatioGramsPerUnit = 10.0,
            correctionFactorMgDlPerUnit = 50.0,
            targetGlucoseMgDl = 110,
            roundingStep = PenRoundingStep.HALF,
            carbRatioSchedules = listOf(
                CarbRatioSchedule(
                    id = "c",
                    label = "Colazione",
                    startMinutes = 6 * 60,
                    endMinutes = 11 * 60,
                    carbRatioGramsPerUnit = 8.0,
                    correctionFactorMgDlPerUnit = 40.0,
                    targetGlucoseMgDl = 100
                ),
                CarbRatioSchedule(
                    id = "p",
                    label = "Pranzo",
                    startMinutes = 11 * 60,
                    endMinutes = 15 * 60,
                    carbRatioGramsPerUnit = 12.0,
                    correctionFactorMgDlPerUnit = null,
                    targetGlucoseMgDl = null
                ),
                CarbRatioSchedule(
                    id = "n",
                    label = "Notte",
                    startMinutes = 23 * 60,
                    endMinutes = 6 * 60,
                    carbRatioGramsPerUnit = 15.0,
                    correctionFactorMgDlPerUnit = 60.0,
                    targetGlucoseMgDl = 120
                )
            )
        )

        fun tsAt(hour: Int, minute: Int): Long = Calendar.getInstance(romeTz).apply {
            clear()
            set(2026, Calendar.DECEMBER, 14, hour, minute, 0)
        }.timeInMillis

        // 08:30 -> Colazione (I:C 8, ISF 40, Target 100)
        assertEquals("Colazione", settings.resolveActiveScheduleForTimestamp(tsAt(8, 30), romeTz)?.label)
        assertEquals(8.0, settings.resolveCarbRatioForTimestamp(tsAt(8, 30), romeTz), 0.001)
        assertEquals(40.0, settings.resolveCorrectionFactorForTimestamp(tsAt(8, 30), romeTz), 0.001)
        assertEquals(100, settings.resolveTargetGlucoseForTimestamp(tsAt(8, 30), romeTz))

        // Boundary 11:00 -> Pranzo (I:C 12, inherits base ISF 50 & Target 110)
        assertEquals("Pranzo", settings.resolveActiveScheduleForTimestamp(tsAt(11, 0), romeTz)?.label)
        assertEquals(12.0, settings.resolveCarbRatioForTimestamp(tsAt(11, 0), romeTz), 0.001)
        assertEquals(50.0, settings.resolveCorrectionFactorForTimestamp(tsAt(11, 0), romeTz), 0.001)
        assertEquals(110, settings.resolveTargetGlucoseForTimestamp(tsAt(11, 0), romeTz))

        // Overnight 02:15 -> Notte (I:C 15, ISF 60, Target 120)
        assertEquals("Notte", settings.resolveActiveScheduleForTimestamp(tsAt(2, 15), romeTz)?.label)
        assertEquals(15.0, settings.resolveCarbRatioForTimestamp(tsAt(2, 15), romeTz), 0.001)
        assertEquals(60.0, settings.resolveCorrectionFactorForTimestamp(tsAt(2, 15), romeTz), 0.001)
        assertEquals(120, settings.resolveTargetGlucoseForTimestamp(tsAt(2, 15), romeTz))

        // Gap at 18:00 -> fallback to base values (I:C 10, ISF 50, Target 110)
        assertNull(settings.resolveActiveScheduleForTimestamp(tsAt(18, 0), romeTz))
        assertEquals(10.0, settings.resolveCarbRatioForTimestamp(tsAt(18, 0), romeTz), 0.001)
        assertEquals(50.0, settings.resolveCorrectionFactorForTimestamp(tsAt(18, 0), romeTz), 0.001)
        assertEquals(110, settings.resolveTargetGlucoseForTimestamp(tsAt(18, 0), romeTz))

        // BolusCalculator at 08:30 with 180 mg/dL & 48g CHO:
        // meal = 48 / 8 = 6.0 U; corr = (180 - 100) / 40 = 2.0 U -> total = 8.0 U
        val morningEstimate = BolusCalculator.calculateReference(
            carbsGrams = 48.0,
            currentGlucoseMgDl = 180,
            settings = settings,
            timestampMillis = tsAt(8, 30),
            timeZone = romeTz
        )
        assertEquals(6.0, morningEstimate.mealUnits, 0.01)
        assertEquals(2.0, morningEstimate.correctionUnits, 0.01)
        assertEquals(8.0, morningEstimate.totalRoundedUnits, 0.01)
    }
}
