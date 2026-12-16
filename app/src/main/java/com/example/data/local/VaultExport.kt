package com.example.data.local

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val maxRows = 100_000

// Share the import ceiling across all 11 tables and check before addition.
internal fun checkedRowTotal(total: Int, extra: Int): Int {
    require(total in 0..maxRows && extra in 0..(maxRows - total)) {
        "Archivio fuori limite: massimo 100.000 righe"
    }
    return total + extra
}

/** Only a fully validated, encrypted snapshot may trigger CreateDocument. */
internal class VaultExport private constructor(private val payload: ByteArray) {
    companion object {
        suspend fun prepare(
            password: CharArray,
            encrypt: suspend (CharArray) -> ByteArray,
            chooseDestination: (VaultExport) -> Unit
        ) {
            val encrypted = try {
                currentCoroutineContext().ensureActive()
                encrypt(password)
            } finally {
                password.fill('\u0000')
            }
            currentCoroutineContext().ensureActive()
            require(encrypted.isNotEmpty()) { "Backup vuoto: esportazione annullata" }
            chooseDestination(VaultExport(encrypted))
        }
    }

    // Fail closed on unknown or non-seekable targets. The lock is advisory, not
    // a promise of atomicity against another app or a remote document provider.
    fun writeNew(read: () -> InputStream?, withTarget: ((FileChannel) -> Unit) -> Unit) {
        require(read()?.use { it.read() == -1 } == true) { "Scegli un documento nuovo, vuoto e leggibile" }
        withTarget { target ->
            val lock = checkNotNull(target.tryLock()) { "Destinazione occupata" }
            try {
                target.position(0)
                val bytes = ByteBuffer.wrap(payload)
                require(target.size() == 0L) { "La destinazione è cambiata" }
                while (bytes.hasRemaining()) check(target.write(bytes) > 0) { "Scrittura interrotta" }
                target.force(true)
                check(target.size() == payload.size.toLong()) { "Scrittura incompleta" }
            } finally { lock.release() }
        }
        // Reopen after close: a provider can silently discard or alter a write.
        checkNotNull(read()) { "Rilettura del backup non disponibile" }.use { saved ->
            val chunk = ByteArray(8192)
            var offset = 0
            while (offset < payload.size) {
                val n = saved.read(chunk, 0, minOf(chunk.size, payload.size - offset))
                check(n > 0 && (0 until n).all { chunk[it] == payload[offset + it] }) {
                    "Il backup salvato è incompleto o diverso"
                }
                offset += n
            }
            check(saved.read() == -1) { "Dimensione del backup non valida" }
        }
    }
}
