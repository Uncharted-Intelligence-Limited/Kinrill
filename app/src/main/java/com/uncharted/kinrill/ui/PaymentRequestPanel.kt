package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import com.uncharted.kinrill.domain.paymentFunding
import java.math.BigInteger

@Composable
internal fun PaymentRequestList(state: WalletUiState, onOpen: (String) -> Unit) {
    Panel {
        Text("Payment requests", style = MaterialTheme.typography.titleLarge)
        state.paymentRequests.forEach { entry ->
            val request = entry.approval
            TextButton(onClick = { onOpen(entry.id) }, modifier = Modifier.fillMaxWidth(), enabled = !state.isLoading) {
                val status = when {
                    entry.id in state.pendingPaymentRequestIds -> "Awaiting confirmation"
                    request.expires <= System.currentTimeMillis() / 1000 -> "Expired"
                    else -> shorten(request.requester)
                }
                Column(Modifier.fillMaxWidth()) {
                    Text("${usdc(request.amount)} · $status")
                    Text("To ${shorten(request.recipient)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun PaymentRequestPanel(
    entry: ReceivedPaymentRequest,
    state: WalletUiState,
    creditPage: Boolean,
    onBack: () -> Unit,
    onRemove: () -> Unit,
    onPlan: () -> Unit,
    onPayment: () -> Unit,
    onTransfer: (BigInteger) -> Unit,
    onBorrow: (BigInteger) -> Unit,
    onRefresh: () -> Unit,
) {
    val request = entry.approval
    val funding = paymentFunding(request.amount, state.spending, state.creditUsdc)
    val expired = request.expires <= System.currentTimeMillis() / 1000
    val pending = entry.id in state.pendingPaymentRequestIds
    val availableBorrow = state.market?.takeIf { it.optJSONObject("oraclePrices") != null }
        ?.optString("maxBorrow")?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 }
    val suggestedBorrow = availableBorrow?.let { funding.borrowAfterMovingCredit?.min(it) }?.takeIf { it.signum() > 0 }
    val moveAmount = funding.moveFromCredit?.takeIf { it.signum() > 0 }
    Panel {
        Text("Requested family payment", style = MaterialTheme.typography.titleLarge)
        Metric("Amount requested", usdc(request.amount))
        Text("From ${shorten(request.requester)}")
        Text("Recipient ${request.recipient}", style = MaterialTheme.typography.bodySmall)
        when {
            pending -> Text("Awaiting proposal confirmation")
            expired -> Text("Request expired")
            funding.gap == null -> Text("Spending balance unavailable")
            funding.gap.signum() == 0 -> Text("Spending covers this request. The normal family approval threshold applies.")
            else -> {
                Text("${usdc(funding.gap)} needed in Spending")
                if (creditPage) {
                    moveAmount?.let { Text("${usdc(it)} available to move from Credit") }
                    suggestedBorrow?.let { Text("${usdc(it)} available to borrow for this request") }
                    Text("Borrowed USDC lands in Credit. Move it to Spending before reviewing payment.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!pending && !expired) {
                when {
                    funding.gap == BigInteger.ZERO -> Button(onClick = onPayment, enabled = !state.isLoading) { Text("Review payment") }
                    funding.gap == null -> OutlinedButton(onClick = onRefresh, enabled = !state.isLoading) { Text("Refresh balance") }
                    !creditPage -> FilledTonalButton(onClick = onPlan, enabled = !state.isLoading) { Text("Plan funding") }
                    else -> {
                        moveAmount?.let {
                            FilledTonalButton(onClick = { onTransfer(it) }, enabled = !state.isLoading) { Text("Review transfer") }
                        }
                        suggestedBorrow?.let {
                            OutlinedButton(onClick = { onBorrow(it) }, enabled = !state.isLoading) { Text("Review borrowing") }
                        }
                    }
                }
            }
            TextButton(onClick = onBack, enabled = !state.isLoading) { Text(if (creditPage) "Back to request" else "All requests") }
            if (!creditPage && !pending) {
                TextButton(onClick = onRemove, enabled = !state.isLoading) { Text("Remove from inbox") }
            }
        }
    }
}
