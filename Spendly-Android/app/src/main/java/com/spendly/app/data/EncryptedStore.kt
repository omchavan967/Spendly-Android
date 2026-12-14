package com.spendly.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores all app data in a single file in the app's private storage, encrypted with AES-256-GCM.
 * The key is generated inside the Android Keystore (hardware-backed where available) and can never be read out,
 * so the file is useless if copied off the phone.
 *
 * File layout: [format byte][IV length][IV][ciphertext + GCM tag]
 */
class EncryptedStore(context: Context, fileName: String = "spendly.vault") {
    private val file = AtomicFile(File(context.noBackupFilesDir, fileName))

    fun read(): String? {
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val buffer = ByteBuffer.wrap(bytes)
        require(buffer.get() == FORMAT) { "Unknown data format" }
        val iv = ByteArray(buffer.get().toInt()).also { buffer.get(it) }
        val ciphertext = ByteArray(buffer.remaining()).also { buffer.get(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    fun write(plaintext: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val output = ByteBuffer.allocate(2 + iv.size + ciphertext.size)
            .put(FORMAT).put(iv.size.toByte()).put(iv).put(ciphertext).array()
        val stream = file.startWrite()
        try {
            stream.write(output)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    fun delete() = file.delete()

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "spendly_vault_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT: Byte = 1
    }
}
