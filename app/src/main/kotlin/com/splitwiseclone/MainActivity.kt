package com.splitwiseclone

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.splitwiseclone.cloud.SyncWorker
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.navigation.SplitwiseNavHost
import com.splitwiseclone.ui.theme.SplitwiseCloneTheme
import com.splitwiseclone.ui.theme.ThemeMode

class MainActivity : AppCompatActivity() {

    private var invitation by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        invitation = intent.dataString
    }

    override fun onStop() {
        super.onStop()
        // An edit made just before leaving may not have been sent yet.
        val sync = (application as SplitwiseApp).container.sync
        if (sync.groups.value.isNotEmpty()) SyncWorker.schedule(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as SplitwiseApp).container
        // After a rotation the link has been opened already.
        if (savedInstanceState == null) invitation = intent.dataString

        setContent {
            val themeMode by container.appLockManager.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val appLockEnabled by container.appLockManager.isAppLockEnabled
                .collectAsStateWithLifecycle(initialValue = null)

            var isUnlocked by rememberSaveable { mutableStateOf(false) }
            var lockError by rememberSaveable { mutableStateOf<String?>(null) }
            var initialCheckDone by rememberSaveable { mutableStateOf(false) }
            var autoPrompted by rememberSaveable { mutableStateOf(false) }

            // Once DataStore emits the initial app-lock setting, determine initial lock state.
            LaunchedEffect(appLockEnabled) {
                val enabled = appLockEnabled ?: return@LaunchedEffect
                if (!initialCheckDone) {
                    initialCheckDone = true
                    isUnlocked = !enabled || !container.appLockManager.canAuthenticate()
                } else if (!enabled) {
                    isUnlocked = true
                    lockError = null
                }
            }

            val triggerAuth: () -> Unit = {
                lockError = null
                if (!container.appLockManager.canAuthenticate()) {
                    isUnlocked = true
                } else {
                    container.appLockManager.authenticate(
                        activity = this@MainActivity,
                        onSuccess = {
                            isUnlocked = true
                            lockError = null
                        },
                        onError = { message ->
                            lockError = message
                        },
                    )
                }
            }

            val needsLock = initialCheckDone && appLockEnabled == true && !isUnlocked

            // Reminders are on by default, so make sure the background check is actually scheduled.
            LaunchedEffect(Unit) {
                container.engine.getSettings().onSuccess { settings ->
                    if (settings.remindersEnabled) {
                        container.reminderScheduler.scheduleRecurringCheck(settings.reminderIntervalHours)
                    }
                }
            }

            LaunchedEffect(needsLock) {
                if (needsLock && !autoPrompted) {
                    autoPrompted = true
                    triggerAuth()
                }
            }

            SplitwiseCloneTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    when {
                        !initialCheckDone -> Unit
                        needsLock -> AppLockGate(
                            errorMessage = lockError,
                            onUnlockClick = triggerAuth,
                        )
                        else -> SplitwiseNavHost(
                            container = container,
                            invitation = invitation,
                            onInvitationOpened = { invitation = null },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppLockGate(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconTile(icon = Icons.Default.Lock, size = 72.dp)
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.app_lock_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.app_lock_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(16.dp))
            ErrorBanner(message = errorMessage)
        }
        Spacer(modifier = Modifier.height(24.dp))
        PrimaryButton(text = stringResource(R.string.app_lock_button), onClick = onUnlockClick)
    }
}
