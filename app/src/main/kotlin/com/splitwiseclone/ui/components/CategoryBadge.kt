package com.splitwiseclone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.ExpenseCategory

fun categoryLabel(category: ExpenseCategory): String = when (category) {
    ExpenseCategory.GENERAL -> "General"
    ExpenseCategory.GROCERIES -> "Groceries"
    ExpenseCategory.DINING -> "Dining"
    ExpenseCategory.RENT -> "Rent"
    ExpenseCategory.UTILITIES -> "Utilities"
    ExpenseCategory.INTERNET -> "Internet"
    ExpenseCategory.TRANSPORTATION -> "Transport"
    ExpenseCategory.FUEL -> "Fuel"
    ExpenseCategory.FLIGHT -> "Flight"
    ExpenseCategory.HOTEL -> "Hotel"
    ExpenseCategory.ENTERTAINMENT -> "Fun"
    ExpenseCategory.MOVIES -> "Movies"
    ExpenseCategory.SHOPPING -> "Shopping"
    ExpenseCategory.HEALTHCARE -> "Health"
    ExpenseCategory.INSURANCE -> "Insurance"
    ExpenseCategory.GIFTS -> "Gifts"
    ExpenseCategory.SUBSCRIPTIONS -> "Subscriptions"
    ExpenseCategory.EDUCATION -> "Education"
}

fun categoryIcon(category: ExpenseCategory): ImageVector = when (category) {
    ExpenseCategory.GENERAL -> Icons.Default.ReceiptLong
    ExpenseCategory.GROCERIES -> Icons.Default.ShoppingCart
    ExpenseCategory.DINING -> Icons.Default.Restaurant
    ExpenseCategory.RENT -> Icons.Default.Home
    ExpenseCategory.UTILITIES -> Icons.Default.Bolt
    ExpenseCategory.INTERNET -> Icons.Default.Wifi
    ExpenseCategory.TRANSPORTATION -> Icons.Default.DirectionsCar
    ExpenseCategory.FUEL -> Icons.Default.LocalGasStation
    ExpenseCategory.FLIGHT -> Icons.Default.Flight
    ExpenseCategory.HOTEL -> Icons.Default.Hotel
    ExpenseCategory.ENTERTAINMENT -> Icons.Default.Celebration
    ExpenseCategory.MOVIES -> Icons.Default.Movie
    ExpenseCategory.SHOPPING -> Icons.Default.ShoppingBag
    ExpenseCategory.HEALTHCARE -> Icons.Default.LocalHospital
    ExpenseCategory.INSURANCE -> Icons.Default.Shield
    ExpenseCategory.GIFTS -> Icons.Default.CardGiftcard
    ExpenseCategory.SUBSCRIPTIONS -> Icons.Default.Subscriptions
    ExpenseCategory.EDUCATION -> Icons.Default.School
}

fun categoryTint(category: ExpenseCategory): Color = when (category) {
    ExpenseCategory.GENERAL -> Color(0xFF546E7A)
    ExpenseCategory.GROCERIES -> Color(0xFF2E7D32)
    ExpenseCategory.DINING -> Color(0xFFE65100)
    ExpenseCategory.RENT -> Color(0xFF00695C)
    ExpenseCategory.UTILITIES -> Color(0xFFF59E0B)
    ExpenseCategory.INTERNET -> Color(0xFF0284C7)
    ExpenseCategory.TRANSPORTATION -> Color(0xFF3949AB)
    ExpenseCategory.FUEL -> Color(0xFF6D4C41)
    ExpenseCategory.FLIGHT -> Color(0xFF1D4ED8)
    ExpenseCategory.HOTEL -> Color(0xFF7C3AED)
    ExpenseCategory.ENTERTAINMENT -> Color(0xFFDB2777)
    ExpenseCategory.MOVIES -> Color(0xFF9333EA)
    ExpenseCategory.SHOPPING -> Color(0xFFEC4899)
    ExpenseCategory.HEALTHCARE -> Color(0xFFDC2626)
    ExpenseCategory.INSURANCE -> Color(0xFF0F766E)
    ExpenseCategory.GIFTS -> Color(0xFFD97706)
    ExpenseCategory.SUBSCRIPTIONS -> Color(0xFF4F46E5)
    ExpenseCategory.EDUCATION -> Color(0xFF0891B2)
}

/**
 * Icon-only rounded square badge (default) or icon + label pill for an [ExpenseCategory].
 */
@Composable
fun CategoryBadge(
    category: ExpenseCategory,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    showLabel: Boolean = false,
) {
    val tint = categoryTint(category)
    val label = categoryLabel(category)

    if (showLabel) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .background(tint.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = categoryIcon(category),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                maxLines = 1,
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = categoryIcon(category),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(size * 0.54f),
            )
        }
    }
}
