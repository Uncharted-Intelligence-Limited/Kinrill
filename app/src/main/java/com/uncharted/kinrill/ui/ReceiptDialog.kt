package com.uncharted.kinrill.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.domain.FamilyReceipt
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ReceiptDialog(receipt: FamilyReceipt, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val explorer = receipt.explorerUrl()
    val shareText = receipt.paymentShareText()
    val failed = receipt.status in setOf("Failed", "Expired")
    val pending = receipt.status in setOf("Awaiting confirmation", "Checking wallet submission")

    KinrillModalSheet(
        title = receipt.title,
        onDismiss = onDismiss,
        headerTrailing = { TextButton(onClick = onDismiss) { Text("Close") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val statusText = "${receipt.status} · Solana Devnet"
            ExpressivePill(
                text = statusText,
                containerColor = when {
                    failed -> colors.errorContainer
                    pending -> colors.tertiaryContainer
                    else -> colors.secondaryContainer
                },
                contentColor = when {
                    failed -> colors.onErrorContainer
                    pending -> colors.onTertiaryContainer
                    else -> colors.onSecondaryContainer
                },
                leadingDotColor = when {
                    failed -> colors.error
                    pending -> colors.tertiary
                    else -> colors.secondary
                },
            )

            receipt.amountText()?.let { amount ->
                ExpressiveCard(cornerRadius = 26.dp, padding = PaddingValues(18.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(receipt.title, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                        Text(amount, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
                        (receipt.timestampSeconds ?: receipt.submittedAtSeconds)?.let { timestamp ->
                            val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp * 1_000))
                            Text(
                                if (receipt.timestampSeconds == null) "Submitted $time" else time,
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } ?: (receipt.timestampSeconds ?: receipt.submittedAtSeconds)?.let { timestamp ->
                val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp * 1_000))
                Text(
                    if (receipt.timestampSeconds == null) "Submitted $time" else time,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            ExpressiveCard(cornerRadius = 24.dp, padding = PaddingValues(16.dp)) {
                val allowances = receipt.allowances.ifEmpty { listOfNotNull(receipt.allowance) }
                if (allowances.isNotEmpty()) {
                    Text(
                        if (allowances.size == 1) "Spending allowance account" else "Spending allowance accounts",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                    )
                    allowances.forEach { allowance ->
                        SelectionContainer {
                            Text(allowance, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                receipt.activityWallet?.let { wallet ->
                    val label = if (wallet == receipt.contributor) "Contributing wallet" else "Member wallet"
                    Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    SelectionContainer {
                        Text(wallet, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                receipt.recipient?.let { recipient ->
                    Text("Recipient wallet", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    SelectionContainer {
                        Text(recipient, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                val signature = receipt.signature
                if (signature != null) {
                    Text("Transaction signature", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    SelectionContainer {
                        Text(signature, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                } else {
                    Text(
                        if (receipt.status == "Expired") "No matching Devnet transaction was found."
                        else "Waiting to confirm whether the wallet submitted this transaction.",
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (shareText != null) {
                Button(
                    modifier = Modifier.weight(1f).height(50.dp),
                    onClick = {
                        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                        context.startActivity(Intent.createChooser(share, "Share payment receipt"))
                    },
                ) { Text("Share receipt") }
            }
            if (explorer != null) {
                FilledTonalButton(
                    modifier = Modifier.weight(1f).height(50.dp),
                    onClick = { uri.openUri(explorer) },
                ) { Text("Open Solana Explorer") }
            }
        }
    }
}
