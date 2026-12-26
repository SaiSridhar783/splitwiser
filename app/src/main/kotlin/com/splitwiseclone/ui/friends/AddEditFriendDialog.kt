package com.splitwiseclone.ui.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AvatarPalette
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.PersonFields
import com.splitwiseclone.ui.components.PersonForm

@Composable
fun AddEditFriendDialog(
    existingFriend: User? = null,
    isBusy: Boolean = false,
    errorMessage: String? = null,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        email: String,
        phone: String,
        upiId: String,
        avatarColor: String,
    ) -> Unit,
) {
    // A random starting colour keeps new friends easy to tell apart.
    var form by remember { mutableStateOf(PersonForm.from(existingFriend, AvatarPalette.random())) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existingFriend != null) "Edit friend" else "Add a friend") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                errorMessage?.let { ErrorBanner(it) }
                PersonFields(form = form, onChange = { form = it })
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy && form.name.isNotBlank(),
                onClick = { onSave(form.name.trim(), form.email, form.phone, form.upiId, form.avatarColor) },
            ) {
                Text(if (existingFriend != null) "Save" else "Add friend")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
