package com.example

import com.example.ai.AiConnectionSource
import com.example.ai.FoodInsulinAiAdvisor
import com.example.data.ActiveInsulinCalculator
import com.example.data.AdviceEngine
import com.example.data.AdvicePreferencesState
import com.example.data.AdviceSafetyValidator
import com.example.data.AntiStackingEvaluator
import com.example.data.DetectedPattern
import com.example.data.AutoBackupCodec
import com.example.data.BackupManager
import com.example.data.BolusCalculator
import com.example.data.BolusDeliveryMode
import com.example.data.CarbRatioSchedule
import com.example.data.OutcomeComparisonHelper
import com.example.data.ParameterChangeCodec
import com.example.data.ParameterChangeEntry
import com.example.data.ParameterChangeTracker
import com.example.data.PdfReportTextBuilder
import com.example.data.DetectedGlucoseUnit
import com.example.data.DiscoveredCsvCandidate
import com.example.data.ImportedEventType
import com.example.data.ImportedSensorEvent
import com.example.data.LastImportedSensorFile
import com.example.data.LibreViewDownloadHelper
import com.example.data.LibreViewScanOutcome
import com.example.data.SensorEventCodec
import com.example.data.SensorImportException
import com.example.data.SensorImportParser
import com.example.data.SensorImportPeriod
import com.example.data.SensorReading
import com.example.data.SensorStatisticsEngine
import com.example.data.VisitQuestionGenerator
import com.example.data.PatternAnalyzer
import com.example.data.PatternCategory
import java.io.BufferedReader
import java.io.Reader
import java.io.StringReader
import kotlin.coroutines.cancellation.CancellationException
import com.example.data.HypoEventHelper
import com.example.data.StructuredMealNote
import com.example.data.DiaryCsvExporter
import com.example.data.DiaryTimestampHelper
import com.example.data.DoseCategory
import com.example.data.ExtendedBolusCalculator
import com.example.data.ExtendedBolusPreset
import com.example.data.FavoriteMeal
import com.example.data.FavoriteMealsCodec
import com.example.data.FirestoreCarbRatioSchedule
import com.example.data.OpenFoodFactsClient
import com.example.data.StructuredNoteStatsCalculator
import com.example.widget.WidgetSummaryFormatter
import com.example.data.FirestoreMealLog
import com.example.data.FirestoreTherapySettings
import com.example.data.GlucoseUnit
import com.example.data.GlycemicCurveEstimator
import com.example.data.MealHistoryMatcher
import com.example.data.MealLogEntity
import com.example.data.PenRoundingStep
import com.example.data.ReminderRescheduleAction
import com.example.data.ReminderReschedulePlanner
import com.example.data.SecondPartAction
import com.example.data.SecondPartOutcomeHelper
import com.example.data.SecondPartStatus
import com.example.data.TherapySettings
import com.example.data.DeviceReminderConfig
import com.example.data.DeviceReminderPlanStatus
import com.example.data.DeviceReminderPlanner
import com.example.data.EmergencyCardCodec
import com.example.data.EmergencyCardData
import com.example.data.VoiceInputHelper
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

    @Test
    fun reminderReschedulePlanner_handlesFutureOverdueUnder2hOver2hAndGlucose2h() {
        val now = 1_700_000_000_000L
        val futureEntry = MealLogEntity(
            id = 1L,
            cloudId = "future_1",
            title = "Pizza futura",
            insulinUnits = 8.0,
            extendedUnits = 4.0,
            immediateUnits = 4.0,
            isExtendedBolus = true,
            extendedDurationHours = 2,
            secondPartScheduledAtMillis = now + 45 * 60_000L,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN,
            timestampMillis = now - 30 * 60_000L,
            twoHourReminderScheduled = true
        )
        val overdueUnder2h = MealLogEntity(
            id = 2L,
            cloudId = "overdue_1",
            title = "Pizza scaduta <2h",
            insulinUnits = 6.0,
            extendedUnits = 3.0,
            immediateUnits = 3.0,
            isExtendedBolus = true,
            extendedDurationHours = 2,
            secondPartScheduledAtMillis = now - 50 * 60_000L,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN,
            timestampMillis = now - 170 * 60_000L,
            twoHourReminderScheduled = true
        )
        val overdueOver2h = MealLogEntity(
            id = 3L,
            cloudId = "overdue_2",
            title = "Pizza scaduta >2h",
            insulinUnits = 6.0,
            extendedUnits = 3.0,
            immediateUnits = 3.0,
            isExtendedBolus = true,
            extendedDurationHours = 2,
            secondPartScheduledAtMillis = now - 130 * 60_000L,
            secondPartStatus = SecondPartStatus.SNOOZED,
            deliveryModeUsed = BolusDeliveryMode.PEN,
            timestampMillis = now - 250 * 60_000L
        )
        val alreadyDone = overdueUnder2h.copy(id = 4L, cloudId = "done_1", secondPartStatus = SecondPartStatus.DONE)

        val actions = ReminderReschedulePlanner.plan(
            listOf(futureEntry, overdueUnder2h, overdueOver2h, alreadyDone),
            now
        )

        assertTrue(actions.any { it is ReminderRescheduleAction.ScheduleSecondPart && it.entry.cloudId == "future_1" })
        assertTrue(actions.any { it is ReminderRescheduleAction.ScheduleGlucose2h && it.entry.cloudId == "future_1" })
        assertTrue(actions.any { it is ReminderRescheduleAction.NotifyOverdueUnder2h && it.entry.cloudId == "overdue_1" })
        assertTrue(actions.any { it is ReminderRescheduleAction.MarkExpiredOver2h && it.entry.cloudId == "overdue_2" })
        assertFalse(actions.any { it is ReminderRescheduleAction.NotifyOverdueUnder2h && it.entry.cloudId == "done_1" })
    }

    @Test
    fun reminderReschedulePlanner_repeatsEvery30MinOnlyWhilePendingUnder2h() {
        val scheduled = 1_700_000_000_000L
        val pending = MealLogEntity(
            id = 1L,
            title = "Cena",
            insulinUnits = 8.0,
            immediateUnits = 4.0,
            extendedUnits = 4.0,
            isExtendedBolus = true,
            extendedDurationHours = 2,
            secondPartScheduledAtMillis = scheduled,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN
        )
        assertTrue(ReminderReschedulePlanner.shouldRepeatSecondPart(pending, scheduled + 30 * 60_000L))
        assertTrue(ReminderReschedulePlanner.shouldRepeatSecondPart(pending, scheduled + 119 * 60_000L))
        assertFalse(ReminderReschedulePlanner.shouldRepeatSecondPart(pending, scheduled + 120 * 60_000L))
        assertFalse(ReminderReschedulePlanner.shouldRepeatSecondPart(pending.copy(secondPartStatus = SecondPartStatus.DONE), scheduled + 30 * 60_000L))
        assertFalse(ReminderReschedulePlanner.shouldRepeatSecondPart(pending.copy(secondPartStatus = SecondPartStatus.SKIPPED), scheduled + 30 * 60_000L))
        assertFalse(ReminderReschedulePlanner.shouldRepeatSecondPart(pending.copy(secondPartStatus = SecondPartStatus.EXPIRED), scheduled + 30 * 60_000L))
    }

    @Test
    fun activeInsulinCalculator_penProgrammedExcludedAndExpiredNeverActive() {
        val now = 1_700_000_000_000L
        val penPending = MealLogEntity(
            id = 1L,
            title = "Pizza",
            insulinUnits = 10.0,
            immediateUnits = 6.0,
            extendedUnits = 4.0,
            isExtendedBolus = true,
            extendedDurationHours = 2,
            timestampMillis = now - 60 * 60_000L,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN
        )
        val summaryPending = ActiveInsulinCalculator.calculateSummary(listOf(penPending), now, 4)
        assertEquals(0.0, summaryPending.extendedActiveUnits, 0.001)
        assertEquals(4.0, summaryPending.programmedExtendedUnits, 0.001)
        assertEquals(1, summaryPending.programmedExtendedCount)

        val penExpired = SecondPartOutcomeHelper.markExpired(penPending, now)
        assertEquals(SecondPartStatus.EXPIRED, penExpired.secondPartStatus)
        val summaryExpired = ActiveInsulinCalculator.calculateSummary(listOf(penExpired), now, 4)
        assertEquals(0.0, summaryExpired.extendedActiveUnits, 0.001)
        assertEquals(0.0, summaryExpired.programmedExtendedUnits, 0.001)
        assertEquals(0, summaryExpired.programmedExtendedCount)

        // Idempotency and DONE safety
        val doneEntry = penPending.copy(secondPartStatus = SecondPartStatus.DONE, secondPartActionAtMillis = now - 10 * 60_000L)
        assertEquals(SecondPartStatus.DONE, SecondPartOutcomeHelper.markExpired(doneEntry, now).secondPartStatus)
    }

    @Test
    fun parseMealAnalysisJson_rejectsInvalidOrIncompleteOutput() {
        val missingTitle = """{"totalCarbsGrams": 50, "mealUnits": 5.0, "suggestedUnits": 5.0}"""
        val missingCarbs = """{"mealTitle": "Pasta", "mealUnits": 5.0, "suggestedUnits": 5.0}"""
        val invalidUnits = """{"mealTitle": "Pasta", "totalCarbsGrams": 50, "mealUnits": -2.0, "suggestedUnits": 5.0}"""

        listOf("not-json", missingTitle, missingCarbs, invalidUnits).forEach { bad ->
            val err = runCatching {
                FoodInsulinAiAdvisor.parseMealAnalysisJson(
                    rawJson = bad,
                    baselineMgDl = 110,
                    usedDefaultBaseline = true,
                    currentGlucoseMgDl = null,
                    effectiveTargetMgDl = 110
                )
            }.exceptionOrNull()
            assertNotNull("Expected rejection for: $bad", err)
            assertEquals(FoodInsulinAiAdvisor.UNAVAILABLE_AI_MESSAGE, err?.message)
        }
    }

    @Test
    fun antiStackingEvaluator_warnsOnlyForCorrectionAboveThreshold() {
        val now = 1_700_000_000_000L
        val activeBolus = MealLogEntity(
            id = 1L,
            title = "Pranzo",
            insulinUnits = 4.0,
            category = DoseCategory.MEAL_BOLUS,
            timestampMillis = now - 30 * 60_000L
        )
        val summary = ActiveInsulinCalculator.calculateSummary(listOf(activeBolus), now, 4)
        assertTrue(summary.totalActiveUnits > 1.5)

        val warning = AntiStackingEvaluator.evaluate(summary, thresholdUnits = 1.5, isCorrection = true)
        assertNotNull(warning)
        assertEquals(1.5, warning!!.thresholdUnits, 0.001)
        assertEquals(summary.totalActiveUnits, warning.activeIobUnits, 0.001)
        assertTrue(warning.remainingMinutes > 0L)

        // Not a correction -> no warning
        assertNull(AntiStackingEvaluator.evaluate(summary, thresholdUnits = 1.5, isCorrection = false))
        // Threshold higher than active IOB -> no warning
        assertNull(AntiStackingEvaluator.evaluate(summary, thresholdUnits = 6.0, isCorrection = true))
    }

    @Test
    fun hypoEventHelper_validatesAndBackupCsvIncludeHypoFields() {
        assertTrue(HypoEventHelper.isValidHypoEntry(58, 15))
        assertTrue(HypoEventHelper.isValidHypoEntry(62, null))
        assertFalse(HypoEventHelper.isValidHypoEntry(null, 15))
        assertFalse(HypoEventHelper.isValidHypoEntry(10, 15))
        assertFalse(HypoEventHelper.isValidHypoEntry(62, 300))

        val now = 1_700_000_000_000L
        val hypoLog = MealLogEntity(
            id = 5L,
            cloudId = "hypo_1",
            title = "Episodio ipoglicemia",
            estimatedCarbsGrams = 15,
            insulinUnits = 0.0,
            category = DoseCategory.MEAL_BOLUS,
            glucoseMgDl = 58,
            timestampMillis = now,
            isHypoEvent = true,
            hypoTreatmentFood = "Succo di frutta",
            hypoTreatmentCarbsGrams = 15,
            hypoRecheckGlucoseMgDl = 94,
            hypoRecheckAtMillis = now + 15 * 60_000L,
            hypoRecheckReminderScheduled = true,
            structuredNotes = StructuredMealNote.serialize(setOf(StructuredMealNote.SPORT)),
            predictedGlucose2hMgDl = 128
        )

        val settings = TherapySettings(antiStackingIobThresholdUnits = 2.0)
        val json = BackupManager.exportBackupJson(settings, listOf(hypoLog), now)
        val parsed = BackupManager.parseAndValidateBackup(json).getOrThrow()
        assertEquals(2.0, parsed.settings.antiStackingIobThresholdUnits, 0.001)

        val restored = parsed.mealLogs.first()
        assertTrue(restored.isHypoEvent)
        assertEquals("Succo di frutta", restored.hypoTreatmentFood)
        assertEquals(15, restored.hypoTreatmentCarbsGrams)
        assertEquals(94, restored.hypoRecheckGlucoseMgDl)
        assertEquals("SPORT", restored.structuredNotes)
        assertEquals(128, restored.predictedGlucose2hMgDl)

        val csv = DiaryCsvExporter.buildCsv(listOf(hypoLog))
        assertTrue(csv.contains("evento_ipo,correzione_ipo,cho_ipo_g,glicemia_ricontrollo_15m_mgdl"))
        assertTrue(csv.contains(",si,Succo di frutta,15,94,"))
        assertTrue(csv.contains(",SPORT,"))
    }

    @Test
    fun structuredMealNotes_parseAndSerializeSafely() {
        val parsed = StructuredMealNote.parse(" sport, ALCOL , invalid , malattia ")
        assertEquals(setOf(StructuredMealNote.SPORT, StructuredMealNote.ALCOL, StructuredMealNote.MALATTIA), parsed)
        assertEquals("SPORT,ALCOL,MALATTIA", StructuredMealNote.serialize(parsed))
        assertTrue(StructuredMealNote.parse("").isEmpty())
        assertEquals("", StructuredMealNote.serialize(emptySet()))
    }

    @Test
    fun favoriteMealsCodec_roundTripsAndBackupIncludesFavorites() {
        val favorites = listOf(
            FavoriteMeal("f1", "Colazione solita", 45, defaultExtendedEnabled = false),
            FavoriteMeal("f2", "Pizza serale", 90, defaultExtendedEnabled = true, immediatePercent = 50, durationHours = 3)
        )
        val encoded = FavoriteMealsCodec.encode(favorites)
        val decoded = FavoriteMealsCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("Pizza serale", decoded[1].name)
        assertTrue(decoded[1].defaultExtendedEnabled)
        assertEquals(50, decoded[1].immediatePercent)
        assertEquals(3, decoded[1].durationHours)

        val backupJson = BackupManager.exportBackupJson(
            settings = TherapySettings(),
            logs = emptyList(),
            exportedAtMillis = 1_700_000_000_000L,
            favoriteMeals = favorites
        )
        val parsed = BackupManager.parseAndValidateBackup(backupJson).getOrThrow()
        assertEquals(2, parsed.favoriteMeals.size)
        assertEquals(45, parsed.favoriteMeals.first().carbsGrams)
    }

    @Test
    fun openFoodFactsParser_parsesValidProductCalculatesPortionAndRejectsNotFound() {
        val validJson = """
            {
              "status": 1,
              "product": {
                "product_name": "Pasta di semola",
                "serving_size": "80 g",
                "nutriments": { "carbohydrates_100g": 72.5 }
              }
            }
        """.trimIndent()
        val prod = OpenFoodFactsClient.parseProductJson("8076800195057", validJson).getOrThrow()
        assertEquals("Pasta di semola", prod.productName)
        assertEquals(72.5, prod.carbsPer100g, 0.001)
        assertEquals(58, OpenFoodFactsClient.carbsForPortion(prod.carbsPer100g, 80.0))

        val notFoundJson = """{"status": 0, "status_verbose": "product not found"}"""
        val err = OpenFoodFactsClient.parseProductJson("0000000000000", notFoundJson).exceptionOrNull()
        assertNotNull(err)
        assertEquals(OpenFoodFactsClient.NOT_FOUND_MESSAGE, err?.message)

        assertTrue(OpenFoodFactsClient.parseProductJson("123", validJson).isFailure)
    }

    @Test
    fun widgetSummaryFormatter_formatsIobAndNextSecondPart() {
        val now = 1_700_000_000_000L
        val log = MealLogEntity(
            id = 1L,
            title = "Pizza",
            insulinUnits = 8.0,
            immediateUnits = 4.0,
            extendedUnits = 4.0,
            isExtendedBolus = true,
            extendedDurationHours = 2,
            secondPartScheduledAtMillis = now + 90 * 60_000L,
            secondPartStatus = SecondPartStatus.PENDING,
            deliveryModeUsed = BolusDeliveryMode.PEN,
            timestampMillis = now - 30 * 60_000L
        )
        val data = WidgetSummaryFormatter.build(
            logs = listOf(log),
            nowMillis = now,
            durationHours = 4,
            timeFormatter = { "21:30" }
        )
        assertTrue(data.iobText.endsWith(" U"))
        assertEquals("2ª parte: 4.0 U alle 21:30", data.nextSecondPartText)
        assertEquals("Agg. 21:30", data.updatedAtText)

        val empty = WidgetSummaryFormatter.build(emptyList(), now, 4) { "21:30" }
        assertEquals("0.0 U", empty.iobText)
        assertEquals("Nessuna 2ª parte programmata", empty.nextSecondPartText)
    }

    @Test
    fun structuredNoteStatsCalculator_computesObservationalAverages() {
        val logs = listOf(
            MealLogEntity(id = 1L, title = "Corsa + cena", category = DoseCategory.MEAL_BOLUS, postMealGlucose2hMgDl = 110, structuredNotes = "SPORT"),
            MealLogEntity(id = 2L, title = "Palestra + pranzo", category = DoseCategory.MEAL_BOLUS, postMealGlucose2hMgDl = 130, structuredNotes = "SPORT"),
            MealLogEntity(id = 3L, title = "Febbre", category = DoseCategory.MEAL_BOLUS, postMealGlucose2hMgDl = 190, structuredNotes = "MALATTIA"),
            MealLogEntity(id = 4L, title = "Normale", category = DoseCategory.MEAL_BOLUS, postMealGlucose2hMgDl = 140, structuredNotes = "")
        )
        val stats = StructuredNoteStatsCalculator.calculate(logs)
        assertTrue(stats.hasAnyTaggedData)
        assertEquals(140, stats.baselineAverage2hGlucoseMgDl)
        val sport = stats.items.first { it.note == StructuredMealNote.SPORT }
        assertEquals(2, sport.totalEntries)
        assertEquals(120, sport.average2hGlucoseMgDl)
        val malattia = stats.items.first { it.note == StructuredMealNote.MALATTIA }
        assertEquals(190, malattia.average2hGlucoseMgDl)
        val alcol = stats.items.first { it.note == StructuredMealNote.ALCOL }
        assertEquals(0, alcol.totalEntries)
        assertNull(alcol.average2hGlucoseMgDl)
    }

    @Test
    fun outcomeComparisonHelper_computesDeltaAndFormatsHistoricalObservation() {
        val entry = MealLogEntity(
            id = 1L,
            title = "Pizza margherita",
            estimatedCarbsGrams = 90,
            insulinUnits = 10.0,
            isExtendedBolus = true,
            immediatePercent = 50,
            immediateUnits = 5.0,
            extendedUnits = 5.0,
            extendedDurationHours = 3,
            postMealGlucose2hMgDl = 148,
            predictedGlucose2hMgDl = 135
        )
        val delta = OutcomeComparisonHelper.computeDelta(entry)
        assertNotNull(delta)
        assertEquals(13, delta!!.deltaMgDl)
        assertEquals("prev. 135 mg/dL (+13)", delta.formatShort(GlucoseUnit.MG_DL))

        val item = com.example.data.SimilarMealHistoryItem(
            entry = entry,
            postMealGlucoseMgDl = 148,
            minutesAfterMeal = 125,
            similarityScore = 0.8
        )
        val obs = OutcomeComparisonHelper.formatHistoricalObservation(item, GlucoseUnit.MG_DL)
        assertTrue(obs.contains("50%/50% (3h)"))
        assertTrue(obs.contains("148 mg/dL"))
        assertTrue(obs.contains("+13"))
    }

    @Test
    fun parameterChangeTracker_diffsAndCodecRoundTrips() {
        val oldSettings = TherapySettings(carbRatioGramsPerUnit = 10.0, targetGlucoseMgDl = 110, antiStackingIobThresholdUnits = 1.5)
        val newSettings = oldSettings.copy(carbRatioGramsPerUnit = 8.5, targetGlucoseMgDl = 105, useInsulinPump = true)
        val diff = ParameterChangeTracker.diff(oldSettings, newSettings, 1_700_000_000_000L)
        assertEquals(3, diff.size)
        assertTrue(diff.any { it.parameterName == "Rapporto I:C" && it.oldValue == "1:10g" && it.newValue == "1:8.5g" })
        assertTrue(diff.any { it.parameterName == "Modalità erogazione" })

        val encoded = ParameterChangeCodec.encode(diff)
        val decoded = ParameterChangeCodec.decode(encoded)
        assertEquals(3, decoded.size)
    }

    @Test
    fun autoBackupCodec_verifiesSha256AndRejectsTampering() {
        val payloadJson = BackupManager.exportBackupJson(TherapySettings(), emptyList(), 1_700_000_000_000L)
        val wrapped = AutoBackupCodec.wrapWithChecksum(payloadJson, 1_700_000_000_123L)
        assertEquals(1_700_000_000_123L, AutoBackupCodec.extractTimestamp(wrapped))

        val ok = AutoBackupCodec.parseAndVerify(wrapped)
        assertTrue(ok.isSuccess)

        val tampered = wrapped.replace("GlucoPulse", "TamperedApp")
        assertTrue(AutoBackupCodec.parseAndVerify(tampered).isFailure)
    }

    @Test
    fun pdfReportTextBuilder_includesPeriodSummaryParametersHistoryAndEntries() {
        val now = 1_700_000_000_000L
        val settings = TherapySettings(carbRatioGramsPerUnit = 9.0, targetGlucoseMgDl = 105)
        val history = ParameterChangeTracker.diff(TherapySettings(), settings, now - 86_400_000L)
        val logs = listOf(
            MealLogEntity(
                id = 1L,
                title = "Pizza serale",
                estimatedCarbsGrams = 90,
                insulinUnits = 10.0,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = now - 3_600_000L,
                isExtendedBolus = true,
                immediatePercent = 50,
                immediateUnits = 5.0,
                extendedUnits = 5.0,
                extendedDurationHours = 3,
                secondPartStatus = SecondPartStatus.DONE,
                postMealGlucose2hMgDl = 142,
                predictedGlucose2hMgDl = 136,
                structuredNotes = "SPORT"
            ),
            MealLogEntity(
                id = 2L,
                title = "Ipoglicemia",
                estimatedCarbsGrams = 15,
                insulinUnits = 0.0,
                category = DoseCategory.MEAL_ONLY,
                glucoseMgDl = 60,
                timestampMillis = now - 7_200_000L,
                isHypoEvent = true,
                hypoTreatmentFood = "Succo",
                hypoTreatmentCarbsGrams = 15,
                hypoRecheckGlucoseMgDl = 95
            )
        )
        val lines = PdfReportTextBuilder.buildLines(30, settings, logs, history, now)
        val text = lines.joinToString("\n")
        assertTrue(text.contains("REPORT PERSONALE PER IL DIABETOLOGO"))
        assertTrue(text.contains("STORICO MODIFICHE PARAMETRI"))
        assertTrue(text.contains("Pizza serale"))
        assertTrue(text.contains("IPO (Succo, 15g CHO"))
        assertTrue(text.contains("Note: Sport"))
    }

    @Test
    fun sensorImportParser_parsesCsvLibreCsvJsonAndRejectsInvalid() {
        val csv = """
            timestamp,glucose_mgdl,trend
            2026-12-20 12:00,110,→
            2026-12-20 12:15,135,
        """.trimIndent()
        val csvRes = SensorImportParser.parseFileContent(csv).getOrThrow()
        assertEquals(2, csvRes.size)
        assertEquals(135, csvRes.first().glucoseMgDl)
        assertEquals("↗", csvRes.first().trendArrow)

        val libreCsv = """
            Dati glicemia FreeStyle Libre
            Dispositivo,Data e ora,Glucosio storico mg/dL
            Sensor1,20-12-2026 14:00,148
            Sensor1,20-12-2026 14:15,150
        """.trimIndent()
        val libreRes = SensorImportParser.parseFileContent(libreCsv).getOrThrow()
        assertEquals(2, libreRes.size)
        assertEquals(150, libreRes.first().glucoseMgDl)

        val json = """[{"sgv": 162, "date": 1700000900000, "direction": "SingleUp"}]"""
        val jsonRes = SensorImportParser.parseFileContent(json).getOrThrow()
        assertEquals(1, jsonRes.size)
        assertEquals(162, jsonRes.first().glucoseMgDl)
        assertEquals("↑", jsonRes.first().trendArrow)

        val encoded = SensorImportParser.encode(jsonRes)
        assertEquals(162, SensorImportParser.decode(encoded).first().glucoseMgDl)

        assertTrue(SensorImportParser.parseFileContent("").isFailure)
        assertTrue(SensorImportParser.parseFileContent("col1,col2\nfoo,bar").isFailure)
    }

    @Test
    fun sensorImportParser_libreLinkItalianServiceRowBomCrlfQuotesAndDeduplication() {
        val raw = buildString {
            append("\uFEFF")
            append("\"Dati glucosio\",\"Generato il\",\"21-12-2026 14:10 UTC\",\"Generato da\",\"Utente Test\"\r\n")
            append("Dispositivo,Numero di serie,\"Timestamp del dispositivo\",\"Tipo di documento\",\"Storico del glucosio mg/dL\",\"Scansione del glucosio mg/dL\",\"Insulina rapida (unità)\"\r\n")
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"20-12-2026 08:00\",0,112,,\r\n")
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"20-12-2026 08:00\",1,,118,\r\n") // duplicate timestamp -> scan wins (118)
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"20-12-2026 08:15:30\",0,124,,\r\n")
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"20-12-2026 08:20\",4,,,6\r\n") // non-glucose insulin row
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"20/12/2026 08:30\",1,,136,\r\n")
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"2026-12-20T08:45:00+01:00\",0,142,,\r\n")
            append("\"FreeStyle LibreLink\",\"ABC-123\",\"1700000000\",0,150,,\r\n") // Unix seconds
        }

        val preview = SensorImportParser.previewStream(BufferedReader(StringReader(raw))).getOrThrow()
        assertEquals("CSV LibreLink / LibreView", preview.formatDetected)
        assertEquals(2, preview.headerLineNumber)
        assertEquals(DetectedGlucoseUnit.MG_DL, preview.detectedUnit)
        assertFalse(preview.convertedFromMmol)
        assertEquals(1, preview.metadataLinesSkipped)
        assertEquals(1, preview.nonGlucoseRows)
        assertEquals(1, preview.duplicateTimestamps)
        assertEquals(5, preview.validCountTotal)

        val result = SensorImportParser.parseStream(
            reader = BufferedReader(StringReader(raw)),
            period = SensorImportPeriod.ALL
        ).getOrThrow()
        assertEquals(5, result.readings.size)
        // Verify duplicate timestamp 08:00 kept scan value (118) instead of historic (112)
        val at0800 = result.readings.find { it.glucoseMgDl == 118 }
        assertNotNull(at0800)
        assertNull(result.readings.find { it.glucoseMgDl == 112 })
        assertEquals(1, result.diagnostics.duplicateTimestamps)
        assertEquals(1, result.diagnostics.nonGlucoseRows)
        assertEquals(1, result.diagnostics.metadataLinesSkipped)
    }

    @Test
    fun sensorImportParser_englishLibreViewMmolConversionAndDiagnostics() {
        val mmolCsv = """
            Glucose Data,Generated on,2026-12-21 10:00 UTC,Generated by,Test
            Device,Serial Number,Device Timestamp,Record Type,Historic Glucose mmol/L,Scan Glucose mmol/L
            FreeStyle LibreLink,XYZ,2026-12-20T10:00:00Z,0,5.5,
            FreeStyle LibreLink,XYZ,2026-12-20T10:15:00Z,1,,10.0
        """.trimIndent()

        val preview = SensorImportParser.previewStream(BufferedReader(StringReader(mmolCsv))).getOrThrow()
        assertEquals(DetectedGlucoseUnit.MMOL_L, preview.detectedUnit)
        assertTrue(preview.convertedFromMmol)
        assertEquals(2, preview.validCountTotal)

        val res = SensorImportParser.parseStream(BufferedReader(StringReader(mmolCsv))).getOrThrow()
        assertTrue(res.convertedFromMmol)
        assertEquals(180, res.readings.first().glucoseMgDl) // 10.0 * 18.018 = 180.18 -> 180
        assertEquals(99, res.readings.last().glucoseMgDl) // 5.5 * 18.018 = 99.099 -> 99

        val badFile = "Dati glucosio,Generato il,21-12-2026\nQualcosa,Altro\n1,2\n"
        val err = SensorImportParser.previewStream(BufferedReader(StringReader(badFile))).exceptionOrNull()
        assertTrue(err is SensorImportException)
        val diag = (err as SensorImportException).diagnostics
        assertEquals(3, diag.linesRead)
        assertTrue(diag.reason.contains("Intestazione CSV non riconosciuta"))
        assertNotNull(diag.headerPreview)
        assertTrue(diag.headerPreview!!.contains("Dati glucosio"))
    }

    @Test
    fun sensorImportParser_streamsOver100kRowsWithPeriodLimitAndCancellation() {
        val totalDataRows = 120_000
        val startEpochSec = 1_700_000_000L // ~ Nov 2023

        fun makeLargeReader(): BufferedReader {
            val lines = sequence {
                yield("Dati glucosio,Generato il,21-12-2026 12:00 UTC\n")
                yield("Dispositivo,Numero di serie,Timestamp del dispositivo,Tipo di documento,Storico del glucosio mg/dL,Scansione del glucosio mg/dL\n")
                for (i in 0 until totalDataRows) {
                    val ts = startEpochSec + (i * 900L) // every 15 min
                    val glucose = 90 + (i % 80)
                    yield("Libre,SER,$ts,0,$glucose,\n")
                }
            }
            val iter = lines.iterator()
            val streamingReader = object : Reader() {
                private var current: String = ""
                private var pos: Int = 0
                override fun read(cbuf: CharArray, off: Int, len: Int): Int {
                    if (pos >= current.length) {
                        if (!iter.hasNext()) return -1
                        current = iter.next()
                        pos = 0
                    }
                    val count = minOf(len, current.length - pos)
                    current.toCharArray(cbuf, off, pos, pos + count)
                    pos += count
                    return count
                }
                override fun close() {}
            }
            return BufferedReader(streamingReader, 32 * 1024)
        }

        // Preview streaming all 120,002 lines
        val preview = SensorImportParser.previewStream(makeLargeReader()).getOrThrow()
        assertEquals(totalDataRows + 2, preview.linesRead)
        assertEquals(totalDataRows, preview.validCountTotal)
        assertTrue(preview.countLast14Days in 1_200..1_500) // ~14 * 96 = 1,344 readings
        assertTrue(preview.countLast90Days in 8_000..9_000) // ~90 * 96 = 8,640 readings

        // Import 14 days
        val imported14 = SensorImportParser.parseStream(
            reader = makeLargeReader(),
            period = SensorImportPeriod.LAST_14_DAYS,
            maxStoredReadings = 5_000
        ).getOrThrow()
        assertEquals(preview.countLast14Days, imported14.readings.size)
        assertEquals(0, imported14.diagnostics.trimmedByLimitRows)

        // Import ALL with limit 5,000 -> keeps most recent 5,000 and reports trimmed count
        val importedLimited = SensorImportParser.parseStream(
            reader = makeLargeReader(),
            period = SensorImportPeriod.ALL,
            maxStoredReadings = 5_000
        ).getOrThrow()
        assertEquals(5_000, importedLimited.readings.size)
        assertEquals(totalDataRows - 5_000, importedLimited.diagnostics.trimmedByLimitRows)
        // Verify compact round-trip
        val compact = SensorImportParser.encodeCompact(importedLimited.readings)
        val decodedCompact = SensorImportParser.decodeCompact(BufferedReader(StringReader(compact)))
        assertEquals(5_000, decodedCompact.size)
        assertEquals(importedLimited.readings.first().timestampMillis, decodedCompact.first().timestampMillis)

        // Cancellation stops early
        var seen = 0
        val cancelErr = SensorImportParser.previewStream(
            reader = makeLargeReader(),
            onProgress = { seen = it },
            isCancelled = { seen >= 5_000 }
        ).exceptionOrNull()
        assertTrue(cancelErr is CancellationException)
        assertTrue(seen < 20_000)
    }

    @Test
    fun libreViewDownloadHelper_detectsNewSingleMultiNoFileAndRespectsPrivacyFilter() {
        val browserOpenedAt = 1_750_000_000_000L
        val oldCsv = DiscoveredCsvCandidate(
            uriString = "content://doc/old",
            displayName = "Export_glucose_old.csv",
            sizeBytes = 12_000L,
            lastModifiedMillis = browserOpenedAt - 600_000L,
            mimeType = "text/csv"
        )
        val unrelatedPdf = DiscoveredCsvCandidate(
            uriString = "content://doc/pdf",
            displayName = "referto_glucose.pdf",
            sizeBytes = 90_000L,
            lastModifiedMillis = browserOpenedAt + 10_000L,
            mimeType = "application/pdf"
        )
        val newLibreCsv = DiscoveredCsvCandidate(
            uriString = "content://doc/new1",
            displayName = "MarioRossi_glucose_21-12-2026.csv",
            sizeBytes = 420_000L,
            lastModifiedMillis = browserOpenedAt + 15_000L,
            mimeType = "text/csv"
        )
        val secondCsv = DiscoveredCsvCandidate(
            uriString = "content://doc/new2",
            displayName = "export_custom.csv",
            sizeBytes = 55_000L,
            lastModifiedMillis = browserOpenedAt + 25_000L,
            mimeType = "text/csv"
        )

        var headerCheckedUris = mutableListOf<String>()

        // 1. Only old CSV + recent PDF -> NoNewCsvFound, never reads PDF header
        val noNew = LibreViewDownloadHelper.selectRecentCandidates(
            candidates = listOf(oldCsv, unrelatedPdf),
            browserOpenedAtMillis = browserOpenedAt,
            lastImported = null,
            headerVerifier = { headerCheckedUris.add(it.uriString); false }
        )
        assertEquals(LibreViewScanOutcome.NoNewCsvFound, noNew)
        assertTrue(headerCheckedUris.isEmpty())

        // 2. Single new LibreView CSV -> SingleCandidate(isAlreadyImportedFile = false)
        val singleNew = LibreViewDownloadHelper.selectRecentCandidates(
            candidates = listOf(oldCsv, newLibreCsv, unrelatedPdf),
            browserOpenedAtMillis = browserOpenedAt,
            lastImported = null,
            headerVerifier = { false }
        )
        assertTrue(singleNew is LibreViewScanOutcome.SingleCandidate)
        val singleObj = singleNew as LibreViewScanOutcome.SingleCandidate
        assertEquals(newLibreCsv, singleObj.candidate)
        assertFalse(singleObj.isAlreadyImportedFile)

        // 3. Re-importing exact same file -> flagged asAlreadyImportedFile = true
        val lastRec = LastImportedSensorFile(
            fileName = newLibreCsv.displayName,
            sizeBytes = newLibreCsv.sizeBytes,
            lastModifiedMillis = newLibreCsv.lastModifiedMillis,
            importedAtMillis = browserOpenedAt + 20_000L
        )
        val encodedRec = LastImportedSensorFile.encode(lastRec)
        assertEquals(lastRec, LastImportedSensorFile.decode(encodedRec))

        val duplicateDetected = LibreViewDownloadHelper.selectRecentCandidates(
            candidates = listOf(oldCsv, newLibreCsv),
            browserOpenedAtMillis = browserOpenedAt,
            lastImported = lastRec,
            headerVerifier = { false }
        )
        assertTrue(duplicateDetected is LibreViewScanOutcome.SingleCandidate)
        assertTrue((duplicateDetected as LibreViewScanOutcome.SingleCandidate).isAlreadyImportedFile)

        // 4. Multiple recent CSVs (including non-obvious name verified by header sample) -> MultipleCandidates sorted newest-first
        val multi = LibreViewDownloadHelper.selectRecentCandidates(
            candidates = listOf(oldCsv, newLibreCsv, secondCsv),
            browserOpenedAtMillis = browserOpenedAt,
            lastImported = null,
            headerVerifier = { c ->
                c.uriString == secondCsv.uriString && SensorImportParser.isValidCsvHeaderSample(
                    listOf(
                        "Dati glucosio,Generato il,21-12-2026",
                        "Dispositivo,Timestamp del dispositivo,Storico del glucosio mg/dL,Scansione del glucosio mg/dL"
                    )
                )
            }
        )
        assertTrue(multi is LibreViewScanOutcome.MultipleCandidates)
        val list = (multi as LibreViewScanOutcome.MultipleCandidates).candidates
        assertEquals(2, list.size)
        assertEquals(secondCsv.uriString, list.first().uriString)
        assertEquals(newLibreCsv.uriString, list[1].uriString)
    }

    @Test
    fun sensorImportParser_mergeDeduplicatesByTimestampAndFeedsHistoricalReportOnly() {
        val existing = listOf(
            SensorReading(1_700_000_000_000L, 110, "→"),
            SensorReading(1_700_000_900_000L, 125, "↗")
        )
        val incomingSameAndNew = listOf(
            SensorReading(1_700_000_000_000L, 110, "→"),
            SensorReading(1_700_000_900_000L, 125, "↗"),
            SensorReading(1_700_001_800_000L, 140, "↑")
        )

        val reimportSame = SensorImportParser.mergeReadingsByTimestamp(existing, existing, maxReadings = 5_000)
        assertEquals(2, reimportSame.readings.size)
        assertEquals(0, reimportSame.newlyAddedCount)
        assertEquals(2, reimportSame.alreadyPresentCount)

        val merged = SensorImportParser.mergeReadingsByTimestamp(existing, incomingSameAndNew, maxReadings = 5_000)
        assertEquals(3, merged.readings.size)
        assertEquals(1, merged.newlyAddedCount)
        assertEquals(2, merged.alreadyPresentCount)
        assertEquals(140, merged.readings.first().glucoseMgDl)

        val reportLines = PdfReportTextBuilder.buildLines(
            periodDays = 30,
            settings = TherapySettings(),
            logs = emptyList(),
            parameterHistory = emptyList(),
            nowMillis = 1_700_002_000_000L,
            sensorReadings = merged.readings
        )
        val reportText = reportLines.joinToString("\n")
        assertTrue(reportText.contains("RIEPILOGO SENSORE STORICO IMPORTATO"))
        assertTrue(reportText.contains("Letture nel periodo: 3"))
        assertTrue(reportText.contains("In target 100%"))
    }

    @Test
    fun sensorImportParser_fullItalianAndEnglishColumnsWithPreviewSelectiveImportAndDedup() {
        val italianCsv = """
            "Dati glucosio","Generato il","21-12-2026 12:00 UTC","Generato da","GlucoPulse"
            Dispositivo,Numero di serie,"Timestamp del dispositivo","Tipo di documento","Storico del glucosio mg/dL","Scansione del glucosio mg/dL","Insulina rapida (unità)","Insulina a effetto prolungato (unità)","Carboidrati (grammi)","Note","Chetoni mmol/L","Glicemia da striscia reattiva mg/dL"
            LibreLink,S1,20-12-2026 08:00,0,115,,,,,,,
            LibreLink,S1,20-12-2026 08:05,4,,,6.5,,55,"Colazione corsa",,
            LibreLink,S1,20-12-2026 08:05,4,,,6.5,,55,"Colazione corsa",,
            LibreLink,S1,20-12-2026 22:00,4,,,,18,,,,
            LibreLink,S1,21-12-2026 07:30,5,,,,,,,0.8,142
        """.trimIndent()

        val previewIt = SensorImportParser.previewStream(BufferedReader(StringReader(italianCsv))).getOrThrow()
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.GLUCOSE_SENSOR])
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.RAPID_INSULIN])
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.BASAL_INSULIN])
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.CARBS])
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.NOTE])
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.KETONES])
        assertEquals(1, previewIt.eventCountsAll[ImportedEventType.STRIP_GLUCOSE])
        assertEquals(3, previewIt.duplicateEventsCount) // duplicate 08:05 row emitted 3 duplicate events (rapid, carbs, note)

        // Selective import: only rapid insulin + ketones
        val selective = SensorImportParser.parseStream(
            reader = BufferedReader(StringReader(italianCsv)),
            period = SensorImportPeriod.ALL,
            selectedEventTypes = setOf(ImportedEventType.RAPID_INSULIN, ImportedEventType.KETONES)
        ).getOrThrow()
        assertTrue(selective.readings.isEmpty())
        assertEquals(2, selective.importedEvents.size)
        assertEquals(6.5, selective.importedEvents.first { it.type == ImportedEventType.RAPID_INSULIN }.numericValue ?: 0.0, 0.01)
        assertEquals(0.8, selective.importedEvents.first { it.type == ImportedEventType.KETONES }.numericValue ?: 0.0, 0.01)

        // Merge dedup + compact round-trip
        val firstMerge = SensorEventCodec.mergeEvents(emptyList(), selective.importedEvents)
        assertEquals(2, firstMerge.newlyAddedCount)
        val reimportMerge = SensorEventCodec.mergeEvents(firstMerge.events, selective.importedEvents)
        assertEquals(0, reimportMerge.newlyAddedCount)
        assertEquals(2, reimportMerge.alreadyPresentCount)

        val encoded = SensorEventCodec.encodeCompact(firstMerge.events)
        val decoded = SensorEventCodec.decodeCompact(BufferedReader(StringReader(encoded)))
        assertEquals(2, decoded.size)

        // English headers with mmol/L strip glucose conversion
        val englishCsv = """
            Glucose Data,Generated on,2026-12-21 12:00 UTC
            Device,Serial Number,Device Timestamp,Record Type,Historic Glucose mmol/L,Scan Glucose mmol/L,Rapid-Acting Insulin (units),Long-Acting Insulin (units),Carbohydrates (grams),Notes,Ketone mmol/L,Strip Glucose mmol/L
            LibreLink,E1,2026-12-21T09:00:00Z,0,6.0,,,,,,,
            LibreLink,E1,2026-12-21T09:05:00Z,4,,,5.0,16.0,45,Sport evening,0.4,7.0
        """.trimIndent()
        val fullEn = SensorImportParser.parseStream(
            reader = BufferedReader(StringReader(englishCsv)),
            period = SensorImportPeriod.ALL
        ).getOrThrow()
        assertEquals(1, fullEn.readings.size)
        assertEquals(108, fullEn.readings.first().glucoseMgDl) // 6.0 * 18.018
        assertEquals(6, fullEn.importedEvents.size)
        val stripEv = fullEn.importedEvents.first { it.type == ImportedEventType.STRIP_GLUCOSE }
        assertEquals(126.0, stripEv.numericValue ?: 0.0, 0.1) // 7.0 * 18.018 -> 126
        assertEquals("Sport evening", fullEn.importedEvents.first { it.type == ImportedEventType.NOTE }.textValue)
    }

    @Test
    fun sensorStatisticsEngine_computesMetricsAndQualityAndInsufficientDataGate() {
        val tz = TimeZone.getTimeZone("UTC")
        val dayMs = 86_400_000L
        val baseNow = 1_766_000_000_000L // fixed UTC anchor
        val readings = mutableListOf<SensorReading>()

        // 10 active days, 20 readings/day (total 200 valid + 1 duplicate + 1 anomalous)
        for (d in 0 until 10) {
            val dayStart = baseNow - d * dayMs - (d % 2) * 0L
            for (k in 0 until 20) {
                val ts = dayStart - 12 * 3_600_000L + k * 25 * 60_000L
                val g = when (k % 10) {
                    0 -> 50   // <54
                    1 -> 65   // 54-69
                    in 2..7 -> 130 // 70-180 (60%)
                    8 -> 200  // 181-250
                    else -> 270 // >250
                }
                readings.add(SensorReading(timestampMillis = ts, glucoseMgDl = g))
            }
        }
        // Inject 1 duplicate timestamp and 1 anomalous value (700 mg/dL)
        readings.add(readings.first())
        readings.add(SensorReading(timestampMillis = baseNow - 3_600_000L, glucoseMgDl = 700))

        val stats14 = SensorStatisticsEngine.compute(
            readings = readings,
            importedEvents = emptyList(),
            periodDays = 14,
            nowMillis = baseNow,
            timeZone = tz
        )
        assertTrue(stats14.isSufficient)
        assertEquals(200, stats14.readingsCount)
        assertEquals(10, stats14.below54Percent)
        assertEquals(20, stats14.below70Percent)
        assertEquals(60, stats14.tir70to180Percent)
        assertEquals(20, stats14.above180Percent)
        assertEquals(10, stats14.above250Percent)
        assertEquals(137, stats14.meanMgDl)
        assertNotNull(stats14.cvPercent)
        assertNotNull(stats14.estimatedGmiPercent)
        assertTrue(stats14.coveragePercent >= 15)
        assertTrue(stats14.dataQuality.gapCount > 0)
        assertEquals(1, stats14.dataQuality.duplicateOrTightCount)
        assertEquals(1, stats14.dataQuality.anomalousCount)
        assertTrue(stats14.dataQuality.warnings.any { it.contains("buchi sensore > 2h") })
        assertTrue(stats14.dataQuality.warnings.any { it.contains("duplicati") })
        assertTrue(stats14.dataQuality.warnings.any { it.contains("anomalo") })
        assertEquals(6, stats14.timeOfDayBuckets.size)

        // Insufficient data gate
        val sparse = readings.take(8)
        val insufficient = SensorStatisticsEngine.compute(
            readings = sparse,
            periodDays = 14,
            nowMillis = baseNow,
            timeZone = tz
        )
        assertFalse(insufficient.isSufficient)
        assertNotNull(insufficient.insufficiencyReason)
        assertEquals(null, insufficient.meanMgDl)
        assertEquals(null, insufficient.estimatedGmiPercent)
        assertTrue(insufficient.dataQuality.insufficientCoverage)
    }

    @Test
    fun patternAnalyzer_detectsRecurringObservationsWithoutAutoChanges() {
        val tz = TimeZone.getTimeZone("UTC")
        val dayMs = 86_400_000L
        // Midnight UTC on 2026-12-10 approx: align strictly via Calendar
        val cal = java.util.Calendar.getInstance(tz).apply {
            set(2026, java.util.Calendar.DECEMBER, 15, 0, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val day0Midnight = cal.timeInMillis
        val nowMillis = day0Midnight + 20 * 3_600_000L

        // Empty / clean check: no false positives
        assertTrue(
            PatternAnalyzer.analyze(
                sensorReadings = emptyList(),
                importedEvents = emptyList(),
                mealLogs = emptyList(),
                settings = TherapySettings(),
                periodDays = 14,
                nowMillis = nowMillis,
                timeZone = tz
            ).isEmpty()
        )

        val readings = listOf(
            // Two nocturnal drops in 00:00-03:00 on different days
            SensorReading(day0Midnight - 2 * dayMs + 1 * 3_600_000L, 62),
            SensorReading(day0Midnight - 1 * dayMs + 2 * 3_600_000L, 58),
            // Hypo <70 after corrections with high IOB (at 13:00 & next day 13:00 -> hypo at 14:30)
            SensorReading(day0Midnight - 3 * dayMs + 14 * 3_600_000L + 30 * 60_000L, 64),
            SensorReading(day0Midnight - 4 * dayMs + 14 * 3_600_000L + 30 * 60_000L, 61),
            // Alcohol note follow-up lows/readings within 4h
            SensorReading(day0Midnight - 5 * dayMs + 23 * 3_600_000L, 68),
            SensorReading(day0Midnight - 6 * dayMs + 23 * 3_600_000L, 74)
        )

        val mealLogs = listOf(
            // Repeated post-meal highs on Pizza
            MealLogEntity(
                id = 1,
                title = "Pizza margherita",
                estimatedCarbsGrams = 90,
                insulinUnits = 9.0,
                category = DoseCategory.MEAL_BOLUS,
                postMealGlucose2hMgDl = 225,
                timestampMillis = day0Midnight - 2 * dayMs + 19 * 3_600_000L
            ),
            MealLogEntity(
                id = 2,
                title = "Pizza diavola",
                estimatedCarbsGrams = 95,
                insulinUnits = 9.5,
                category = DoseCategory.MEAL_BOLUS,
                postMealGlucose2hMgDl = 240,
                timestampMillis = day0Midnight - 7 * dayMs + 19 * 3_600_000L
            ),
            // Meal bolus + high IOB correction followed by hypo (day -3 and day -4)
            MealLogEntity(
                id = 3,
                title = "Pasta pranzo",
                estimatedCarbsGrams = 70,
                insulinUnits = 7.0,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = day0Midnight - 3 * dayMs + 12 * 3_600_000L
            ),
            MealLogEntity(
                id = 4,
                title = "Correzione pomeriggio",
                estimatedCarbsGrams = 0,
                insulinUnits = 2.0,
                category = DoseCategory.CORRECTION,
                timestampMillis = day0Midnight - 3 * dayMs + 13 * 3_600_000L
            ),
            MealLogEntity(
                id = 5,
                title = "Riso pranzo",
                estimatedCarbsGrams = 65,
                insulinUnits = 6.5,
                category = DoseCategory.MEAL_BOLUS,
                timestampMillis = day0Midnight - 4 * dayMs + 12 * 3_600_000L
            ),
            MealLogEntity(
                id = 6,
                title = "Correzione pranzo",
                estimatedCarbsGrams = 0,
                insulinUnits = 2.0,
                category = DoseCategory.CORRECTION,
                timestampMillis = day0Midnight - 4 * dayMs + 13 * 3_600_000L
            ),
            // Sport tagged meals
            MealLogEntity(
                id = 7,
                title = "Merenda pre corsa",
                estimatedCarbsGrams = 25,
                insulinUnits = 1.5,
                category = DoseCategory.MEAL_BOLUS,
                postMealGlucose2hMgDl = 88,
                structuredNotes = StructuredMealNote.SPORT.name,
                timestampMillis = day0Midnight - 5 * dayMs + 17 * 3_600_000L
            ),
            MealLogEntity(
                id = 8,
                title = "Spuntino palestra",
                estimatedCarbsGrams = 20,
                insulinUnits = 1.0,
                category = DoseCategory.MEAL_BOLUS,
                postMealGlucose2hMgDl = 92,
                note = "Corsa 45 min",
                timestampMillis = day0Midnight - 6 * dayMs + 17 * 3_600_000L
            )
        )

        val importedNotes = listOf(
            ImportedSensorEvent(
                timestampMillis = day0Midnight - 5 * dayMs + 21 * 3_600_000L,
                type = ImportedEventType.NOTE,
                textValue = "Birra con amici"
            ),
            ImportedSensorEvent(
                timestampMillis = day0Midnight - 6 * dayMs + 21 * 3_600_000L,
                type = ImportedEventType.NOTE,
                textValue = "Vino a cena"
            )
        )

        val patterns = PatternAnalyzer.analyze(
            sensorReadings = readings,
            importedEvents = importedNotes,
            mealLogs = mealLogs,
            settings = TherapySettings(antiStackingIobThresholdUnits = 1.5),
            periodDays = 14,
            nowMillis = nowMillis,
            timeZone = tz
        )

        assertTrue(patterns.any { it.category == PatternCategory.NOCTURNAL_DROP && it.timeWindowLabel == "00:00–03:00" && it.eventCount == 2 })
        assertTrue(patterns.any { it.category == PatternCategory.REPEATED_POST_MEAL_HIGH && it.title.contains("Pizza") && it.eventCount == 2 })
        assertTrue(patterns.any { it.category == PatternCategory.HYPO_AFTER_HIGH_IOB_CORRECTION && it.eventCount == 2 })
        assertTrue(patterns.any { it.category == PatternCategory.SPORT_ALCOHOL_EFFECT && it.title.contains("Sport") && it.eventCount == 2 })
        assertTrue(patterns.any { it.category == PatternCategory.SPORT_ALCOHOL_EFFECT && it.title.contains("Alcol") && it.eventCount == 2 })
        assertTrue(patterns.all { it.supportingItems.isNotEmpty() && it.periodDays == 14 })
    }

    @Test
    fun pdfReportTextBuilder_includesSensorStatsAndDataQualitySection() {
        val baseNow = 1_766_000_000_000L
        val readings = (0 until 240).map { i ->
            SensorReading(
                timestampMillis = baseNow - i * 35 * 60_000L,
                glucoseMgDl = 120 + (i % 5) * 15
            )
        }
        val lines = PdfReportTextBuilder.buildLines(
            periodDays = 14,
            settings = TherapySettings(),
            logs = emptyList(),
            parameterHistory = emptyList(),
            nowMillis = baseNow,
            sensorReadings = readings
        )
        assertTrue(lines.any { it == "STATISTICHE SENSORE (14 E 90 GIORNI)" })
        assertTrue(lines.any { it.contains("GMI stimata (stima statistica)") })
        assertTrue(lines.any { it.startsWith("QUALITÀ DATI SENSORE") })
    }

    @Test
    fun adviceSafetyValidator_blocksDirectivesAndValidatesAllBuiltInContent() {
        assertFalse(AdviceSafetyValidator.isSafe("Aumenta la dose prima di cena."))
        assertFalse(AdviceSafetyValidator.isSafe("Riduci il rapporto I:C a colazione."))
        assertFalse(AdviceSafetyValidator.isSafe("Cambia la basale durante la notte."))
        assertFalse(AdviceSafetyValidator.isSafe("Inietta 4 U subito."))

        assertTrue(AdviceSafetyValidator.isSafe(AdviceEngine.MEDICAL_DISCLAIMER_IT))
        assertTrue(AdviceSafetyValidator.isSafe(AdviceEngine.WHEN_TO_CONTACT_DOCTOR_GENERAL))
        assertEquals(7, AdviceEngine.educationalCards.size)
        AdviceEngine.educationalCards.forEach { card ->
            assertTrue(AdviceSafetyValidator.isSafe(card.title))
            assertTrue(AdviceSafetyValidator.isSafe(card.summary))
            assertTrue(AdviceSafetyValidator.isSafe(card.whenToContactDoctor))
            assertTrue(card.keyPoints.all { AdviceSafetyValidator.isSafe(it) })
        }
    }

    @Test
    fun adviceEngine_contextualDedupMuteSearchAndVisitQuestionsInPdf() {
        val samplePatterns = listOf(
            DetectedPattern(
                id = "p1",
                category = PatternCategory.NOCTURNAL_DROP,
                periodDays = 14,
                eventCount = 3,
                title = "Discese notturne nella fascia 00:00–03:00",
                observationText = "Osservazione dai tuoi dati: 3 discese notturne. Valuta con il diabetologo.",
                supportingItems = listOf("10/12 01:30: 64 mg/dL"),
                timeWindowLabel = "00:00–03:00"
            ),
            DetectedPattern(
                id = "p2",
                category = PatternCategory.REPEATED_POST_MEAL_HIGH,
                periodDays = 14,
                eventCount = 2,
                title = "Post-pasto alto ripetuto: Pizza",
                observationText = "Osservazione dai tuoi dati: post-pasto alto dopo pizza.",
                supportingItems = listOf("11/12 21:30: 215 mg/dL")
            )
        )

        // Category mute & non-repeating tip selection
        val prefsInitial = AdvicePreferencesState(
            favoriteCardIds = setOf("extended_bolus_fat_meals", "illness_ketones"),
            contextualAlertsEnabled = true,
            mutedCategories = setOf(PatternCategory.REPEATED_POST_MEAL_HIGH),
            notifiedSignatures = emptySet()
        )
        val built = AdviceEngine.buildContextualAdvice(samplePatterns, prefsInitial)
        assertEquals(1, built.size)
        assertEquals(PatternCategory.NOCTURNAL_DROP, built.first().pattern.category)

        val firstTip = AdviceEngine.selectNextUnnotifiedTip(samplePatterns, prefsInitial)
        assertNotNull(firstTip)
        val prefsAfterNotified = prefsInitial.copy(notifiedSignatures = setOf(firstTip!!.signature))
        assertEquals(null, AdviceEngine.selectNextUnnotifiedTip(samplePatterns, prefsAfterNotified))
        assertEquals(null, AdviceEngine.selectNextUnnotifiedTip(samplePatterns, prefsInitial.copy(contextualAlertsEnabled = false)))

        // Cards search & favorites
        val searchChetoni = AdviceEngine.searchCards("chetoni", prefsInitial.favoriteCardIds, onlyFavorites = false)
        assertTrue(searchChetoni.any { it.id == "illness_ketones" })
        val onlyFavs = AdviceEngine.searchCards("", prefsInitial.favoriteCardIds, onlyFavorites = true)
        assertEquals(2, onlyFavs.size)

        // Visit questions + PDF report integration
        val history = listOf(
            ParameterChangeEntry(timestampMillis = 1_766_000_000_000L, parameterName = "I:C pranzo", oldValue = "1:10", newValue = "1:9")
        )
        val questions = VisitQuestionGenerator.generate(
            patterns = samplePatterns,
            stats14 = null,
            stats90 = null,
            parameterHistory = history
        )
        assertTrue(questions.size >= 3)
        assertTrue(questions.all { AdviceSafetyValidator.isSafe(it) })

        val pdfLines = PdfReportTextBuilder.buildLines(
            periodDays = 14,
            settings = TherapySettings(),
            logs = emptyList(),
            parameterHistory = history,
            visitQuestions = questions
        )
        assertTrue(pdfLines.any { it == "DOMANDE SUGGERITE PER LA VISITA" })
        assertTrue(pdfLines.any { it.contains("discese notturne", ignoreCase = true) })
    }

    @Test
    fun deviceReminderPlanner_schedulesAndHandlesOverdueAndRebootReplacement() {
        val t0 = 1_766_000_000_000L
        val hourMs = 3_600_000L
        val dayMs = 86_400_000L

        val initialConfig = DeviceReminderConfig(
            sensorReminderEnabled = true,
            sensorInsertedAtMillis = t0,
            sensorDurationDays = 14,
            sensorAdvanceHours = 12,
            siteReminderEnabled = true,
            siteChangedAtMillis = t0,
            siteIntervalHours = 72,
            siteIsInfusionSet = true
        )
        val encoded = DeviceReminderPlanner.encodeJson(initialConfig)
        val decoded = DeviceReminderPlanner.decodeJson(encoded)
        assertEquals(initialConfig, decoded)

        // Check future scheduling (10h after insertion -> both scheduled)
        val futurePlan = DeviceReminderPlanner.plan(decoded, nowMillis = t0 + 10 * hourMs)
        val sensorSched = futurePlan.sensorStatus as DeviceReminderPlanStatus.Scheduled
        assertEquals(t0 + 14 * dayMs - 12 * hourMs, sensorSched.triggerAtMillis)
        val siteSched = futurePlan.siteStatus as DeviceReminderPlanStatus.Scheduled
        assertEquals(t0 + 72 * hourMs, siteSched.triggerAtMillis)

        // Simulate overdue after reboot or time jump (80h -> site overdue, sensor still scheduled; 14d -> both overdue)
        val midPlan = DeviceReminderPlanner.plan(decoded, nowMillis = t0 + 80 * hourMs)
        assertTrue(midPlan.siteStatus is DeviceReminderPlanStatus.Overdue)
        assertTrue(midPlan.sensorStatus is DeviceReminderPlanStatus.Scheduled)

        val bothOverduePlan = DeviceReminderPlanner.plan(decoded, nowMillis = t0 + 14 * dayMs + hourMs)
        assertTrue(bothOverduePlan.sensorStatus is DeviceReminderPlanStatus.Overdue)
        assertTrue(bothOverduePlan.siteStatus is DeviceReminderPlanStatus.Overdue)

        // Mark replaced resets timestamp and restores Scheduled status
        val afterReplace = DeviceReminderPlanner.markSiteReplaced(
            DeviceReminderPlanner.markSensorReplaced(decoded, nowMillis = t0 + 14 * dayMs + hourMs),
            nowMillis = t0 + 14 * dayMs + hourMs
        )
        val freshPlan = DeviceReminderPlanner.plan(afterReplace, nowMillis = t0 + 14 * dayMs + hourMs + 60_000L)
        assertTrue(freshPlan.sensorStatus is DeviceReminderPlanStatus.Scheduled)
        assertTrue(freshPlan.siteStatus is DeviceReminderPlanStatus.Scheduled)
    }

    @Test
    fun ketonesAndIllness_roundTripInBackupCsvAndPdfReport() {
        val now = 1_766_100_000_000L
        val log = MealLogEntity(
            id = 1L,
            timestampMillis = now - 3_600_000L,
            title = "Controllo febbre",
            recognizedItemsSummary = "Brodo",
            estimatedCarbsGrams = 15,
            insulinUnits = 1.5,
            glucoseMgDl = 245,
            note = "Sintomi influenzali",
            category = DoseCategory.CORRECTION,
            structuredNotes = StructuredMealNote.MALATTIA.name,
            ketonesMmolL = 1.4,
            illnessDetails = "Febbre 38.4C e nausea lieve"
        )

        val backupJson = BackupManager.exportBackupJson(
            settings = TherapySettings(),
            logs = listOf(log),
            exportedAtMillis = now
        )
        val restored = BackupManager.parseAndValidateBackup(backupJson).getOrThrow()
        assertEquals(1, restored.mealLogs.size)
        assertEquals(1.4, restored.mealLogs.first().ketonesMmolL!!, 0.001)
        assertEquals("Febbre 38.4C e nausea lieve", restored.mealLogs.first().illnessDetails)

        val csv = DiaryCsvExporter.buildCsv(listOf(log))
        assertTrue(csv.contains("chetoni_mmoll"))
        assertTrue(csv.contains("dettagli_malattia"))
        assertTrue(csv.contains("1.4"))
        assertTrue(csv.contains("Febbre 38.4C e nausea lieve"))

        val pdfLines = PdfReportTextBuilder.buildLines(
            periodDays = 14,
            settings = TherapySettings(),
            logs = listOf(log),
            parameterHistory = emptyList(),
            nowMillis = now
        )
        assertTrue(pdfLines.any { it.contains("Chetoni: 1,4 mmol/L") })
        assertTrue(pdfLines.any { it.contains("Malattia: Febbre 38.4C e nausea lieve") })
    }

    @Test
    fun voiceInputHelper_appendsNormalizedTranscriptIntoEditableFieldWithoutAutoCalc() {
        assertEquals(null, VoiceInputHelper.normalizeTranscript("   "))
        assertEquals("pasta al pomodoro 80g", VoiceInputHelper.normalizeTranscript("  pasta   al   pomodoro 80g  "))
        assertEquals("pasta 80g", VoiceInputHelper.mergeIntoEditableField("", "  pasta   80g "))
        assertEquals("pasta 80g e mela media", VoiceInputHelper.mergeIntoEditableField("pasta 80g ", " e   mela   media "))
        assertEquals("pasta 80g", VoiceInputHelper.mergeIntoEditableField("pasta 80g", "   "))
    }

    @Test
    fun emergencyCardCodec_roundTripAndWidgetExclusion() {
        val card = EmergencyCardData(
            fullName = "Marco Rossi",
            therapySummary = "Insulina rapida ai pasti + basale sera",
            allergies = "Penicillina",
            emergencyContactName = "Anna Rossi",
            emergencyContactPhone = "+39 333 1234567",
            extraNotes = "Diabete tipo 1, succo di frutta nello zaino"
        )
        assertTrue(card.isConfigured)
        val decoded = EmergencyCardCodec.decodeJson(EmergencyCardCodec.encodeJson(card))
        assertEquals(card, decoded)
        assertFalse(EmergencyCardData().isConfigured)

        // Ensure widget summary never exposes personal emergency card data
        val widget = WidgetSummaryFormatter.build(
            logs = emptyList(),
            nowMillis = 1_766_100_000_000L,
            durationHours = 5
        )
        val combinedWidget = "${widget.iobText} ${widget.nextSecondPartText} ${widget.updatedAtText}"
        assertFalse(combinedWidget.contains("Marco Rossi"))
        assertFalse(combinedWidget.contains("Penicillina"))
        assertFalse(combinedWidget.contains("Anna Rossi"))
        assertFalse(combinedWidget.contains("333 1234567"))
    }
}
