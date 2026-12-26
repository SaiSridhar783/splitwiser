package com.splitwiseclone.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours offered when editing yourself or a friend. */
val AvatarPalette = listOf(
    "#1CC29F", "#0F766E", "#FF652F", "#2563EB", "#7C3AED", "#DB2777", "#D97706", "#475569",
)

private val DarkInitials = Color(0xFF10201C)
private val UnknownPerson = Color(0xFF6B7774)

/** The person's own colour, also used for their part of a [SplitBar]. */
fun personColor(hex: String?): Color {
    if (hex.isNullOrBlank()) return UnknownPerson
    return runCatching { Color(AndroidColor.parseColor(hex.trim())) }.getOrDefault(UnknownPerson)
}

/** Initials on the person's colour. Silent to screen readers: the name is always written next to it. */
@Composable
fun AvatarCircle(
    name: String,
    colorHex: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val background = remember(colorHex) { personColor(colorHex) }
    val initials = remember(name) { computeInitials(name) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            // Whichever of the two reads better on this colour.
            color = if (background.luminance() > 0.24f) DarkInitials else Color.White,
            fontSize = (size.value * 0.36f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun computeInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> "${parts.first().first()}${parts.last().first()}".uppercase()
    }
}
