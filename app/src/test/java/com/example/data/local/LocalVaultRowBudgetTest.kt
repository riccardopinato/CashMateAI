package com.example.data.local

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

class LocalVaultRowBudgetTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun acceptsZeroAndTheExactBoundaryAcrossTables() {
        assertEquals(0, checkedRowTotal(0, 0))
        val first = checkedRowTotal(0, 99_999)
        val full = checkedRowTotal(first, 1)
        assertEquals(100_000, full)
        assertEquals(full, checkedRowTotal(full, 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOneExtraRowAcrossTables() {
        checkedRowTotal(100_000, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSingleTableOverLimit() {
        checkedRowTotal(0, 100_001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverflowBeforeAddition() {
        checkedRowTotal(7, Int.MAX_VALUE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeCount() {
        checkedRowTotal(0, -1)
    }

    @Test
    fun rejectsInvalidAccumulatorBeforeSubtraction() {
        for (total in listOf(-1, Int.MIN_VALUE, 100_001, Int.MAX_VALUE)) {
            assertTrue(runCatching { checkedRowTotal(total, 0) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun rejectedSnapshotNeverCreatesAFileOrChangesExistingBytes() = runBlocking {
        val sentinel = byteArrayOf(1, 2, 3)
        val old = folder.newFile("existing.cmbackup").apply { writeBytes(sentinel) }
        val fresh = File(folder.root, "candidate.cmbackup")
        val password = "test-password".toCharArray()
        var pickerCalls = 0
        val error = runCatching {
            VaultExport.prepare(password, {
                checkedRowTotal(99_999, 2)
                byteArrayOf(4)
            }) {
                pickerCalls++
                fresh.createNewFile()
                old.writeBytes(byteArrayOf(5))
            }
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(password.all { it == '\u0000' })
        assertEquals(0, pickerCalls)
        assertFalse(fresh.exists())
        assertArrayEquals(sentinel, old.readBytes())
    }

    @Test
    fun validSnapshotWritesOnlyToAnEmptyReadableFile() = runBlocking {
        val sent = byteArrayOf(6, 7, 8)
        val target = folder.newFile("new.cmbackup")
        val password = "test-password".toCharArray()
        VaultExport.prepare(password, { sent }) { ready ->
            assertTrue(password.all { it == '\u0000' })
            ready.writeNew({ target.inputStream() }) { write ->
                RandomAccessFile(target, "rw").use { write(it.channel) }
            }
        }
        assertArrayEquals(sent, target.readBytes())
    }

    @Test
    fun refusesNonemptyOrUnverifiableDestinationBeforeOpeningForWrite() = runBlocking {
        val sentinel = byteArrayOf(0, 1, 2)
        val old = folder.newFile("existing.cmbackup").apply { writeBytes(sentinel) }
        var opens = 0
        var checks = 0
        VaultExport.prepare("test-password".toCharArray(), { byteArrayOf(9) }) { ready ->
            for (known in listOf(true, false)) {
                val error = runCatching {
                    ready.writeNew({ if (known) old.inputStream() else null }) { opens++ }
                }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
                checks++
            }
        }
        assertEquals(2, checks)
        assertEquals(0, opens)
        assertArrayEquals(sentinel, old.readBytes())
    }

    @Test fun changingDestinationBetweenProbeAndOpenDoesNotOverwrite() = runBlocking {
        val file = folder.newFile()
        val sentinel = byteArrayOf(21, 22)
        VaultExport.prepare("synthetic-vault".toCharArray(), { byteArrayOf(7) }) { ready ->
            val failure = runCatching {
                ready.writeNew({ file.inputStream() }) { write ->
                    file.writeBytes(sentinel)
                    RandomAccessFile(file, "rw").use { write(it.channel) }
                }
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertArrayEquals(sentinel, file.readBytes())
        }
    }

    @Test fun occupiedTargetAndIoFailureAreNeverReportedAsSaved() = runBlocking {
        val file = folder.newFile()
        VaultExport.prepare("synthetic-vault".toCharArray(), { byteArrayOf(7) }) { ready ->
            RandomAccessFile(file, "rw").use { held ->
                val lock = held.channel.lock()
                try {
                    val failure = runCatching {
                        ready.writeNew({ file.inputStream() }) { write ->
                            RandomAccessFile(file, "rw").use { write(it.channel) }
                        }
                    }.exceptionOrNull()
                    assertTrue(failure is java.nio.channels.OverlappingFileLockException)
                } finally { lock.release() }
            }
            val error = runCatching {
                ready.writeNew({ file.inputStream() }) { throw IOException("offline") }
            }.exceptionOrNull()
            assertTrue(error is IOException)
            assertEquals(0L, file.length())
        }
    }

    @Test fun truncatedAlteredAppendedAndUnreadableReadbacksFailClosed() = runBlocking {
        val payload = ByteArray(9000) { it.toByte() }
        VaultExport.prepare("synthetic-vault".toCharArray(), { payload }) { ready ->
            for (bad in listOf(null, payload.copyOf(8999), payload + 0, payload.copyOf().apply { this[8192]++ })) {
                val file = folder.newFile()
                var probe = true
                val error = runCatching {
                    ready.writeNew({
                        if (probe) { probe = false; file.inputStream() } else bad?.let { ByteArrayInputStream(it) }
                    }) { write -> RandomAccessFile(file, "rw").use { write(it.channel) } }
                }.exceptionOrNull()
                assertTrue(error is IllegalStateException)
                assertArrayEquals(payload, file.readBytes())
            }
        }
    }

    @Test fun cancellationBeforeOrAfterEncryptionNeverLaunchesPickerAndWipesPassword() = runBlocking {
        for (before in listOf(true, false)) {
            val password = "synthetic-vault".toCharArray()
            var encryptCalls = 0
            var picks = 0
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                if (before) cancel()
                VaultExport.prepare(password, {
                    encryptCalls++
                    cancel()
                    byteArrayOf(1)
                }) { picks++ }
            }
            job.join()
            assertTrue(job.isCancelled)
            assertEquals(if (before) 0 else 1, encryptCalls)
            assertEquals(0, picks)
            assertTrue(password.all { it == '\u0000' })
        }
    }
}
