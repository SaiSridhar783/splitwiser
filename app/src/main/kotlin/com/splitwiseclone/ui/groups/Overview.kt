package com.splitwiseclone.ui.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.RowChevron
import com.splitwiseclone.ui.components.RowDivider
import com.splitwiseclone.ui.components.shownAmount
import com.splitwiseclone.ui.theme.BrandCoral
import com.splitwiseclone.ui.theme.BrandEmerald
import com.splitwiseclone.ui.theme.BrandMint
import com.splitwiseclone.ui.theme.tabular

/** Where you stand overall. */
@Composable
internal fun BalancePanel(balances: BalancesSummary) {
    val net = balances.netConvertedMinor
    val currency = balances.displayCurrency
    val open = balances.totalYouAreOwedMinor > 0L || balances.totalYouOweMinor > 0L
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = BrandEmerald,
        contentColor = Color.White,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(
                    text = when {
                        net > 0L -> "Overall, you are owed"
                        net < 0L -> "Overall, you owe"
                        open -> "Overall, you break even"
                        else -> "You are all settled up"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White.copy(alpha = 0.82f),
                )
                Text(
                    text = shownAmount(net, currency, approximate = balances.byCurrency.any { it.currency != currency }),
                    style = MaterialTheme.typography.displaySmall.tabular,
                    maxLines = 1,
                )
            }
            if (balances.totalYouAreOwedMinor > 0L && balances.totalYouOweMinor > 0L) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    PanelFigure("Owed to you", MoneyFormatter.format(balances.totalYouAreOwedMinor, currency), BrandMint)
                    PanelFigure("You owe", MoneyFormatter.format(balances.totalYouOweMinor, currency), BrandCoral)
                }
            }
        }
    }
}

@Composable
private fun PanelFigure(label: String, amount: String, dot: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(6.dp))
        Text("$label $amount", style = MaterialTheme.typography.labelMedium)
    }
}

/** One line in plain words; the engine turns it into a filled-in expense to check and save. */
@Composable
internal fun QuickAddField(
    text: String,
    exampleFriend: String?,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppTextField(
        value = text,
        onValueChange = onTextChange,
        placeholder = "Dinner 40 with ${exampleFriend ?: "a friend"} yesterday",
        onCanvas = true,
        trailingIcon = {
            FilledIconButton(onClick = onSubmit, enabled = text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Add this expense")
            }
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { onSubmit() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun GettingStarted(
    /** Null once signed in, or when the app was built without a server. */
    onSignIn: (() -> Unit)?,
    isSignedIn: Boolean,
    onAddFriend: () -> Unit,
    onCreateGroup: () -> Unit,
    onJoinGroup: (() -> Unit)?,
    onLoadSample: () -> Unit,
) {
    Column {
        Text(
            text = "Split your first bill",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )
        Text(
            text = "Add the people you share costs with, and Splitwiser keeps track of who owes whom." + when {
                isSignedIn -> " It is all saved to your account."
                onSignIn != null -> " Sign in to have it on all your devices."
                else -> ""
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 20.dp),
        )
        ListCard {
            if (onSignIn != null) {
                ListRow(
                    title = "Sign in with Google",
                    subtitle = "Brings your groups to this phone",
                    onClick = onSignIn,
                    leading = { IconTile(Icons.Default.AccountCircle) },
                    trailing = { RowChevron() },
                )
                RowDivider()
            }
            ListRow(
                title = "Add a friend",
                subtitle = "For one-off costs between two people",
                onClick = onAddFriend,
                leading = { IconTile(Icons.Default.PersonAdd) },
                trailing = { RowChevron() },
            )
            RowDivider()
            ListRow(
                title = "Create a group",
                subtitle = "For a trip, a flat or a regular dinner",
                onClick = onCreateGroup,
                leading = { IconTile(Icons.Default.Groups) },
                trailing = { RowChevron() },
            )
            if (onJoinGroup != null) {
                RowDivider()
                ListRow(
                    title = "Join with a code",
                    subtitle = "For a group someone shared with you",
                    onClick = onJoinGroup,
                    leading = { IconTile(Icons.Default.GroupAdd) },
                    trailing = { RowChevron() },
                )
            }
            if (!isSignedIn) {
                RowDivider()
                ListRow(
                    title = "Try it with sample data",
                    subtitle = "It goes away when you sign in",
                    onClick = onLoadSample,
                    leading = { IconTile(Icons.Default.Science) },
                    trailing = { RowChevron() },
                )
            }
        }
    }
}
