package com.uncharted.kinrill.ui

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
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
internal fun WalletDetails(
    state: WalletUiState,
    onCurrency: () -> Unit,
    onSwitchWallet: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val address = state.address

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (address == null) {
            ExpressiveCard(cornerRadius = 24.dp) {
                Text("Connect a Mobile Wallet Adapter wallet on Solana Devnet.", color = muted)
            }
        } else {
            ExpressiveCard(cornerRadius = 24.dp) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExpressivePill(
                        text = "Devnet wallet",
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        leadingDotColor = colors.secondary,
                    )
                    FilledTonalButton(onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Devnet wallet address", address)))
                        }
                    }) { Text("Copy address") }
                }
                Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerLow) {
                    Text(
                        text = address,
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                Text("Devnet wallet funds", style = MaterialTheme.typography.titleMedium)
                val funds = state.walletFunds
                if (funds == null) {
                    Text(if (state.walletFundsLoading) "Checking wallet balances…" else "Wallet balances unavailable.", color = muted)
                } else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val columns = if (maxWidth >= 232.dp * LocalDensity.current.fontScale) 2 else 1
                        FlowRow(
                            maxItemsInEachRow = columns,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ExpressiveMetricTile("SOL for fees", formatAmount(funds.solLamports, SolDecimals), Modifier.weight(1f))
                            ExpressiveMetricTile("Circle test USDC", formatAmount(funds.usdc), Modifier.weight(1f))
                        }
                    }
                    if (funds.solLamports.signum() == 0) Text("Get test SOL before signing a transaction.", color = colors.error)
                    if (funds.usdcFrozen) Text("This USDC account is frozen.", color = colors.error)
                    if (state.walletFundsLoading) Text("Refreshing balances…", color = muted)
                }
                Text(
                    "SOL pays network fees and account rent. Allowance payments use USDC from the family vault.",
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConnectedActionItem("SOL faucet", 0, 3, { links.openUri("https://faucet.solana.com/") }, Modifier.weight(1f))
                    ConnectedActionItem("USDC faucet", 1, 3, { links.openUri("https://faucet.circle.com/") }, Modifier.weight(1f))
                    ConnectedActionItem("Refresh balances", 2, 3, onRefresh, Modifier.weight(1f), enabled = !state.walletFundsLoading)
                }
            }
        }
        FilledTonalButton(onClick = onCurrency, modifier = Modifier.fillMaxWidth()) {
            Text("Currency · ${state.referenceCurrency}")
        }
        state.accounts.filter { it != address }.forEach { account ->
            OutlinedButton(onClick = { onSwitchWallet(account) }, modifier = Modifier.fillMaxWidth()) {
                Text("Switch to ${shorten(account)}")
            }
        }
    }
}
