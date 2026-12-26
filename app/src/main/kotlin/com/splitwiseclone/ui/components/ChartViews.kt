package com.splitwiseclone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.splitwiseclone.ui.theme.SplitwiseTheme
import kotlin.math.max

data class ChartSlice(
    val label: String,
    val value: Long,
    val color: Color,
)

data class BarDatum(
    val label: String,
    val value: Long,
    val color: Color,
)

data class LineDatum(
    val label: String,
    val value: Long,
)

data class GroupedBarDatum(
    val label: String,
    val firstValue: Long,
    val secondValue: Long,
)

/**
 * Material 3 Canvas donut chart with centered total readout.
 */
@Composable
fun DonutChart(
    slices: List<ChartSlice>,
    centerLabel: String,
    centerValue: String,
    modifier: Modifier = Modifier,
    chartSize: Dp = 180.dp,
    strokeWidth: Dp = 24.dp,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val positiveSlices = slices.filter { it.value > 0L }
    val total = positiveSlices.sumOf { it.value }.toFloat()

    Box(
        modifier = modifier.size(chartSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(chartSize)) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            if (total <= 0f) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                )
            } else {
                var startAngle = -90f
                val gap = if (positiveSlices.size > 1) 2f else 0f
                positiveSlices.forEach { slice ->
                    val rawSweep = (slice.value.toFloat() / total) * 360f
                    val sweep = max(rawSweep - gap, 1f)
                    drawArc(
                        color = slice.color,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                    )
                    startAngle += rawSweep
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = centerValue,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

/**
 * Horizontal proportional bar chart for category or group comparisons.
 */
@Composable
fun HorizontalBarChart(
    bars: List<BarDatum>,
    modifier: Modifier = Modifier,
    formatValue: (Long) -> String = { it.toString() },
) {
    val maxValue = (bars.maxOfOrNull { it.value } ?: 0L).coerceAtLeast(1L)
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        bars.forEach { bar ->
            val fraction = (bar.value.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = bar.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatValue(bar.value),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp)),
                ) {
                    drawRoundRect(
                        color = trackColor,
                        size = size,
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                    if (fraction > 0f) {
                        drawRoundRect(
                            color = bar.color,
                            size = Size(width = size.width * fraction, height = size.height),
                            cornerRadius = CornerRadius(size.height / 2f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Simple smooth-stroked line chart with subtle fill and axis labels.
 */
@Composable
fun LineChart(
    points: List<LineDatum>,
    modifier: Modifier = Modifier,
    lineColor: Color = SplitwiseTheme.colors.owedColor,
    chartHeight: Dp = 180.dp,
    formatValue: (Long) -> String = { it.toString() },
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val maxVal = (points.maxOfOrNull { it.value } ?: 0L).coerceAtLeast(1L)

    Column(modifier = modifier.fillMaxWidth()) {
        if (points.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No trend data yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Peak: ${formatValue(points.maxOf { it.value })}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Latest: ${formatValue(points.last().value)}",
                style = MaterialTheme.typography.labelSmall,
                color = lineColor,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
        ) {
            val padX = 12.dp.toPx()
            val padY = 12.dp.toPx()
            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
            val usableH = (size.height - padY * 2f).coerceAtLeast(1f)

            // Horizontal guide lines
            for (i in 0..3) {
                val y = padY + usableH * (i / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(padX, y),
                    end = Offset(size.width - padX, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            val coords = points.mapIndexed { idx, datum ->
                val x = if (points.size == 1) {
                    padX + usableW / 2f
                } else {
                    padX + usableW * (idx.toFloat() / (points.size - 1).toFloat())
                }
                val ratio = (datum.value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                val y = padY + usableH * (1f - ratio)
                Offset(x, y)
            }

            if (coords.size > 1) {
                val linePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        lineTo(coords[i].x, coords[i].y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(coords.last().x, padY + usableH)
                    lineTo(coords.first().x, padY + usableH)
                    close()
                }
                drawPath(path = fillPath, color = lineColor.copy(alpha = 0.14f))
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            coords.forEach { pt ->
                drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = pt)
                drawCircle(color = Color.White, radius = 2.dp.toPx(), center = pt)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val labelsToShow = if (points.size <= 6) {
                points
            } else {
                listOf(points.first(), points[points.size / 2], points.last())
            }
            labelsToShow.forEach { datum ->
                Text(
                    text = datum.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Paired vertical bar chart (e.g. "Paid" vs "Your share" per member).
 */
@Composable
fun GroupedBarChart(
    groups: List<GroupedBarDatum>,
    firstLabel: String,
    secondLabel: String,
    modifier: Modifier = Modifier,
    firstColor: Color = SplitwiseTheme.colors.owedColor,
    secondColor: Color = SplitwiseTheme.colors.oweColor,
    chartHeight: Dp = 170.dp,
    formatValue: (Long) -> String = { it.toString() },
) {
    val maxVal = groups.maxOfOrNull { max(it.firstValue, it.secondValue) }?.coerceAtLeast(1L) ?: 1L
    val baselineColor = MaterialTheme.colorScheme.outlineVariant

    Column(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendDot(color = firstColor, label = firstLabel)
            LegendDot(color = secondColor, label = secondLabel)
        }
        Spacer(modifier = Modifier.height(10.dp))

        if (groups.isEmpty()) {
            Text(
                text = "No comparison data yet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
        ) {
            val groupWidth = size.width / groups.size.toFloat()
            val barWidth = (groupWidth * 0.28f).coerceAtMost(24.dp.toPx())
            val gap = 4.dp.toPx()
            val bottomY = size.height - 2.dp.toPx()

            drawLine(
                color = baselineColor,
                start = Offset(0f, bottomY),
                end = Offset(size.width, bottomY),
                strokeWidth = 1.dp.toPx(),
            )

            groups.forEachIndexed { idx, datum ->
                val centerX = groupWidth * idx + groupWidth / 2f
                val h1 = (datum.firstValue.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) * (bottomY - 8.dp.toPx())
                val h2 = (datum.secondValue.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) * (bottomY - 8.dp.toPx())

                if (h1 > 0f) {
                    drawRoundRect(
                        color = firstColor,
                        topLeft = Offset(centerX - barWidth - gap / 2f, bottomY - h1),
                        size = Size(barWidth, h1),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                }
                if (h2 > 0f) {
                    drawRoundRect(
                        color = secondColor,
                        topLeft = Offset(centerX + gap / 2f, bottomY - h2),
                        size = Size(barWidth, h2),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            groups.forEach { datum ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = datum.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatValue(datum.firstValue),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
