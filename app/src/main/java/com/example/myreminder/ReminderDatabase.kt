package com.example.myreminder

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

class ReminderTypeConverters {
    @TypeConverter
    fun fromStringList(value: List<String>): String = value.joinToString(separator = "|||")

    @TypeConverter
    fun toStringList(value: String): List<String> =
        if (value.isBlank()) emptyList() else value.split("|||")

    @TypeConverter
    fun fromIntList(value: List<Int>): String = value.joinToString(separator = ",")

    @TypeConverter
    fun toIntList(value: String): List<Int> =
        if (value.isBlank()) emptyList() else value.split(",").mapNotNull { it.trim().toIntOrNull() }
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE isDeleted = 0 AND isCompleted = 0 ORDER BY CASE WHEN triggerAtMillis IS NULL THEN 1 ELSE 0 END, triggerAtMillis ASC, createdAtMillis DESC")
    fun getActiveReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isDeleted = 0 AND isCompleted = 1 ORDER BY completedAtMillis DESC, lastModifiedMillis DESC")
    fun getCompletedReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isDeleted = 1 ORDER BY deletedAtMillis DESC, lastModifiedMillis DESC")
    fun getDeletedReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isDeleted = 0 AND isCompleted = 0 ORDER BY CASE WHEN triggerAtMillis IS NULL THEN 1 ELSE 0 END, triggerAtMillis ASC, createdAtMillis DESC")
    suspend fun getActiveRemindersSync(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE isDeleted = 0 AND isCompleted = 0 AND triggerAtMillis IS NOT NULL ORDER BY triggerAtMillis ASC")
    suspend fun getAllScheduledRemindersSync(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getReminderById(id: Long): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity): Long

    @Update
    suspend fun updateReminder(reminder: ReminderEntity)

    @Delete
    suspend fun deleteReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reminders WHERE isDeleted = 1")
    suspend fun emptyRecycleBin()

    @Query("DELETE FROM reminders WHERE isDeleted = 0 AND isCompleted = 1 AND completedAtMillis > 0 AND completedAtMillis < :cutoffMillis")
    suspend fun purgeOldCompletedReminders(cutoffMillis: Long)

    @Query("DELETE FROM reminders WHERE isDeleted = 1 AND deletedAtMillis > 0 AND deletedAtMillis < :cutoffMillis")
    suspend fun purgeOldDeletedReminders(cutoffMillis: Long)
}

@Database(
    entities = [ReminderEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(ReminderTypeConverters::class)
abstract class ReminderDatabase : RoomDatabase() {
    abstract fun reminderDao(): ReminderDao

    companion object {
        @Volatile
        private var INSTANCE: ReminderDatabase? = null

        fun getInstance(context: Context): ReminderDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    ReminderDatabase::class.java,
                    "my_reminder_db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
