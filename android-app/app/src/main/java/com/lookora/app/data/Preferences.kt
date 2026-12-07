package com.lookora.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.lookoraStore by preferencesDataStore("lookora")
data class Settings(val seenIntro: Boolean, val theme: String)

@Singleton
class Preferences @Inject constructor(@ApplicationContext context: Context, private val gson: Gson) {
    private val store = context.lookoraStore
    private val encryptedSession = stringPreferencesKey("session_v1")
    private val onboarding = booleanPreferencesKey("onboarding")
    private val appearance = stringPreferencesKey("appearance")
    private val safeData = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }
    val settings = safeData.map { Settings(it[onboarding] ?: false, it[appearance] ?: "System") }
    val session = safeData.map { values ->
        values[encryptedSession]?.let { encrypted ->
            withContext(Dispatchers.IO) {
                runCatching { gson.fromJson(decrypt(encrypted), Session::class.java) }.getOrNull()
            }
        }
    }

    suspend fun saveSession(value: Session?) {
        val encrypted = value?.let { withContext(Dispatchers.IO) { encrypt(gson.toJson(it)) } }
        store.edit { values ->
            if (encrypted == null) values.remove(encryptedSession) else values[encryptedSession] = encrypted
        }
    }

    suspend fun completeIntro() { store.edit { it[onboarding] = true } }
    suspend fun theme(value: String) { store.edit { it[appearance] = value } }

    @Synchronized
    private fun key(): SecretKey {
        val alias = "lookora-session-v1"
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keystore.getKey(alias, null) as? SecretKey)?.let { return it }
        val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(params)
            generateKey()
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val content = Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$iv.$content"
    }

    private fun decrypt(value: String): String {
        val (iv, content) = value.split('.', limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        }
        return cipher.doFinal(Base64.decode(content, Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }
}
