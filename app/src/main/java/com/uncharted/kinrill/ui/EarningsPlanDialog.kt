package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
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
    supplied: BigInteger?, supplyApy: Double?, savedPercent: Int?, onSave: ((Int?) -> Unit)?, onDismiss: () -> Unit,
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
    val sharePercent = share.value.roundToInt()
    val plan = runCatching {
        val balance = parseAmount(principal, UsdcDecimals, allowZero = true)
        val annualPercent = parseAmount(apy, 4, allowZero = true).toBigDecimal(4)
        estimateEarningsPlan(balance, annualPercent, sharePercent)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plan earnings sharing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                plan.getOrNull()?.let { projected ->
                    Panel {
                        Metric("Avg. monthly for family", "${amountFormat.format(projected.monthlyShared)} USDC")
                        Text("${amountFormat.format(projected.annualEarnings)} USDC estimated annually")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Metric("Shared annually", "${amountFormat.format(projected.annualShared)} USDC", Modifier.weight(1f))
                            Metric("Kept annually", "${amountFormat.format(projected.annualRetained)} USDC", Modifier.weight(1f))
                        }
                    }
                }
                OutlinedTextField(principal, { principal = it }, Modifier.fillMaxWidth(), label = { Text("Principal in USDC") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(apy, { apy = it }, Modifier.fillMaxWidth(), label = { Text("Assumed APY (%)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Column {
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
                Text("Uses a fixed APY and principal for one year. Excludes fees and losses. Share actual earnings from redeemed USDC.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (onSave != null) {
                    Text("Save this percentage to suggest transfers of redeemed earnings for this vault on this device.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    FilledTonalButton(onClick = { onSave(sharePercent); onDismiss() }) { Text("Save split") }
                    if (savedPercent != null) TextButton(onClick = { onSave(null); onDismiss() }) { Text("Clear saved split") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
internal fun EarningsShareDialog(
    earnings: SavingsEarnings, sharePercent: Int?, onDismiss: () -> Unit, onReview: (String) -> Unit,
) {
    val available = earnings.available ?: BigInteger.ZERO
    val suggestion = sharePercent?.let(earnings::suggestedShare)
    val prefilled = if (sharePercent == null) available else suggestion ?: BigInteger.ZERO
    var amount by rememberSaveable { mutableStateOf(prefilled.takeIf { it.signum() > 0 }?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString().orEmpty()) }
    val requested = runCatching { parseAmount(amount, UsdcDecimals) }.getOrNull()
    val valid = earnings.complete && requested != null && requested <= available
    val colors = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share redeemed earnings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("Available redeemed earnings", "${formatAmount(available)} USDC")
                if (suggestion != null) {
                    Text("Saved split · $sharePercent%", style = MaterialTheme.typography.labelLarge)
                    Text("${formatAmount(suggestion)} USDC suggested after confirmed transfers.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                } else if (sharePercent != null) {
                    Text("Suggested transfer unavailable.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount in USDC") },
                    singleLine = true, isError = amount.isNotBlank() && !valid,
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
                if (valid && requested != null) {
                    Text("${formatAmount(available - requested)} USDC of redeemed earnings will stay in Savings.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = { Button(onClick = { onReview(amount.trim()) }, enabled = valid) { Text("Review") } },
    )
}
