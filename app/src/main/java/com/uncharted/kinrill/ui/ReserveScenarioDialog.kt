package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.data.DefaultReferenceCurrency
import com.uncharted.kinrill.data.ReserveLiquidity
import com.uncharted.kinrill.data.referenceMoneyFormatter
import com.uncharted.kinrill.domain.ReservePortfolio
import com.uncharted.kinrill.domain.SkrDecimals
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.domain.parseAmount
import com.uncharted.kinrill.domain.simulateReserve
import java.math.BigDecimal
import java.math.BigInteger
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

internal fun WalletUiState.reserveHoldings(): Map<String, BigDecimal> = mapOf(
    "USDC" to ((spending ?: BigInteger.ZERO) + (savings ?: BigInteger.ZERO) +
        (savingsSupplied ?: BigInteger.ZERO) + (creditUsdc ?: BigInteger.ZERO)).toBigDecimal(UsdcDecimals),
    "SOL" to ((collateral ?: BigInteger.ZERO) + (liquidSol ?: BigInteger.ZERO)).toBigDecimal(SolDecimals),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReserveScenarioDialog(state: WalletUiState, onRefreshLiquidity: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val code = state.referenceCurrency
    val quote = state.priceSnapshot
    val prices = quote?.forCurrency(code).orEmpty()
    val currency = remember(code) { referenceMoneyFormatter(code) }
    val priceFormat = remember(code) { referenceMoneyFormatter(code, tokenPrice = true) }
    val holdings = state.reserveHoldings()
    val initialSol = if (state.liquidSol != null && state.collateral != null) holdings.getValue("SOL").stripTrailingZeros().toPlainString() else ""
    val initialUsdc = if (state.spending != null && state.savings != null && state.creditUsdc != null && state.savingsSupplied != null) {
        holdings.getValue("USDC").stripTrailingZeros().toPlainString()
    } else ""
    var sol by rememberSaveable { mutableStateOf(initialSol) }
    var liquidSol by rememberSaveable { mutableStateOf(state.liquidSol?.toBigDecimal(SolDecimals)?.stripTrailingZeros()?.toPlainString() ?: "0") }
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
                "SKR" to parseAmount(skr, SkrDecimals, allowZero = true).toBigDecimal(SkrDecimals),
                "USDC" to cash.toBigDecimal(UsdcDecimals),
            ),
            spendableUsdc = spendable,
            monthlyUsdc = parseAmount(monthlyUsdc, UsdcDecimals),
            debtUsdc = parseAmount(debt, UsdcDecimals, allowZero = true),
            liquidSol = parseAmount(liquidSol, SolDecimals, allowZero = true).toBigDecimal(SolDecimals),
        )
        portfolio to simulateReserve(portfolio, prices, mapOf(
            "SOL" to solPriceChange.value.roundToInt(),
            "SKR" to skrPriceChange.value.roundToInt(),
        ))
    }

    KinrillModalSheet(
        title = "Reserve scenario",
        subtitle = "Use mainnet prices to explore purchasing power",
        onDismiss = onDismiss,
        headerTrailing = {
            FilledTonalButton(onClick = onDismiss) { Text("Done") }
        },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            result.getOrNull()?.let { (portfolio, scenario) ->
                val projectedLower = scenario.projected.netValue != null && scenario.reference.netValue != null &&
                    scenario.projected.netValue < scenario.reference.netValue
                ExpressiveCard(cornerRadius = 24.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressiveMetricTile("At quoted prices", scenario.reference.netValue?.let(currency::format) ?: "—", Modifier.weight(1f))
                        ExpressiveMetricTile(
                            "After price change",
                            scenario.projected.netValue?.let(currency::format) ?: "—",
                            Modifier.weight(1f),
                            valueColor = if (projectedLower) colors.error else colors.secondary,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        scenario.projected.months?.let {
                            ExpressivePill("${it.toPlainString()} months of reserve coverage")
                        }
                        ExpressivePill(
                            "${formatAmount(portfolio.spendableUsdc)} USDC ready to spend",
                            colors.surfaceContainer,
                            colors.onSurface,
                        )
                        ExpressivePill(
                            "${formatAmount(scenario.projected.spendingGap)} USDC funding gap",
                            if (scenario.projected.spendingGap.signum() > 0) colors.errorContainer else colors.secondaryContainer,
                            if (scenario.projected.spendingGap.signum() > 0) colors.onErrorContainer else colors.onSecondaryContainer,
                        )
                    }
                }
            }

            Text(
                "Use mainnet prices to explore the purchasing power of Devnet and hypothetical balances.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            val scenario = result.getOrNull()?.second
            ExpressiveCard(cornerRadius = 24.dp) {
                ShockSlider("SOL", solPriceChange, scenario?.projectedPrices?.get("SOL")?.let(priceFormat::format))
                ShockSlider("SKR", skrPriceChange, scenario?.projectedPrices?.get("SKR")?.let(priceFormat::format))
            }
            if (scenario != null && scenario.conversions.isNotEmpty()) {
                ExpressiveCard(cornerRadius = 24.dp) {
                    Text("Conversion estimate", style = MaterialTheme.typography.titleMedium)
                    if (quote?.stale == true) {
                        Text("Uses saved quotes", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    val gap = scenario.projected.spendingGap
                    scenario.conversions.forEach { (asset, estimate) ->
                        Text(
                            if (estimate.usdcValue >= gap) {
                                val units = estimate.neededUnits.stripTrailingZeros().toPlainString()
                                "$units $asset to cover the gap"
                            } else "${usdc(estimate.usdcValue)} from available $asset",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (scenario.conversions.values.none { it.usdcValue >= gap }) {
                        scenario.gapAfterConversion?.let { remaining ->
                            Text(
                                if (remaining.signum() > 0) "${usdc(remaining)} still unfunded"
                                else "Combined reserves cover the gap at these prices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { editing = !editing }) { Text(if (editing) "Hide amounts" else "Edit amounts") }
                TextButton(onClick = {
                    sol = "5"
                    liquidSol = "5"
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
                    ReserveField("Liquid SOL", liquidSol, { liquidSol = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReserveField("SKR held", skr, { skr = it }, Modifier.weight(1f))
                    ReserveField("Total USDC", totalUsdc, { totalUsdc = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReserveField("Spendable USDC", spendableUsdc, { spendableUsdc = it }, Modifier.weight(1f))
                    ReserveField("Monthly plan", monthlyUsdc, { monthlyUsdc = it }, Modifier.weight(1f))
                }
                ReserveField("USDC debt", debt, { debt = it }, Modifier.fillMaxWidth())
            }
            result.exceptionOrNull()?.message?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            val status = when {
                quote == null || prices.isEmpty() || (scenario != null && scenario.projected.netValue == null) ->
                    "Required $code reference prices unavailable"
                quote.stale -> "Saved mainnet prices · $code"
                else -> "Mainnet reference prices · $code"
            }
            Text(status, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text("Exchange fees and slippage are excluded.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            ReserveLiquidityPanel(state.reserveLiquidity, state.liquidityLoading, onRefreshLiquidity)
            CoinGeckoAttribution()
        }
    }
}

@Composable
private fun ReserveLiquidityPanel(markets: Map<String, ReserveLiquidity>, loading: Boolean, onRefresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val uri = LocalUriHandler.current
    val dollars = remember { referenceMoneyFormatter(DefaultReferenceCurrency) }
    val date = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    ExpressiveCard(cornerRadius = 24.dp) {
        Text("Mainnet USDC pools", style = MaterialTheme.typography.titleMedium)
        Text(
            "Largest direct USDC pool by liquidity in each asset’s top pool results.",
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        listOf("SOL", "SKR").forEachIndexed { index, asset ->
            if (index != 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
            Text("$asset / USDC", style = MaterialTheme.typography.titleSmall)
            val market = markets[asset]
            val pool = market?.pool
            if (pool != null) {
                pool.dexName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
                Metric("Pool liquidity · USD", dollars.format(pool.liquidityUsd))
                pool.volumeUsd?.let { Text("${dollars.format(it)} traded in 24 hours", style = MaterialTheme.typography.bodySmall, color = muted) }
                TextButton(onClick = { uri.openUri("https://www.geckoterminal.com/solana/pools/${pool.address}") }) { Text("View $asset pool") }
            } else {
                val message = when {
                    market != null -> "No direct USDC pool in these results."
                    loading -> "Checking pool liquidity…"
                    else -> "Pool data unavailable."
                }
                Text(message, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            if (market != null) {
                val status = if (market.stale) "Saved pool data" else "Fetched"
                Text("$status · ${date.format(Date(market.fetchedAt))}", style = MaterialTheme.typography.labelSmall, color = muted)
            }
        }
        Text(
            "Liquidity values include both assets in a pool. Swap prices and fees depend on the trade.",
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            markets.values.map { it.source }.distinct().forEach { source ->
                TextButton(onClick = { uri.openUri(source.website) }) { Text("Pool data by ${source.title}") }
            }
            TextButton(onClick = onRefresh, enabled = !loading) { Text("Refresh pools") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShockSlider(asset: String, state: SliderState, projectedPrice: String?) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val change = state.value.roundToInt()
        val signedChange = if (change > 0) "+$change%" else "$change%"
        Text(
            listOfNotNull("$asset price $signedChange", projectedPrice).joinToString(" · "),
            style = MaterialTheme.typography.labelLarge,
            color = when {
                change < 0 -> colors.error
                change > 0 -> colors.secondary
                else -> colors.onSurface
            },
        )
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
    OutlinedTextField(
        value, onChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
