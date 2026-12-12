package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.data.SavedFamily

@Composable
internal fun FamilyVaultDirectoryDialog(
    vaults: List<SavedFamily>,
    active: String?,
    onSwitch: (String) -> Unit,
    onCreate: () -> Unit,
    onRename: (String) -> Unit,
    onArchive: (() -> Unit)?,
    onClose: () -> Unit,
) {
    var naming by rememberSaveable(active) { mutableStateOf(false) }
    var archiving by rememberSaveable(active) { mutableStateOf(false) }
    val current = vaults.firstOrNull { it.address == active }
    val colors = MaterialTheme.colorScheme

    if (archiving && onArchive != null) {
        AlertDialog(
            onDismissRequest = { archiving = false },
            title = { Text("Archive this vault?") },
            text = { Text("Settle balances and positions, revoke allowances, and resolve proposals first. The vault stays on-chain and can be reopened from this list.") },
            dismissButton = { TextButton(onClick = { archiving = false }) { Text("Cancel") } },
            confirmButton = { TextButton(onClick = { onArchive(); onClose() }) { Text("Archive on this device") } },
        )
    } else if (naming && current != null) {
        var name by rememberSaveable(current.address) { mutableStateOf(current.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Rename vault") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    label = { Text("Vault name") },
                    supportingText = { Text("Saved on this device") },
                    singleLine = true,
                )
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(
                    enabled = name.trim().length <= 40 && name.none(Char::isISOControl),
                    onClick = {
                        onRename(name)
                        naming = false
                    },
                ) { Text("Save name") }
            },
        )
    } else {
        KinrillModalSheet(
            title = "Family vaults",
            onDismiss = onClose,
            headerTrailing = { FilledTonalButton(onClick = onClose) { Text("Done") } },
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    vaults.forEachIndexed { idx, vault ->
                        val selected = vault.address == active
                        val pos = when {
                            vaults.size == 1 -> GroupedPosition.Single
                            idx == 0 -> GroupedPosition.First
                            idx == vaults.lastIndex -> GroupedPosition.Last
                            else -> GroupedPosition.Middle
                        }
                        GroupedSurfaceCard(
                            position = pos,
                            containerColor = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
                            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                            onClick = if (selected) null else ({ onSwitch(vault.address) }),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        vault.name ?: "Family vault",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        shorten(vault.address),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                when {
                                    selected -> Text("Current", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                                    vault.archived -> Text("Archived", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current != null) OutlinedButton(onClick = { naming = true }) { Text("Rename current vault") }
                    if (onArchive != null) TextButton(onClick = { archiving = true }) { Text("Archive current vault") }
                }
                Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text("Create another vault")
                }
            }
        }
    }
}
