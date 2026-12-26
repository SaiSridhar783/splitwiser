package com.splitwiseclone.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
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
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
    ExpenseCategory.GENERAL -> Icons.AutoMirrored.Filled.ReceiptLong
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

/** The same colours as on the website. */
fun categoryColor(category: ExpenseCategory): Color = when (category) {
    ExpenseCategory.GENERAL -> Color(0xFF64748B)
    ExpenseCategory.GROCERIES -> Color(0xFF16A34A)
    ExpenseCategory.DINING -> Color(0xFFEA580C)
    ExpenseCategory.RENT -> Color(0xFF4F46E5)
    ExpenseCategory.UTILITIES -> Color(0xFFCA8A04)
    ExpenseCategory.INTERNET -> Color(0xFF0284C7)
    ExpenseCategory.TRANSPORTATION -> Color(0xFF2563EB)
    ExpenseCategory.FUEL -> Color(0xFFDC2626)
    ExpenseCategory.FLIGHT -> Color(0xFF0891B2)
    ExpenseCategory.HOTEL -> Color(0xFF7C3AED)
    ExpenseCategory.ENTERTAINMENT -> Color(0xFFDB2777)
    ExpenseCategory.MOVIES -> Color(0xFF9333EA)
    ExpenseCategory.SHOPPING -> Color(0xFFE11D48)
    ExpenseCategory.HEALTHCARE -> Color(0xFFDC2626)
    ExpenseCategory.INSURANCE -> Color(0xFF0F766E)
    ExpenseCategory.GIFTS -> Color(0xFFC026D3)
    ExpenseCategory.SUBSCRIPTIONS -> Color(0xFF4F46E5)
    ExpenseCategory.EDUCATION -> Color(0xFF0369A1)
}

/** The category's icon on a tile in its colour. */
@Composable
fun CategoryBadge(
    category: ExpenseCategory,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    TintedTile(categoryIcon(category), categoryColor(category), modifier, size)
}
