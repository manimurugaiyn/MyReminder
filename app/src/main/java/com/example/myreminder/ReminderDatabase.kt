package com.example.myreminder

import android.content.Context
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND isDeleted = 0 ORDER BY CASE WHEN triggerTimeMillis IS NULL THEN 1 ELSE 0 END, triggerTimeMillis ASC, lastModifiedMillis DESC")
    fun getActiveReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND isDeleted = 0 ORDER BY CASE WHEN triggerTimeMillis IS NULL THEN 1 ELSE 0 END, triggerTimeMillis ASC, lastModifiedMillis DESC")
    suspend fun getActiveRemindersSync(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE isCompleted = 1 AND isDeleted = 0 ORDER BY lastModifiedMillis DESC")
    fun getCompletedReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isDeleted = 1 ORDER BY deletedAtMillis DESC, lastModifiedMillis DESC")
    fun getDeletedReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND isDeleted = 0 AND triggerTimeMillis IS NOT NULL")
    suspend fun getAllScheduledRemindersSync(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getReminderById(id: Long): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity): Long

    @Update
    suspend fun updateReminder(reminder: ReminderEntity)

    @Delete
    suspend fun deleteReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE isDeleted = 1")
    suspend fun emptyRecycleBin()

    @Query("DELETE FROM reminders WHERE isCompleted = 1 AND isDeleted = 0 AND completedAtMillis IS NOT NULL AND completedAtMillis < :cutoffMillis")
    suspend fun purgeOldCompletedReminders(cutoffMillis: Long)

    @Query("DELETE FROM reminders WHERE isDeleted = 1 AND deletedAtMillis IS NOT NULL AND deletedAtMillis < :cutoffMillis")
    suspend fun purgeOldDeletedReminders(cutoffMillis: Long)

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
                                getInstance(context).reminderDao().apply {
                                    if (getCategoryCount() == 0) {
                                        insertCategory(CategoryEntity(id = 1, name = "My reminders", colorHex = 0xFFFF9800, iconType = "BELL"))
                                        insertCategory(CategoryEntity(id = 2, name = "Family", colorHex = 0xFF26A69A, iconType = "BELL", isShared = true))
                                        insertCategory(CategoryEntity(id = 3, name = "Tasks", colorHex = 0xFF42A5F5, iconType = "CHECK"))
                                        insertCategory(CategoryEntity(id = 4, name = "Doctors appointment", colorHex = 0xFFEC407A, iconType = "BELL"))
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
