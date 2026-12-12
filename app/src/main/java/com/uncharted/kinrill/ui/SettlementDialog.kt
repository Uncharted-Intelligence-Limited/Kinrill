package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import com.uncharted.kinrill.domain.MaxSettlementRecipients
import com.uncharted.kinrill.domain.SettlementContributions
import com.uncharted.kinrill.domain.SettlementPayment
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.proportionalSettlement
import com.uncharted.kinrill.domain.settlementPayments
import com.uncharted.kinrill.domain.splitSettlement
import java.math.BigInteger

@Composable
internal fun SettlementDialog(
    balance: BigInteger?,
    contributions: SettlementContributions?,
    contributionLoading: Boolean,
    onRefreshContributions: () -> Unit,
    onClose: () -> Unit,
    onReview: (List<SettlementPayment>) -> Unit,
) {
    var recipients by rememberSaveable { mutableStateOf(listOf("", "")) }
    var amounts by rememberSaveable { mutableStateOf(listOf("", "")) }
    val result = runCatching {
        settlementPayments(recipients.zip(amounts)).also { entries ->
            val total = entries.fold(BigInteger.ZERO) { sum, entry -> sum + entry.amount }
            require(balance != null) { "The Spending balance is unavailable." }
            require(total <= balance) { "The settlement exceeds the Spending balance." }
        }
    }

    KinrillModalSheet(
        title = "Settle spending balance",
        onDismiss = onClose,
        headerTrailing = { TextButton(onClick = onClose) { Text("Cancel") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveMetricTile("USDC available in Spending", balance?.let(::usdc) ?: "—", Modifier.fillMaxWidth())
            when {
                contributionLoading -> Text("Checking direct USDC contributions…", style = MaterialTheme.typography.bodySmall)
                contributions?.complete == false -> {
                    Text("Contribution history is unavailable. You can still enter the payout amounts.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onRefreshContributions) { Text("Retry contributions") }
                }
                contributions != null && contributions.entries.isNotEmpty() -> {
                    ExpressiveCard(cornerRadius = 22.dp) {
                        Text("Direct USDC contributions", style = MaterialTheme.typography.titleSmall)
                        if (contributions.entries.size > MaxSettlementRecipients) {
                            Text(
                                "${contributions.entries.size} wallets contributed. Each settlement can pay up to $MaxSettlementRecipients wallets.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            contributions.entries.forEach { contribution ->
                                Text("${shorten(contribution.wallet)} · ${usdc(contribution.amount)}", style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(
                                "The estimate weights the current balance by direct deposits. Check earlier payouts before approving.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FilledTonalButton(enabled = balance != null && balance.signum() > 0, onClick = {
                                val plan = proportionalSettlement(requireNotNull(balance), contributions.entries)
                                recipients = plan.map { it.recipient }
                                amounts = plan.map { it.amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString() }
                            }) { Text("Split by contributions") }
                        }
                    }
                }
            }
            recipients.indices.forEach { index ->
                val number = index + 1
                ExpressiveCard(cornerRadius = 22.dp) {
                    OutlinedTextField(
                        recipients[index],
                        { value -> recipients = recipients.toMutableList().apply { this[index] = value } },
                        Modifier.fillMaxWidth(),
                        label = { Text("Recipient $number wallet") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                    OutlinedTextField(
                        amounts[index],
                        { value -> amounts = amounts.toMutableList().apply { this[index] = value } },
                        Modifier.fillMaxWidth(),
                        label = { Text("Recipient $number USDC") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    if (recipients.size > 1) {
                        TextButton(onClick = {
                            recipients = recipients.toMutableList().apply { removeAt(index) }
                            amounts = amounts.toMutableList().apply { removeAt(index) }
                        }) { Text("Remove recipient $number") }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recipients.size < MaxSettlementRecipients) {
                    TextButton(onClick = {
                        recipients = recipients + ""
                        amounts = amounts + ""
                    }) { Text("Add recipient") }
                }
                TextButton(enabled = balance != null && balance >= recipients.size.toBigInteger(), onClick = {
                    amounts = splitSettlement(requireNotNull(balance), recipients.size)
                        .map { it.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString() }
                }) { Text("Split balance evenly") }
            }
            if (recipients.all(String::isNotBlank) && amounts.all(String::isNotBlank)) {
                result.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        Button(
            modifier = Modifier.fillMaxWidth().height(52.dp),
            enabled = result.isSuccess,
            onClick = { result.getOrNull()?.let(onReview) },
        ) { Text("Review settlement") }
    }
}
