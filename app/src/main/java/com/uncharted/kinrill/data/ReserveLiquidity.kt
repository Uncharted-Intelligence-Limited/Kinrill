package com.uncharted.kinrill.data

import java.math.BigDecimal

internal const val ReserveLiquidityMaxAgeMillis = 30 * 60_000L

enum class LiquiditySource(val title: String, val website: String) {
    CoinGecko("Coingecko", "https://www.coingecko.com"),
    GeckoTerminal("GeckoTerminal", "https://www.geckoterminal.com"),
}

data class ReservePool(
    val address: String,
    val liquidityUsd: BigDecimal,
    val volumeUsd: BigDecimal?,
    val dexName: String?,
)

data class ReserveLiquidity(val pool: ReservePool?, val fetchedAt: Long, val stale: Boolean, val source: LiquiditySource)
