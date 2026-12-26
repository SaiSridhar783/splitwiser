package com.splitwiseclone.ui.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.ui.components.AddPersonField
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.ChipFlow
import com.splitwiseclone.ui.components.ChipRow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.CurrencyChips
import com.splitwiseclone.ui.components.currencyCodes

fun groupTypeLabel(type: GroupType): String = when (type) {
    GroupType.TRIP -> "Trip"
    GroupType.HOME -> "Home"
    GroupType.COUPLE -> "Couple"
    GroupType.OTHER -> "Other"
}

fun groupTypeIcon(type: GroupType): ImageVector = when (type) {
    GroupType.TRIP -> Icons.Default.Flight
    GroupType.HOME -> Icons.Default.Home
    GroupType.COUPLE -> Icons.Default.Favorite
    GroupType.OTHER -> Icons.Default.Category
}

fun splitModeLabel(mode: SplitMode): String = when (mode) {
    SplitMode.EQUAL -> "Equally"
    SplitMode.EXACT -> "Exact amounts"
    SplitMode.PERCENT -> "Percentages"
    SplitMode.SHARES -> "Shares"
    SplitMode.ADJUSTMENT -> "Adjustments"
    SplitMode.ITEMIZED -> "By item"
}

@Composable
fun CreateEditGroupDialog(
    existingGroup: Group? = null,
    availableFriends: List<FriendSummary> = emptyList(),
    currencies: List<CurrencyInfo> = emptyList(),
    defaultCurrency: String = "INR",
    isBusy: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        groupType: GroupType,
        memberIds: List<String>,
        newPeople: List<String>,
        simplifyDebts: Boolean,
        defaultSplitMode: SplitMode,
        defaultCurrency: String,
    ) -> Unit,
) {
    val isEditing = existingGroup != null
    var name by remember { mutableStateOf(existingGroup?.name.orEmpty()) }
    var groupType by remember { mutableStateOf(existingGroup?.groupType ?: GroupType.TRIP) }
    var currency by remember { mutableStateOf(existingGroup?.defaultCurrency ?: defaultCurrency) }
    var splitMode by remember { mutableStateOf(existingGroup?.defaultSplitMode ?: SplitMode.EQUAL) }
    var simplifyDebts by remember { mutableStateOf(existingGroup?.simplifyDebts ?: true) }
    val selectedMembers = remember { mutableStateListOf<String>() }
    val newPeople = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "Edit group" else "New group") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Name",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                ChipRow {
                    GroupType.entries.forEach { type ->
                        ChoiceChip(
                            label = groupTypeLabel(type),
                            icon = groupTypeIcon(type),
                            selected = groupType == type,
                            onClick = { groupType = type },
                        )
                    }
                }

                if (!isEditing) {
                    DialogLabel("Who is in it, besides you?")
                    Column {
                        availableFriends.forEach { summary ->
                            val friend = summary.user
                            val checked = friend.id in selectedMembers
                            val toggle = {
                                if (checked) selectedMembers.remove(friend.id) else selectedMembers.add(friend.id)
                                Unit
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Checkbox, onClick = toggle)
                                    .heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AvatarCircle(friend.name, friend.avatarColor, size = 32.dp)
                                Text(
                                    text = friend.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Checkbox(checked = checked, onCheckedChange = { toggle() })
                            }
                        }
                        newPeople.forEach { person ->
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AvatarCircle(person, null, size = 32.dp)
                                Text(
                                    text = person,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { newPeople.remove(person) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Leave out $person")
                                }
                            }
                        }
                    }
                    AddPersonField(
                        onAdd = { person ->
                            val friend = availableFriends.firstOrNull { it.user.name.equals(person, ignoreCase = true) }
                            when {
                                friend != null -> if (friend.user.id !in selectedMembers) selectedMembers.add(friend.user.id)
                                newPeople.none { it.equals(person, ignoreCase = true) } -> newPeople.add(person)
                            }
                        },
                    )
                }

                DialogLabel("Currency")
                CurrencyChips(
                    codes = remember(currencies) { currencyCodes(currencies, currency) },
                    selected = currency,
                    onSelect = { currency = it },
                )

                DialogLabel("Usually split")
                ChipFlow {
                    // Items differ on every receipt, so "By item" is not offered as a default.
                    (SplitMode.entries - SplitMode.ITEMIZED).forEach { mode ->
                        ChoiceChip(
                            label = splitModeLabel(mode),
                            selected = splitMode == mode,
                            onClick = { splitMode = mode },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Simplify debts", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Combines payments when that means fewer of them",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = simplifyDebts, onCheckedChange = { simplifyDebts = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy && name.isNotBlank(),
                onClick = {
                    onSave(
                        name.trim(),
                        groupType,
                        selectedMembers.toList(),
                        newPeople.toList(),
                        simplifyDebts,
                        splitMode,
                        currency,
                    )
                },
            ) {
                Text(if (isEditing) "Save" else "Create group")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DialogLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}
