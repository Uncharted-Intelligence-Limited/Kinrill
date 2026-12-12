package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
internal fun VaultTransferDialog(
    source: String,
    balance: BigInteger?,
    fixedDestination: String?,
    initialAmount: String,
    onDismiss: () -> Unit,
    onReview: (amount: String, destination: String) -> Unit,
) {
    val destinations = listOf("spending", "savings", "credit") - source
    var destination by rememberSaveable(source, fixedDestination) { mutableStateOf(fixedDestination ?: destinations.first()) }
    var amount by rememberSaveable(source, initialAmount) { mutableStateOf(initialAmount) }
    val requested = runCatching { parseAmount(amount, UsdcDecimals) }.getOrNull()
    val exceedsBalance = requested != null && balance != null && requested > balance
    val amountError = when {
        exceedsBalance -> "This amount exceeds the available USDC."
        amount.isNotBlank() && requested == null -> "Enter a positive USDC amount with up to six decimal places."
        else -> null
    }

    KinrillModalSheet(
        title = "Move USDC",
        onDismiss = onDismiss,
        headerTrailing = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveMetricTile("Available in ${source.replaceFirstChar(Char::uppercase)}", balance?.let(::usdc) ?: "—", Modifier.fillMaxWidth())
            if (fixedDestination == null) {
                Text("To vault", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    destinations.forEachIndexed { index, name ->
                        SegmentedButton(
                            selected = destination == name,
                            onClick = { destination = name },
                            shape = SegmentedButtonDefaults.itemShape(index, destinations.size),
                        ) {
                            Text(name.replaceFirstChar(Char::uppercase))
                        }
                    }
                }
            } else {
                Text("To ${fixedDestination.replaceFirstChar(Char::uppercase)}", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedTextField(
                amount, { amount = it }, Modifier.fillMaxWidth(),
                label = { Text("Amount in USDC") },
                singleLine = true,
                isError = amountError != null,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = amountError?.let { error -> { Text(error) } },
            )
            Text(
                "Funds move when the approved proposal is executed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            modifier = Modifier.fillMaxWidth().height(52.dp),
            onClick = { onReview(amount.trim(), destination) },
            enabled = requested != null && !exceedsBalance,
        ) { Text("Review") }
    }
}
