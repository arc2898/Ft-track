package com.arc2898.selftrack.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arc2898.selftrack.ui.theme.SelfTrackColors
import kotlin.math.roundToInt

@Composable
fun TelemetryCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = if (onClick != null) {
        modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    } else {
        modifier
    }

    Surface(
        modifier = cardModifier,
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.72f)),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun LivePulseBadge(
    isMonitoring: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "live_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    val badgeColor by animateColorAsState(
        targetValue = if (isMonitoring) SelfTrackColors.ChargeGreen else MaterialTheme.colorScheme.outline,
        label = "badge_color"
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = badgeColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = if (isMonitoring) alpha else 0.7f))
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isMonitoring) "LIVE • 1s" else "PAUSED",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
    }
}

@Composable
fun <T> SegmentedPillRow(
    options: List<T>,
    selected: T,
    labelProvider: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable { onSelect(option) },
                    shape = RoundedCornerShape(11.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelProvider(option),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

data class ChartSeries(
    val label: String,
    val color: Color,
    val values: List<Float>
)

@Composable
fun MultiSeriesLineChart(
    seriesList: List<ChartSeries>,
    yFormatter: (Float) -> String,
    startLabel: String,
    endLabel: String,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 156.dp,
    forcedMinY: Float? = null,
    forcedMaxY: Float? = null
) {
    val allValues = remember(seriesList) { seriesList.flatMap { it.values } }
    val rawMin = forcedMinY ?: (allValues.minOrNull() ?: 0f)
    val rawMax = forcedMaxY ?: (allValues.maxOrNull() ?: 1f)
    val minY = rawMin
    val maxY = if (rawMax <= rawMin) rawMin + 1f else rawMax
    val midY = (minY + maxY) / 2f

    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val maxCount = seriesList.maxOfOrNull { it.values.size } ?: 0
    val safeSelectedIdx = selectedIndex?.takeIf { it in 0 until maxCount }

    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                seriesList.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(s.color)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        val latestVal = safeSelectedIdx?.let { idx -> s.values.getOrNull(idx) }
                            ?: s.values.lastOrNull()
                        Text(
                            text = if (latestVal != null) "${s.label}: ${yFormatter(latestVal)}" else s.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            if (safeSelectedIdx != null) {
                Text(
                    text = "Tap to clear",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { selectedIndex = null }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .width(54.dp)
                    .height(chartHeight),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = yFormatter(maxY),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1
                )
                Text(
                    text = yFormatter(midY),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1
                )
                Text(
                    text = yFormatter(minY),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(chartHeight)
            ) {
                if (maxCount < 2) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Collecting live 1s data...",
                            style = MaterialTheme.typography.bodySmall,
                            color = labelColor
                        )
                    }
                } else {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(maxCount) {
                                detectTapGestures { offset ->
                                    val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val idx = (ratio * (maxCount - 1)).roundToInt().coerceIn(0, maxCount - 1)
                                    selectedIndex = if (selectedIndex == idx) null else idx
                                }
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        val padV = 6.dp.toPx()
                        val usableH = (h - padV * 2f).coerceAtLeast(1f)

                        // Horizontal grid lines
                        for (i in 0..2) {
                            val y = padV + (usableH * i / 2f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        seriesList.forEach { series ->
                            val vals = series.values
                            if (vals.size >= 2) {
                                val linePath = Path()
                                val fillPath = Path()
                                val count = vals.size

                                vals.forEachIndexed { i, v ->
                                    val x = (i.toFloat() / (count - 1).coerceAtLeast(1)) * w
                                    val norm = ((v - minY) / (maxY - minY)).coerceIn(0f, 1f)
                                    val y = padV + usableH * (1f - norm)
                                    if (i == 0) {
                                        linePath.moveTo(x, y)
                                        fillPath.moveTo(x, padV + usableH)
                                        fillPath.lineTo(x, y)
                                    } else {
                                        linePath.lineTo(x, y)
                                        fillPath.lineTo(x, y)
                                    }
                                    if (i == count - 1) {
                                        fillPath.lineTo(x, padV + usableH)
                                        fillPath.close()
                                    }
                                }

                                drawPath(
                                    path = fillPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            series.color.copy(alpha = 0.28f),
                                            series.color.copy(alpha = 0.02f)
                                        ),
                                        startY = padV,
                                        endY = padV + usableH
                                    )
                                )
                                drawPath(
                                    path = linePath,
                                    color = series.color,
                                    style = Stroke(
                                        width = 2.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )

                                // Selected or latest point dot
                                val dotIdx = safeSelectedIdx?.coerceAtMost(count - 1) ?: (count - 1)
                                val dotX = (dotIdx.toFloat() / (count - 1).coerceAtLeast(1)) * w
                                val dotNorm = ((vals[dotIdx] - minY) / (maxY - minY)).coerceIn(0f, 1f)
                                val dotY = padV + usableH * (1f - dotNorm)
                                drawCircle(
                                    color = series.color,
                                    radius = 4.dp.toPx(),
                                    center = Offset(dotX, dotY)
                                )
                            }
                        }

                        if (safeSelectedIdx != null) {
                            val lineX = (safeSelectedIdx.toFloat() / (maxCount - 1).coerceAtLeast(1)) * w
                            drawLine(
                                color = labelColor.copy(alpha = 0.6f),
                                start = Offset(lineX, padV),
                                end = Offset(lineX, padV + usableH),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 54.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = startLabel, style = MaterialTheme.typography.labelSmall, color = labelColor)
            Text(text = endLabel, style = MaterialTheme.typography.labelSmall, color = labelColor)
        }
    }
}

@Composable
fun HealthScoreRing(
    score: Int,
    label: String,
    ringColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 92.dp
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 9.dp.toPx()
            val inset = strokeW / 2f
            val arcSize = Size(this.size.width - strokeW, this.size.height - strokeW)
            drawArc(
                color = trackColor,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = 135f,
                sweepAngle = 270f * (score.coerceIn(0, 100) / 100f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$score",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun UsageShareBar(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    val safeFrac = fraction.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(if (safeFrac > 0f) maxOf(safeFrac, 0.02f) else 0f)
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(color)
        )
    }
}

@Composable
fun StorageDonutChart(
    usedBytes: Long,
    freeBytes: Long,
    systemBytes: Long = 0L,
    modifier: Modifier = Modifier,
    size: Dp = 100.dp
) {
    val total = (usedBytes + freeBytes).coerceAtLeast(1L).toFloat()
    val usedAngle = (usedBytes / total) * 360f
    val freeAngle = (freeBytes / total) * 360f

    val goodColor = com.arc2898.selftrack.ui.theme.LocalSignalColors.current.goodSignal
    val badColor = com.arc2898.selftrack.ui.theme.LocalSignalColors.current.badSignal

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 12.dp.toPx()
            val inset = strokeW / 2f
            val arcSize = Size(this.size.width - strokeW, this.size.height - strokeW)

            // Used space arc (bad signal color) - rendered clockwise from top to cover the RIGHT side
            drawArc(
                color = badColor,
                startAngle = -90f,
                sweepAngle = usedAngle,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Free space arc (good signal color) - rendered on the LEFT side
            drawArc(
                color = goodColor,
                startAngle = -90f + usedAngle,
                sweepAngle = freeAngle,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }

        val pct = ((usedBytes.toDouble() / total.toDouble()) * 100).toInt().coerceIn(0, 100)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Used",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
