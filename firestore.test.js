const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write meal logs or settings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("meal_logs").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meal_logs")
      .doc("log_1")
      .set({
        userId: ALICE_UID,
        title: "Pranzo",
        recognizedItemsSummary: "Pasta",
        estimatedCarbsGrams: 60,
        insulinUnits: 6.0,
        category: "MEAL_BOLUS",
        usedCamera: false,
        note: "",
        timestampMillis: Date.now() - 5000,
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("therapy")
      .get()
  );
});

test("Authenticated owner: valid Kotlin meal log create, partial update, clear glucose, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const logRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("meal_logs")
    .doc("log_1");

  await assertSucceeds(
    logRef.set({
      userId: ALICE_UID,
      title: "Pasta al pomodoro",
      recognizedItemsSummary: "Pasta (55g), Pane (10g)",
      estimatedCarbsGrams: 65,
      insulinUnits: 6.5,
      category: "MEAL_BOLUS",
      glucoseMgDl: 145,
      usedCamera: true,
      note: "Pre-pranzo",
      timestampMillis: Date.now() - 3600000,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Query alignment test mirroring CloudGlucoRepository
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meal_logs")
      .orderBy("timestampMillis", "desc")
      .limit(200)
      .get()
  );

  // Partial update mirroring updateMealLog
  await assertSucceeds(
    logRef.update({
      title: "Pasta integrale",
      estimatedCarbsGrams: 55,
      insulinUnits: 5.5,
      category: "MEAL_BOLUS",
      glucoseMgDl: 138,
      note: "Aggiornato",
      timestampMillis: Date.now() - 3500000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field & immutable createdAt mutation & @DocumentId 'id' injection
  await assertFails(
    logRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    logRef.update({
      extraGhost: "bad",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meal_logs")
      .doc("log_with_id")
      .set({
        id: "log_with_id",
        userId: ALICE_UID,
        title: "Colazione",
        recognizedItemsSummary: "",
        estimatedCarbsGrams: 30,
        insulinUnits: 3.0,
        category: "MEAL_BOLUS",
        usedCamera: false,
        note: "",
        timestampMillis: Date.now() - 10000,
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(logRef.delete());
});

test("Authenticated owner: valid therapy settings create and update succeed; invalid bounds fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const settingsRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("settings")
    .doc("therapy");

  await assertSucceeds(
    settingsRef.set({
      userId: ALICE_UID,
      glucoseUnit: "MG_DL",
      carbRatioGramsPerUnit: 10.0,
      correctionFactorMgDlPerUnit: 45.0,
      targetGlucoseMgDl: 110,
      roundingStep: "HALF",
      insulinDurationHours: 5,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    settingsRef.update({
      insulinDurationHours: 4,
      targetGlucoseMgDl: 105,
      carbRatioSchedules: [
        {
          id: "slot_morning",
          label: "Colazione",
          startMinutes: 360,
          endMinutes: 660,
          carbRatioGramsPerUnit: 8.5,
          correctionFactorMgDlPerUnit: 40.0,
          targetGlucoseMgDl: 105,
        },
        {
          id: "slot_night",
          label: "Notte",
          startMinutes: 1380,
          endMinutes: 360,
          carbRatioGramsPerUnit: 12.0,
          correctionFactorMgDlPerUnit: 60.0,
          targetGlucoseMgDl: 120,
        },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject out-of-bounds per-slot ISF or target glucose
  await assertFails(
    settingsRef.update({
      carbRatioSchedules: [
        {
          id: "slot_bad_isf",
          label: "Colazione",
          startMinutes: 360,
          endMinutes: 660,
          carbRatioGramsPerUnit: 8.5,
          correctionFactorMgDlPerUnit: 2.0,
          targetGlucoseMgDl: 110,
        },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    settingsRef.update({
      carbRatioSchedules: [
        {
          id: "slot_bad_target",
          label: "Colazione",
          startMinutes: 360,
          endMinutes: 660,
          carbRatioGramsPerUnit: 8.5,
          correctionFactorMgDlPerUnit: 45.0,
          targetGlucoseMgDl: 250,
        },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject out-of-bounds carbRatioSchedules item or >12 items
  await assertFails(
    settingsRef.update({
      carbRatioSchedules: [
        {
          id: "slot_bad",
          label: "Colazione",
          startMinutes: 360,
          endMinutes: 360,
          carbRatioGramsPerUnit: 8.5,
        },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    settingsRef.update({
      carbRatioSchedules: Array.from({ length: 13 }, (_, idx) => ({
        id: `slot_${idx}`,
        label: `Fascia ${idx}`,
        startMinutes: idx * 60,
        endMinutes: idx * 60 + 30,
        carbRatioGramsPerUnit: 10.0,
      })),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Out-of-bounds insulinDurationHours
  await assertFails(
    settingsRef.update({
      insulinDurationHours: 12,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Wrong document ID under settings
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("other_doc")
      .set({
        userId: ALICE_UID,
        glucoseUnit: "MG_DL",
        carbRatioGramsPerUnit: 10.0,
        correctionFactorMgDlPerUnit: 45.0,
        targetGlucoseMgDl: 110,
        roundingStep: "HALF",
        insulinDurationHours: 5,
        createdAt: created,
        updatedAt: created,
      })
  );
});

test("Cross-user isolation: Alice cannot read or write Bob's logs or settings", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const bobDb = context.firestore();
    const ts = new Date(Date.now() - 10000);
    await bobDb
      .collection("users")
      .doc(BOB_UID)
      .collection("meal_logs")
      .doc("bob_log")
      .set({
        userId: BOB_UID,
        title: "Cena Bob",
        recognizedItemsSummary: "",
        estimatedCarbsGrams: 50,
        insulinUnits: 5.0,
        category: "MEAL_BOLUS",
        usedCamera: false,
        note: "",
        timestampMillis: Date.now() - 20000,
        createdAt: ts,
        updatedAt: ts,
      });
    await bobDb
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("therapy")
      .set({
        userId: BOB_UID,
        glucoseUnit: "MG_DL",
        carbRatioGramsPerUnit: 12.0,
        correctionFactorMgDlPerUnit: 50.0,
        targetGlucoseMgDl: 110,
        roundingStep: "ONE",
        insulinDurationHours: 5,
        createdAt: ts,
        updatedAt: ts,
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("meal_logs").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("meal_logs")
      .doc("bob_log")
      .update({ title: "Hijacked", updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("therapy")
      .get()
  );
});

test("Extended bolus meal log, second-part outcomes, 2h glucose, and pump/safety presets rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const logRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("meal_logs")
    .doc("ext_log_1");

  await assertSucceeds(
    logRef.set({
      userId: ALICE_UID,
      title: "Pizza margherita",
      recognizedItemsSummary: "Pizza (90g)",
      estimatedCarbsGrams: 90,
      insulinUnits: 9.0,
      category: "MEAL_BOLUS",
      glucoseMgDl: 120,
      usedCamera: true,
      note: "Serata pizza",
      timestampMillis: Date.now() - 3600000,
      isExtendedBolus: true,
      immediatePercent: 50,
      immediateUnits: 4.5,
      extendedUnits: 4.5,
      extendedDurationHours: 3,
      secondPartScheduledAtMillis: Date.now() + 7200000,
      secondPartStatus: "PENDING",
      secondPartLog: "",
      deliveryModeUsed: "PEN",
      carbsUncertaintyMinGrams: 76,
      carbsUncertaintyMaxGrams: 104,
      twoHourReminderScheduled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid second-part outcome + 2h post-meal glucose update
  await assertSucceeds(
    logRef.update({
      secondPartStatus: "DONE",
      secondPartActionAtMillis: Date.now() - 2000,
      secondPartLog: "Fatto alle 22:30",
      postMealGlucose2hMgDl: 148,
      postMealGlucose2hAtMillis: Date.now() - 1500,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid extendedDurationHours > 3 rejected
  await assertFails(
    logRef.update({
      extendedDurationHours: 5,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid secondPartStatus rejected
  await assertFails(
    logRef.update({
      secondPartStatus: "INVALID_STATE",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Settings with pump mode, high dose threshold, 2h reminder & custom presets
  const settingsRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("settings")
    .doc("therapy");
  await assertSucceeds(
    settingsRef.set({
      userId: ALICE_UID,
      glucoseUnit: "MG_DL",
      carbRatioGramsPerUnit: 10.0,
      correctionFactorMgDlPerUnit: 45.0,
      targetGlucoseMgDl: 110,
      roundingStep: "HALF",
      insulinDurationHours: 5,
      useInsulinPump: true,
      highDoseConfirmationThresholdUnits: 12.0,
      enableTwoHourGlucoseReminder: true,
      extendedBolusPresets: [
        {
          id: "custom_burger",
          label: "Burger",
          immediatePercent: 55,
          durationHours: 3,
        },
      ],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Out-of-bounds preset duration rejected
  await assertFails(
    settingsRef.update({
      extendedBolusPresets: [
        {
          id: "bad_preset",
          label: "Bad",
          immediatePercent: 60,
          durationHours: 6,
        },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

