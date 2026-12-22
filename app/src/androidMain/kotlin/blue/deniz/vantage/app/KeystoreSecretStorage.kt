package blue.deniz.vantage.app

import android.content.Context
import android.util.Base64
import blue.deniz.vantage.storage.SecretStorage
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.io.IOException
import java.security.GeneralSecurityException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SECRETS_FILE = "vantage-secrets"
private const val KEYSET_FILE = "vantage-secrets-keyset"
private const val KEYSET_NAME = "keyset"
private const val MASTER_KEY_URI = "android-keystore://vantage_secrets"

class KeystoreSecretStorage(private val context: Context) : SecretStorage {
    private val secrets by lazy { context.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE) }
    private val cipher by lazy {
        try {
            openCipher()
        } catch (_: GeneralSecurityException) {
            openCipherAfterForgetting()
        } catch (_: IOException) {
            openCipherAfterForgetting()
        }
    }

    override suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        val sealed = secrets.getString(key, null) ?: return@withContext null
        try {
            cipher.decrypt(Base64.decode(sealed, Base64.NO_WRAP), key.encodeToByteArray()).decodeToString()
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    override suspend fun write(key: String, value: String?): Unit = withContext(Dispatchers.IO) {
        val editor = secrets.edit()
        if (value == null) {
            editor.remove(key)
        } else {
            editor.putString(key, Base64.encodeToString(cipher.encrypt(value.encodeToByteArray(), key.encodeToByteArray()), Base64.NO_WRAP))
        }
        editor.commit()
    }

    private fun openCipher(): Aead {
        AeadConfig.register()
        return AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_FILE)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private fun openCipherAfterForgetting(): Aead {
        secrets.edit().clear().commit()
        context.getSharedPreferences(KEYSET_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        return openCipher()
    }
}
