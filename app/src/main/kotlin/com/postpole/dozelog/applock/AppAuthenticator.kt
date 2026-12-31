package com.postpole.dozelog.applock

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.postpole.dozelog.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

/** Asks the person to prove it is them with the device's screen lock or biometrics. */
interface AppAuthenticator {
    /** False when the device has no screen lock or biometrics set up (or the hardware is unavailable). */
    fun canAuthenticate(): Boolean

    /** True only when the person authenticated. Cancel, failure and "no screen" all give false. Never throws. */
    suspend fun authenticate(): Boolean
}

/**
 * The system `BiometricPrompt` with `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`. There is no negative button: after
 * repeated biometric failures the system itself offers the device PIN, pattern or password, so nobody is locked
 * out and the app never has a PIN of its own. The prompt needs the visible activity, which attaches itself.
 */
@Singleton
class BiometricAuthenticator @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : AppAuthenticator {
    private var host: WeakReference<FragmentActivity>? = null

    fun attach(activity: FragmentActivity) {
        host = WeakReference(activity)
    }

    fun detach(activity: FragmentActivity) {
        if (host?.get() === activity) host = null
    }

    override fun canAuthenticate(): Boolean = try {
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (_: Exception) {
        false
    }

    override suspend fun authenticate(): Boolean = withContext(Dispatchers.Main.immediate) {
        val activity = host?.get() ?: return@withContext false
        try {
            suspendCancellableCoroutine { cont ->
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(activity.getString(R.string.app_lock_prompt_title, activity.getString(R.string.app_name)))
                    .setAllowedAuthenticators(AUTHENTICATORS)
                    .build()
                cont.invokeOnCancellation { prompt.cancelAuthentication() }
                prompt.authenticate(info)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    }
}
