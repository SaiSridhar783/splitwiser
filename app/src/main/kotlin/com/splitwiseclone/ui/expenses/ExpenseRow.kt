package com.splitwiseclone.ui.expenses

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.BalanceText
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.TintedTile
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.components.shortMonth
import com.splitwiseclone.ui.settle.paymentMethodLabel
import com.splitwiseclone.ui.theme.tabular

/** "You" for the current user, otherwise their name. */
fun nameOf(userId: String, currentUserId: String?, usersById: Map<String, User>): String =
    if (userId == currentUserId) "You" else usersById[userId]?.name ?: "Someone"

fun Expense.netFor(userId: String?): Long =
    payers.filter { it.userId == userId }.sumOf { it.paidMinor } -
        shares.filter { it.userId == userId }.sumOf { it.owedMinor }

fun payerSummary(expense: Expense, currentUserId: String?, usersById: Map<String, User>): String {
    val amount = MoneyFormatter.format(expense.totalMinor, expense.currency)
    val who = when (expense.payers.size) {
        1 -> nameOf(expense.payers.first().userId, currentUserId, usersById).substringBefore(' ')
        else -> "${expense.payers.size} people"
    }
    return "$who paid $amount"
}

/** An expense in any list: what it was, who paid, and what it means for you. */
@Composable
fun ExpenseRow(
    expense: Expense,
    currentUserId: String?,
    usersById: Map<String, User>,
    onClick: () -> Unit,
    /** Puts the day in front, for a list that is already divided by month. */
    dated: Boolean = false,
    context: String? = friendlyDate(expense.date).takeUnless { dated },
    onRestore: (() -> Unit)? = null,
) {
    ListRow(
        title = expense.description,
        titleDecoration = if (expense.isDeleted) TextDecoration.LineThrough else null,
        // The amount goes first: if the line runs out of room, a group name can be cut but money cannot.
        subtitle = listOfNotNull(
            if (expense.isDeleted) "Deleted" else payerSummary(expense, currentUserId, usersById),
            context,
        ).joinToString(" · "),
        onClick = onClick,
        leading = {
            if (dated) Day(expense.date)
            CategoryBadge(category = expense.category)
        },
        trailing = {
            if (expense.isDeleted) {
                if (onRestore != null) {
                    IconButton(onClick = onRestore) {
                        Icon(Icons.Default.RestoreFromTrash, contentDescription = "Restore ${expense.description}")
                    }
                }
            } else {
                BalanceText(
                    amountMinor = expense.netFor(currentUserId),
                    currency = expense.currency,
                    labelPositive = "you lent",
                    labelNegative = "you borrowed",
                    labelZero = if (expense.shares.any { it.userId == currentUserId }) "even" else "not involved",
                    amountStyle = MaterialTheme.typography.titleSmall,
                )
            }
        },
    )
}

@Composable
private fun Day(date: String) {
    Column(Modifier.widthIn(min = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = shortMonth(date.take(7)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = date.takeLast(2).trimStart('0'),
            style = MaterialTheme.typography.titleMedium.tabular,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.width(10.dp))
}

/** A recorded payment between two people. */
@Composable
fun SettlementRow(
    settlement: Settlement,
    currentUserId: String?,
    usersById: Map<String, User>,
    dated: Boolean = false,
    context: String? = friendlyDate(settlement.date).takeUnless { dated },
    onClick: (() -> Unit)? = null,
) {
    val from = nameOf(settlement.fromUserId, currentUserId, usersById)
    val to = nameOf(settlement.toUserId, currentUserId, usersById).let { if (it == "You") "you" else it }
    ListRow(
        title = "$from paid $to",
        subtitle = listOfNotNull(context, paymentMethodLabel(settlement.paymentMethod), settlement.note)
            .filter { it.isNotBlank() }
            .joinToString(" · "),
        onClick = onClick,
        leading = {
            if (dated) Day(settlement.date)
            TintedTile(Icons.Default.Payments, Color(0xFF0E8F73))
        },
        trailing = {
            Text(
                text = MoneyFormatter.format(settlement.amountMinor, settlement.currency),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).tabular,
            )
        },
    )
}
