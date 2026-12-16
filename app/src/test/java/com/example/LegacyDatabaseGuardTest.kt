package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.LegacyDatabaseGuard
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LegacyDatabaseGuardTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun sqliteHeader(version: Int): ByteArray = ByteArray(64).also { header ->
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII).copyInto(header)
        ByteBuffer.wrap(header, 60, 4).order(ByteOrder.BIG_ENDIAN).putInt(version)
    }

    @Test fun missingDatabaseIsSafeForFreshInstall() {
        val f = File(context.cacheDir, "cashmate_missing_test_${System.nanoTime()}.db")
        assertNull(LegacyDatabaseGuard.inspect(f))
    }

    @Test fun olderSchemaBlocksOpeningAndNeverModifiesFile() {
        val f = File.createTempFile("legacy_guard", ".db", context.cacheDir)
        try {
            val bytes = sqliteHeader(5)
            f.writeBytes(bytes)
            val result = LegacyDatabaseGuard.inspect(f)
            assertNotNull(result)
            assertTrue(result!!.contains("versione 5"))
            assertArrayEquals(bytes, f.readBytes())
        } finally { f.delete() }
    }

    @Test fun supportedVersionPassesAndBrokenHeaderFailsClosed() {
        val f = File.createTempFile("legacy_guard", ".db", context.cacheDir)
        try {
            f.writeBytes(sqliteHeader(6))
            assertNull(LegacyDatabaseGuard.inspect(f))
            f.writeText("invalid")
            assertNotNull(LegacyDatabaseGuard.inspect(f))
        } finally { f.delete() }
    }

    @Test fun orphanedFilesDoNotCountAsAFreshInstallation() {
        for (suffix in listOf("-wal", "-shm", "-journal")) {
            val main = File(context.cacheDir, "missing$suffix.db")
            val orphan = File(main.path + suffix)
            val bytes = ByteArray(64) { 42 }
            orphan.writeBytes(bytes)
            assertNotNull(LegacyDatabaseGuard.inspect(main))
            assertFalse(main.exists())
            assertArrayEquals(bytes, orphan.readBytes())
        }
    }

    @Test fun zeroOrUnknownVersionIsNotAuthorizedByAnUntrustedSidecar() {
        val file = File(context.cacheDir, "untrusted.db")
        val wal = File("${file.path}-wal")
        for (version in listOf(0, 5, 7)) {
            val header = sqliteHeader(version)
            file.writeBytes(header)
            for (bytes in listOf(ByteArray(0), ByteArray(13), ByteArray(4096) { 42 })) {
                wal.writeBytes(bytes)
                assertNotNull(LegacyDatabaseGuard.inspect(file))
                assertArrayEquals(header, file.readBytes())
                assertArrayEquals(bytes, wal.readBytes())
            }
        }
    }

    @Test fun onlyTheSameOpenRoomSessionCanExplainAStaleHeader() {
        // This is a throwaway Robolectric database, not the app singleton.
        val name = "guard-wal.db"
        val file = context.getDatabasePath(name)
        val wal = File("${file.path}-wal")
        val shm = File("${file.path}-shm")
        val room = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addCallback(LegacyDatabaseGuard.roomSession)
            .build()
        try {
            val db = room.openHelper.writableDatabase
            assertTrue(db.isWriteAheadLoggingEnabled)
            assertEquals(6, db.version)
            val snapshot = file.readBytes()
            assertEquals(0, ByteBuffer.wrap(snapshot, 60, 4).int)
            val log = wal.readBytes()
            val index = shm.takeIf { it.isFile }?.readBytes()
            assertNull(LegacyDatabaseGuard.inspect(file))
            assertArrayEquals(snapshot, file.readBytes())
            assertArrayEquals(log, wal.readBytes())
            if (index != null) assertArrayEquals(index, shm.readBytes())

            // A different file cannot borrow trust, even at the same path
            // and with byte-identical contents. Never query the replacement.
            for (target in listOf(file, wal)) {
                val moved = File("${target.path}.original")
                val replacement = File("${target.path}.replacement")
                val copy = target.readBytes()
                check(target.renameTo(moved))
                try {
                    assertNotNull(LegacyDatabaseGuard.inspect(file))
                    target.writeBytes(copy)
                    assertNotNull(LegacyDatabaseGuard.inspect(file))
                    assertArrayEquals(copy, target.readBytes())
                } finally {
                    if (target.exists()) check(target.renameTo(replacement))
                    check(moved.renameTo(target))
                }
            }
            assertNull(LegacyDatabaseGuard.inspect(file))
        } finally { room.close() }
        // A closed handle must not authorize an unknown version.
        file.writeBytes(sqliteHeader(0))
        assertNotNull(LegacyDatabaseGuard.inspect(file))
    }
}
