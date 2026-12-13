package app.matthieu.beszelservermonitor.data.local

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The password of [email] on [hubUrl], sealed by [BiometricVault]. */
data class SavedCredential(val hubUrl: String, val email: String, val sealed: String)

/**
 * Seals the account password with an AES-GCM key of the Android Keystore that can only be used
 * right after a strong biometric check (fingerprint or face of class 3), for one operation at a
 * time. Enrolling a new fingerprint, or removing the screen lock, destroys the key for good: the
 * user then types the password again.
 *
 * Android 10 and later only: before that, the biometric library may fall back to its own
 * AppCompat dialog, which this app's (non-AppCompat) theme cannot host.
 */
class BiometricVault(private val context: Context) {

    /** True when the device can seal a password: Android 10+, with a strong biometric enrolled. */
    fun isAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching {
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    /**
     * A cipher ready to seal a new password once the biometric prompt unlocks it. Each call makes
     * a new key, so a previously sealed password can no longer be opened.
     */
    fun sealCipher(): Cipher {
        deleteKey()
        return Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, createKey()) }
    }

    /**
     * A cipher ready to open [sealed] once the biometric prompt unlocks it, or null when the key
     * is gone (new fingerprint enrolled, screen lock removed, data cleared).
     */
    fun openCipher(sealed: String): Cipher? = try {
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey
        key?.let {
            val bytes = Base64.decode(sealed, Base64.NO_WRAP)
            Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, it, GCMParameterSpec(TAG_BITS, bytes, 0, IV_SIZE)) }
        }
    } catch (_: KeyPermanentlyInvalidatedException) {
        deleteKey()
        null
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Seals [password] with a cipher from [sealCipher] that the biometric prompt has unlocked. */
    fun seal(cipher: Cipher, password: String): String =
        Base64.encodeToString(cipher.iv + cipher.doFinal(password.toByteArray()), Base64.NO_WRAP)

    /** Opens [sealed] with a cipher from [openCipher] that the biometric prompt has unlocked. */
    fun open(cipher: Cipher, sealed: String): String {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        return String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE))
    }

    fun deleteKey() {
        runCatching { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun createKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply {
                // Before Android 11 the default (validity -1) already means "a biometric, every use".
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "beszel_biometric"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}
