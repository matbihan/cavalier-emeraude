package fr.matthieu_lebihan.echecs.online

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Conservation du jeton de session entre deux lancements. */
interface TokenStore {
    fun load(): String?
    fun save(token: String)
    fun delete()
}

/** Jeton gardé en mémoire seulement : tests, et repli si le magasin de clés est indisponible. */
class MemoryTokenStore(private var token: String? = null) : TokenStore {
    override fun load(): String? = token
    override fun save(token: String) {
        this.token = token
    }

    override fun delete() {
        token = null
    }
}

/**
 * Jeton chiffré en AES-GCM avec une clé du magasin de clés Android (`AndroidKeyStore`), qui ne quitte jamais
 * l'appareil. Le texte chiffré est rangé dans les préférences `account` (fichier `account.xml`), que
 * l'application exclut des sauvegardes : restauré sur un autre appareil, il serait de toute façon illisible.
 */
class KeystoreTokenStore(context: Context) : TokenStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun load(): String? {
        val stored = prefs.getString(KEY_TOKEN, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: Exception) {
            // Clé perdue (restauration, réinitialisation du magasin) : la session est à rouvrir.
            delete()
            null
        }
    }

    override fun save(token: String) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val bytes = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            prefs.edit().putString(KEY_TOKEN, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
        } catch (e: Exception) {
            // Jamais de jeton en clair sur le disque : la session ne durera que le temps du processus.
            delete()
        }
    }

    override fun delete() {
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        const val PREFERENCES = "account"
        private const val KEY_TOKEN = "session.token"
        private const val KEY_ALIAS = "fr.matthieu_lebihan.echecs.session"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }
}
