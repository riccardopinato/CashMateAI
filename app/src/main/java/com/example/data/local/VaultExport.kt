package com.example.data.local

import java.io.InputStream
import java.io.OutputStream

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
                encrypt(password)
            } finally {
                password.fill('\u0000')
            }
            require(encrypted.isNotEmpty()) { "Backup vuoto: esportazione annullata" }
            chooseDestination(VaultExport(encrypted))
        }
    }

    // CreateDocument should return a new document. Never request a writable stream
    // for a non-empty or unverifiable URI. SAF cannot promise an atomic provider write.
    fun writeNew(read: () -> InputStream?, write: () -> OutputStream?) {
        val empty = read()?.use { it.read() == -1 } ?: false
        require(empty) { "Scegli un documento nuovo, vuoto e leggibile" }
        requireNotNull(write()) { "Impossibile aprire il file di destinazione" }
            .use { it.write(payload) }
    }
}
