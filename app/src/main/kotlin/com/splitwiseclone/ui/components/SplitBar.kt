package com.splitwiseclone.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class SplitPart(
    val id: String,
    val amount: Long,
    val color: Color,
)

/**
 * One amount divided into its parts, each person in their own colour. It is always shown with the
 * same people listed beside or below it in the same order, so it never relies on colour alone.
 */
@Composable
fun SplitBar(
    parts: List<SplitPart>,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
    emptyColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val visible = parts.filter { it.amount > 0L }
    val total = visible.sumOf { it.amount }.toFloat()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxWidth().fillMaxHeight().background(emptyColor))
        }
        visible.forEach { part ->
            key(part.id) {
                val share by animateFloatAsState(part.amount / total, label = "share")
                Box(
                    Modifier
                        .weight(share.coerceAtLeast(0.004f))
                        .fillMaxHeight()
                        .background(part.color),
                )
            }
        }
    }
}

/** Progress along a track; [fraction] past 1 simply fills it. */
@Composable
fun Meter(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clearAndSetSemantics {},
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(color),
        )
    }
}
