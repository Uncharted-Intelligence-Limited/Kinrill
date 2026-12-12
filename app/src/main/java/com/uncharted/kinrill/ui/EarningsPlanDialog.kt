package com.uncharted.kinrill.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.estimateEarningsPlan
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.domain.parseAmount
import com.uncharted.kinrill.domain.suggestedShare
import java.math.BigInteger
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EarningsPlanDialog(
    supplied: BigInteger?,
    supplyApy: Double?,
    savedPercent: Int?,
    revision: Long?,
    busy: Boolean,
    feedback: String?,
    onRefresh: () -> Unit,
    onSave: ((Int?, Long) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val amountFormat = remember {
        NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
    }
    var principal by rememberSaveable {
        mutableStateOf(supplied?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString().orEmpty())
    }
    var apy by rememberSaveable {
        val marketPercent = supplyApy?.takeIf { it.isFinite() && it >= 0 }?.toBigDecimal()
            ?.movePointRight(2)?.setScale(4, RoundingMode.HALF_UP)
        mutableStateOf(marketPercent?.stripTrailingZeros()?.toPlainString().orEmpty())
    }
    val share = rememberSliderState(value = savedPercent?.toFloat() ?: 60f, trackRange = 0f..100f)
    var draftRevision by rememberSaveable { mutableStateOf(revision) }
    var submittedRevision by rememberSaveable { mutableStateOf<Long?>(null) }
    var submittedPercent by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(revision, savedPercent) {
        if (revision != null && submittedRevision?.plus(1) == revision && savedPercent == submittedPercent) onDismiss()
    }
    val sharePercent = share.value.roundToInt()
    val plan = runCatching {
        val balance = parseAmount(principal, UsdcDecimals, allowZero = true)
        val annualPercent = parseAmount(apy, 4, allowZero = true).toBigDecimal(4)
        estimateEarningsPlan(balance, annualPercent, sharePercent)
    }

    KinrillModalSheet(
        title = "Plan earnings sharing",
        dismissable = !busy || submittedRevision == null,
        onDismiss = { if (!busy || submittedRevision == null) onDismiss() },
        headerTrailing = {
            FilledTonalButton(onClick = onDismiss, enabled = !busy || submittedRevision == null) { Text("Done") }
        },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            plan.getOrNull()?.let { projected ->
                ExpressiveCard(cornerRadius = 24.dp) {
                    Metric("Avg. monthly for family", "${amountFormat.format(projected.monthlyShared)} USDC")
                    Text("${amountFormat.format(projected.annualEarnings)} USDC estimated annually", color = colors.onSurfaceVariant)
                    Row(
                        Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (sharePercent > 0) {
                            Box(Modifier.weight(sharePercent.toFloat()).fillMaxHeight().clip(CircleShape).background(colors.primary))
                        }
                        if (sharePercent < 100) {
                            Box(Modifier.weight((100 - sharePercent).toFloat()).fillMaxHeight().clip(CircleShape).background(colors.secondaryContainer))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressiveMetricTile("Shared annually", "${amountFormat.format(projected.annualShared)} USDC", Modifier.weight(1f))
                        ExpressiveMetricTile("Kept annually", "${amountFormat.format(projected.annualRetained)} USDC", Modifier.weight(1f))
                    }
                }
            }
            OutlinedTextField(
                principal, { principal = it }, Modifier.fillMaxWidth(),
                label = { Text("Principal in USDC") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            OutlinedTextField(
                apy, { apy = it }, Modifier.fillMaxWidth(),
                label = { Text("Assumed APY (%)") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            ExpressiveCard(cornerRadius = 22.dp) {
                Text("Share $sharePercent% of earnings", style = MaterialTheme.typography.labelLarge)
                Slider(
                    state = share,
                    onValueChange = { share.value = it },
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = "Earnings share"
                        stateDescription = "$sharePercent percent"
                    },
                )
            }
            if (principal.isNotBlank() && apy.isNotBlank()) {
                plan.exceptionOrNull()?.message?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            }
            TextButton(onClick = {
                principal = "20000"
                apy = "5"
                share.value = 60f
            }) { Text("Use example amounts") }
            Text(
                "Uses a fixed APY and principal for one year. Excludes fees and losses. Share actual earnings from redeemed USDC.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (onSave != null) {
                Text(
                    "Save the split for all family administrators. Anyone with the Devnet vault address can see it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (revision == null) {
                    TextButton(onClick = onRefresh, enabled = !busy) { Text("Refresh shared split") }
                } else if (draftRevision != revision) {
                    Text(
                        if (draftRevision == null) "The shared split is ready to load." else "The shared split changed while you were editing.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = {
                        draftRevision = revision
                        share.value = savedPercent?.toFloat() ?: 60f
                        submittedRevision = null
                    }, enabled = !busy) { Text("Load current split") }
                } else {
                    Button(
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        onClick = {
                            submittedRevision = revision
                            submittedPercent = sharePercent
                            onSave(sharePercent, revision)
                        },
                        enabled = !busy,
                    ) { Text(if (busy && submittedRevision != null) "Saving split…" else "Save split") }
                    if (savedPercent != null) {
                        TextButton(onClick = {
                            submittedRevision = revision
                            submittedPercent = null
                            onSave(null, revision)
                        }, enabled = !busy) { Text("Clear saved split") }
                    }
                    if (!busy && submittedRevision != null && feedback != null) {
                        Text(feedback, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun EarningsShareDialog(
    earnings: SavingsEarnings,
    sharePercent: Int?,
    onDismiss: () -> Unit,
    onReview: (String) -> Unit,
) {
    val available = earnings.available ?: BigInteger.ZERO
    val suggestion = sharePercent?.let(earnings::suggestedShare)
    val prefilled = if (sharePercent == null) available else suggestion ?: BigInteger.ZERO
    var amount by rememberSaveable {
        mutableStateOf(prefilled.takeIf { it.signum() > 0 }?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString().orEmpty())
    }
    val requested = runCatching { parseAmount(amount, UsdcDecimals) }.getOrNull()
    val valid = earnings.complete && requested != null && requested <= available
    val colors = MaterialTheme.colorScheme

    KinrillModalSheet(
        title = "Share redeemed earnings",
        onDismiss = onDismiss,
        headerTrailing = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExpressiveMetricTile("Available redeemed earnings", "${formatAmount(available)} USDC", Modifier.fillMaxWidth())
            if (suggestion != null) {
                ExpressivePill("Saved split · $sharePercent%", colors.secondaryContainer, colors.onSecondaryContainer)
                Text(
                    "${formatAmount(suggestion)} USDC suggested after confirmed transfers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            } else if (sharePercent != null) {
                Text("Suggested transfer unavailable.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            OutlinedTextField(
                amount, { amount = it }, Modifier.fillMaxWidth(),
                label = { Text("Amount in USDC") },
                singleLine = true,
                isError = amount.isNotBlank() && !valid,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = {
                    Text(when {
                        !earnings.complete -> "Refresh the savings history before sharing."
                        requested != null && requested > available -> "This exceeds available redeemed earnings."
                        amount.isNotBlank() && requested == null -> "Enter a positive USDC amount with up to six decimal places."
                        else -> "Moves from Savings to Spending after approval."
                    })
                },
            )
            if (valid) {
                Text(
                    "${formatAmount(available - requested)} USDC of redeemed earnings will stay in Savings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Button(
            onClick = { onReview(amount.trim()) },
            enabled = valid,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Review") }
    }
}
