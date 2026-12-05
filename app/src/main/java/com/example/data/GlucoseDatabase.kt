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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "glucose_readings")
data class GlucoseReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val valueMgDl: Int,
    val trendArrow: TrendArrow = TrendArrow.STABLE,
    val deltaMgDl: Int? = null,
    val source: ReadingSource,
    val sensorSerial: String? = null,
    val rawNote: String? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "insulin_notes")
data class InsulinNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val units: Double = 0.0,
    val insulinType: InsulinType = InsulinType.RAPID,
    val carbsGrams: Int? = null,
    val glucoseMgDlAtEntry: Int? = null,
    val note: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

class GlucoseTypeConverters {
    @TypeConverter
    fun fromTrendArrow(value: TrendArrow): String = value.name

    @TypeConverter
    fun toTrendArrow(value: String): TrendArrow =
        runCatching { TrendArrow.valueOf(value) }.getOrDefault(TrendArrow.UNKNOWN)

    @TypeConverter
    fun fromReadingSource(value: ReadingSource): String = value.name

    @TypeConverter
    fun toReadingSource(value: String): ReadingSource =
        runCatching { ReadingSource.valueOf(value) }.getOrDefault(ReadingSource.LIBRELINK_NOTIFICATION)

    @TypeConverter
    fun fromInsulinType(value: InsulinType): String = value.name

    @TypeConverter
    fun toInsulinType(value: String): InsulinType =
        runCatching { InsulinType.valueOf(value) }.getOrDefault(InsulinType.RAPID)
}

@Dao
interface GlucoseDao {
    @Query("SELECT * FROM glucose_readings ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentReadings(limit: Int = 200): Flow<List<GlucoseReadingEntity>>

    @Query("SELECT * FROM glucose_readings ORDER BY timestampMillis DESC LIMIT 1")
    fun observeLatestReading(): Flow<GlucoseReadingEntity?>

    @Query("SELECT * FROM glucose_readings WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis ASC")
    fun observeReadingsSince(sinceMillis: Long): Flow<List<GlucoseReadingEntity>>

    @Query("SELECT * FROM glucose_readings ORDER BY timestampMillis DESC LIMIT 1")
    suspend fun getLatestSync(): GlucoseReadingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reading: GlucoseReadingEntity): Long

    @Query("DELETE FROM glucose_readings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM glucose_readings")
    suspend fun deleteAll()
}

@Dao
interface InsulinNoteDao {
    @Query("SELECT * FROM insulin_notes ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentNotes(limit: Int = 50): Flow<List<InsulinNoteEntity>>

    @Query("SELECT * FROM insulin_notes WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis DESC")
    suspend fun getNotesSince(sinceMillis: Long): List<InsulinNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: InsulinNoteEntity): Long

    @Query("DELETE FROM insulin_notes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM insulin_notes")
    suspend fun deleteAll()
}

@Database(
    entities = [GlucoseReadingEntity::class, InsulinNoteEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(GlucoseTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun glucoseDao(): GlucoseDao
    abstract fun insulinNoteDao(): InsulinNoteDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `insulin_notes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `units` REAL NOT NULL,
                        `insulinType` TEXT NOT NULL,
                        `carbsGrams` INTEGER,
                        `glucoseMgDlAtEntry` INTEGER,
                        `note` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "librepulse_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
