package com.splitwiseclone.platform

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.fragment.app.FragmentActivity
import com.splitwiseclone.R
import com.splitwiseclone.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.splitwisePreferences: DataStore<Preferences> by preferencesDataStore(
    name = "splitwise_ui_prefs",
)

/**
 * Manages persisted UI preferences (theme mode, biometric lock toggle, reminder schedule settings)
 * and executes BiometricPrompt authentication when app lock is enabled.
 */
class AppLockManager(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val REMINDER_INTERVAL_HOURS = intPreferencesKey("reminder_interval_hours")
    }

    /**
     * Whether the owner has unlocked the app since it was last on screen. Only kept in memory: that outlives
     * turning the phone, but never the app itself.
     */
    var isUnlocked by mutableStateOf(false)

    val themeMode: Flow<ThemeMode> = context.splitwisePreferences.data.map { prefs ->
        when (prefs[Keys.THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    val isAppLockEnabled: Flow<Boolean> = context.splitwisePreferences.data.map { prefs ->
        prefs[Keys.APP_LOCK_ENABLED] ?: false
    }

    val remindersEnabled: Flow<Boolean> = context.splitwisePreferences.data.map { prefs ->
        prefs[Keys.REMINDERS_ENABLED] ?: false
    }

    val reminderIntervalHours: Flow<Int> = context.splitwisePreferences.data.map { prefs ->
        (prefs[Keys.REMINDER_INTERVAL_HOURS] ?: DEFAULT_REMINDER_INTERVAL_HOURS).coerceAtLeast(1)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.splitwisePreferences.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.splitwisePreferences.edit { prefs ->
            // Whoever turns it on is already in. If it was on, this is no reason to let anyone in.
            if (enabled && prefs[Keys.APP_LOCK_ENABLED] != true) isUnlocked = true
            prefs[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setReminderSettings(enabled: Boolean, intervalHours: Int = DEFAULT_REMINDER_INTERVAL_HOURS) {
        context.splitwisePreferences.edit { prefs ->
            prefs[Keys.REMINDERS_ENABLED] = enabled
            prefs[Keys.REMINDER_INTERVAL_HOURS] = intervalHours.coerceAtLeast(1)
        }
    }

    /** Checks whether device supports biometric or device-credential authentication. */
    fun canAuthenticate(): Boolean {
        val manager = BiometricManager.from(context)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            val biometricOk = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            biometricOk || keyguard?.isDeviceSecure == true
        }
    }

    /** Shows the system BiometricPrompt attached to a [FragmentActivity]. */
    fun authenticate(
        activity: FragmentActivity,
        title: String = context.getString(R.string.app_lock_title),
        subtitle: String = context.getString(R.string.app_lock_subtitle),
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                onError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                // System prompt stays open for retries.
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }

        prompt.authenticate(builder.build())
    }

    companion object {
        const val DEFAULT_REMINDER_INTERVAL_HOURS = 24
    }
}
