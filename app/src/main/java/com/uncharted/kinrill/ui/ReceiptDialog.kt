package com.uncharted.kinrill.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.domain.FamilyReceipt
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ReceiptDialog(receipt: FamilyReceipt, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val explorer = receipt.explorerUrl()
    val shareText = receipt.paymentShareText()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(receipt.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val status = "${receipt.status} · Solana Devnet"
                val amount = receipt.amountText()
                if (amount != null) Metric(status, amount)
                else Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val allowances = receipt.allowances.ifEmpty { listOfNotNull(receipt.allowance) }
                if (allowances.isNotEmpty()) {
                    Text(if (allowances.size == 1) "Spending allowance account" else "Spending allowance accounts",
                        style = MaterialTheme.typography.labelLarge)
                    allowances.forEach { allowance ->
                        SelectionContainer { Text(allowance, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                receipt.activityWallet?.let { wallet ->
                    val label = if (wallet == receipt.contributor) "Contributing wallet" else "Member wallet"
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(wallet, style = MaterialTheme.typography.bodyMedium) }
                }
                receipt.recipient?.let { recipient ->
                    Text("Recipient wallet", style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(recipient, style = MaterialTheme.typography.bodyMedium) }
                }
                (receipt.timestampSeconds ?: receipt.submittedAtSeconds)?.let { timestamp ->
                    val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp * 1_000))
                    Text(if (receipt.timestampSeconds == null) "Submitted $time" else time,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                val signature = receipt.signature
                if (signature != null) {
                    Text("Transaction signature", style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(signature, style = MaterialTheme.typography.bodySmall) }
                } else {
                    Text(if (receipt.status == "Expired") "No matching Devnet transaction was found."
                        else "Waiting to confirm whether the wallet submitted this transaction.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                explorer?.let { TextButton(onClick = { uri.openUri(it) }) { Text("Open Solana Explorer") } }
            }
        },
        dismissButton = { if (shareText != null) TextButton(onClick = onDismiss) { Text("Close") } },
        confirmButton = {
            if (shareText == null) TextButton(onClick = onDismiss) { Text("Close") }
            else Button(onClick = {
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                context.startActivity(Intent.createChooser(share, "Share payment receipt"))
            }) { Text("Share receipt") }
        },
    )
}
