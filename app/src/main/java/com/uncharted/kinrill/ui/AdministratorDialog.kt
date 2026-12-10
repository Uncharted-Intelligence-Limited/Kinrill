package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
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
import com.uncharted.kinrill.WalletUiState

@Composable
internal fun AdministratorDialog(
    state: WalletUiState,
    onClose: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (String, Int) -> Unit,
    onChangeThreshold: (Int) -> Unit,
) {
    val count = state.administrators.size
    val currentThreshold = state.approvalThreshold
    var removal by rememberSaveable { mutableStateOf<String?>(null) }
    val removed = removal?.takeIf { count > 1 && it in state.administrators }
    if (removed != null) {
        val after = currentThreshold.coerceAtMost(count - 1)
        AlertDialog(
            onDismissRequest = { removal = null },
            title = { Text("Remove administrator") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(removed, style = MaterialTheme.typography.bodyMedium)
                    Text("Current approvals required · $currentThreshold\nAfter removal · $after")
                    if (state.limits.any { it.member == removed }) {
                        Text("This wallet has a separate spending allowance. Revoke it from the allowance list to end that access.")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { removal = null }) { Text("Back") } },
            confirmButton = { Button(onClick = { onRemove(removed, after) }) { Text("Review removal") } },
        )
    } else {
        var input by rememberSaveable(currentThreshold) { mutableStateOf(currentThreshold.toString()) }
        val threshold = input.toIntOrNull()?.takeIf { it in 1..count && it != currentThreshold }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Vault administrators") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Metric("Current approvals required", currentThreshold.toString())
                    state.administrators.forEach { wallet ->
                        ListItem(
                            headlineContent = { Text(shorten(wallet)) },
                            supportingContent = if (wallet == state.address) ({ Text("This wallet") }) else null,
                            trailingContent = if (count > 1) ({
                                TextButton(onClick = { removal = wallet }) { Text("Remove ${shorten(wallet)}") }
                            }) else null,
                        )
                    }
                    if (count > 1) OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("New required approvals") },
                        supportingText = { Text("Choose 1 to $count") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    TextButton(onClick = onAdd, enabled = count > 0) { Text("Add co-admin") }
                }
            },
            dismissButton = { TextButton(onClick = onClose) { Text("Done") } },
            confirmButton = {
                if (count > 1) Button(enabled = threshold != null, onClick = { threshold?.let(onChangeThreshold) }) {
                    Text("Review approval change")
                }
            },
        )
    }
}
