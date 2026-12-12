package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
    val colors = MaterialTheme.colorScheme
    val currencies = (available + DefaultReferenceCurrency).mapNotNull(::referenceCurrency)
        .sortedWith(compareBy({ it.currencyCode != DefaultReferenceCurrency }, { it.displayName }))
        .filter { it.currencyCode.contains(search, ignoreCase = true) || it.displayName.contains(search, ignoreCase = true) }

    KinrillModalSheet(
        title = "Reference currency",
        onDismiss = onClose,
        headerTrailing = { TextButton(onClick = onClose) { Text("Close") } },
    ) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(),
            label = { Text("Search currencies") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
        )
        if (currencies.isEmpty()) Text("No matching currency with available quotes.", color = colors.onSurfaceVariant)
        LazyColumn(
            Modifier.heightIn(max = 390.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(currencies, key = { _, item -> item.currencyCode }) { idx, currency ->
                val isSelected = currency.currencyCode == selected
                val pos = when {
                    currencies.size == 1 -> GroupedPosition.Single
                    idx == 0 -> GroupedPosition.First
                    idx == currencies.lastIndex -> GroupedPosition.Last
                    else -> GroupedPosition.Middle
                }
                GroupedSurfaceCard(
                    position = pos,
                    containerColor = if (isSelected) colors.primaryContainer else colors.surfaceContainerLowest,
                    contentColor = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(currency.currencyCode) })
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Column(Modifier.weight(1f)) {
                            Text(currency.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(currency.currencyCode, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CoinGeckoAttribution() {
    val uri = LocalUriHandler.current
    TextButton(onClick = { uri.openUri("https://www.coingecko.com") }) { Text("Price data by Coingecko") }
}
