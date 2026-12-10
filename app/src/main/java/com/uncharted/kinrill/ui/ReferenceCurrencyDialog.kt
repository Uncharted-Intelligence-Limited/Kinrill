package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.data.DefaultReferenceCurrency
import com.uncharted.kinrill.data.referenceCurrency

@Composable
internal fun ReferenceCurrencyDialog(
    selected: String,
    available: Set<String>,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val search = query.trim()
    val currencies = (available + DefaultReferenceCurrency).mapNotNull(::referenceCurrency)
        .sortedWith(compareBy({ it.currencyCode != DefaultReferenceCurrency }, { it.displayName }))
        .filter { it.currencyCode.contains(search, ignoreCase = true) || it.displayName.contains(search, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Reference currency") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search currencies") }, singleLine = true)
                if (currencies.isEmpty()) Text("No matching currency with available quotes.")
                LazyColumn(Modifier.heightIn(max = 390.dp).selectableGroup()) {
                    items(currencies, key = { it.currencyCode }) { currency ->
                        val isSelected = currency.currencyCode == selected
                        ListItem(
                            headlineContent = { Text(currency.displayName) },
                            supportingContent = { Text(currency.currencyCode) },
                            leadingContent = { RadioButton(selected = isSelected, onClick = null) },
                            modifier = Modifier.selectable(selected = isSelected, role = Role.RadioButton,
                                onClick = { onSelect(currency.currencyCode) }),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
internal fun CoinGeckoAttribution() {
    val uri = LocalUriHandler.current
    TextButton(onClick = { uri.openUri("https://www.coingecko.com") }) { Text("Price data by Coingecko") }
}
