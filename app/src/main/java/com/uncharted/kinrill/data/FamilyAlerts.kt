package com.uncharted.kinrill.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.uncharted.kinrill.MainActivity
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.calculateCoverage
import com.uncharted.kinrill.domain.formatAmount
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.TimeUnit

private const val channelId = "familyvault-balances"
private const val preferencesId = "familyvault"
private const val monthlySpendingId = 1
private const val creditRiskId = 2
private const val reserveCoverageId = 3
private const val spendingFundingId = 4

object FamilyAlerts {
    fun setEnabled(context: Context, family: String, enabled: Boolean) {
        val preferences = context.getSharedPreferences(preferencesId, Context.MODE_PRIVATE)
        preferences.edit().putBoolean("alerts:$family", enabled).apply()
        val manager = WorkManager.getInstance(context)
        if (enabled) {
            val connection = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = PeriodicWorkRequestBuilder<FamilyAlertWorker>(1, TimeUnit.HOURS)
                .setConstraints(connection).setInputData(workDataOf("family" to family)).build()
            manager.enqueueUniquePeriodicWork("alerts:$family", ExistingPeriodicWorkPolicy.UPDATE, request)
        } else {
            manager.cancelUniqueWork("alerts:$family")
            val notifications = context.getSystemService(NotificationManager::class.java)
            for (id in monthlySpendingId..spendingFundingId) notifications.cancel(family, id)
            notifications.cancel(family.hashCode())
            notifications.cancel("budget-alert:$family".hashCode())
        }
    }
}

class FamilyAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val family = inputData.getString("family") ?: return Result.failure()
        val prefs = applicationContext.getSharedPreferences(preferencesId, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("alerts:$family", false) || !hasPermission()) return Result.success()
        return try {
            val api = FamilyVaultApi()
            val overview = familyBudget(api, family)
            val budget = prefs.cacheSharedBudget(family, overview?.shared)?.amount ?: prefs.monthlyBudget(family)
            val monthly = overview?.monthly
            if (monthly != null && monthly.spend >= budget) notifyBudgetReached(family, prefs, monthly.startsAt)
            val positions = api.positions(family)
            val debt = positions.getString("debt").toBigInteger()
            val ltv = positions.optDouble("protocolLtv")
            val threshold = positions.optDouble("liquidationLtv")
            val creditRisk = when {
                debt.signum() == 0 -> false
                !positions.isNull("oraclePrices") && ltv.isFinite() && threshold.isFinite() && threshold > 0 -> ltv >= threshold * 0.85
                else -> null
            }
            val previous = prefs.getString("risk:$family", "0:0").orEmpty().split(':')
            val hadCreditRisk = previous.getOrNull(0) == "1"
            val hadBudgetRisk = previous.getOrNull(1) == "1"
            fun saveRisks(credit: Boolean, budget: Boolean) {
                prefs.edit().putString("risk:$family", "${if (credit) 1 else 0}:${if (budget) 1 else 0}").apply()
            }
            val creditAlert = creditRisk != true || hadCreditRisk || postNotification(prefs, family, creditRiskId,
                "Collateral buffer is low", "Open Kinrill to review the Kamino position.")
            val savedCreditRisk = creditRisk?.takeIf { creditAlert } ?: hadCreditRisk
            if (creditRisk != null) saveRisks(savedCreditRisk, hadBudgetRisk)

            val budgetRisk = checkReserves(api, family, prefs, budget, monthly, positions)
            val reserveAlert = budgetRisk != true || hadBudgetRisk || postNotification(prefs, family, reserveCoverageId,
                "Family reserves cover less than one month", "Coverage uses CoinGecko reference prices.")
            if (budgetRisk != null && reserveAlert) saveRisks(savedCreditRisk, budgetRisk)
            if (creditRisk == null || budgetRisk == null) Result.retry() else Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private suspend fun familyBudget(api: FamilyVaultApi, family: String): FamilyBudgetSnapshot? =
        try {
            api.familyBudget(family)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

    private fun notifyBudgetReached(family: String, prefs: SharedPreferences, month: Long) {
        val key = "budget-alert:$family"
        if (prefs.getLong(key, 0) == month) return
        if (postNotification(prefs, family, monthlySpendingId, "Monthly spending reached the plan", "Open Kinrill to review confirmed payments.")) {
            prefs.edit().putLong(key, month).apply()
        }
    }

    private suspend fun checkReserves(
        api: FamilyVaultApi, family: String, prefs: SharedPreferences,
        budget: BigInteger, monthly: MonthlySpending?, positions: JSONObject,
    ): Boolean? {
        val snapshot = api.family(family)
        val quote = api.prices()
        if (quote.stale) return null
        val spending = snapshot.getString("spending").toBigInteger()
        val totalUsdc = spending + snapshot.getString("savings").toBigInteger() + snapshot.getString("credit").toBigInteger() +
            positions.getString("supplied").toBigInteger()
        val totalSol = snapshot.getString("liquidSol").toBigInteger() + positions.getString("collateral").toBigInteger()
        val holdings = mapOf("USDC" to totalUsdc.toBigDecimal(UsdcDecimals), "SOL" to totalSol.toBigDecimal(SolDecimals))
        val coverage = calculateCoverage(holdings, quote.prices, positions.getString("debt").toBigInteger(), spending, budget)
        if (monthly != null) {
            val remaining = (budget - monthly.spend).max(BigInteger.ZERO)
            updateSpendingFundingAlert(prefs, family, monthly.startsAt, remaining - spending, coverage.canCover(remaining))
        }
        return coverage.canCover(budget)?.not()
    }

    private fun updateSpendingFundingAlert(
        prefs: SharedPreferences, family: String, month: Long, gap: BigInteger, reservesCoverPlan: Boolean?,
    ) {
        val key = "spending-funding-alert:$family"
        if (gap.signum() <= 0 || reservesCoverPlan == false) {
            prefs.edit().remove(key).apply()
            applicationContext.getSystemService(NotificationManager::class.java).cancel(family, spendingFundingId)
        } else if (reservesCoverPlan == true && prefs.getLong(key, 0) != month &&
            postNotification(prefs, family, spendingFundingId, "Spending vault needs more USDC",
                "${formatAmount(gap)} USDC is needed in Spending. Estimated reserves cover the rest of the monthly plan.")) {
            prefs.edit().putLong(key, month).apply()
        }
    }

    private fun hasPermission() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun postNotification(prefs: SharedPreferences, family: String, id: Int, title: String, detail: String): Boolean {
        if (!prefs.getBoolean("alerts:$family", false) || !hasPermission()) return false
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channelId, "Family balance and credit", NotificationManager.IMPORTANCE_DEFAULT))
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = Intent(applicationContext, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(FamilyLink(FamilyLink.Kind.Family, family).encode()))
        val pending = PendingIntent.getActivity(applicationContext, family.hashCode(), open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val alert = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        manager.notify(family, id, alert)
        return true
    }
}
