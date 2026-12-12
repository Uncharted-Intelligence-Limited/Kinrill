package com.uncharted.kinrill.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.data.DefaultReferenceCurrency
import com.uncharted.kinrill.data.referenceMoneyFormatter
import com.uncharted.kinrill.domain.LiquidationRisk
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.estimateCreditScenario
import com.uncharted.kinrill.domain.liquidationRisk
import com.uncharted.kinrill.domain.parseAmount
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CreditPositionRisk(market: JSONObject?) {
    val ltv = market?.optString("protocolLtv")?.toBigDecimalOrNull()
    val threshold = market?.optString("liquidationLtv")?.toBigDecimalOrNull()
    val risk = if (market?.optJSONObject("oraclePrices") == null) null else liquidationRisk(ltv, threshold)
    val colors = MaterialTheme.colorScheme
    if (risk == null || ltv == null || threshold == null) {
        Text("Kamino position risk is unavailable. Refresh market to check it.", color = colors.onSurfaceVariant)
        return
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (risk == LiquidationRisk.BelowWarning) colors.secondaryContainer else colors.errorContainer,
        contentColor = if (risk == LiquidationRisk.BelowWarning) colors.onSecondaryContainer else colors.onErrorContainer,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(risk.label, style = MaterialTheme.typography.titleSmall)
            Text(
                "Kamino LTV ${percent(ltv.toDouble())} · Liquidation threshold ${percent(threshold.toDouble())}",
                style = MaterialTheme.typography.bodyMedium,
            )
            market.optLong("chainTime").takeIf { it > 0 }?.let { timestamp ->
                val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp * 1_000))
                Text("Devnet oracle snapshot · $date", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun CreditPlanDialog(state: WalletUiState, onDismiss: () -> Unit) {
    val quotes = state.priceSnapshot
    val quoteSol = quotes?.prices?.get("SOL")?.takeIf { it.signum() > 0 }
    val quoteUsdc = quotes?.prices?.get("USDC")?.takeIf { it.signum() > 0 }
    val marketSolPrice = quoteSol?.setScale(6, RoundingMode.HALF_UP)?.input()
    val marketThreshold = state.market?.optString("liquidationLtv")?.toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 && it <= BigDecimal.ONE }
    val marketFactor = state.market?.optString("borrowFactor")?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    val marketInputs = quoteSol != null && quoteUsdc != null && marketThreshold != null && marketFactor != null
    val startingCollateral = state.collateral?.takeIf { it.signum() > 0 }?.toBigDecimal(SolDecimals)
    val startingDebt = state.debt?.toBigDecimal(UsdcDecimals)
    var example by rememberSaveable { mutableStateOf(!marketInputs || startingCollateral == null || startingDebt == null) }
    var collateral by rememberSaveable { mutableStateOf(if (example) "20" else startingCollateral?.input().orEmpty()) }
    var debt by rememberSaveable { mutableStateOf(if (example) "400" else startingDebt?.input().orEmpty()) }
    var solPrice by rememberSaveable { mutableStateOf(if (example) "100" else marketSolPrice.orEmpty()) }
    val usdcPrice = if (example) BigDecimal.ONE else quoteUsdc
    val threshold = if (example) BigDecimal("0.8") else marketThreshold
    val borrowFactor = if (example) BigDecimal.ONE else marketFactor
    val estimate = if (usdcPrice != null && threshold != null && borrowFactor != null) runCatching {
        estimateCreditScenario(
            parseAmount(collateral, SolDecimals).toBigDecimal(SolDecimals),
            parseAmount(debt, UsdcDecimals, allowZero = true).toBigDecimal(UsdcDecimals),
            parseAmount(solPrice, UsdcDecimals).toBigDecimal(UsdcDecimals),
            usdcPrice, threshold, borrowFactor, BigDecimal.ZERO,
        )
    }.getOrNull() else null
    val usd = remember { referenceMoneyFormatter(DefaultReferenceCurrency) }
    val usdPrice = remember { referenceMoneyFormatter(DefaultReferenceCurrency, tokenPrice = true) }
    val colors = MaterialTheme.colorScheme

    KinrillModalSheet(
        title = "Plan SOL-backed borrowing",
        subtitle = if (example) "Example market inputs" else "Kamino Devnet settings · CoinGecko USDC price",
        onDismiss = onDismiss,
        headerTrailing = { FilledTonalButton(onClick = onDismiss) { Text("Done") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!example && quotes?.stale == true) {
                Text("Using saved CoinGecko prices.", color = colors.onSurfaceVariant)
            }
            if (threshold != null && borrowFactor != null && usdcPrice != null) {
                Text(
                    "Liquidation threshold ${percent(threshold.toDouble())} · Borrow factor ${borrowFactor.stripTrailingZeros().toPlainString()}×",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Text("USDC price ${usdPrice.format(usdcPrice)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (!example) CoinGeckoAttribution()
            CreditPlanField("SOL collateral", collateral) { collateral = it }
            CreditPlanField("Total USDC debt", debt) { debt = it }
            CreditPlanField("SOL price (USD)", solPrice) { solPrice = it }
            if (estimate != null) {
                ExpressiveCard(cornerRadius = 24.dp) {
                    if (threshold != null) {
                        CreditHealthGauge(ltv = estimate.adjustedLtv.toFloat(), liquidationThreshold = threshold.toFloat())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressiveMetricTile("Estimated collateral value", usd.format(estimate.collateralUsd), Modifier.weight(1f))
                        ExpressiveMetricTile("Risk-adjusted LTV", percent(estimate.adjustedLtv.toDouble()), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressiveMetricTile("Estimated liquidation buffer", usd.format(estimate.liquidationBufferUsd), Modifier.weight(1f))
                        estimate.estimatedLiquidationSolUsd?.let {
                            ExpressiveMetricTile("Estimated liquidation price", "${usdPrice.format(it)} per SOL", Modifier.weight(1f))
                        }
                    }
                    val risk = liquidationRisk(estimate.adjustedLtv, threshold)
                    risk?.let {
                        ExpressivePill(
                            text = it.label,
                            containerColor = if (it == LiquidationRisk.BelowWarning) colors.secondaryContainer else colors.errorContainer,
                            contentColor = if (it == LiquidationRisk.BelowWarning) colors.onSecondaryContainer else colors.onErrorContainer,
                        )
                    }
                }
            } else {
                Text(
                    if (example || marketInputs) "Enter a positive collateral amount and SOL price, and a nonnegative USDC debt."
                    else "Market inputs are unavailable. Load the example or refresh the market.",
                    color = colors.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    example = true
                    collateral = "20"
                    debt = "400"
                    solPrice = "100"
                }) { Text("Load example") }
                if (marketInputs) {
                    TextButton(onClick = {
                        example = false
                        solPrice = marketSolPrice.orEmpty()
                    }) { Text("Use market inputs") }
                }
            }
            Text(
                "This scenario holds debt and rates fixed. Kamino uses its Devnet oracles and current position to determine borrowing and liquidation.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CreditPlanField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

private fun BigDecimal.input() = stripTrailingZeros().toPlainString()

private val LiquidationRisk.label: String
    get() = when (this) {
        LiquidationRisk.BelowWarning -> "Below the collateral warning level"
        LiquidationRisk.LowBuffer -> "Collateral buffer is low"
        LiquidationRisk.AtThreshold -> "At or above the liquidation threshold"
    }
