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
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND isDeleted = 0 ORDER BY CASE WHEN triggerTimeMillis IS NULL THEN 1 ELSE 0 END, triggerTimeMillis ASC, lastModifiedMillis DESC")
    fun getActiveReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 1 AND isDeleted = 0 ORDER BY lastModifiedMillis DESC")
    fun getCompletedReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isDeleted = 1 ORDER BY deletedAtMillis DESC, lastModifiedMillis DESC")
    fun getDeletedReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND isDeleted = 0 AND triggerTimeMillis IS NOT NULL")
    suspend fun getScheduledRemindersSync(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun getReminderById(id: Long): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity): Long

    @Update
    suspend fun updateReminder(reminder: ReminderEntity)

    @Delete
    suspend fun deleteReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE isCompleted = 1 AND isDeleted = 0 AND COALESCE(completedAtMillis, lastModifiedMillis) < :cutoffMillis")
    suspend fun purgeOldCompletedReminders(cutoffMillis: Long)

    @Query("DELETE FROM reminders WHERE isDeleted = 1 AND COALESCE(deletedAtMillis, lastModifiedMillis) < :cutoffMillis")
    suspend fun purgeOldDeletedReminders(cutoffMillis: Long)

    @Query("DELETE FROM reminders WHERE isDeleted = 1")
    suspend fun emptyRecycleBin()

    @Query("SELECT * FROM categories ORDER BY id ASC")
    fun getAllCategories(): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategory(category: CategoryEntity): Long

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun getCategoryCount(): Int
}

@Database(
    entities = [ReminderEntity::class, CategoryEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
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
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            CoroutineScope(Dispatchers.IO).launch {
                                INSTANCE?.reminderDao()?.let { dao ->
                                    if (dao.getCategoryCount() == 0) {
                                        dao.insertCategory(CategoryEntity(id = 1, name = "My reminders", colorHex = 0xFFFF9800, iconType = "BELL"))
                                        dao.insertCategory(CategoryEntity(id = 2, name = "Family", colorHex = 0xFF00ACC1, iconType = "BELL", isShared = true))
                                        dao.insertCategory(CategoryEntity(id = 3, name = "Tasks", colorHex = 0xFF9C27B0, iconType = "CHECK"))
                                        dao.insertCategory(CategoryEntity(id = 4, name = "Doctors appointment", colorHex = 0xFFFF9800, iconType = "BELL"))
                                    }
                                }
                            }
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
