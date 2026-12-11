package com.uncharted.kinrill.ui

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.formatAmount
import kotlinx.coroutines.launch

@Composable
internal fun WalletSetupDialog(onDismiss: () -> Unit) {
    val links = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set up a Devnet wallet") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Install a Solana wallet that supports Mobile Wallet Adapter and Devnet, then return to Kinrill to connect.")
                Text("On a Seeker, set up Seed Vault Wallet. On an emulator, use Solana Mobile’s test wallet.")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        confirmButton = {
            TextButton(onClick = {
                links.openUri("https://docs.solanamobile.com/get-started/development-setup#install-a-development-wallet-app")
            }) { Text("Wallet setup guide") }
        },
    )
}

@Composable
internal fun WalletDetails(state: WalletUiState, onCurrency: () -> Unit, onSwitchWallet: (String) -> Unit, onRefresh: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val address = state.address

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(address ?: "Connect a Mobile Wallet Adapter wallet on Solana Devnet.")
        if (address != null) {
            TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Devnet wallet address", address))) } }) {
                Text("Copy address")
            }
            Panel {
                Text("Devnet wallet funds", style = MaterialTheme.typography.titleMedium)
                val funds = state.walletFunds
                if (funds == null) {
                    Text(if (state.walletFundsLoading) "Checking wallet balances…" else "Wallet balances unavailable.", color = muted)
                } else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val gap = 8.dp
                        val columnWidth = with(LocalDensity.current) {
                            ((maxWidth.roundToPx() - gap.roundToPx()).coerceAtLeast(0) / 2).toDp()
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Metric("SOL for fees", formatAmount(funds.solLamports, SolDecimals), Modifier.widthIn(min = columnWidth))
                            Metric("Circle test USDC", formatAmount(funds.usdc), Modifier.widthIn(min = columnWidth))
                        }
                    }
                    if (funds.solLamports.signum() == 0) Text("Get test SOL before signing a transaction.", color = colors.error)
                    if (funds.usdcFrozen) Text("This USDC account is frozen.", color = colors.error)
                    if (state.walletFundsLoading) Text("Refreshing balances…", color = muted)
                }
                Text("SOL pays network fees and account rent. Allowance payments use USDC from the family vault.",
                    style = MaterialTheme.typography.bodySmall, color = muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { links.openUri("https://faucet.solana.com/") }) { Text("SOL faucet") }
                    TextButton(onClick = { links.openUri("https://faucet.circle.com/") }) { Text("USDC faucet") }
                    TextButton(onClick = onRefresh, enabled = !state.walletFundsLoading) { Text("Refresh balances") }
                }
            }
        }
        TextButton(onClick = onCurrency) { Text("Currency · ${state.referenceCurrency}") }
        state.accounts.filter { it != address }.forEach { account ->
            OutlinedButton(onClick = { onSwitchWallet(account) }) { Text("Switch to ${shorten(account)}") }
        }
    }
}
