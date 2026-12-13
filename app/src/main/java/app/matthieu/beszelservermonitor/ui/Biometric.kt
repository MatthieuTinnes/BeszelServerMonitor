package app.matthieu.beszelservermonitor.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.crypto.Cipher
import kotlin.coroutines.resume

/** Texts of the biometric prompt, resolved by the screen that shows it. */
data class PromptText(val title: String, val subtitle: String, val cancel: String)

/** Outcome of one biometric prompt. */
sealed interface BiometricResult {
    /** The user was recognised: [cipher] can now be used once. */
    data class Unlocked(val cipher: Cipher) : BiometricResult
    /** The user closed the prompt or pressed its cancel button: nothing to show. */
    data object Cancelled : BiometricResult
    /** The system refused (too many attempts, sensor busy…): [message] comes from the system. */
    data class Failed(val message: String) : BiometricResult
}

/** Shows the system biometric prompt that unlocks [cipher]. */
fun interface BiometricUnlocker {
    suspend fun unlock(cipher: Cipher, title: String, subtitle: String, cancel: String): BiometricResult
}

/**
 * The biometric prompt of the current activity, or null where there is none (previews, store
 * screenshots). Run [BiometricUnlocker.unlock] in a scope of the composition: leaving it
 * (screen change, activity recreated) closes the prompt.
 */
@Composable
fun rememberBiometricUnlocker(): BiometricUnlocker? {
    val context = LocalContext.current
    return remember(context) {
        val activity = context.findFragmentActivity() ?: return@remember null
        BiometricUnlocker { cipher, title, subtitle, cancel -> activity.prompt(cipher, title, subtitle, cancel) }
    }
}

private suspend fun FragmentActivity.prompt(cipher: Cipher, title: String, subtitle: String, cancel: String): BiometricResult =
    suspendCancellableCoroutine { cont ->
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val unlocked = result.cryptoObject?.cipher
                if (cont.isActive) cont.resume(if (unlocked != null) BiometricResult.Unlocked(unlocked) else BiometricResult.Cancelled)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                if (cont.isActive) cont.resume(if (cancelled) BiometricResult.Cancelled else BiometricResult.Failed(errString.toString()))
            }
            // onAuthenticationFailed (finger not recognised): the prompt stays open for another try.
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(cancel)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        cont.invokeOnCancellation { prompt.cancelAuthentication() }
    }

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
