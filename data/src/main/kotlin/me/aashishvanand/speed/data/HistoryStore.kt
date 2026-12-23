package me.aashishvanand.speed.data

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Whether history is actually being persisted, for the UI to surface. */
data class HistoryHealth(
    /** The on-disk store couldn't be opened, so results last only until the app quits. */
    val isUsingTemporaryStore: Boolean = false,
    /** The on-disk store couldn't be opened, so it was moved aside and a fresh one created. */
    val didResetUnreadableStore: Boolean = false,
    /** The most recent failed save/prune/delete, cleared by the next success. */
    val lastError: String? = null
)

/**
 * Owns history persistence: a local store, a retention cap, and failures that
 * are logged and surfaced through [health] rather than swallowed. If the
 * database can't be opened the app still runs tests; it just says history is
 * unavailable.
 */
class HistoryStore private constructor(
    private val database: HistoryDatabase,
    initialHealth: HistoryHealth,
    private val databaseFile: File? = null,
    private val exportDir: File? = null
) {
    private val dao = database.history()
    private val _health = MutableStateFlow(initialHealth)
    val health: StateFlow<HistoryHealth> = _health.asStateFlow()

    /** Every entry, newest first. */
    val entries: Flow<List<HistoryEntry>> = dao.observeAll().catch { e ->
        if (e is CancellationException) throw e
        fail("Reading history failed", e)
        emit(emptyList())
    }

    fun entry(id: Long): Flow<HistoryEntry?> = dao.observe(id).catch { e ->
        if (e is CancellationException) throw e
        fail("Reading history failed", e)
        emit(null)
    }

    /** Inserts [entry] and prunes everything beyond [RETENTION_LIMIT]. */
    suspend fun record(entry: HistoryEntry) = attempt("Saving history failed") { dao.insertAndPrune(entry, RETENTION_LIMIT) }

    suspend fun delete(ids: List<Long>) = attempt("Deleting history failed") { dao.delete(ids) }

    /** Deletes rows and, for an on-disk store, exported and unreadable-database derivatives too. */
    suspend fun deleteAll() = attempt("Clearing history failed") {
        dao.deleteAll()
        withContext(Dispatchers.IO) {
            if (exportDir?.deleteRecursively() == false) throw IOException("Couldn't delete cached CSV exports")
            databaseFile?.let { file ->
                for (suffix in SQLITE_SIDECAR_SUFFIXES) {
                    val derivative = File(file.path + suffix + UNREADABLE_SUFFIX)
                    if (derivative.exists() && !derivative.delete()) throw IOException("Couldn't delete ${derivative.name}")
                }
            }
        }
    }

    suspend fun all(): List<HistoryEntry> = try {
        dao.all()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fail("Reading history failed", e)
        emptyList()
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit) {
        try {
            block()
            _health.update { it.copy(lastError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(what, e)
        }
    }

    private fun fail(what: String, e: Throwable) {
        Log.e(TAG, what, e)
        _health.update { it.copy(lastError = e.localizedMessage ?: e.javaClass.simpleName) }
    }

    fun close() = database.close()

    companion object {
        /** Newest entries kept; older ones are pruned on each insert. */
        const val RETENTION_LIMIT = 200

        private const val TAG = "HistoryStore"
        private const val UNREADABLE_SUFFIX = ".unreadable"
        private val SQLITE_SIDECAR_SUFFIXES = listOf("", "-shm", "-wal", "-journal")

        /**
         * Opens (or creates) the on-disk store. If it can't be opened, its files
         * are moved aside (not deleted) and a fresh store is created, so one bad
         * file doesn't cost history on every launch. Only if that fails too does
         * it fall back to an in-memory store.
         */
        fun open(context: Context, fileName: String = HistoryDatabase.FILE_NAME): HistoryStore {
            val app = context.applicationContext
            val reset = AtomicBoolean(false)
            val databaseFile = app.getDatabasePath(fileName)
            val exportDir = File(app.cacheDir, "exports")
            tryOpen(app, fileName, reset)?.let {
                return HistoryStore(it, HistoryHealth(didResetUnreadableStore = reset.get()), databaseFile, exportDir)
            }
            moveAside(databaseFile)
            tryOpen(app, fileName, reset)?.let {
                return HistoryStore(it, HistoryHealth(didResetUnreadableStore = true), databaseFile, exportDir)
            }
            Log.e(TAG, "Recreating history store failed, using an in-memory store")
            return inMemory(app, HistoryHealth(isUsingTemporaryStore = true))
        }

        /** Throwaway in-memory store, for demo mode, tests and the fallback path. */
        fun inMemory(context: Context, health: HistoryHealth = HistoryHealth()): HistoryStore =
            HistoryStore(Room.inMemoryDatabaseBuilder(context.applicationContext, HistoryDatabase::class.java).build(), health)

        private fun tryOpen(context: Context, fileName: String, reset: AtomicBoolean): HistoryDatabase? {
            val db = Room.databaseBuilder(context, HistoryDatabase::class.java, fileName)
                .openHelperFactory(MoveAsideOnCorruptionFactory { reset.set(true) })
                .addMigrations(HistoryDatabase.MIGRATION_1_2)
                .build()
            return try {
                // Room opens lazily; force it now so a broken file is found here.
                db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM history").close()
                db
            } catch (e: Exception) {
                Log.e(TAG, "Opening history store failed", e)
                runCatching { db.close() }
                null
            }
        }

        /**
         * Renames the database and its SQLite sidecar files to
         * `<name>.unreadable`, replacing any earlier copy.
         */
        internal fun moveAside(file: File) {
            for (suffix in SQLITE_SIDECAR_SUFFIXES) {
                val f = File(file.path + suffix)
                if (!f.exists()) continue
                val backup = File(f.path + UNREADABLE_SUFFIX)
                backup.delete()
                if (!f.renameTo(backup)) f.delete()
            }
        }
    }
}

/**
 * SQLite's default corruption handler deletes a corrupt database outright.
 * This one moves it aside to `<name>.unreadable` instead, as the iOS store
 * does, and reports it so the UI can say history was reset.
 */
private class MoveAsideOnCorruptionFactory(private val onReset: () -> Unit) : SupportSQLiteOpenHelper.Factory {
    private val delegate = FrameworkSQLiteOpenHelperFactory()

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val inner = configuration.callback
        val callback = object : SupportSQLiteOpenHelper.Callback(inner.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = inner.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = inner.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SupportSQLiteDatabase) = inner.onOpen(db)

            override fun onCorruption(db: SupportSQLiteDatabase) {
                val path = db.path
                runCatching { db.close() }
                if (path != null && path != ":memory:") HistoryStore.moveAside(File(path))
                onReset()
            }
        }
        return delegate.create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name)
                .callback(callback)
                .noBackupDirectory(configuration.useNoBackupDirectory)
                .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery)
                .build()
        )
    }
}
