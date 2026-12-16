package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.LocalVaultBackup
import com.example.data.local.VaultExport
import com.example.domain.model.Account
import com.example.domain.model.Transaction
import com.example.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalVaultBackupTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun db() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val password = "UnPassphraseLungo!2026".toCharArray()

    @Test fun encryptedRoundtripRestoresAllRoomTablesOnEmptyLedger() = runBlocking {
        val first = db()
        val second = db()
        try {
            val id = first.accountDao().insertAccount(Account(
                nome="Conto vero", tipo="Contanti", saldo=100.25,
                colore="#123456", icona="€"
            )).toInt()
            first.transactionDao().insertTransaction(Transaction(
                amount=2.35, type=TransactionType.EXPENSE, category="Cibo",
                dateMillis=10L, note="Solo prova", paymentMethod="Contanti", accountId=id
            ))
            val payload = LocalVaultBackup(first).exportEncrypted(password)
            assertFalse(String(payload, Charsets.ISO_8859_1).contains("Conto vero"))
            assertTrue(payload.size > 60)
            val count = LocalVaultBackup(second).restoreIfEmpty(password, payload)
            assertEquals(1, count.accounts)
            assertEquals(1, count.transactions)
            assertEquals("Conto vero", second.accountDao().getAllAccounts().first().single().nome)
            assertEquals(2.35, second.transactionDao().getAllTransactions().first().single().amount, 0.0000001)
        } finally { first.close(); second.close() }
    }

    @Test fun incorrectPassphraseNeverChangesExistingDatabase() = runBlocking {
        val original = db()
        val target = db()
        try {
            original.accountDao().insertAccount(Account(
                nome="Da recuperare", tipo="Contanti", saldo=10.0,
                colore="#123456", icona="€"
            ))
            val vault = LocalVaultBackup(original).exportEncrypted(password)
            assertTrue(runCatching { LocalVaultBackup(target).restoreIfEmpty("wrong-passphrase-2026".toCharArray(), vault) }.isFailure)
            assertTrue(target.accountDao().getAllAccounts().first().isEmpty())
        } finally { original.close(); target.close() }
    }

    @Test fun existingUserDataCannotBeOverwrittenByRestore() = runBlocking {
        val original = db()
        val target = db()
        try {
            original.accountDao().insertAccount(Account(
                nome="Da recuperare", tipo="Contanti", saldo=10.0,
                colore="#123456", icona="€"
            ))
            val encrypted = LocalVaultBackup(original).exportEncrypted(password)
            target.accountDao().insertAccount(Account(
                nome="Non sovrascrivere", tipo="Carta", saldo=77.0,
                colore="#000000", icona="C"
            ))
            assertTrue(runCatching { LocalVaultBackup(target).restoreIfEmpty(password, encrypted) }.isFailure)
            assertEquals("Non sovrascrivere", target.accountDao().getAllAccounts().first().single().nome)
            assertEquals(77.0, target.accountDao().getAllAccounts().first().single().saldo, 0.0000001)
        } finally { original.close(); target.close() }
    }

    @Test fun rejectsOversizeInputBeforeDecryption() {
        assertTrue(runCatching { LocalVaultBackup.readLimited(ByteArrayInputStream(ByteArray(20)), 12) }.isFailure)
    }

    @Test fun exactLimitRoundTripsButOneMoreRowNeverLaunchesThePicker() = runBlocking {
        val source = db()
        val target = db()
        try {
            source.withTransaction {
                val sql = source.openHelper.writableDatabase
                sql.execSQL("""
                    WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i < 99999)
                    INSERT INTO ai_usage_logs (id, timestamp, tokensEstimated) SELECT i, i, 1 FROM n
                """.trimIndent())
                sql.execSQL("INSERT INTO budgets (category, limitAmount) VALUES ('A', 12.25)")
            }
            val vault = LocalVaultBackup(source)
            val file = File.createTempFile("vault", ".cmbackup", context.cacheDir)
            VaultExport.prepare(password.copyOf(), vault::exportEncrypted) { ready ->
                ready.writeNew({ file.inputStream() }) { write ->
                    RandomAccessFile(file, "rw").use { write(it.channel) }
                }
            }
            val valid = file.readBytes()
            LocalVaultBackup(target).restoreIfEmpty(password, valid)
            target.withTransaction {
                val sql = target.openHelper.writableDatabase
                sql.query("SELECT COUNT(*), SUM(tokensEstimated) FROM ai_usage_logs").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(99_999, it.getInt(0))
                    assertEquals(99_999, it.getInt(1))
                }
                sql.query("SELECT limitAmount FROM budgets WHERE category='A'").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(12.25, it.getDouble(0), 0.0)
                }
            }
            source.withTransaction {
                source.openHelper.writableDatabase.execSQL(
                    "INSERT INTO budgets (category, limitAmount) VALUES ('B', 1.0)"
                )
            }
            var pickerCalls = 0
            val error = runCatching {
                VaultExport.prepare(password.copyOf(), vault::exportEncrypted) {
                    pickerCalls++
                    fail("Over-budget export must not open the picker")
                }
            }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException && error.message.orEmpty().contains("100.000"))
            assertEquals(0, pickerCalls)
            assertArrayEquals(valid, file.readBytes())
        } finally { source.close(); target.close() }
    }

    @Test fun authenticatedLegacyArchiveAboveLimitIsRejectedBeforeRestore() = runBlocking {
        val target = db()
        try {
            val payload = legacyArchiveWithExtraRow(target)
            val error = runCatching {
                LocalVaultBackup(target).restoreIfEmpty(password, payload)
            }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException && error.message.orEmpty().contains("100.000"))
            target.withTransaction {
                for (name in LocalVaultBackup.tables) {
                    target.openHelper.writableDatabase.query("SELECT COUNT(*) FROM \"$name\"").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(0, it.getInt(0))
                    }
                }
            }
        } finally { target.close() }
    }

    // Test-only CMVAULT1 producer: the previous exporter allowed more than 100,000 rows.
    // No production bypass or change to the on-disk format.
    private suspend fun legacyArchiveWithExtraRow(db: AppDatabase): ByteArray {
        val tables = db.withTransaction {
            val result = JSONArray()
            for (name in LocalVaultBackup.tables) {
                val columns = JSONArray()
                db.openHelper.writableDatabase.query("PRAGMA table_info(\"$name\")").use {
                    while (it.moveToNext()) columns.put(it.getString(1))
                }
                val rows = JSONArray()
                if (name == "ai_usage_logs") {
                    for (i in 1..100_001) rows.put(JSONArray().put(i).put(i).put(1))
                }
                result.put(JSONObject().put("name", name).put("columns", columns).put("rows", rows))
            }
            result
        }
        val payload = JSONObject().put("format", 1).put("roomVersion", LocalVaultBackup.schemaVersion)
            .put("packageId", LocalVaultBackup.packageId).put("createdAt", 1L).put("tables", tables)
            .toString().toByteArray(Charsets.UTF_8)
        assertTrue(payload.size < LocalVaultBackup.maxPlainSize)
        val rng = SecureRandom()
        val salt = ByteArray(LocalVaultBackup.saltLength).also { rng.nextBytes(it) }
        val nonce = ByteArray(LocalVaultBackup.nonceLength).also { rng.nextBytes(it) }
        val spec = PBEKeySpec(password, salt, LocalVaultBackup.iterations, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally { spec.clearPassword() }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(LocalVaultBackup.aad.toByteArray(Charsets.UTF_8))
            LocalVaultBackup.magic + salt + nonce + cipher.doFinal(payload)
        } finally { key.fill(0) }
    }
}
