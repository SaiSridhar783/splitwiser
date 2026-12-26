package com.splitwiseclone.ui.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.CurrencyChip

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
    SplitMode.EQUAL -> "Equal"
    SplitMode.EXACT -> "Exact"
    SplitMode.PERCENT -> "Percent"
    SplitMode.SHARES -> "Shares"
    SplitMode.ADJUSTMENT -> "Adjust"
    SplitMode.ITEMIZED -> "Itemized"
}

@Composable
fun CreateEditGroupDialog(
    existingGroup: Group? = null,
    availableFriends: List<FriendSummary> = emptyList(),
    currencies: List<CurrencyInfo> = emptyList(),
    defaultCurrency: String = "USD",
    isBusy: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        groupType: GroupType,
        memberIds: List<String>,
        simplifyDebts: Boolean,
        defaultSplitMode: SplitMode,
        defaultCurrency: String,
    ) -> Unit,
) {
    val isEditing = existingGroup != null
    var name by remember(existingGroup?.id) { mutableStateOf(existingGroup?.name.orEmpty()) }
    var groupType by remember(existingGroup?.id) {
        mutableStateOf(existingGroup?.groupType ?: GroupType.TRIP)
    }
    var currency by remember(existingGroup?.id, defaultCurrency) {
        mutableStateOf(existingGroup?.defaultCurrency ?: defaultCurrency)
    }
    var splitMode by remember(existingGroup?.id) {
        mutableStateOf(existingGroup?.defaultSplitMode ?: SplitMode.EQUAL)
    }
    var simplifyDebts by remember(existingGroup?.id) {
        mutableStateOf(existingGroup?.simplifyDebts ?: true)
    }
    val selectedMembers = remember(existingGroup?.id) {
        mutableStateListOf<String>()
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    val currencyCodes = remember(currencies, currency) {
        val base = if (currencies.isNotEmpty()) currencies.map { it.code } else MoneyFormatter.commonCurrencies
        (listOf(currency) + base).distinct().take(12)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isEditing) "Edit group" else "Create a group",
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        validationError = null
                    },
                    label = { Text("Group name") },
                    placeholder = { Text("e.g., Goa Trip, Apartment 4B") },
                    singleLine = true,
                    isError = validationError != null,
                    supportingText = validationError?.let { msg -> { Text(msg) } },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Type",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GroupType.entries.forEach { type ->
                        FilterChip(
                            selected = groupType == type,
                            onClick = { groupType = type },
                            leadingIcon = {
                                Icon(
                                    imageVector = groupTypeIcon(type),
                                    contentDescription = groupTypeLabel(type),
                                )
                            },
                            label = { Text(groupTypeLabel(type), maxLines = 1) },
                        )
                    }
                }

                Text(
                    text = "Default currency",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    currencyCodes.forEach { code ->
                        CurrencyChip(
                            currencyCode = code,
                            selected = currency.equals(code, ignoreCase = true),
                            onClick = { currency = code },
                        )
                    }
                }

                Text(
                    text = "Default split mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        SplitMode.EQUAL,
                        SplitMode.EXACT,
                        SplitMode.PERCENT,
                        SplitMode.SHARES,
                        SplitMode.ADJUSTMENT,
                    ).forEach { mode ->
                        FilterChip(
                            selected = splitMode == mode,
                            onClick = { splitMode = mode },
                            label = { Text(splitModeLabel(mode), maxLines = 1) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Simplify debts",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Minimize total payments across members",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = simplifyDebts,
                        onCheckedChange = { simplifyDebts = it },
                    )
                }

                if (!isEditing) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Add friends (you are added automatically)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (availableFriends.isEmpty()) {
                        Text(
                            text = "No friends yet. You can add members later from the group screen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        availableFriends.forEach { summary ->
                            val friend = summary.user
                            val checked = friend.id in selectedMembers
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedMembers.remove(friend.id)
                                        else selectedMembers.add(friend.id)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        if (isChecked && friend.id !in selectedMembers) {
                                            selectedMembers.add(friend.id)
                                        } else if (!isChecked) {
                                            selectedMembers.remove(friend.id)
                                        }
                                    },
                                )
                                AvatarCircle(
                                    name = friend.name,
                                    colorHex = friend.avatarColor,
                                    size = 32.dp,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = friend.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                onClick = {
                    if (name.trim().isEmpty()) {
                        validationError = "Group name is required"
                        return@Button
                    }
                    onSave(
                        name.trim(),
                        groupType,
                        selectedMembers.toList(),
                        simplifyDebts,
                        splitMode,
                        currency,
                    )
                },
            ) {
                Text(if (isEditing) "Save" else "Create")
            }
        },
        dismissButton = {
            TextButton(enabled = !isBusy, onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
