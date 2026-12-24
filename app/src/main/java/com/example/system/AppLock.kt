package com.example.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal

/** Блокировка входа штатными средствами Android: отпечаток, лицо или PIN телефона. */
object AppLock {
    /** Через сколько миллисекунд в фоне приложение снова просит разблокировку. */
    const val RELOCK_AFTER_MS = 60_000L

    @Volatile var unlockedAt: Long = 0L
    @Volatile var backgroundAt: Long = 0L

    fun isDeviceSecure(context: Context): Boolean =
        (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true

    fun needsUnlock(enabled: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        if (!enabled) return false
        if (unlockedAt == 0L) return true
        return backgroundAt > unlockedAt && now - backgroundAt > RELOCK_AFTER_MS
    }

    fun markUnlocked() { unlockedAt = System.currentTimeMillis() }

    /** Android 11+: системное окно биометрии с запасным PIN. Возвращает false, если надо использовать intent. */
    fun promptModern(activity: Activity, onResult: (Boolean) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val prompt = android.hardware.biometrics.BiometricPrompt.Builder(activity)
            .setTitle("My AI")
            .setSubtitle("Подтвердите, что это вы")
            .setAllowedAuthenticators(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(
            CancellationSignal(),
            activity.mainExecutor,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) = onResult(true)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
            }
        )
        return true
    }

    /** Android 10 и ниже: системный экран ввода PIN или графического ключа. */
    @Suppress("DEPRECATION")
    fun legacyIntent(context: Context): Intent? =
        (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)
            ?.createConfirmDeviceCredentialIntent("My AI", "Подтвердите, что это вы")
}
