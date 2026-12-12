package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.parseAmount
import java.math.BigInteger

@Composable
internal fun RepaymentDialog(
    debt: BigInteger?,
    credit: BigInteger?,
    onRefresh: () -> Unit,
    onFund: () -> Unit,
    onDismiss: () -> Unit,
    onReview: (String) -> Unit,
) {
    var amount by rememberSaveable { mutableStateOf("") }
    var fullDebt by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val gap = if (debt != null && credit != null) (debt - credit).max(BigInteger.ZERO) else null
    val outstanding = debt?.takeIf { it.signum() > 0 }
    val canPayFull = outstanding != null && gap?.signum() == 0
    val requested = if (fullDebt) outstanding else runCatching { parseAmount(amount, UsdcDecimals) }.getOrNull()
    val debit = requested?.let { outstanding?.min(it) ?: it }
    val missingFunds = if (credit != null && debit != null) debit > credit else false
    val canReview = requested != null && debt?.signum() != 0 && !missingFunds && (!fullDebt || canPayFull)
    val displayedAmount = if (fullDebt) outstanding?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString().orEmpty() else amount

    KinrillModalSheet(
        title = "Repay USDC",
        onDismiss = onDismiss,
        headerTrailing = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveCard(cornerRadius = 24.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExpressiveMetricTile("Kamino debt", debt?.let(::usdc) ?: "—", Modifier.weight(1f))
                    ExpressiveMetricTile("Available in Credit", credit?.let(::usdc) ?: "—", Modifier.weight(1f))
                }
                if (gap != null && gap.signum() > 0) {
                    Text("${usdc(gap)} more needed to repay the full debt.", color = colors.onSurfaceVariant)
                }
            }
            OutlinedTextField(
                displayedAmount, { amount = it; fullDebt = false }, Modifier.fillMaxWidth(),
                label = { Text("Amount in USDC") },
                singleLine = true,
                isError = missingFunds,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = {
                    Text(when {
                        missingFunds -> "This amount exceeds the USDC in Credit."
                        fullDebt -> "Estimated now. The full repayment includes interest accrued by execution."
                        else -> "Credit funds this repayment after proposal approval."
                    })
                },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { fullDebt = true }, enabled = canPayFull) { Text("Use full debt") }
                if (gap != null && gap.signum() > 0) {
                    credit?.takeIf { it.signum() > 0 }?.let { available ->
                        TextButton(onClick = {
                            amount = available.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString()
                            fullDebt = false
                        }) { Text("Use available USDC") }
                    }
                    TextButton(onClick = onFund) { Text("Add USDC to Credit") }
                }
                TextButton(onClick = onRefresh) { Text("Refresh balances") }
            }
        }
        Button(
            modifier = Modifier.fillMaxWidth().height(52.dp),
            onClick = { onReview(if (fullDebt) "all" else amount.trim()) },
            enabled = canReview,
        ) { Text("Review") }
    }
}
