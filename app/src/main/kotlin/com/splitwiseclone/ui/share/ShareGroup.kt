package com.splitwiseclone.ui.share

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.splitwiseclone.AppContainer
import com.splitwiseclone.BuildConfig
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.cloud.GroupSync
import com.splitwiseclone.cloud.SyncStatus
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

/** Signing in needs a screen to appear on. [onResult] gets how many groups there are, or an error to show. */
@Composable
fun rememberSignIn(sync: GroupSync, onResult: (groups: Int?, error: String?) -> Unit): () -> Unit =
    rememberGoogle(sync::signIn, onResult)

/** Google asks for the account once more first. [onResult] gets false when the user changed their mind. */
@Composable
fun rememberDeleteAccount(sync: GroupSync, onResult: (isDeleted: Boolean?, error: String?) -> Unit): () -> Unit =
    rememberGoogle(sync::deleteAccount, onResult)

@Composable
private fun <T> rememberGoogle(ask: suspend (Activity) -> Result<T>, onResult: (T?, String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current.findActivity()
    val report by rememberUpdatedState(onResult)
    return {
        if (activity != null) {
            scope.launch {
                ask(activity).fold(
                    onSuccess = { report(it, null) },
                    onFailure = { report(null, it.message ?: "That did not work. Try again in a moment.") },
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

internal fun signedInMessage(groups: Int): String = when (groups) {
    0 -> "Signed in"
    1 -> "Signed in. You have 1 group."
    else -> "Signed in. You have $groups groups."
}

/** What to say about how far saving has got. [status] is null while nobody is signed in. */
internal fun savingState(status: SyncStatus?): Pair<String, ImageVector> = when (status) {
    null -> "Only on this phone. Sign in to save it and share it." to Icons.Default.CloudOff
    SyncStatus.OFFLINE -> "No connection. Your changes are saved online once you are back." to Icons.Default.CloudOff
    SyncStatus.SAVING -> "Saving online" to Icons.Default.CloudSync
    SyncStatus.SAVED -> "Saved online" to Icons.Default.CloudDone
}

/** Says whether a group is saved online, and opens the way to get others into it. */
@Composable
fun SharingCard(container: AppContainer, group: Group, onDataChanged: () -> Unit) {
    val sync = container.sync
    if (!sync.available) return
    val user by sync.user.collectAsStateWithLifecycle()
    val shared = sync.groups.collectAsStateWithLifecycle().value[group.id]
    val joined = shared?.joinedCount ?: 1
    val status = sync.status.collectAsStateWithLifecycle().value[group.id] ?: SyncStatus.SAVING
    val (saving, icon) = savingState(status.takeIf { user != null })
    val isMissingSomething = (shared?.unreadCount ?: 0) > 0
    var open by remember { mutableStateOf(false) }

    ListCard {
        ListRow(
            title = when (joined) {
                1 -> "Invite others"
                2 -> "Shared with 1 other person"
                else -> "Shared with ${joined - 1} others"
            },
            subtitle = if (isMissingSomething) {
                "This version cannot show everything in this group, so the balances may be off. Update the app."
            } else {
                saving
            },
            subtitleMaxLines = 3,
            onClick = { open = true },
            leading = { IconTile(if (joined == 1) Icons.Default.GroupAdd else icon) },
            trailing = { RowChevron() },
        )
    }

    if (open) {
        // Turns into the invitation by itself once signed in.
        if (user == null) {
            SignInDialog(container, group, onDataChanged, onDismiss = { open = false })
        } else {
            InviteDialog(container, group, onDismiss = { open = false })
        }
    }
}

@Composable
private fun SignInDialog(container: AppContainer, group: Group, onDataChanged: () -> Unit, onDismiss: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val signIn = rememberSignIn(container.sync) { groups, message ->
        busy = false
        error = message
        if (groups != null) onDataChanged()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite to \"${group.name}\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "Sign in so the others can see it is you. Your groups are then saved to your account, " +
                        "and only people you invite can see them.",
                )
                error?.let { ErrorBanner(it) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    error = null
                    signIn()
                },
            ) { Text(if (busy) "One moment" else "Continue with Google") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun InviteDialog(container: AppContainer, group: Group, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var invite by remember { mutableStateOf<String?>(null) }
    var cancelled by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun attempt(work: suspend () -> Result<Unit>) {
        busy = true
        error = null
        scope.launch {
            work().onFailure { error = it.message ?: "That did not work. Try again in a moment." }
            busy = false
        }
    }
    val create = {
        attempt {
            container.sync.invite(group.id).map { code ->
                invite = code
                cancelled = false
                copied = false
            }
        }
    }
    LaunchedEffect(group.id) { create() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite to \"${group.name}\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                error?.let { ErrorBanner(it) }
                invite?.let { code ->
                    val message = inviteMessage(group.name, code)
                    Text(
                        text = formatCode(code),
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text("Anyone with this link can join the group, so only send it to people who belong in it.")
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
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            attempt {
                                container.sync.cancelInvite(group.id).map {
                                    invite = null
                                    cancelled = true
                                }
                            }
                        },
                    ) { Text("Cancel this link", color = MaterialTheme.colorScheme.error) }
                }
                if (cancelled) Text("The link no longer works. Everyone who already joined is still in the group.")
                if (invite == null && (cancelled || error != null)) {
                    SecondaryButton(
                        text = if (error != null) "Try again" else "Make a new link",
                        enabled = !busy,
                        onClick = create,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (invite == null && !cancelled && error == null) Text("Making a link")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
