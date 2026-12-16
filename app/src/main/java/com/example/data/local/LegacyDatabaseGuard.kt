package com.example.data.local

import android.content.Context
import android.os.Build
import android.system.Os
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/**
 * A read-only preflight gate that stops Room from opening an unrecognized on-device schema.
 * It does not migrate, erase, copy or alter any database file.
 */
object LegacyDatabaseGuard {
    private val sqliteMagic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    // A fresh v6 database can still have user_version=0 in its main file
    // until SQLite checkpoints page 1. Only the already-validated Room session
    // may explain that discrepancy. Never open a database from preflight.
    private class LiveWal(
        val db: SupportSQLiteDatabase,
        val mainKey: Any,
        val walKey: Any,
        val initialSize: Long,
        val header: ByteArray
    )

    @Volatile private var live: LiveWal? = null

    private fun fileKey(file: File): Any? {
        if (!file.isFile) return null
        return if (Build.VERSION.SDK_INT >= 26) {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()
        } else {
            Os.stat(file.path).let { it.st_dev to it.st_ino }
        }
    }

    private fun walHeader(file: File) = ByteArray(32).also { header ->
        DataInputStream(file.inputStream()).use { it.readFully(header) }
    }

    // Room calls onOpen only after checking its schema identity.
    internal val roomSession = object : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            live = try {
                val path = checkNotNull(db.path)
                val wal = File("$path-wal")
                if (!db.isWriteAheadLoggingEnabled || db.version != 6 || wal.length() <= 32L) null
                else LiveWal(db, checkNotNull(fileKey(File(path))), checkNotNull(fileKey(wal)),
                    wal.length(), walHeader(wal))
            } catch (_: Exception) { null }
        }
    }

    private fun activeSession(file: File): LiveWal? =
        live?.takeIf { it.db.isOpen && it.db.path == file.absolutePath }

    private fun verifiedLiveWal(wal: File, session: LiveWal): Boolean {
        val db = session.db
        return db.isOpen && db.isWriteAheadLoggingEnabled &&
            wal.length() >= session.initialSize && walHeader(wal).contentEquals(session.header) &&
            db.version == 6 && db.isOpen
    }

    fun blockReason(context: Context): String? =
        inspect(context.getDatabasePath("cashmate_database"))

    fun inspect(file: File): String? {
        return try {
            if (!file.exists()) {
                // A missing main file with orphaned SQLite state is not a fresh install.
                val active = activeSession(file) != null
                val orphan = listOf("-wal", "-shm", "-journal").any { File(file.path + it).exists() }
                return if (active || orphan) {
                    "Archivio CashMate incompleto. Nessuna cancellazione eseguita."
                } else null
            }
            FileInputStream(file).use { stream ->
                val header = ByteArray(64)
                var count = 0
                while (count < header.size) {
                    val n = stream.read(header, count, header.size - count)
                    if (n <= 0) break
                    count += n
                }
                if (count < header.size || !header.copyOfRange(0, 16).contentEquals(sqliteMagic)) {
                    return "Database storico non riconosciuto. Nessuna cancellazione eseguita."
                }
                val version = ByteBuffer.wrap(header, 60, 4).order(ByteOrder.BIG_ENDIAN).int
                val session = activeSession(file)
                val wal = File("${file.path}-wal")
                // A checkpoint can update page 1 and reset the WAL generation,
                // but cannot justify a different file under a live handle.
                // Do not query SQLite if either file has been replaced.
                if (session != null &&
                    (fileKey(file) != session.mainKey || fileKey(wal) != session.walKey)) {
                    return "Archivio CashMate diverso dalla sessione aperta. Nessuna cancellazione eseguita."
                }
                if (version == 6 || (version == 0 && session != null && verifiedLiveWal(wal, session))) null else {
                    "È presente un database CashMate in versione $version, diverso da Room v6. " +
                    "Per proteggere i movimenti non sarà aperto né modificato finché non sarà verificata una migrazione. " +
                    "Non disinstallare l'app e non cancellarne i dati."
                }
            }
        } catch (_: Exception) {
            "Impossibile verificare il database storico. Nessuna cancellazione eseguita."
        }
    }
}
