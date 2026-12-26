package com.splitwiseclone.ui.share

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.splitwiseclone.AppContainer
import com.splitwiseclone.BuildConfig
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.User
import com.splitwiseclone.cloud.GroupSync
import com.splitwiseclone.cloud.SyncStatus
import com.splitwiseclone.cloud.needsName
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.RowChevron
import com.splitwiseclone.ui.components.SecondaryButton
import kotlinx.coroutines.launch

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Signing in needs a screen to appear on. [onResult] gets how many groups came back, or an error to show. */
@Composable
fun rememberSignIn(sync: GroupSync, onResult: (restored: Int?, error: String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current.findActivity()
    val report by rememberUpdatedState(onResult)
    return {
        if (activity != null) {
            scope.launch {
                sync.signIn(activity).fold(
                    onSuccess = { restored -> report(restored, null) },
                    onFailure = { report(null, it.message ?: "Could not sign in.") },
                )
            }
        }
    }
}

internal fun formatCode(code: String): String = code.chunked(6).joinToString("-")

/**
 * The link opens the group's join page: here if the app is installed, otherwise on the website. The code
 * comes after a #, which browsers keep to themselves, so it stays out of server logs and link previews.
 */
internal fun inviteMessage(groupName: String, code: String): String =
    "Join \"$groupName\" on Splitwiser so we can all add expenses:\n" +
        "https://${BuildConfig.FIREBASE_PROJECT}.firebaseapp.com/join#${formatCode(code)}"

/** Says whether a group is online, and opens the way to get others into it. */
@Composable
fun SharingCard(container: AppContainer, group: Group, currentUser: User?, onDataChanged: () -> Unit) {
    val sync = container.sync
    if (!sync.available) return
    val info = sync.groups.collectAsStateWithLifecycle().value[group.id]
    val status = sync.status.collectAsStateWithLifecycle().value[group.id]
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    ListCard {
        ListRow(
            title = when {
                info == null -> "Invite others"
                info.joinedCount == 1 -> "Shared, nobody has joined yet"
                else -> "Shared, on ${info.joinedCount} phones"
            },
            subtitle = when {
                info == null -> "Everyone adds expenses from their own phone"
                status == SyncStatus.SAVING -> "Saving online"
                status == SyncStatus.SIGNED_OUT -> "Not syncing. Sign in with Google in Account."
                status == SyncStatus.OFFLINE -> "No connection. Your changes are sent once you are back online."
                else -> "Saved online"
            },
            subtitleMaxLines = 2,
            onClick = { open = true },
            leading = {
                IconTile(
                    when {
                        info == null -> Icons.Default.GroupAdd
                        status == SyncStatus.SAVING -> Icons.Default.CloudSync
                        status == SyncStatus.OFFLINE || status == SyncStatus.SIGNED_OUT -> Icons.Default.CloudOff
                        else -> Icons.Default.CloudDone
                    },
                )
            },
            trailing = { RowChevron() },
        )
    }

    if (open) {
        if (info == null) {
            StartSharingDialog(container, group, currentUser, onDataChanged, onDismiss = { open = false })
        } else {
            InviteDialog(
                container = container,
                group = group,
                code = info.code,
                onStop = {
                    open = false
                    scope.launch { sync.stopSharing(group.id) }
                },
                onDismiss = { open = false },
            )
        }
    }
}

@Composable
private fun StartSharingDialog(
    container: AppContainer,
    group: Group,
    currentUser: User?,
    onDataChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val user by container.sync.user.collectAsStateWithLifecycle()
    // Google normally supplies the name.
    val askName = user != null && user?.name.isNullOrBlank() && currentUser.needsName()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val share = {
        busy = true
        error = null
        scope.launch {
            // The dialog turns into the invitation by itself once the group is shared.
            container.sync.share(group.id, name.trim().ifEmpty { null }).fold(
                onSuccess = { onDataChanged() },
                onFailure = { error = it.message ?: "Could not share the group. Try again." },
            )
            busy = false
        }
        Unit
    }
    val signIn = rememberSignIn(container.sync) { restored, message ->
        busy = false
        error = message
        if (restored != null) share()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share \"${group.name}\"?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "This group is saved online, and everyone you invite can see and change it. " +
                        "Your other groups stay on this phone.",
                )
                if (askName) {
                    AppTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "Your name, for the others",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                error?.let { ErrorBanner(it) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && (!askName || name.isNotBlank()),
                onClick = {
                    if (user != null) {
                        share()
                    } else {
                        busy = true
                        error = null
                        signIn()
                    }
                },
            ) {
                Text(
                    when {
                        busy -> "One moment"
                        user == null -> "Continue with Google"
                        else -> "Share group"
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun InviteDialog(
    container: AppContainer,
    group: Group,
    code: String,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val message = inviteMessage(group.name, code)
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite to \"${group.name}\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = formatCode(code),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text("Anyone with this link or code can see and change the group, so only send it to people in it.")
                PrimaryButton(
                    text = "Send invitation",
                    icon = Icons.AutoMirrored.Filled.Send,
                    onClick = { container.exportShareHelper.shareText(message, title = "Send invitation") },
                    modifier = Modifier.fillMaxWidth(),
                )
                SecondaryButton(
                    text = if (copied) "Copied" else "Copy invitation",
                    icon = Icons.Default.ContentCopy,
                    onClick = {
                        clipboard.setText(AnnotatedString(message))
                        copied = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                SecondaryButton(
                    text = "Send the app",
                    icon = Icons.Default.Android,
                    onClick = { scope.launch { container.exportShareHelper.shareApp() } },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = onStop) { Text("Stop syncing on this phone", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
