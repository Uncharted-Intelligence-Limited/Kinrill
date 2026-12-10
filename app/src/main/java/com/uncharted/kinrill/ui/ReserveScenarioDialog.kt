package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.domain.ReservePortfolio
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.domain.parseAmount
import com.uncharted.kinrill.domain.simulateReserve
import java.math.BigDecimal
import java.math.BigInteger
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

internal fun WalletUiState.reserveHoldings(): Map<String, BigDecimal> = mapOf(
    "USDC" to ((spending ?: BigInteger.ZERO) + (savings ?: BigInteger.ZERO) +
        (savingsSupplied ?: BigInteger.ZERO) + (creditUsdc ?: BigInteger.ZERO)).toBigDecimal(UsdcDecimals),
    "SOL" to ((collateral ?: BigInteger.ZERO) + (liquidSol ?: BigInteger.ZERO)).toBigDecimal(SolDecimals),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReserveScenarioDialog(state: WalletUiState, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val prices = state.priceSnapshot?.prices.orEmpty()
    val uri = LocalUriHandler.current
    val currency = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val priceFormat = remember { NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 6 } }
    val holdings = state.reserveHoldings()
    val initialSol = if (state.liquidSol != null && state.collateral != null) holdings.getValue("SOL").stripTrailingZeros().toPlainString() else ""
    val initialUsdc = if (state.spending != null && state.savingsSupplied != null) holdings.getValue("USDC").stripTrailingZeros().toPlainString() else ""
    var sol by rememberSaveable { mutableStateOf(initialSol) }
    var skr by rememberSaveable { mutableStateOf("0") }
    var totalUsdc by rememberSaveable { mutableStateOf(initialUsdc) }
    var spendableUsdc by rememberSaveable { mutableStateOf(state.spending?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString().orEmpty()) }
    var monthlyUsdc by rememberSaveable { mutableStateOf(state.budget.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString()) }
    var debt by rememberSaveable { mutableStateOf(state.debt?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString().orEmpty()) }
    val solPriceChange = rememberSliderState(steps = 31, trackRange = -80f..80f)
    val skrPriceChange = rememberSliderState(steps = 31, trackRange = -80f..80f)
    var editing by rememberSaveable { mutableStateOf(initialSol.isEmpty() || initialUsdc.isEmpty() || debt.isEmpty()) }
    val result = runCatching {
        val cash = parseAmount(totalUsdc, UsdcDecimals, allowZero = true)
        val spendable = parseAmount(spendableUsdc, UsdcDecimals, allowZero = true)
        require(spendable <= cash) { "Spendable USDC must be within total USDC." }
        val portfolio = ReservePortfolio(
            holdings = mapOf(
                "SOL" to parseAmount(sol, SolDecimals, allowZero = true).toBigDecimal(SolDecimals),
                "SKR" to parseAmount(skr, SolDecimals, allowZero = true).toBigDecimal(SolDecimals),
                "USDC" to cash.toBigDecimal(UsdcDecimals),
            ),
            spendableUsdc = spendable,
            monthlyUsdc = parseAmount(monthlyUsdc, UsdcDecimals),
            debtUsdc = parseAmount(debt, UsdcDecimals, allowZero = true),
        )
        portfolio to simulateReserve(portfolio, prices, mapOf(
            "SOL" to solPriceChange.value.roundToInt(),
            "SKR" to skrPriceChange.value.roundToInt(),
        ))
    }
    val quote = state.priceSnapshot

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reserve scenario") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Explore how SOL and SKR prices affect your family’s monthly purchasing power.")
                result.getOrNull()?.let { (portfolio, scenario) ->
                    Panel {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Metric("At quoted prices", scenario.reference.netUsd?.let(currency::format) ?: "—", Modifier.weight(1f))
                            Metric("After price change", scenario.projected.netUsd?.let(currency::format) ?: "—", Modifier.weight(1f))
                        }
                        scenario.projected.months?.let { Text("${it.toPlainString()} months of reserve coverage") }
                        Text("${formatAmount(portfolio.spendableUsdc)} USDC ready to spend")
                        Text("${formatAmount(scenario.projected.spendingGap)} USDC funding gap", style = MaterialTheme.typography.labelLarge)
                    }
                }
                val scenario = result.getOrNull()?.second
                ShockSlider("SOL", solPriceChange, scenario?.projectedPrices?.get("SOL")?.let(priceFormat::format))
                ShockSlider("SKR", skrPriceChange, scenario?.projectedPrices?.get("SKR")?.let(priceFormat::format))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editing = !editing }) { Text(if (editing) "Hide amounts" else "Edit amounts") }
                    TextButton(onClick = {
                        sol = "5"
                        skr = "5000"
                        totalUsdc = "100"
                        spendableUsdc = "100"
                        monthlyUsdc = "300"
                        debt = "0"
                        solPriceChange.value = 0f
                        skrPriceChange.value = 0f
                    }) { Text("Use example amounts") }
                }
                if (editing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReserveField("SOL held", sol, { sol = it }, Modifier.weight(1f))
                        ReserveField("SKR held", skr, { skr = it }, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReserveField("Total USDC", totalUsdc, { totalUsdc = it }, Modifier.weight(1f))
                        ReserveField("Spendable USDC", spendableUsdc, { spendableUsdc = it }, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReserveField("Monthly plan", monthlyUsdc, { monthlyUsdc = it }, Modifier.weight(1f))
                        ReserveField("USDC debt", debt, { debt = it }, Modifier.weight(1f))
                    }
                }
                result.exceptionOrNull()?.message?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
                val status = when {
                    quote == null || (scenario != null && scenario.projected.netUsd == null) -> "Required reference prices unavailable"
                    quote.stale -> "Stale mainnet reference prices"
                    else -> "Mainnet reference prices"
                }
                Text(status, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text("Scenario only. Exchange fees and slippage are excluded.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        },
        dismissButton = { TextButton(onClick = { uri.openUri("https://www.coingecko.com") }) { Text("Price data by Coingecko") } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShockSlider(asset: String, state: SliderState, projectedPrice: String?) {
    Column {
        val change = state.value.roundToInt()
        val signedChange = if (change > 0) "+$change%" else "$change%"
        Text(listOfNotNull("$asset price $signedChange", projectedPrice).joinToString(" · "), style = MaterialTheme.typography.labelLarge)
        Slider(
            state = state,
            onValueChange = { state.value = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$asset price change" },
            enabled = projectedPrice != null,
        )
    }
}

@Composable
private fun ReserveField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(value, onChange, modifier = modifier, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
