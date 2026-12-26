package com.splitwiseclone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.splitwiseclone.ui.theme.SplitwiseTheme
import com.splitwiseclone.ui.theme.tabular

data class ColumnDatum(
    val label: String,
    val value: Long,
    /** Read out by screen readers, e.g. "December 2026, $420.00". */
    val description: String,
)

/**
 * One column per period. The chosen column is ink and the rest recede; the caller shows the chosen
 * value in words, so tapping a column is how you read any of them.
 */
@Composable
fun ColumnChart(
    data: List<ColumnDatum>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val max = data.maxOfOrNull { it.value }?.coerceAtLeast(1L) ?: 1L
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(140.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            data.forEachIndexed { index, datum ->
                val isSelected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .selectable(isSelected, role = Role.Button) { onSelect(index) }
                        .clearAndSetSemantics {
                            contentDescription = datum.description
                            selected = isSelected
                        }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier
                            .widthIn(max = 24.dp)
                            .fillMaxWidth()
                            .fillMaxHeight((datum.value.toFloat() / max).coerceIn(0.012f, 1f))
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    SplitwiseTheme.colors.chartSecondary.copy(alpha = 0.45f)
                                },
                            ),
                    )
                }
            }
        }
        HorizontalDivider(color = SplitwiseTheme.colors.hairline)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics {}) {
            data.forEachIndexed { index, datum ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = datum.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (index == selectedIndex) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** Two values for one person on a shared scale, each labelled with its number. */
@Composable
fun PairedBars(
    title: String,
    firstValue: Long,
    secondValue: Long,
    max: Long,
    formatValue: (Long) -> String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        LabelledBar(firstValue, max, MaterialTheme.colorScheme.primary, formatValue)
        LabelledBar(secondValue, max, SplitwiseTheme.colors.chartSecondary, formatValue)
    }
}

@Composable
private fun LabelledBar(value: Long, max: Long, color: Color, formatValue: (Long) -> String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            // A small amount still shows a sliver; zero shows nothing.
            val shortest = if (value > 0L) 0.01f else 0f
            Box(
                Modifier
                    .fillMaxWidth((value.toFloat() / max.coerceAtLeast(1L)).coerceIn(shortest, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(color),
            )
        }
        Text(
            text = formatValue(value),
            style = MaterialTheme.typography.labelSmall.tabular,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
fun LegendItem(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
