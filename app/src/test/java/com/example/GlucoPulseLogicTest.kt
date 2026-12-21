package com.example

import com.example.ai.AiConnectionSource
import com.example.ai.FoodInsulinAiAdvisor
import com.example.data.ActiveInsulinCalculator
import com.example.data.BackupManager
import com.example.data.BolusCalculator
import com.example.data.BolusDeliveryMode
import com.example.data.CarbRatioSchedule
import com.example.data.DiaryCsvExporter
import com.example.data.DiaryTimestampHelper
import com.example.data.DoseCategory
import com.example.data.ExtendedBolusCalculator
import com.example.data.ExtendedBolusPreset
import com.example.data.FirestoreCarbRatioSchedule
import com.example.data.FirestoreMealLog
import com.example.data.FirestoreTherapySettings
import com.example.data.GlucoseUnit
import com.example.data.GlycemicCurveEstimator
import com.example.data.MealHistoryMatcher
import com.example.data.MealLogEntity
import com.example.data.PenRoundingStep
import com.example.data.SecondPartAction
import com.example.data.SecondPartOutcomeHelper
import com.example.data.SecondPartStatus
import com.example.data.TherapySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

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
    fun calculateReference_neverAddsCorrectionAtOrBelowTargetAndProtectsHypo() {
        val settings = TherapySettings(
            carbRatioGramsPerUnit = 10.0,
            correctionFactorMgDlPerUnit = 50.0,
            targetGlucoseMgDl = 110,
            roundingStep = PenRoundingStep.HALF
        )
        val atTarget = BolusCalculator.calculateReference(40.0, 110, settings)
        assertEquals(0.0, atTarget.correctionUnits, 0.001)
        assertEquals(4.0, atTarget.totalRoundedUnits, 0.001)

        val belowTarget = BolusCalculator.calculateReference(40.0, 88, settings)
        assertEquals(0.0, belowTarget.correctionUnits, 0.001)
        assertTrue(BolusCalculator.isBelowTarget(88, settings))
        assertFalse(BolusCalculator.isHypoglycemia(88))

        val hypo = BolusCalculator.calculateReference(30.0, 64, settings)
        assertEquals(0.0, hypo.correctionUnits, 0.001)
        assertEquals(2.5, hypo.totalRoundedUnits, 0.01)
        assertTrue(BolusCalculator.isHypoglycemia(64))
    }

    @Test
    fun parseMealAnalysisJson_enforcesZeroCorrectionBelowTargetAndUncertainty() {
        val rawAiJson = """
            {
              "mealTitle": "Pizza margherita",
              "recognizedFoods": [{"name": "Pizza margherita", "carbsGrams": 80}],
              "totalCarbsGrams": 80,
              "confidenceLabel": "Media",
              "mealUnits": 8.0,
              "correctionUnits": 1.5,
              "suggestedUnits": 9.5,
              "glycemicSpeedLabel": "Lento",
              "explanationIt": "Pasto ricco di carboidrati complessi e grassi.",
              "warningsIt": []
            }
        """.trimIndent()

        val result = FoodInsulinAiAdvisor.parseMealAnalysisJson(
            rawJson = rawAiJson,
            baselineMgDl = 65,
            usedDefaultBaseline = false,
            currentGlucoseMgDl = 65,
            effectiveTargetMgDl = 110
        )
        assertEquals(0.0, result.correctionUnits, 0.001)
        assertEquals(8.0, result.suggestedUnits, 0.001)
        assertTrue(result.warningsIt.any { it.contains("ipoglicemia", ignoreCase = true) })
        assertEquals(68, result.carbsUncertainty.minGrams)
        assertEquals(92, result.carbsUncertainty.maxGrams)
        assertEquals(15, result.carbsUncertainty.marginPercent)
    }

    @Test
    fun extendedBolusSplit_guaranteesExactSumAcrossStepsAndPercentages() {
        val startMillis = 1_700_000_000_000L
        val totals = listOf(0.0, 0.5, 1.0, 3.5, 5.5, 7.0, 8.5, 11.0, 13.5, 17.0)
        val percents = listOf(0, 33, 50, 60, 70, 75, 100)
        val steps = listOf(PenRoundingStep.HALF, PenRoundingStep.ONE)
        val durations = listOf(1, 2, 3)

        for (step in steps) {
            for (total in totals) {
                for (pct in percents) {
                    for (dur in durations) {
                        val split = ExtendedBolusCalculator.splitDose(
                            totalUnits = total,
                            immediatePercent = pct,
                            step = step,
                            durationHours = dur,
                            startTimeMillis = startMillis
                        )
                        assertTrue(
                            "Sum mismatch for step=$step total=$total pct=$pct: ${split.immediateUnits} + ${split.extendedUnits} != ${split.approvedTotalUnits}",
                            split.sumMatchesTotal
                        )
                        val tickCheckImm = abs((split.immediateUnits / step.step) - Math.round(split.immediateUnits / step.step))
                        val tickCheckExt = abs((split.extendedUnits / step.step) - Math.round(split.extendedUnits / step.step))
                        assertTrue("Immediate units not aligned to step $step: ${split.immediateUnits}", tickCheckImm < 0.001)
                        assertTrue("Extended units not aligned to step $step: ${split.extendedUnits}", tickCheckExt < 0.001)
                        assertEquals(startMillis + dur * 3_600_000L, split.scheduledSecondPartAtMillis)
                    }
                }
            }
        }
    }

    @Test
    fun secondPartOutcomeHelper_recordsDoneSnoozeAndSkipWithHistory() {
        val baseTime = 1_700_000_000_000L
        val scheduled = baseTime + 2 * 3_600_000L
        val initial = MealLogEntity(
            id = 10L,
            cloudId = "ext_1",
            title = "Pizza",
            estimatedCarbsGrams = 85,
            insulinUnits = 8.0,
            category = DoseCategory.MEAL_BOLUS,
            timestampMillis = baseTime,
            isExtendedBolus = true,
            immediatePercent = 50,
            immediateUnits = 4.0,
            extendedUnits = 4.0,
            extendedDurationHours = 2,
            secondPartScheduledAtMillis = scheduled,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN
        )

        val snoozed = SecondPartOutcomeHelper.applyAction(initial, SecondPartAction.SNOOZE_15M, scheduled)
        assertEquals(SecondPartStatus.PENDING, snoozed.secondPartStatus)
        assertEquals(scheduled + SecondPartOutcomeHelper.SNOOZE_DURATION_MILLIS, snoozed.secondPartScheduledAtMillis)
        assertEquals(1, SecondPartOutcomeHelper.parseHistoryLines(snoozed.secondPartLog).size)
        assertTrue(snoozed.secondPartLog.contains("Rimandata 15m"))

        val done = SecondPartOutcomeHelper.applyAction(snoozed, SecondPartAction.MARK_DONE, scheduled + 20 * 60_000L)
        assertEquals(SecondPartStatus.DONE, done.secondPartStatus)
        assertEquals(scheduled + 20 * 60_000L, done.secondPartActionAtMillis)
        assertEquals(2, SecondPartOutcomeHelper.parseHistoryLines(done.secondPartLog).size)
        assertTrue(done.secondPartLog.contains("Fatto alle"))

        val skipped = SecondPartOutcomeHelper.applyAction(initial, SecondPartAction.SKIP, scheduled + 5 * 60_000L)
        assertEquals(SecondPartStatus.SKIPPED, skipped.secondPartStatus)
        assertTrue(skipped.secondPartLog.contains("Saltata alle"))
    }

    @Test
    fun activeInsulinCalculator_handlesExtendedBolusInPenAndPumpModesWithoutDoubleCount() {
        val now = 1_700_000_000_000L
        val diaHours = 4

        // PEN mode: PENDING excludes second part
        val penPending = MealLogEntity(
            id = 1L,
            title = "Pizza Penna Pending",
            insulinUnits = 10.0,
            category = DoseCategory.MEAL_BOLUS,
            timestampMillis = now - 60 * 60_000L,
            isExtendedBolus = true,
            immediatePercent = 50,
            immediateUnits = 5.0,
            extendedUnits = 5.0,
            extendedDurationHours = 2,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN
        )
        val pendingSummary = ActiveInsulinCalculator.calculateSummary(listOf(penPending), now, diaHours)
        val expectedImmAt60 = 5.0 * ActiveInsulinCalculator.remainingFraction(60.0, diaHours)
        assertEquals(expectedImmAt60, pendingSummary.totalActiveUnits, 0.02)
        assertEquals(expectedImmAt60, pendingSummary.immediateActiveUnits, 0.02)
        assertEquals(0.0, pendingSummary.extendedActiveUnits, 0.01)

        // PEN mode: SKIPPED excludes second part
        val penSkipped = penPending.copy(secondPartStatus = SecondPartStatus.SKIPPED)
        val skippedSummary = ActiveInsulinCalculator.calculateSummary(listOf(penSkipped), now, diaHours)
        assertEquals(expectedImmAt60, skippedSummary.totalActiveUnits, 0.02)
        assertEquals(0.0, skippedSummary.extendedActiveUnits, 0.01)

        // PEN mode: DONE includes second part starting at action time, zero double counting
        val penDoneAt = now - 30 * 60_000L
        val penDone = penPending.copy(
            timestampMillis = now - 150 * 60_000L,
            secondPartStatus = SecondPartStatus.DONE,
            secondPartActionAtMillis = penDoneAt
        )
        val doneSummary = ActiveInsulinCalculator.calculateSummary(listOf(penDone), now, diaHours)
        val expectedImmAt150 = 5.0 * ActiveInsulinCalculator.remainingFraction(150.0, diaHours)
        val expectedExtAt30 = 5.0 * ActiveInsulinCalculator.remainingFraction(30.0, diaHours)
        assertEquals(expectedImmAt150, doneSummary.immediateActiveUnits, 0.02)
        assertEquals(expectedExtAt30, doneSummary.extendedActiveUnits, 0.02)
        assertEquals(expectedImmAt150 + expectedExtAt30, doneSummary.totalActiveUnits, 0.02)

        // PUMP mode: gradual distributed delivery, never exceeds total dose, decays to 0 after duration + DIA
        val pumpLog = penPending.copy(
            title = "Pizza Microinfusore",
            timestampMillis = now - 60 * 60_000L,
            secondPartStatus = SecondPartStatus.DONE,
            deliveryModeUsed = BolusDeliveryMode.PUMP
        )
        val pumpSummaryMid = ActiveInsulinCalculator.calculateSummary(listOf(pumpLog), now, diaHours)
        assertEquals(expectedImmAt60, pumpSummaryMid.immediateActiveUnits, 0.02)
        assertTrue("Pump extended IOB should be > 0 mid-infusion", pumpSummaryMid.extendedActiveUnits > 0.5)
        assertTrue("Pump extended IOB must not exceed extended total", pumpSummaryMid.extendedActiveUnits <= 5.0)
        assertEquals(
            pumpSummaryMid.immediateActiveUnits + pumpSummaryMid.extendedActiveUnits,
            pumpSummaryMid.totalActiveUnits,
            0.01
        )

        val pumpExpired = pumpLog.copy(timestampMillis = now - (diaHours + 2) * 3_600_000L - 10 * 60_000L)
        val pumpSummaryExpired = ActiveInsulinCalculator.calculateSummary(listOf(pumpExpired), now, diaHours)
        assertEquals(0.0, pumpSummaryExpired.totalActiveUnits, 0.001)
    }

    @Test
    fun glycemicCurveComparison_reflectsSplitDeliveryInBothPumpAndPenModes() {
        val baseCurve = GlycemicCurveEstimator.buildFallbackCurve(
            carbsGrams = 90,
            baselineMgDl = 110,
            speedLabel = "Lento"
        )
        val split = ExtendedBolusCalculator.splitDose(
            totalUnits = 9.0,
            immediatePercent = 50,
            step = PenRoundingStep.HALF,
            durationHours = 2
        )

        val pumpComparison = GlycemicCurveEstimator.buildComparisonCurves(
            baseCurveNoBolus = baseCurve,
            split = split,
            isfMgDlPerUnit = 40.0,
            insulinDurationHours = 4,
            deliveryMode = BolusDeliveryMode.PUMP
        )
        val penComparison = GlycemicCurveEstimator.buildComparisonCurves(
            baseCurveNoBolus = baseCurve,
            split = split,
            isfMgDlPerUnit = 40.0,
            insulinDurationHours = 4,
            deliveryMode = BolusDeliveryMode.PEN
        )

        // At +90 min, single bolus drops glucose more strongly than extended bolus
        val pump90Ext = pumpComparison.extendedBolusCurve.first { it.minutesAfterMeal == 90 }.predictedGlucoseMgDl
        val pump90Sng = pumpComparison.singleBolusCurve.first { it.minutesAfterMeal == 90 }.predictedGlucoseMgDl
        assertTrue("Expected extended ($pump90Ext) > single ($pump90Sng) at +90m", pump90Ext > pump90Sng)

        val pen120Ext = penComparison.extendedBolusCurve.first { it.minutesAfterMeal == 120 }.predictedGlucoseMgDl
        val pen120Sng = penComparison.singleBolusCurve.first { it.minutesAfterMeal == 120 }.predictedGlucoseMgDl
        assertTrue("Expected pen extended ($pen120Ext) > single ($pen120Sng) before 2nd dose acts", pen120Ext > pen120Sng)
    }

    @Test
    fun legacyFirestoreModels_migrateSafelyWithoutNewFields() {
        val legacyLog = FirestoreMealLog(
            id = "legacy_doc_1",
            userId = "uid_1",
            title = "Pasta al sugo",
            estimatedCarbsGrams = 60L,
            insulinUnits = 6.0,
            category = "MEAL_BOLUS",
            glucoseMgDl = 125L,
            timestampMillis = 1_700_000_000_000L
        )
        val mappedLog = legacyLog.toMealLogEntity()
        assertFalse(mappedLog.isExtendedBolus)
        assertEquals(6.0, mappedLog.effectiveImmediateUnits(), 0.001)
        assertEquals(0.0, mappedLog.effectiveExtendedUnits(), 0.001)
        assertEquals(SecondPartStatus.NOT_APPLICABLE, mappedLog.secondPartStatus)
        assertEquals(BolusDeliveryMode.PEN, mappedLog.deliveryModeUsed)
        assertNull(mappedLog.postMealGlucose2hMgDl)

        val legacySettings = FirestoreTherapySettings(
            id = "therapy",
            userId = "uid_1",
            carbRatioGramsPerUnit = 10.0,
            correctionFactorMgDlPerUnit = 45.0,
            targetGlucoseMgDl = 110L
        )
        val mappedSettings = legacySettings.toTherapySettings()
        assertFalse(mappedSettings.useInsulinPump)
        assertEquals(10.0, mappedSettings.highDoseConfirmationThresholdUnits, 0.001)
        assertTrue(mappedSettings.enableTwoHourGlucoseReminder)
        assertTrue(mappedSettings.extendedBolusPresets.isEmpty())
    }

    @Test
    fun backupExportImport_roundTripsFullStateAndRejectsCorruptFiles() {
        val now = 1_700_000_000_000L
        val settings = TherapySettings(
            glucoseUnit = GlucoseUnit.MMOL_L,
            carbRatioGramsPerUnit = 9.0,
            correctionFactorMgDlPerUnit = 42.0,
            targetGlucoseMgDl = 105,
            roundingStep = PenRoundingStep.HALF,
            insulinDurationHours = 4,
            carbRatioSchedules = listOf(
                CarbRatioSchedule(
                    id = "s_col",
                    label = "Colazione",
                    startMinutes = 6 * 60,
                    endMinutes = 11 * 60,
                    carbRatioGramsPerUnit = 7.5,
                    correctionFactorMgDlPerUnit = 35.0,
                    targetGlucoseMgDl = 100
                )
            ),
            useInsulinPump = true,
            highDoseConfirmationThresholdUnits = 12.5,
            enableTwoHourGlucoseReminder = false,
            extendedBolusPresets = listOf(
                ExtendedBolusPreset("c1", "Sushi", 55, 3, isBuiltIn = false)
            )
        )
        val logs = listOf(
            MealLogEntity(
                id = 1L,
                cloudId = "m1",
                title = "Pizza \"Napoli\"",
                recognizedItemsSummary = "Pizza, olio",
                estimatedCarbsGrams = 90,
                insulinUnits = 10.0,
                category = DoseCategory.MEAL_BOLUS,
                glucoseMgDl = 115,
                note = "Serata fuori, bordo alto",
                timestampMillis = now,
                isExtendedBolus = true,
                immediatePercent = 50,
                immediateUnits = 5.0,
                extendedUnits = 5.0,
                extendedDurationHours = 3,
                secondPartScheduledAtMillis = now + 3 * 3_600_000L,
                secondPartStatus = SecondPartStatus.DONE,
                secondPartActionAtMillis = now,
                secondPartLog = "Programmato su microinfusore (3h)",
                deliveryModeUsed = BolusDeliveryMode.PUMP,
                postMealGlucose2hMgDl = 138,
                postMealGlucose2hAtMillis = now + 2 * 3_600_000L,
                carbsUncertaintyMinGrams = 76,
                carbsUncertaintyMaxGrams = 104,
                twoHourReminderScheduled = true
            )
        )

        val json = BackupManager.exportBackupJson(settings, logs, now)
        val parsed = BackupManager.parseAndValidateBackup(json).getOrThrow()

        assertEquals(BackupManager.CURRENT_SCHEMA_VERSION, parsed.schemaVersion)
        assertEquals(settings.useInsulinPump, parsed.settings.useInsulinPump)
        assertEquals(settings.highDoseConfirmationThresholdUnits, parsed.settings.highDoseConfirmationThresholdUnits, 0.001)
        assertEquals(settings.enableTwoHourGlucoseReminder, parsed.settings.enableTwoHourGlucoseReminder)
        assertEquals(1, parsed.settings.carbRatioSchedules.size)
        assertEquals("Sushi", parsed.settings.extendedBolusPresets.first().label)
        assertEquals(1, parsed.mealLogs.size)
        val restored = parsed.mealLogs.first()
        assertEquals(true, restored.isExtendedBolus)
        assertEquals(5.0, restored.immediateUnits, 0.001)
        assertEquals(5.0, restored.extendedUnits, 0.001)
        assertEquals(138, restored.postMealGlucose2hMgDl)
        assertEquals(BolusDeliveryMode.PUMP, restored.deliveryModeUsed)

        val csv = DiaryCsvExporter.buildCsv(logs)
        assertTrue(csv.contains("bolo_prolungato,percentuale_immediata,unita_immediate_u,unita_prolungate_u"))
        assertTrue(csv.contains("\"Pizza \"\"Napoli\"\"\""))
        assertTrue(csv.contains(",si,50,5.0,5.0,3,"))
        assertTrue(csv.contains("Programmato microinfusore"))

        assertTrue(BackupManager.parseAndValidateBackup("").isFailure)
        assertTrue(BackupManager.parseAndValidateBackup("""{"app":"OtherApp","schemaVersion":1}""").isFailure)
        assertTrue(BackupManager.parseAndValidateBackup("""{"app":"GlucoPulse","schemaVersion":1,"settings":{"carbRatioGramsPerUnit":500,"correctionFactorMgDlPerUnit":50,"targetGlucoseMgDl":110},"mealLogs":[]}""").isFailure)
    }

    @Test
    fun similarMealHistoryMatcher_findsPreviousTwoHourGlucose() {
        val now = 1_700_000_000_000L
        val logs = listOf(
            MealLogEntity(
                id = 1L,
                cloudId = "old_pizza",
                title = "Pizza margherita",
                recognizedItemsSummary = "Pizza margherita 300g",
                estimatedCarbsGrams = 85,
                insulinUnits = 8.5,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = now - 86_400_000L,
                postMealGlucose2hMgDl = 148,
                postMealGlucose2hAtMillis = now - 86_400_000L + 130 * 60_000L
            ),
            MealLogEntity(
                id = 2L,
                cloudId = "old_pasta",
                title = "Pasta al pesto",
                estimatedCarbsGrams = 65,
                insulinUnits = 6.0,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = now - 2 * 86_400_000L,
                postMealGlucose2hMgDl = 132,
                postMealGlucose2hAtMillis = now - 2 * 86_400_000L + 120 * 60_000L
            )
        )
        val matches = MealHistoryMatcher.findSimilarMealsWithPostGlucose("Pizza margherita bufala", logs)
        assertEquals(1, matches.size)
        assertNotNull(matches.first().entry.postMealGlucose2hMgDl)
        assertEquals(148, matches.first().postMealGlucoseMgDl)
        assertEquals(130, matches.first().minutesAfterMeal)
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
        val fastCurve = GlycemicCurveEstimator.buildFallbackCurve(60, 100, "Rapido")
        val slowCurve = GlycemicCurveEstimator.buildFallbackCurve(60, 100, "Lento")
        assertEquals(7, fastCurve.size)
        assertEquals(100, fastCurve.first().predictedGlucoseMgDl)
        val fastPeakMin = fastCurve.maxBy { it.predictedGlucoseMgDl }.minutesAfterMeal
        val slowPeakMin = slowCurve.maxBy { it.predictedGlucoseMgDl }.minutesAfterMeal
        assertTrue(fastPeakMin < slowPeakMin)
    }

    @Test
    fun resolveConnectionConfig_usesProxyOnlyWithNoClientApiKey() {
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
        assertTrue(f60 in 0.5..0.95 && f150 in 0.1..f60)

        val now = 1_700_000_000_000L
        val logs = listOf(
            MealLogEntity(id = 1, title = "Pranzo", insulinUnits = 6.0, category = DoseCategory.MEAL_BOLUS, timestampMillis = now - 60 * 60_000L),
            MealLogEntity(id = 2, title = "Basale sera", insulinUnits = 18.0, category = DoseCategory.BASAL, timestampMillis = now - 60 * 60_000L),
            MealLogEntity(id = 3, title = "Colazione scaduta", insulinUnits = 4.0, category = DoseCategory.MEAL_BOLUS, timestampMillis = now - 360 * 60_000L)
        )

        val summary = ActiveInsulinCalculator.calculateSummary(logs, now, 5)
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
        assertEquals(FirestoreMealLog.stableNumericId("doc_abc_123"), entity.id)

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
                FirestoreCarbRatioSchedule("s1", "Colazione", 360L, 660L, 7.5, 35.0, 100L),
                FirestoreCarbRatioSchedule("invalid_empty", "   ", 0L, 60L, 10.0)
            )
        )
        val mappedSettings = cloudSettings.toTherapySettings()
        assertEquals(GlucoseUnit.MG_DL, mappedSettings.glucoseUnit)
        assertEquals(PenRoundingStep.ONE, mappedSettings.roundingStep)
        assertEquals(6, mappedSettings.insulinDurationHours)
        assertEquals(1, mappedSettings.carbRatioSchedules.size)
        assertEquals(7.5, mappedSettings.carbRatioSchedules.first().carbRatioGramsPerUnit, 0.001)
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
                CarbRatioSchedule("c", "Colazione", 6 * 60, 11 * 60, 8.0, 40.0, 100),
                CarbRatioSchedule("p", "Pranzo", 11 * 60, 15 * 60, 12.0, null, null),
                CarbRatioSchedule("n", "Notte", 23 * 60, 6 * 60, 15.0, 60.0, 120)
            )
        )

        fun tsAt(hour: Int, minute: Int): Long = Calendar.getInstance(romeTz).apply {
            clear()
            set(2026, Calendar.DECEMBER, 14, hour, minute, 0)
        }.timeInMillis

        assertEquals("Colazione", settings.resolveActiveScheduleForTimestamp(tsAt(8, 30), romeTz)?.label)
        assertEquals(8.0, settings.resolveCarbRatioForTimestamp(tsAt(8, 30), romeTz), 0.001)
        assertEquals(40.0, settings.resolveCorrectionFactorForTimestamp(tsAt(8, 30), romeTz), 0.001)
        assertEquals(100, settings.resolveTargetGlucoseForTimestamp(tsAt(8, 30), romeTz))

        assertEquals("Pranzo", settings.resolveActiveScheduleForTimestamp(tsAt(11, 0), romeTz)?.label)
        assertEquals(50.0, settings.resolveCorrectionFactorForTimestamp(tsAt(11, 0), romeTz), 0.001)

        assertEquals("Notte", settings.resolveActiveScheduleForTimestamp(tsAt(2, 15), romeTz)?.label)
        assertEquals(120, settings.resolveTargetGlucoseForTimestamp(tsAt(2, 15), romeTz))

        assertNull(settings.resolveActiveScheduleForTimestamp(tsAt(18, 0), romeTz))
        assertEquals(10.0, settings.resolveCarbRatioForTimestamp(tsAt(18, 0), romeTz), 0.001)
    }
}
