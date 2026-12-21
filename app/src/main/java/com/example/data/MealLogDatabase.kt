package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

@Entity(tableName = "meal_logs")
data class MealLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val recognizedItemsSummary: String = "",
    val estimatedCarbsGrams: Int = 0,
    val insulinUnits: Double = 0.0,
    val category: DoseCategory = DoseCategory.MEAL_BOLUS,
    val glucoseMgDl: Int? = null,
    val usedCamera: Boolean = false,
    val note: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
    val cloudId: String = "",
    // Extended bolus & follow-up fields (all backward-compatible defaults)
    val isExtendedBolus: Boolean = false,
    val immediatePercent: Int = 100,
    val immediateUnits: Double = 0.0,
    val extendedUnits: Double = 0.0,
    val extendedDurationHours: Int = 0,
    val secondPartScheduledAtMillis: Long? = null,
    val secondPartStatus: SecondPartStatus = SecondPartStatus.NOT_APPLICABLE,
    val secondPartActionAtMillis: Long? = null,
    val secondPartLog: String = "",
    val deliveryModeUsed: BolusDeliveryMode = BolusDeliveryMode.PEN,
    val postMealGlucose2hMgDl: Int? = null,
    val postMealGlucose2hAtMillis: Long? = null,
    val carbsUncertaintyMinGrams: Int? = null,
    val carbsUncertaintyMaxGrams: Int? = null,
    val twoHourReminderScheduled: Boolean = false,
    // Fase 2–4 backward-compatible optional fields
    val isHypoEvent: Boolean = false,
    val hypoTreatmentFood: String = "",
    val hypoTreatmentCarbsGrams: Int? = null,
    val hypoRecheckGlucoseMgDl: Int? = null,
    val hypoRecheckAtMillis: Long? = null,
    val hypoRecheckReminderScheduled: Boolean = false,
    val structuredNotes: String = "",
    val predictedGlucose2hMgDl: Int? = null,
    val syncPending: Boolean = false,
    val ketonesMmolL: Double? = null,
    val illnessDetails: String = ""
) {
    fun effectiveImmediateUnits(): Double {
        if (!isExtendedBolus) return insulinUnits
        return if (immediateUnits > 0.0 || extendedUnits > 0.0) {
            immediateUnits
        } else {
            insulinUnits
        }
    }

    fun effectiveExtendedUnits(): Double {
        if (!isExtendedBolus) return 0.0
        return if (extendedUnits > 0.0) {
            extendedUnits
        } else {
            ((insulinUnits - effectiveImmediateUnits()).coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0
        }
    }

    fun isPendingSecondPart(): Boolean =
        isExtendedBolus &&
            deliveryModeUsed == BolusDeliveryMode.PEN &&
            (secondPartStatus == SecondPartStatus.PENDING || secondPartStatus == SecondPartStatus.SNOOZED)
}

class GlucoTypeConverters {
    @TypeConverter
    fun fromDoseCategory(value: DoseCategory): String = value.name

    @TypeConverter
    fun toDoseCategory(value: String): DoseCategory =
        DoseCategory.entries.firstOrNull { it.name == value } ?: DoseCategory.MEAL_BOLUS

    @TypeConverter
    fun fromSecondPartStatus(value: SecondPartStatus): String = value.name

    @TypeConverter
    fun toSecondPartStatus(value: String): SecondPartStatus =
        SecondPartStatus.entries.firstOrNull { it.name == value } ?: SecondPartStatus.NOT_APPLICABLE

    @TypeConverter
    fun fromDeliveryMode(value: BolusDeliveryMode): String = value.name

    @TypeConverter
    fun toDeliveryMode(value: String): BolusDeliveryMode =
        BolusDeliveryMode.entries.firstOrNull { it.name == value } ?: BolusDeliveryMode.PEN
}

@Dao
interface MealLogDao {
    @Query("SELECT * FROM meal_logs ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 100): Flow<List<MealLogEntity>>

    @Query("SELECT * FROM meal_logs WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis DESC")
    suspend fun getLogsSince(sinceMillis: Long): List<MealLogEntity>

    @Query("SELECT * FROM meal_logs ORDER BY timestampMillis DESC")
    suspend fun getAllLogs(): List<MealLogEntity>

    @Query("SELECT * FROM meal_logs WHERE cloudId = :cloudId LIMIT 1")
    suspend fun getByCloudId(cloudId: String): MealLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: MealLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<MealLogEntity>)

    @Update
    suspend fun update(log: MealLogEntity)

    @Query("DELETE FROM meal_logs WHERE cloudId = :cloudId")
    suspend fun deleteByCloudId(cloudId: String)

    @Query("DELETE FROM meal_logs WHERE cloudId != ''")
    suspend fun deleteAllCloudSynced()

    @Query("DELETE FROM meal_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM meal_logs WHERE syncPending = 1 ORDER BY timestampMillis ASC")
    suspend fun getPendingSyncLogs(): List<MealLogEntity>

    @Query("DELETE FROM meal_logs")
    suspend fun deleteAll()
}

@Database(
    entities = [MealLogEntity::class],
    version = 7,
    exportSchema = false
)
@TypeConverters(GlucoTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mealLogDao(): MealLogDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN cloudId TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN isExtendedBolus INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN immediatePercent INTEGER NOT NULL DEFAULT 100")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN immediateUnits REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN extendedUnits REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN extendedDurationHours INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN secondPartScheduledAtMillis INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN secondPartStatus TEXT NOT NULL DEFAULT 'NOT_APPLICABLE'")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN secondPartActionAtMillis INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN secondPartLog TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN deliveryModeUsed TEXT NOT NULL DEFAULT 'PEN'")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN postMealGlucose2hMgDl INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN postMealGlucose2hAtMillis INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN carbsUncertaintyMinGrams INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN carbsUncertaintyMaxGrams INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN twoHourReminderScheduled INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN isHypoEvent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN hypoTreatmentFood TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN hypoTreatmentCarbsGrams INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN hypoRecheckGlucoseMgDl INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN hypoRecheckAtMillis INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN hypoRecheckReminderScheduled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN structuredNotes TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN predictedGlucose2hMgDl INTEGER")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN syncPending INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN ketonesMmolL REAL")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN illnessDetails TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "glucopulse_local.db"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
