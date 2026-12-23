package io.github.emanschi.aniworldandroid.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.emanschi.aniworldandroid.core.json.SafeFile
import io.github.emanschi.aniworldandroid.core.sync.WebDavAccount
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Zugang zum Online-Speicher, verschlüsselt mit einem Schlüssel aus dem Android-Keystore. Die Datei liegt im
 * `noBackupFilesDir`: Sie kommt in keine Sicherung, denn auf einem anderen Gerät wäre sie nicht lesbar.
 */
class WebDavCredentials(private val file: File) {
    fun load(): WebDavAccount? = runCatching {
        val raw = Base64.getDecoder().decode(file.takeIf { it.isFile }?.readText() ?: return null)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, IV_LENGTH))
        val o = JSONObject(String(cipher.doFinal(raw, IV_LENGTH, raw.size - IV_LENGTH)))
        WebDavAccount(o.getString("url"), o.getString("user"), o.getString("password"), o.getString("folder"))
    }.getOrNull()

    /** Wirft, wenn sich der Zugang nicht sicher ablegen lässt; unverschlüsselt wird nie gespeichert. */
    fun save(account: WebDavAccount) {
        val text = JSONObject().put("url", account.url).put("user", account.user)
            .put("password", account.password).put("folder", account.folder).toString()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        SafeFile.write(file, Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray())))
    }

    fun clear() {
        file.delete()
        runCatching { KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "webdav"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}
