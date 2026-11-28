package com.grabem.core.data.vault

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypted blob storage abstraction for platform cookies.
 * Default binding uses Android Keystore [MasterKey] (`AES256_GCM`) + [EncryptedFile] (`AES256_GCM_HKDF_4KB`).
 */
interface CookieCryptoStorage {
    fun writeEncrypted(filename: String, plaintext: String)
    fun readDecrypted(filename: String): String?
    fun deleteEncrypted(filename: String)
    fun exists(filename: String): Boolean
}

@Singleton
class JetpackEncryptedCookieStorage @Inject constructor(
    @ApplicationContext private val context: Context,
) : CookieCryptoStorage {

    private val vaultDir: File by lazy {
        File(context.filesDir, VAULT_DIR_NAME).apply { mkdirs() }
    }

    private val masterKey: MasterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    override fun writeEncrypted(filename: String, plaintext: String) {
        vaultDir.mkdirs()
        val target = safeResolve(filename)
        // EncryptedFile refuses to overwrite an existing file, so delete first before writing.
        if (target.exists()) {
            target.delete()
        }
        val encryptedFile = EncryptedFile.Builder(
            context,
            target,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
        ).build()

        encryptedFile.openFileOutput().use { output ->
            output.write(plaintext.toByteArray(StandardCharsets.UTF_8))
            output.flush()
        }
    }

    override fun readDecrypted(filename: String): String? {
        val target = safeResolve(filename)
        if (!target.exists()) return null
        val encryptedFile = EncryptedFile.Builder(
            context,
            target,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
        ).build()

        return encryptedFile.openFileInput().use { input ->
            input.readBytes().toString(StandardCharsets.UTF_8)
        }
    }

    override fun deleteEncrypted(filename: String) {
        val target = safeResolve(filename)
        if (target.exists()) {
            target.delete()
        }
    }

    override fun exists(filename: String): Boolean = safeResolve(filename).exists()

    private fun safeResolve(filename: String): File {
        val sanitized = File(filename).name
        return File(vaultDir, sanitized)
    }

    private companion object {
        const val VAULT_DIR_NAME = "cookie_vault"
    }
}
