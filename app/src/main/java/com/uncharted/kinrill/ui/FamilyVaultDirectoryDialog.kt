package com.uncharted.kinrill.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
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
                    label = { Text("Vault name") },
                    supportingText = { Text("Saved on this device") },
                    singleLine = true,
                )
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(enabled = name.trim().length <= 40 && name.none(Char::isISOControl), onClick = {
                    onRename(name)
                    naming = false
                }) { Text("Save name") }
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Family vaults") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vaults.forEach { vault ->
                        val selected = vault.address == active
                        ListItem(
                            headlineContent = { Text(vault.name ?: "Family vault", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(shorten(vault.address)) },
                            trailingContent = when {
                                selected -> { { Text("Current", color = MaterialTheme.colorScheme.primary) } }
                                vault.archived -> { { Text("Archived") } }
                                else -> null
                            },
                            modifier = if (selected) Modifier else Modifier.clickable { onSwitch(vault.address) },
                        )
                    }
                    if (current != null) TextButton(onClick = { naming = true }) { Text("Rename current vault") }
                    if (onArchive != null) TextButton(onClick = { archiving = true }) { Text("Archive current vault") }
                    FilledTonalButton(onClick = onCreate) { Text("Create another vault") }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
        )
    }
}
