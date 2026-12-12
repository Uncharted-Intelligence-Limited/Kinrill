package com.uncharted.kinrill.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.domain.PaymentRequestPhase
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import com.uncharted.kinrill.domain.SentPaymentCheck
import com.uncharted.kinrill.domain.SentPaymentRequest
import com.uncharted.kinrill.domain.paymentFunding
import com.uncharted.kinrill.ui.theme.LocalKinrillColors
import java.math.BigInteger
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaymentRequestList(
    state: WalletUiState,
    onOpen: (String) -> Unit,
    onSwipeDecline: (String) -> Unit = {},
    onSync: () -> Unit,
    onAlerts: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalKinrillColors.current
    val haptic = LocalHapticFeedback.current
    ExpressiveCard(
        containerColor = if (state.paymentRequests.isNotEmpty()) colors.tertiaryContainer else colors.surfaceContainerLowest,
        contentColor = if (state.paymentRequests.isNotEmpty()) colors.onTertiaryContainer else colors.onSurface,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Payment requests", style = MaterialTheme.typography.titleLarge)
            if (state.paymentRequests.isNotEmpty()) {
                ExpressivePill(
                    text = "${state.paymentRequests.size} open",
                    containerColor = colors.tertiary,
                    contentColor = colors.onTertiary,
                )
            }
        }
        state.paymentRequests.forEachIndexed { idx, entry ->
            val request = entry.approval
            val expired = request.expires <= System.currentTimeMillis() / 1000
            val pending = entry.id in state.pendingPaymentRequestIds
            val status = when {
                pending -> "Awaiting confirmation"
                expired -> "Expired"
                else -> shorten(request.requester)
            }
            val pos = when {
                state.paymentRequests.size == 1 -> GroupedPosition.Single
                idx == 0 -> GroupedPosition.First
                idx == state.paymentRequests.lastIndex -> GroupedPosition.Last
                else -> GroupedPosition.Middle
            }
            val dismissState = rememberSwipeToDismissBoxState()
            LaunchedEffect(dismissState.currentValue) {
                when (dismissState.currentValue) {
                    SwipeToDismissBoxValue.StartToEnd -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (!state.isLoading) onOpen(entry.id)
                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                    }
                    SwipeToDismissBoxValue.EndToStart -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (!state.isLoading && !expired && !pending) onSwipeDecline(entry.id)
                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                    }
                    SwipeToDismissBoxValue.Settled -> Unit
                }
            }
            SwipeToDismissBox(
                state = dismissState,
                enableDismissFromStartToEnd = !state.isLoading,
                enableDismissFromEndToStart = !state.isLoading && !expired && !pending,
                backgroundContent = {
                    val shape = groupedCardShape(pos)
                    val isApprove = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd
                    val bg = if (isApprove) colors.secondary else colors.error
                    val fg = if (isApprove) colors.onSecondary else colors.onError
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(shape)
                            .background(bg)
                            .padding(horizontal = 18.dp),
                        contentAlignment = if (isApprove) Alignment.CenterStart else Alignment.CenterEnd,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                if (isApprove) KinrillIcons.Check else KinrillIcons.Close,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(if (isApprove) "Open" else "Decline", style = MaterialTheme.typography.labelLarge, color = fg)
                        }
                    }
                },
                content = {
                    GroupedSurfaceCard(
                        position = pos,
                        containerColor = colors.surfaceContainerLowest,
                        contentColor = colors.onSurface,
                        onClick = if (!state.isLoading) ({ onOpen(entry.id) }) else null,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${usdc(request.amount)} · $status", style = MaterialTheme.typography.titleMedium)
                                Text("To ${shorten(request.recipient)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                if (request.creditRequested) {
                                    ExpressivePill("Credit requested", ext.warningContainer, ext.onWarningContainer)
                                }
                            }
                            Icon(KinrillIcons.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                },
            )
        }
        if (state.paymentInboxLoading) ExpressiveIndeterminateWavyProgress()
        if (state.address != null) {
            when {
                state.paymentInboxError -> Text("Couldn't refresh shared requests. Try again.", color = colors.error)
                !state.paymentInboxEnabled -> Text(
                    "Sign to read this family’s shared requests for one hour.",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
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
            if (!state.paymentRequestAlertsEnabled) {
                Text(
                    "Sign for seven days of periodic Android request alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun SentPaymentRequestList(entries: List<SentPaymentRequest>, onOpen: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Sent payment requests", style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            entries.forEachIndexed { idx, entry ->
                val request = entry.approval
                val expiry = remember(request.expires) { requestExpiry(request.expires) }
                val pos = when {
                    entries.size == 1 -> GroupedPosition.Single
                    idx == 0 -> GroupedPosition.First
                    idx == entries.lastIndex -> GroupedPosition.Last
                    else -> GroupedPosition.Middle
                }
                GroupedSurfaceCard(position = pos, onClick = { onOpen(entry.id) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExpressiveShapeBadge(
                            kind = BadgeShapeKind.Burst,
                            containerColor = colors.tertiaryContainer,
                            contentColor = colors.onTertiaryContainer,
                            size = 40.dp,
                        ) {
                            Icon(KinrillIcons.ArrowUpRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(usdc(request.amount), style = MaterialTheme.typography.titleMedium)
                            val detail = if (entry.withdrawn) "Withdrawn" else expiry
                            Text("To ${shorten(request.recipient)} · $detail", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        Icon(KinrillIcons.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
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
    val colors = MaterialTheme.colorScheme
    val ext = LocalKinrillColors.current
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

    KinrillModalSheet(
        title = "Your payment request",
        onDismiss = onClose,
        headerTrailing = { TextButton(onClick = onClose) { Text("Close") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveCard(cornerRadius = 24.dp) {
                Metric("Amount requested", usdc(approval.amount))
                Text("Recipient ${approval.recipient}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                if (approval.creditRequested) {
                    ExpressivePill("Credit requested", ext.warningContainer, ext.onWarningContainer)
                }
                Text(
                    if (isWithdrawn) PaymentRequestPhase.Withdrawn.label else status?.phase?.label ?: "Checking request status…",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primary,
                )
                if (busy) ExpressiveIndeterminateWavyProgress()
                current?.withdrawalError?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.error)
                }
                if (approval.sharedWithAdmins && !isClosed) {
                    Text(
                        if (entry.inboxDelivered) "Delivered to the family inbox" else "Inbox delivery pending",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (!isClosed) Text("Share link expires $expiry", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                status?.proposal?.let { proposal ->
                    OutlinedButton(onClick = { uri.openUri("https://explorer.solana.com/address/$proposal?cluster=devnet") }) {
                        Text("Open proposal")
                    }
                }
                if (!isClosed) OutlinedButton(onClick = onRefresh, enabled = status != null && !busy) { Text("Refresh status") }
                if (approval.sharedWithAdmins && !entry.inboxDelivered && canShare) {
                    FilledTonalButton(onClick = onRetryDelivery, enabled = !busy) { Text("Retry inbox delivery") }
                }
                if (canWithdraw) {
                    TextButton(
                        onClick = { confirmWithdrawal = true },
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                    ) { Text("Withdraw request") }
                }
            }
        }
        if (canShare) {
            Button(onClick = onShare, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Share original request")
            }
        }
    }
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
    val colors = MaterialTheme.colorScheme
    val ext = LocalKinrillColors.current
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

    ExpressiveCard(cornerRadius = 28.dp) {
        Text(if (planning) "Fund requested payment" else "Requested family payment", style = MaterialTheme.typography.titleLarge)
        Metric("Amount requested", usdc(request.amount))
        Text("From ${shorten(request.requester)}", style = MaterialTheme.typography.bodyMedium)
        Text("Recipient ${request.recipient}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
        if (request.creditRequested) {
            ExpressivePill("The member asked to use family credit.", ext.warningContainer, ext.onWarningContainer)
        }
        when {
            pending -> ExpressivePill("Awaiting proposal confirmation", colors.tertiaryContainer, colors.onTertiaryContainer)
            expired -> ExpressivePill("Request expired", colors.errorContainer, colors.onErrorContainer)
            funding.gap == null -> Text("Spending balance unavailable", color = colors.onSurfaceVariant)
            funding.gap.signum() == 0 -> Text("Spending covers this request. The normal family approval threshold applies.")
            else -> {
                Text("${usdc(funding.gap)} needed in Spending", color = colors.error, fontWeight = FontWeight.Bold)
                if (planning) {
                    moveFromSavings?.let { Text("${usdc(it)} available to move from Savings") }
                    moveFromCredit?.let { Text("${usdc(it)} available to move from Credit") }
                    suggestedRedeem?.let { Text("Up to ${usdc(it)} to request from Kamino Savings") }
                    suggestedBorrow?.let { Text("${usdc(it)} available to borrow for this request") }
                    if (suggestedRedeem != null || suggestedBorrow != null) {
                        Text(
                            "After redemption or borrowing, move the confirmed USDC to Spending.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else if (moveFromSavings == null && moveFromCredit == null) {
                        Text(
                            "Add USDC to Spending or refresh balances and Kamino liquidity.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
