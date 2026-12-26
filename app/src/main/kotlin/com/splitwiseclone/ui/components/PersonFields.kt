package com.splitwiseclone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.User

/** What you can edit about yourself or a friend. */
data class PersonForm(
    val name: String,
    val email: String,
    val phone: String,
    val upiId: String,
    val avatarColor: String,
) {
    companion object {
        fun from(user: User?, defaultColor: String = AvatarPalette.first()) = PersonForm(
            name = user?.name.orEmpty(),
            email = user?.email.orEmpty(),
            phone = user?.phone.orEmpty(),
            upiId = user?.upiId.orEmpty(),
            avatarColor = user?.avatarColor?.takeIf { it.isNotBlank() } ?: defaultColor,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonFields(form: PersonForm, onChange: (PersonForm) -> Unit) {
    val fill = Modifier.fillMaxWidth()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppTextField(
            value = form.name,
            onValueChange = { onChange(form.copy(name = it)) },
            label = "Name",
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = fill,
        )
        AppTextField(
            value = form.email,
            onValueChange = { onChange(form.copy(email = it)) },
            label = "Email (optional)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = fill,
        )
        AppTextField(
            value = form.phone,
            onValueChange = { onChange(form.copy(phone = it)) },
            label = "Phone (optional)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = fill,
        )
        AppTextField(
            value = form.upiId,
            onValueChange = { onChange(form.copy(upiId = it)) },
            label = "UPI ID (optional)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = fill,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // Keep a colour picked elsewhere available instead of silently replacing it.
            (listOf(form.avatarColor) + AvatarPalette).distinctBy { it.uppercase() }.sorted().forEach { hex ->
                val selected = hex.equals(form.avatarColor, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .selectable(selected, role = Role.RadioButton) { onChange(form.copy(avatarColor = hex)) }
                        .semantics { contentDescription = "Colour $hex" }
                        .border(
                            width = 2.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(personColor(hex)))
                }
            }
        }
    }
}

/** Type a name and add it. The field clears and keeps the keyboard, so several people can follow quickly. */
@Composable
fun AddPersonField(onAdd: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var name by remember { mutableStateOf("") }
    val add = {
        if (enabled && name.isNotBlank()) {
            onAdd(name.trim())
            name = ""
        }
    }
    AppTextField(
        value = name,
        onValueChange = { name = it },
        label = "Add someone by name",
        trailingIcon = {
            IconButton(onClick = add, enabled = enabled && name.isNotBlank()) {
                Icon(Icons.Default.PersonAdd, contentDescription = "Add this person")
            }
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { add() }),
        modifier = modifier.fillMaxWidth(),
    )
}
