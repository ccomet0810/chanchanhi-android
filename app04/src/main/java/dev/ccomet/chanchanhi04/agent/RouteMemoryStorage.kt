package dev.ccomet.chanchanhi04.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal object RouteMemoryStorage {
    private const val ALIAS = "chanchanhi.route-memory.v1"

    fun open(context: Context): RouteMemory {
        val prefs = context.getSharedPreferences("route-memory-v1", Context.MODE_PRIVATE)
        return RouteMemory(::installationKey, { prefs.getString("routes", null) },
            { value -> prefs.edit().putString("routes", value).apply() },
            samsungSettings = android.os.Build.MANUFACTURER.equals("samsung", ignoreCase = true))
    }

    /** A Keystore-held secret gives this installation a stable signing key without a per-node hardware call. */
    private fun installationKey(): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256).build())
            generateKey()
        }
        return Mac.getInstance("HmacSHA256").apply { init(key) }
            .doFinal("route-memory signing v1".toByteArray(Charsets.UTF_8))
    }
}
