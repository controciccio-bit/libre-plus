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

@Database(
    entities = [GlucoseReadingEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(GlucoseTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun glucoseDao(): GlucoseDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "librepulse_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
