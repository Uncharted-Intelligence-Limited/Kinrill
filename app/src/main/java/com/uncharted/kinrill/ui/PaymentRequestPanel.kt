package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import com.uncharted.kinrill.domain.PaymentRequestPhase
import com.uncharted.kinrill.domain.SentPaymentCheck
import com.uncharted.kinrill.domain.SentPaymentRequest
import com.uncharted.kinrill.domain.paymentFunding
import java.math.BigInteger
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PaymentRequestList(state: WalletUiState, onOpen: (String) -> Unit, onSync: () -> Unit, onAlerts: () -> Unit) {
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
                    if (request.creditRequested) Text("Credit requested", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (state.paymentInboxLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.address != null) {
            when {
                state.paymentInboxError -> Text("Couldn't refresh shared requests. Try again.", color = MaterialTheme.colorScheme.error)
                !state.paymentInboxEnabled -> Text("Sign to read this family’s shared requests for one hour.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                state.paymentRequests.isEmpty() && !state.paymentInboxLoading -> Text("No payment requests are waiting.")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onSync, enabled = !state.isLoading && !state.paymentInboxLoading) {
                    Text(if (state.paymentInboxEnabled) "Refresh requests" else "Open shared inbox")
                }
                TextButton(onClick = onAlerts, enabled = !state.isLoading) {
                    Text(if (state.paymentRequestAlertsEnabled) "Turn off request alerts" else "Turn on request alerts")
                }
            }
            if (!state.paymentRequestAlertsEnabled) Text("Sign for seven days of periodic Android request alerts.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SentPaymentRequestList(entries: List<SentPaymentRequest>, onOpen: (String) -> Unit) {
    Panel {
        Text("Sent payment requests", style = MaterialTheme.typography.titleLarge)
        entries.forEach { entry ->
            val request = entry.approval
            val expiry = remember(request.expires) { requestExpiry(request.expires) }
            TextButton(onClick = { onOpen(entry.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Text(usdc(request.amount))
                    val detail = if (entry.withdrawn) "Withdrawn" else expiry
                    Text("To ${shorten(request.recipient)} · $detail", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun SentPaymentRequestDialog(
    entry: SentPaymentRequest,
    check: SentPaymentCheck?,
    busy: Boolean,
    onRefresh: () -> Unit,
    onShare: () -> Unit,
    onRetryDelivery: () -> Unit,
    onWithdraw: () -> Unit,
    onClose: () -> Unit,
) {
    val uri = LocalUriHandler.current
    val approval = entry.approval
    val current = check?.takeIf { it.id == entry.id }
    val status = current?.status
    val isWithdrawn = entry.withdrawn || status?.phase == PaymentRequestPhase.Withdrawn
    val isClosed = isWithdrawn || status?.phase == PaymentRequestPhase.Declined
    val expiry = remember(approval.expires) { requestExpiry(approval.expires) }
    val active = !isClosed && approval.expires > System.currentTimeMillis() / 1000
    val canShare = active &&
        status?.phase in setOf(null, PaymentRequestPhase.Waiting, PaymentRequestPhase.Unavailable)
    val canWithdraw = active && status?.phase == PaymentRequestPhase.Waiting
    var confirmWithdrawal by rememberSaveable(entry.id) { mutableStateOf(false) }
    if (confirmWithdrawal && canWithdraw) {
        AlertDialog(
            onDismissRequest = { confirmWithdrawal = false },
            title = { Text("Withdraw payment request?") },
            text = { Text("Your wallet signs a message to close this request in Kinrill. The family inbox and shared link will stop accepting it.") },
            dismissButton = { TextButton(onClick = { confirmWithdrawal = false }) { Text("Keep request") } },
            confirmButton = {
                Button(onClick = { confirmWithdrawal = false; onWithdraw() }, enabled = !busy) { Text("Sign withdrawal") }
            },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Your payment request") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("Amount requested", usdc(approval.amount))
                Text("Recipient ${approval.recipient}", style = MaterialTheme.typography.bodySmall)
                if (approval.creditRequested) Text("Credit requested", style = MaterialTheme.typography.labelMedium)
                Text(if (isWithdrawn) PaymentRequestPhase.Withdrawn.label else status?.phase?.label ?: "Checking request status…",
                    style = MaterialTheme.typography.titleSmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                current?.withdrawalError?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                }
                if (approval.sharedWithAdmins && !isClosed) {
                    Text(if (entry.inboxDelivered) "Delivered to the family inbox" else "Inbox delivery pending",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                if (!isClosed) Text("Share link expires $expiry", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    status?.proposal?.let { proposal ->
                        TextButton(onClick = { uri.openUri("https://explorer.solana.com/address/$proposal?cluster=devnet") }) {
                            Text("Open proposal")
                        }
                    }
                    if (!isClosed) TextButton(onClick = onRefresh, enabled = status != null && !busy) { Text("Refresh status") }
                    if (approval.sharedWithAdmins && !entry.inboxDelivered && canShare) {
                        TextButton(onClick = onRetryDelivery, enabled = !busy) { Text("Retry inbox delivery") }
                    }
                    if (canWithdraw) TextButton(onClick = { confirmWithdrawal = true }, enabled = !busy) { Text("Withdraw request") }
                }
            }
        },
        dismissButton = if (canShare) ({ TextButton(onClick = onClose) { Text("Close") } }) else null,
        confirmButton = {
            if (canShare) Button(onClick = onShare, enabled = !busy) { Text("Share original request") }
            else TextButton(onClick = onClose) { Text("Close") }
        },
    )
}

private fun requestExpiry(seconds: Long) =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(seconds * 1000))

@Composable
internal fun PaymentRequestPanel(
    entry: ReceivedPaymentRequest,
    state: WalletUiState,
    planning: Boolean,
    onBack: () -> Unit,
    onDecline: () -> Unit,
    onRemove: () -> Unit,
    onPlan: () -> Unit,
    onPayment: () -> Unit,
    onTransfer: (String, BigInteger) -> Unit,
    onRedeem: (BigInteger) -> Unit,
    onBorrow: (BigInteger) -> Unit,
    onRefresh: () -> Unit,
) {
    val request = entry.approval
    val funding = paymentFunding(request.amount, state.spending, state.savings, state.creditUsdc)
    val expired = request.expires <= System.currentTimeMillis() / 1000
    val pending = entry.id in state.pendingPaymentRequestIds
    val availableBorrow = state.market?.takeIf { it.optJSONObject("oraclePrices") != null }
        ?.optString("maxBorrow")?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 }
    val availableLiquidity = state.market?.optString("vaultLiquidity")?.toBigIntegerOrNull()
    val suggestedRedeem = state.savingsSupplied?.let { supplied -> availableLiquidity?.min(supplied) }
        ?.let { available -> funding.gapAfterLiquidFunds?.min(available) }?.takeIf { it.signum() > 0 }
    val borrowGap = if (request.creditRequested) funding.moveFromCredit?.let { funding.gap?.minus(it) }
        else funding.gapAfterLiquidFunds
    val suggestedBorrow = availableBorrow?.let { borrowGap?.min(it) }?.takeIf { it.signum() > 0 }
    val moveFromSavings = funding.moveFromSavings?.takeIf { it.signum() > 0 }
    val moveFromCredit = funding.moveFromCredit?.takeIf { it.signum() > 0 }
    val canReview = !state.isLoading && !state.familyAccessLoading
    var confirmDecline by rememberSaveable(entry.id) { mutableStateOf(false) }
    if (confirmDecline && !expired && !pending) {
        AlertDialog(
            onDismissRequest = { confirmDecline = false },
            title = { Text("Decline payment request?") },
            text = { Text("Your wallet signs a message to close this request for the family. The sender will see that it was declined.") },
            dismissButton = { TextButton(onClick = { confirmDecline = false }) { Text("Keep request") } },
            confirmButton = {
                Button(onClick = { confirmDecline = false; onDecline() }, enabled = canReview) { Text("Sign decline") }
            },
        )
    }
    Panel {
        Text(if (planning) "Fund requested payment" else "Requested family payment", style = MaterialTheme.typography.titleLarge)
        Metric("Amount requested", usdc(request.amount))
        Text("From ${shorten(request.requester)}")
        Text("Recipient ${request.recipient}", style = MaterialTheme.typography.bodySmall)
        if (request.creditRequested) {
            Text("The member asked to use family credit.", style = MaterialTheme.typography.labelLarge)
        }
        when {
            pending -> Text("Awaiting proposal confirmation")
            expired -> Text("Request expired")
            funding.gap == null -> Text("Spending balance unavailable")
            funding.gap.signum() == 0 -> Text("Spending covers this request. The normal family approval threshold applies.")
            else -> {
                Text("${usdc(funding.gap)} needed in Spending")
                if (planning) {
                    moveFromSavings?.let { Text("${usdc(it)} available to move from Savings") }
                    moveFromCredit?.let { Text("${usdc(it)} available to move from Credit") }
                    suggestedRedeem?.let { Text("Up to ${usdc(it)} to request from Kamino Savings") }
                    suggestedBorrow?.let { Text("${usdc(it)} available to borrow for this request") }
                    if (suggestedRedeem != null || suggestedBorrow != null) {
                        Text("After redemption or borrowing, move the confirmed USDC to Spending.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (moveFromSavings == null && moveFromCredit == null) {
                        Text("Add USDC to Spending or refresh balances and Kamino liquidity.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!pending && !expired) {
                when {
                    funding.gap == BigInteger.ZERO -> Button(onClick = onPayment, enabled = canReview) { Text("Review payment") }
                    funding.gap == null -> OutlinedButton(onClick = onRefresh, enabled = !state.isLoading) { Text("Refresh balance") }
                    !planning -> FilledTonalButton(onClick = onPlan, enabled = !state.isLoading) { Text("Plan funding") }
                    else -> {
                        moveFromSavings?.let {
                            FilledTonalButton(onClick = { onTransfer("savings", it) }, enabled = canReview) { Text("Move from Savings") }
                        }
                        moveFromCredit?.let {
                            FilledTonalButton(onClick = { onTransfer("credit", it) }, enabled = canReview) { Text("Move from Credit") }
                        }
                        suggestedRedeem?.let {
                            OutlinedButton(onClick = { onRedeem(it) }, enabled = canReview) { Text("Review redemption") }
                        }
                        suggestedBorrow?.let {
                            OutlinedButton(onClick = { onBorrow(it) }, enabled = canReview) { Text("Review borrowing") }
                        }
                        TextButton(onClick = onRefresh, enabled = canReview) { Text("Refresh funding") }
                    }
                }
            }
            TextButton(onClick = onBack, enabled = !state.isLoading) { Text(if (planning) "Back to request" else "All requests") }
            if (!planning && !pending) {
                if (!expired) TextButton(onClick = { confirmDecline = true }, enabled = canReview) { Text("Decline request") }
                TextButton(onClick = onRemove, enabled = !state.isLoading) { Text("Remove from inbox") }
            }
        }
    }
}
