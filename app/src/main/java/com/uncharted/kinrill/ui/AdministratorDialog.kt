package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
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
    val colors = MaterialTheme.colorScheme

    if (removed != null) {
        val after = currentThreshold.coerceAtMost(count - 1)
        AlertDialog(
            onDismissRequest = { removal = null },
            title = { Text("Remove administrator") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(removed, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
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
        KinrillModalSheet(
            title = "Vault administrators",
            onDismiss = onClose,
            headerTrailing = { FilledTonalButton(onClick = onClose) { Text("Done") } },
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExpressiveMetricTile("Current approvals required", currentThreshold.toString(), Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    state.administrators.forEachIndexed { idx, wallet ->
                        val pos = when {
                            state.administrators.size == 1 -> GroupedPosition.Single
                            idx == 0 -> GroupedPosition.First
                            idx == state.administrators.lastIndex -> GroupedPosition.Last
                            else -> GroupedPosition.Middle
                        }
                        GroupedSurfaceCard(position = pos) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(shorten(wallet), style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
                                    if (wallet == state.address) {
                                        Text("This wallet", style = MaterialTheme.typography.bodySmall, color = colors.primary)
                                    }
                                }
                                if (count > 1) {
                                    TextButton(onClick = { removal = wallet }) { Text("Remove ${shorten(wallet)}") }
                                }
                            }
                        }
                    }
                }
                if (count > 1) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        label = { Text("New required approvals") },
                        supportingText = { Text("Choose 1 to $count") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                OutlinedButton(onClick = onAdd, enabled = count > 0, modifier = Modifier.fillMaxWidth()) {
                    Text("Add co-admin")
                }
                if (count > 1) {
                    Button(
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        enabled = threshold != null,
                        onClick = { threshold?.let(onChangeThreshold) },
                    ) { Text("Review approval change") }
                }
            }
        }
    }
}
