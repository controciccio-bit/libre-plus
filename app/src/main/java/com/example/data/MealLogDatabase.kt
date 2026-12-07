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
    val cloudId: String = ""
)

class GlucoTypeConverters {
    @TypeConverter
    fun fromDoseCategory(value: DoseCategory): String = value.name

    @TypeConverter
    fun toDoseCategory(value: String): DoseCategory =
        DoseCategory.entries.firstOrNull { it.name == value } ?: DoseCategory.MEAL_BOLUS
}

@Dao
interface MealLogDao {
    @Query("SELECT * FROM meal_logs ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 100): Flow<List<MealLogEntity>>

    @Query("SELECT * FROM meal_logs WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis DESC")
    suspend fun getLogsSince(sinceMillis: Long): List<MealLogEntity>

    @Query("SELECT * FROM meal_logs ORDER BY timestampMillis DESC")
    suspend fun getAllLogs(): List<MealLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: MealLogEntity): Long

    @Update
    suspend fun update(log: MealLogEntity)

    @Query("DELETE FROM meal_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM meal_logs")
    suspend fun deleteAll()
}

@Database(
    entities = [MealLogEntity::class],
    version = 4,
    exportSchema = false
)
@TypeConverters(GlucoTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mealLogDao(): MealLogDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN cloudId TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "glucopulse_local.db"
                )
                    .addMigrations(MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
