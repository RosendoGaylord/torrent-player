package webtor.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Opt-in, device-local encrypted storage. No token is included in backups. */
internal object UpdateTokenStore {
    private const val ALIAS = "cinetor_update_token_aes_v1"
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "cinetor_update_token"))
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey? {
        val store = store()
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
    @Synchronized fun exists(context: Context) = file(context).baseFile.exists()

    @Synchronized fun read(context: Context): String? = runCatching {
        val raw = file(context).readFully()
        require(raw.size in 29..8192)
        val secret = key(false) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        cipher.doFinal(raw.copyOfRange(12, raw.size)).toString(Charsets.UTF_8)
    }.getOrNull()

    @Synchronized fun save(context: Context, token: String) {
        require(token.isNotBlank() && token.length <= 4096)
        val secret = key(true) ?: error("Could not create local encryption key")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        require(cipher.iv.size == 12)
        val encrypted = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val target = file(context)
        val output = target.startWrite()
        try { output.write(encrypted); target.finishWrite(output) }
        catch (e: Exception) { target.failWrite(output); throw e }
    }

    @Synchronized fun clear(context: Context) {
        file(context).delete()
        runCatching { store().deleteEntry(ALIAS) }
    }
}
