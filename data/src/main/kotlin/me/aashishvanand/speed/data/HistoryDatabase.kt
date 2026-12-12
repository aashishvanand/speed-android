package me.aashishvanand.speed.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY date DESC")
    fun observeAll(): Flow<List<HistoryEntry>>

    @Query("SELECT * FROM history ORDER BY date DESC")
    suspend fun all(): List<HistoryEntry>

    @Query("SELECT * FROM history WHERE id = :id")
    fun observe(id: Long): Flow<HistoryEntry?>

    @Query("SELECT COUNT(*) FROM history")
    suspend fun count(): Int

    @Insert
    suspend fun insert(entry: HistoryEntry): Long

    /** Deletes everything but the newest [keep] rows. */
    @Query("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY date DESC, id DESC LIMIT :keep)")
    suspend fun pruneKeepingNewest(keep: Int)

    @Transaction
    suspend fun insertAndPrune(entry: HistoryEntry, keep: Int) {
        insert(entry)
        pruneKeepingNewest(keep)
    }

    @Query("DELETE FROM history WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM history")
    suspend fun deleteAll()
}

/**
 * Local-only history. Excluded from cloud backup and device transfer in the
 * app manifest, so results stay on the device, as on iOS with CloudKit off.
 */
@Database(entities = [HistoryEntry::class], version = 1, exportSchema = true)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao

    companion object {
        const val FILE_NAME = "history.db"
    }
}
