package app.folio.reader

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class CalibreWebServer(
    val url: String,
    val username: String,
    val password: String?,
    val syncColumn: String? = null,
    val allowHttpSignIn: Boolean = false,
    val mirrorReadStatus: Boolean = false,
) {
    fun source() = CalibreWebSource(url, username, password.orEmpty(), allowHttpSignIn)
}

internal class CalibreWebSettings(context: Context) {
    private val preferences = context.getSharedPreferences("ebookSources", Context.MODE_PRIVATE)

    fun load(): CalibreWebServer? {
        val url = preferences.getString("calibreWeb", null) ?: return null
        val username = preferences.getString("calibreWebUsername", null).orEmpty()
        val password = preferences.getString("calibreWebPassword", null)?.let { stored ->
            runCatching {
                val (iv, encrypted) = stored.split(':', limit = 2)
                val decoder = Base64.getDecoder()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                val key = checkNotNull(existingKey())
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, decoder.decode(iv)))
                cipher.updateAAD("$url\n$username".toByteArray())
                cipher.doFinal(decoder.decode(encrypted)).toString(Charsets.UTF_8)
            }.getOrNull()
        }
        return CalibreWebServer(
            url, username, password,
            syncColumn = preferences.getString("calibreWebSyncColumn", null),
            allowHttpSignIn = preferences.getBoolean("calibreWebAllowHttpSignIn", false),
            mirrorReadStatus = preferences.getBoolean("calibreWebMirrorReadStatus", false),
        )
    }

    fun save(server: CalibreWebServer) {
        val encrypted = server.password?.let { password ->
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: generateKey())
            cipher.updateAAD("${server.url}\n${server.username}".toByteArray())
            val encoder = Base64.getEncoder()
            val iv = encoder.encodeToString(cipher.iv)
            "$iv:${encoder.encodeToString(cipher.doFinal(password.toByteArray()))}"
        }
        preferences.edit {
            putString("calibreWeb", server.url)
            putString("calibreWebUsername", server.username.takeIf(String::isNotEmpty))
            putString("calibreWebPassword", encrypted)
            putString("calibreWebSyncColumn", server.syncColumn)
            putBoolean("calibreWebAllowHttpSignIn", server.allowHttpSignIn)
            putBoolean("calibreWebMirrorReadStatus", server.mirrorReadStatus)
        }
    }

    fun remove() {
        preferences.edit {
            remove("calibreWeb")
            remove("calibreWebUsername")
            remove("calibreWebPassword")
            remove("calibreWebSyncColumn")
            remove("calibreWebAllowHttpSignIn")
            remove("calibreWebMirrorReadStatus")
        }
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "calibreWebCredentials"
    }
}
