package dev.wifivc.app.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppScope
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** Keeps passwords, encrypted with a key that never leaves the phone's key chip. */
@Singleton
class SecretStore @Inject constructor(@ApplicationContext context: Context, @AppScope scope: CoroutineScope) {
    private val store = jsonStore(context, scope, "secrets.json", MapSerializer(String.serializer(), String.serializer()), emptyMap())

    suspend fun get(name: String): String = withContext(Dispatchers.IO) {
        store.data.first()[name]?.let(::decrypt).orEmpty()
    }

    /** An empty value deletes it. */
    suspend fun set(name: String, value: String) = withContext(Dispatchers.IO) {
        val hidden = value.takeIf { it.isNotEmpty() }?.let(::encrypt)
        store.updateData { if (hidden == null) it - name else it + (name to hidden) }
        Unit
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.encodeToByteArray()), Base64.NO_WRAP)
    }

    /** Null when the key is gone, for example after a restore on another phone. */
    private fun decrypt(text: String): String? = try {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
    } catch (_: GeneralSecurityException) {
        null
    }

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val purpose = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(ALIAS, purpose)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    companion object {
        const val ROUTER = "router"

        fun voice(serverId: String) = "voice:$serverId"

        fun admin(serverId: String) = "admin:$serverId"

        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "wifivc-secrets"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val IV_BYTES = 12
    }
}
