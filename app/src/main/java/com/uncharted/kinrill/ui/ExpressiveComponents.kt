package com.uncharted.kinrill.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uncharted.kinrill.domain.SolHistory
import com.uncharted.kinrill.ui.theme.LocalKinrillColors
import java.math.BigDecimal
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlin.math.roundToInt

// ---- Expressive Organic Shapes ----

internal enum class BadgeShapeKind { Clover, Cookie, Arch, Burst, Sunny }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun badgePolygonShape(kind: BadgeShapeKind): Shape = when (kind) {
    BadgeShapeKind.Clover -> MaterialShapes.Clover4Leaf.toShape()
    BadgeShapeKind.Cookie -> MaterialShapes.Cookie7Sided.toShape()
    BadgeShapeKind.Arch -> MaterialShapes.Arch.toShape()
    BadgeShapeKind.Burst -> MaterialShapes.SoftBurst.toShape()
    BadgeShapeKind.Sunny -> MaterialShapes.Sunny.toShape()
}

@Composable
internal fun ExpressiveShapeBadge(
    kind: BadgeShapeKind,
    containerColor: Color,
    contentColor: Color,
    size: Dp = 44.dp,
    content: @Composable () -> Unit,
) {
    val shape = badgePolygonShape(kind)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor,
        ) {
            content()
        }
    }
}

// ---- Grouped Expressive Card Radius Syntax ----

internal enum class GroupedPosition { Single, First, Middle, Last }

internal fun groupedCardShape(position: GroupedPosition): RoundedCornerShape = when (position) {
    GroupedPosition.Single -> RoundedCornerShape(26.dp)
    GroupedPosition.First -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
    GroupedPosition.Middle -> RoundedCornerShape(8.dp)
    GroupedPosition.Last -> RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 26.dp, bottomEnd = 26.dp)
}

@Composable
internal fun GroupedSurfaceCard(
    position: GroupedPosition,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = groupedCardShape(position)
    if (onClick != null) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            onClick = onClick,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            content = content,
        )
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            content = content,
        )
    }
}

// ---- Expressive Panel / Bento Metric / Pill Badge ----

@Composable
internal fun ExpressiveCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    cornerRadius: Dp = 28.dp,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier.padding(padding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun ExpressiveMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = valueColor,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ExpressivePill(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    modifier: Modifier = Modifier,
    leadingDotColor: Color? = null,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (leadingDotColor != null) {
                PulsingDot(color = leadingDotColor, size = 6.dp)
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PulsingDot(color: Color, size: Dp = 7.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(
        modifier = modifier
            .size(size)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color),
    )
}

// ---- M3 Expressive Wavy Progress & Morphing Loading Indicator ----

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveWavyProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    animated: Boolean = false,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "wavyProgress",
    )
    LinearWavyProgressIndicator(
        progress = { animatedProgress },
        modifier = modifier.fillMaxWidth().height(12.dp),
        color = color,
        trackColor = trackColor,
        amplitude = { p -> if (p > 0.02f) 0.75f else 0f },
        wavelength = 24.dp,
        waveSpeed = if (animated) 18.dp else 0.dp,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveIndeterminateWavyProgress(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    LinearWavyProgressIndicator(
        modifier = modifier.fillMaxWidth().height(12.dp),
        color = color,
        trackColor = trackColor,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveMorphLoader(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LoadingIndicator(
        modifier = modifier.size(size),
        color = color,
    )
}

// ---- Staggered Reveal ----

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveStaggeredItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Reserve space and expose the semantics immediately, including when an alert scrolls here.
    val progress = remember { Animatable(0f) }
    LaunchedEffect(index) {
        progress.animateTo(1f, tween(durationMillis = 240, delayMillis = (index * 36).coerceIn(0, 160)))
    }
    Box(modifier.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 14.dp.toPx()
    }) {
        content()
    }
}

// ---- Connected Expressive Toggle / Action Button Strip ----

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ConnectedActionItem(
    label: String,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val outer = 24.dp
    val inner by animateDpAsState(
        targetValue = if (selected) 24.dp else 6.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "connRadius",
    )
    val shape = when {
        count <= 1 -> CircleShape
        index == 0 -> RoundedCornerShape(topStart = outer, bottomStart = outer, topEnd = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, bottomStart = inner, topEnd = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
    val bg by animateColorAsState(
        targetValue = when {
            destructive -> colors.errorContainer
            selected -> colors.primary
            else -> colors.surfaceContainer
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "connBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            destructive -> colors.onErrorContainer
            selected -> colors.onPrimary
            else -> colors.onSurface
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "connFg",
    )
    Surface(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (enabled) bg else bg.copy(alpha = 0.45f),
        contentColor = if (enabled) fg else fg.copy(alpha = 0.5f),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---- Native M3 Expressive Switch Row ----

@Composable
internal fun ExpressiveSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: GroupedPosition = GroupedPosition.Single,
    enabled: Boolean = true,
    actionText: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    GroupedSurfaceCard(position = position) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier.semantics {
                    if (actionText != null) contentDescription = actionText
                },
                thumbContent = if (checked) {
                    {
                        Icon(
                            imageVector = KinrillIcons.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else null,
            )
        }
    }
}

// ---- Standard M3 Expressive ModalBottomSheet Wrapper ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KinrillModalSheet(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    dismissable: Boolean = true,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = { if (dismissable) onDismiss() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (headerTrailing != null) {
                    headerTrailing()
                }
            }
            content()
        }
    }
}

// ---- 3-Vault Portfolio Allocation Pill Bar (Home Hero) ----

@Composable
internal fun PortfolioAllocationBar(
    spendingWeight: Float,
    savingsWeight: Float,
    creditWeight: Float,
    modifier: Modifier = Modifier,
) {
    val ext = LocalKinrillColors.current
    val total = (spendingWeight + savingsWeight + creditWeight).coerceAtLeast(0.0001f)
    val sPct = (spendingWeight / total).coerceIn(0f, 1f)
    val ePct = (savingsWeight / total).coerceIn(0f, 1f)
    val cPct = (creditWeight / total).coerceIn(0f, 1f)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.22f))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (sPct > 0.01f) {
                Box(
                    Modifier
                        .weight(sPct)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(ext.heroAccent),
                )
            }
            if (ePct > 0.01f) {
                Box(
                    Modifier
                        .weight(ePct)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
            if (cPct > 0.01f) {
                Box(
                    Modifier
                        .weight(cPct)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(ext.creditSegment),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AllocationLegend("Spend ${(sPct * 100).roundToInt()}%", ext.heroAccent, ext.heroText)
            AllocationLegend("Earn ${(ePct * 100).roundToInt()}%", Color.White, ext.heroText)
            AllocationLegend("Credit ${(cPct * 100).roundToInt()}%", ext.creditSegment, ext.heroText)
        }
    }
}

@Composable
private fun AllocationLegend(text: String, dot: Color, textColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Text(text, style = MaterialTheme.typography.labelSmall, color = textColor.copy(alpha = 0.92f))
    }
}

// ---- Visualized Credit LTV Health Gauge ----

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CreditHealthGauge(
    ltv: Float,
    liquidationThreshold: Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalKinrillColors.current
    val safeThreshold = (liquidationThreshold * 0.85f).coerceIn(0.05f, 0.95f)
    val clampedLiq = liquidationThreshold.coerceIn(safeThreshold + 0.02f, 0.98f)
    val animatedLtv by animateFloatAsState(
        targetValue = ltv.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "ltvGauge",
    )
    val barColor = when {
        ltv >= liquidationThreshold -> colors.error
        ltv >= safeThreshold -> ext.warning
        else -> colors.tertiary
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHigh),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(colors.secondary.copy(alpha = 0.22f), size = androidx.compose.ui.geometry.Size(w * safeThreshold, h))
                drawRect(
                    ext.warning.copy(alpha = 0.30f),
                    topLeft = Offset(w * safeThreshold, 0f),
                    size = androidx.compose.ui.geometry.Size(w * (clampedLiq - safeThreshold), h),
                )
                drawRect(
                    colors.error.copy(alpha = 0.30f),
                    topLeft = Offset(w * clampedLiq, 0f),
                    size = androidx.compose.ui.geometry.Size(w * (1f - clampedLiq), h),
                )
                if (animatedLtv > 0f) {
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size((w * animatedLtv - 4.dp.toPx()).coerceAtLeast(6.dp.toPx()), h - 4.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(h, h),
                    )
                }
                val liqX = w * clampedLiq
                drawLine(colors.error, Offset(liqX, 0f), Offset(liqX, h), strokeWidth = 2.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0%", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
                "Warn ${(safeThreshold * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                "Liq. ${(clampedLiq * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = colors.error,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ---- Interactive SOL 30-Day Drawdown Chart with Touch Scrubbing ----

@Composable
internal fun InteractiveSolHistoryChart(
    history: SolHistory,
    usdFormatter: NumberFormat,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var scrubbedIndex by remember(history) { mutableStateOf<Int?>(null) }
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }

    val samples = history.samples
    if (samples.isEmpty()) return

    val activeSample = scrubbedIndex?.let { samples.getOrNull(it) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (activeSample != null) {
            Text(
                text = "${dateFormat.format(Date(activeSample.at))} · ${usdFormatter.format(activeSample.usd)} USD",
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
            )
        } else if (history.drawdown.signum() > 0) {
            Text(
                text = "${dateFormat.format(Date(history.peak.at))} · ${usdFormatter.format(history.peak.usd)} → " +
                    "${dateFormat.format(Date(history.trough.at))} · ${usdFormatter.format(history.trough.usd)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = colors.surfaceContainerLow,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .padding(horizontal = 10.dp, vertical = 12.dp)
                    .semantics { contentDescription = "SOL price chart for the last 30 days" }
                    .pointerInput(samples) {
                        detectTapGestures(
                            onTap = { pos ->
                                val idx = ((pos.x / size.width.coerceAtLeast(1)) * (samples.size - 1))
                                    .roundToInt().coerceIn(0, samples.lastIndex)
                                scrubbedIndex = if (scrubbedIndex == idx) null else idx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                        )
                    }
                    .pointerInput(samples) {
                        detectHorizontalDragGestures(
                            onDragEnd = { scrubbedIndex = null },
                            onDragCancel = { scrubbedIndex = null },
                            onHorizontalDrag = { change, _ ->
                                val idx = ((change.position.x / size.width.coerceAtLeast(1)) * (samples.size - 1))
                                    .roundToInt().coerceIn(0, samples.lastIndex)
                                if (idx != scrubbedIndex) {
                                    scrubbedIndex = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                        )
                    },
            ) {
                val start = samples.first().at
                val duration = (samples.last().at - start).coerceAtLeast(1L)
                val min = samples.minOf { it.usd.toDouble() }
                val span = (samples.maxOf { it.usd.toDouble() } - min).coerceAtLeast(0.0001)
                val pad = 6.dp.toPx()

                fun pointFor(at: Long, price: Double): Offset {
                    val x = pad + ((at - start).toDouble() / duration).toFloat() * (size.width - 2 * pad)
                    val y = pad + (1f - ((price - min) / span).toFloat()) * (size.height - 2 * pad)
                    return Offset(x, y)
                }

                val peakPt = pointFor(history.peak.at, history.peak.usd.toDouble())
                val troughPt = pointFor(history.trough.at, history.trough.usd.toDouble())

                // Drawdown shaded band
                if (history.drawdown.signum() > 0 && troughPt.x > peakPt.x) {
                    drawRoundRect(
                        color = colors.error.copy(alpha = 0.09f),
                        topLeft = Offset(peakPt.x, pad),
                        size = androidx.compose.ui.geometry.Size(troughPt.x - peakPt.x, size.height - 2 * pad),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
                    )
                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                    drawLine(colors.outlineVariant, Offset(pad, peakPt.y), Offset(size.width - pad, peakPt.y), 1.dp.toPx(), pathEffect = dash)
                    drawLine(colors.error.copy(alpha = 0.45f), Offset(pad, troughPt.y), Offset(size.width - pad, troughPt.y), 1.dp.toPx(), pathEffect = dash)
                }

                val linePath = Path()
                val areaPath = Path()
                samples.forEachIndexed { idx, sample ->
                    val pt = pointFor(sample.at, sample.usd.toDouble())
                    if (idx == 0) {
                        linePath.moveTo(pt.x, pt.y)
                        areaPath.moveTo(pt.x, size.height)
                        areaPath.lineTo(pt.x, pt.y)
                    } else {
                        linePath.lineTo(pt.x, pt.y)
                        areaPath.lineTo(pt.x, pt.y)
                    }
                    if (idx == samples.lastIndex) {
                        areaPath.lineTo(pt.x, size.height)
                        areaPath.close()
                    }
                }

                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(colors.primary.copy(alpha = 0.28f), colors.primary.copy(alpha = 0.0f)),
                    ),
                )
                drawPath(
                    path = linePath,
                    color = colors.primary,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )

                if (history.drawdown.signum() > 0) {
                    drawCircle(colors.surfaceContainerLowest, 4.5.dp.toPx(), peakPt)
                    drawCircle(colors.error, 4.5.dp.toPx(), peakPt, style = Stroke(2.dp.toPx()))
                    drawCircle(colors.error, 4.5.dp.toPx(), troughPt)
                }

                activeSample?.let { sel ->
                    val pt = pointFor(sel.at, sel.usd.toDouble())
                    drawLine(
                        color = colors.onSurface.copy(alpha = 0.35f),
                        start = Offset(pt.x, 0f),
                        end = Offset(pt.x, size.height),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )
                    drawCircle(colors.surfaceContainerLowest, 6.5.dp.toPx(), pt)
                    drawCircle(colors.primary, 4.5.dp.toPx(), pt)
                }
            }
        }
    }
}

// ---- Dual-State Material Symbols Rounded Vector Icons ----

internal object KinrillIcons {
    val HomeFilled: ImageVector by lazy {
        ImageVector.Builder("HomeFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 3f); lineTo(4f, 9.5f); lineTo(4f, 20f)
                curveTo(4f, 20.55f, 4.45f, 21f, 5f, 21f); lineTo(10f, 21f); lineTo(10f, 15f)
                lineTo(14f, 15f); lineTo(14f, 21f); lineTo(19f, 21f)
                curveTo(19.55f, 21f, 20f, 20.55f, 20f, 20f); lineTo(20f, 9.5f); close()
            }
        }.build()
    }

    val HomeOutlined: ImageVector by lazy {
        ImageVector.Builder("HomeOutlined", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3.5f, 10.5f); lineTo(12f, 3.5f); lineTo(20.5f, 10.5f)
                lineTo(20.5f, 20f); lineTo(14.5f, 20f); lineTo(14.5f, 14.5f)
                lineTo(9.5f, 14.5f); lineTo(9.5f, 20f); lineTo(3.5f, 20f); close()
            }
        }.build()
    }

    val EarnFilled: ImageVector by lazy {
        ImageVector.Builder("EarnFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 21f); lineTo(12f, 12f)
                curveTo(12f, 7.5f, 15.8f, 4f, 20.5f, 4f)
                curveTo(20.5f, 8.8f, 16.8f, 12.5f, 12f, 12.5f)
                close()
                moveTo(12f, 14.5f)
                curveTo(12f, 10f, 8.2f, 6.5f, 3.5f, 6.5f)
                curveTo(3.5f, 11.3f, 7.2f, 15f, 12f, 15f)
                close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 9f); lineTo(12f, 21f)
                moveTo(8f, 21f); lineTo(16f, 21f)
            }
        }.build()
    }

    val EarnOutlined: ImageVector by lazy {
        ImageVector.Builder("EarnOutlined", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 21f); lineTo(12f, 9f)
                moveTo(8f, 21f); lineTo(16f, 21f)
                moveTo(12f, 11.5f); curveTo(12f, 7.5f, 15.5f, 4.5f, 20f, 4.5f)
                curveTo(20f, 8.8f, 16.5f, 12f, 12f, 12f)
                moveTo(12f, 14f); curveTo(12f, 10f, 8.5f, 7f, 4f, 7f)
                curveTo(4f, 11.3f, 7.5f, 14.5f, 12f, 14.5f)
            }
        }.build()
    }

    val CreditFilled: ImageVector by lazy {
        ImageVector.Builder("CreditFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.5f); lineTo(4.5f, 5.5f); lineTo(4.5f, 11.2f)
                curveTo(4.5f, 16.2f, 7.7f, 20.6f, 12f, 21.8f)
                curveTo(16.3f, 20.6f, 19.5f, 16.2f, 19.5f, 11.2f)
                lineTo(19.5f, 5.5f); close()
            }
        }.build()
    }

    val CreditOutlined: ImageVector by lazy {
        ImageVector.Builder("CreditOutlined", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 2.5f); lineTo(4.5f, 5.5f); lineTo(4.5f, 11.2f)
                curveTo(4.5f, 16.2f, 7.7f, 20.6f, 12f, 21.8f)
                curveTo(16.3f, 20.6f, 19.5f, 16.2f, 19.5f, 11.2f)
                lineTo(19.5f, 5.5f); close()
                moveTo(9f, 12f); lineTo(11f, 14f); lineTo(15.5f, 9.5f)
            }
        }.build()
    }

    val FamilyFilled: ImageVector by lazy {
        ImageVector.Builder("FamilyFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 11f); curveTo(10.66f, 11f, 12f, 9.66f, 12f, 8f); curveTo(12f, 6.34f, 10.66f, 5f, 9f, 5f)
                curveTo(7.34f, 5f, 6f, 6.34f, 6f, 8f); curveTo(6f, 9.66f, 7.34f, 11f, 9f, 11f); close()
                moveTo(16.5f, 11.5f); curveTo(17.88f, 11.5f, 19f, 10.38f, 19f, 9f); curveTo(19f, 7.62f, 17.88f, 6.5f, 16.5f, 6.5f)
                curveTo(15.12f, 6.5f, 14f, 7.62f, 14f, 9f); curveTo(14f, 10.38f, 15.12f, 11.5f, 16.5f, 11.5f); close()
                moveTo(9f, 13f); curveTo(5.67f, 13f, 2.5f, 14.67f, 2.5f, 17.2f); lineTo(2.5f, 19.5f); lineTo(15.5f, 19.5f)
                lineTo(15.5f, 17.2f); curveTo(15.5f, 14.67f, 12.33f, 13f, 9f, 13f); close()
                moveTo(16.5f, 13.5f); curveTo(16.1f, 13.5f, 15.7f, 13.54f, 15.3f, 13.6f)
                curveTo(16.6f, 14.5f, 17.3f, 15.7f, 17.3f, 17.2f); lineTo(17.3f, 19.5f); lineTo(21.5f, 19.5f)
                lineTo(21.5f, 17.2f); curveTo(21.5f, 15.0f, 19.2f, 13.5f, 16.5f, 13.5f); close()
            }
        }.build()
    }

    val FamilyOutlined: ImageVector by lazy {
        ImageVector.Builder("FamilyOutlined", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 10.8f); curveTo(10.66f, 10.8f, 12f, 9.46f, 12f, 7.8f); curveTo(12f, 6.14f, 10.66f, 4.8f, 9f, 4.8f)
                curveTo(7.34f, 4.8f, 6f, 6.14f, 6f, 7.8f); curveTo(6f, 9.46f, 7.34f, 10.8f, 9f, 10.8f); close()
                moveTo(3f, 19f); lineTo(3f, 17.5f); curveTo(3f, 15.2f, 5.7f, 13.8f, 9f, 13.8f)
                curveTo(12.3f, 13.8f, 15f, 15.2f, 15f, 17.5f); lineTo(15f, 19f)
                moveTo(16.5f, 11f); curveTo(17.7f, 11f, 18.7f, 10f, 18.7f, 8.8f); curveTo(18.7f, 7.6f, 17.7f, 6.6f, 16.5f, 6.6f)
                moveTo(17f, 14f); curveTo(19.4f, 14f, 21f, 15.2f, 21f, 17.2f); lineTo(21f, 19f)
            }
        }.build()
    }

    val ActivityFilled: ImageVector by lazy {
        ImageVector.Builder("ActivityFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(5f, 3f); lineTo(19f, 3f); lineTo(19f, 21f)
                lineTo(16.5f, 19.3f); lineTo(14f, 21f); lineTo(12f, 19.3f)
                lineTo(10f, 21f); lineTo(7.5f, 19.3f); lineTo(5f, 21f); close()
            }
        }.build()
    }

    val ActivityOutlined: ImageVector by lazy {
        ImageVector.Builder("ActivityOutlined", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 3.5f); lineTo(19f, 3.5f); lineTo(19f, 20.5f)
                lineTo(16.5f, 19f); lineTo(14f, 20.5f); lineTo(12f, 19f)
                lineTo(10f, 20.5f); lineTo(7.5f, 19f); lineTo(5f, 20.5f); close()
                moveTo(8.5f, 8.5f); lineTo(15.5f, 8.5f)
                moveTo(8.5f, 12f); lineTo(15.5f, 12f)
                moveTo(8.5f, 15.5f); lineTo(12.5f, 15.5f)
            }
        }.build()
    }

    val QrCode: ImageVector by lazy {
        ImageVector.Builder("QrCode", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 3f); lineTo(10f, 3f); lineTo(10f, 10f); lineTo(3f, 10f); close()
                moveTo(5f, 5f); lineTo(5f, 8f); lineTo(8f, 8f); lineTo(8f, 5f); close()
                moveTo(14f, 3f); lineTo(21f, 3f); lineTo(21f, 10f); lineTo(14f, 10f); close()
                moveTo(16f, 5f); lineTo(16f, 8f); lineTo(19f, 8f); lineTo(19f, 5f); close()
                moveTo(3f, 14f); lineTo(10f, 14f); lineTo(10f, 21f); lineTo(3f, 21f); close()
                moveTo(5f, 16f); lineTo(5f, 19f); lineTo(8f, 19f); lineTo(8f, 16f); close()
                moveTo(14f, 14f); lineTo(17f, 14f); lineTo(17f, 17f); lineTo(14f, 17f); close()
                moveTo(18f, 18f); lineTo(21f, 18f); lineTo(21f, 21f); lineTo(18f, 21f); close()
                moveTo(18f, 14f); lineTo(21f, 14f); lineTo(21f, 16f); lineTo(18f, 16f); close()
                moveTo(14f, 19f); lineTo(16f, 19f); lineTo(16f, 21f); lineTo(14f, 21f); close()
            }
        }.build()
    }

    val Add: ImageVector by lazy {
        ImageVector.Builder("Add", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 5f); lineTo(12f, 19f)
                moveTo(5f, 12f); lineTo(19f, 12f)
            }
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 12.5f); lineTo(9.5f, 17f); lineTo(19f, 7.5f)
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder("Close", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round) {
                moveTo(6f, 6f); lineTo(18f, 18f)
                moveTo(18f, 6f); lineTo(6f, 18f)
            }
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder("ChevronRight", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
            }
        }.build()
    }

    val ExpandMore: ImageVector by lazy {
        ImageVector.Builder("ExpandMore", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
            }
        }.build()
    }

    val ArrowUpRight: ImageVector by lazy {
        ImageVector.Builder("ArrowUpRight", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7f, 17f); lineTo(17f, 7f)
                moveTo(8f, 7f); lineTo(17f, 7f); lineTo(17f, 16f)
            }
        }.build()
    }

    val ArrowDownLeft: ImageVector by lazy {
        ImageVector.Builder("ArrowDownLeft", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(17f, 7f); lineTo(7f, 17f)
                moveTo(16f, 17f); lineTo(7f, 17f); lineTo(7f, 8f)
            }
        }.build()
    }

    val Share: ImageVector by lazy {
        ImageVector.Builder("Share", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(16f, 6f); lineTo(8f, 11.5f); lineTo(16f, 17f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(18f, 8f); curveTo(19.66f, 8f, 21f, 6.66f, 21f, 5f); curveTo(21f, 3.34f, 19.66f, 2f, 18f, 2f)
                curveTo(16.34f, 2f, 15f, 3.34f, 15f, 5f); curveTo(15f, 6.66f, 16.34f, 8f, 18f, 8f); close()
                moveTo(6f, 15f); curveTo(7.66f, 15f, 9f, 13.66f, 9f, 12f); curveTo(9f, 10.34f, 7.66f, 9f, 6f, 9f)
                curveTo(4.34f, 9f, 3f, 10.34f, 3f, 12f); curveTo(3f, 13.66f, 4.34f, 15f, 6f, 15f); close()
                moveTo(18f, 22f); curveTo(19.66f, 22f, 21f, 20.66f, 21f, 19f); curveTo(21f, 17.34f, 19.66f, 16f, 18f, 16f)
                curveTo(16.34f, 16f, 15f, 17.34f, 15f, 19f); curveTo(15f, 20.66f, 16.34f, 22f, 18f, 22f); close()
            }
        }.build()
    }
}
