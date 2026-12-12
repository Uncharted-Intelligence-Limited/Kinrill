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
import com.uncharted.kinrill.domain.FamilyAlertPage
import com.uncharted.kinrill.domain.IncomingLink
import com.uncharted.kinrill.domain.LiquidationRisk
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.calculateCoverage
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.domain.liquidationRisk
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
private const val proposalVoteId = 5
private val alertLock = Any()

private fun SharedPreferences.alertWallet(family: String) =
    getString("alert-wallet:$family", null)?.takeIf { getBoolean("alerts:$family", false) }

private fun proposalAlertsKey(family: String) = "proposal-alerts:$family"

object FamilyAlerts {
    fun setEnabled(context: Context, family: String, administrator: String?): Unit = synchronized(alertLock) {
        val preferences = context.getSharedPreferences(preferencesId, Context.MODE_PRIVATE)
        val previous = preferences.alertWallet(family)
        preferences.edit().putBoolean("alerts:$family", administrator != null)
            .putString("alert-wallet:$family", administrator).apply {
                if (administrator != previous) remove(proposalAlertsKey(family))
            }.apply()
        val manager = WorkManager.getInstance(context)
        if (administrator != null) {
            if (administrator != previous) clearNotifications(context, family)
            val connection = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = PeriodicWorkRequestBuilder<FamilyAlertWorker>(1, TimeUnit.HOURS)
                .setConstraints(connection).setInputData(workDataOf("family" to family)).build()
            manager.enqueueUniquePeriodicWork("alerts:$family", ExistingPeriodicWorkPolicy.UPDATE, request)
        } else {
            manager.cancelUniqueWork("alerts:$family")
            clearNotifications(context, family)
        }
    }

    internal fun syncAccess(context: Context, family: String, wallet: String, administrators: List<String>): Boolean =
        synchronized(alertLock) {
            val prefs = context.getSharedPreferences(preferencesId, Context.MODE_PRIVATE)
            if (!prefs.getBoolean("alerts:$family", false)) return@synchronized false
            val subscriber = prefs.alertWallet(family)
            when {
                subscriber == null && wallet in administrators -> setEnabled(context, family, wallet)
                subscriber != null && subscriber !in administrators -> setEnabled(context, family, null)
            }
            prefs.alertWallet(family) == wallet
        }

    internal fun clearNotifications(context: Context, family: String) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        for (id in monthlySpendingId..proposalVoteId) notifications.cancel(family, id)
        notifications.cancel(family.hashCode())
        notifications.cancel("budget-alert:$family".hashCode())
    }
}

private data class AlertSubscription(val family: String, val wallet: String)

class FamilyAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val family = inputData.getString("family") ?: return Result.failure()
        val prefs = applicationContext.getSharedPreferences(preferencesId, Context.MODE_PRIVATE)
        val wallet = synchronized(alertLock) {
            prefs.alertWallet(family).also { if (it == null) FamilyAlerts.clearNotifications(applicationContext, family) }
        } ?: return Result.success()
        val subscription = AlertSubscription(family, wallet)
        return try {
            val api = FamilyVaultApi(applicationContext)
            val snapshot = api.family(family)
            val members = snapshot.getJSONArray("administrators")
            if ((0 until members.length()).none { members.getString(it) == wallet }) {
                synchronized(alertLock) {
                    if (prefs.alertWallet(family) == wallet) FamilyAlerts.setEnabled(applicationContext, family, null)
                }
                return Result.success()
            }
            if (!hasPermission()) return Result.success()
            snapshot.optJSONArray("proposals")?.let { proposals ->
                val waiting = proposals.decodeProposals().filter {
                    it.status == "Active" && it.reviewHash != null && wallet !in it.approved && wallet !in it.rejected
                }.map { it.index }.toSet()
                updateProposalAlert(prefs, subscription, waiting)
            }
            val overview = familyBudget(api, family)
            val budget = prefs.cacheSharedBudget(family, overview?.shared)?.amount ?: prefs.monthlyBudget(family)
            val monthly = overview?.monthly
            if (monthly != null && monthly.spend >= budget) notifyBudgetReached(subscription, prefs, monthly.startsAt)
            val positions = api.positions(family)
            val debt = positions.getString("debt").toBigInteger()
            val creditRisk = when {
                debt.signum() == 0 -> false
                !positions.isNull("oraclePrices") -> liquidationRisk(
                    positions.optString("protocolLtv").toBigDecimalOrNull(),
                    positions.optString("liquidationLtv").toBigDecimalOrNull(),
                )?.let { it != LiquidationRisk.BelowWarning }
                else -> null
            }
            val previous = prefs.getString("risk:$family", "0:0").orEmpty().split(':')
            val hadCreditRisk = previous.getOrNull(0) == "1"
            val hadBudgetRisk = previous.getOrNull(1) == "1"
            fun saveRisks(credit: Boolean, budget: Boolean) {
                prefs.edit().putString("risk:$family", "${if (credit) 1 else 0}:${if (budget) 1 else 0}").apply()
            }
            val creditAlert = creditRisk != true || hadCreditRisk || postNotification(prefs, subscription, creditRiskId,
                "Collateral buffer is low", "Open Kinrill to review the Kamino position.")
            val savedCreditRisk = creditRisk?.takeIf { creditAlert } ?: hadCreditRisk
            if (creditRisk != null) saveRisks(savedCreditRisk, hadBudgetRisk)

            val budgetRisk = checkReserves(api, subscription, prefs, budget, monthly, positions, snapshot)
            val reserveAlert = budgetRisk != true || hadBudgetRisk || postNotification(prefs, subscription, reserveCoverageId,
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

    private fun notifyBudgetReached(subscription: AlertSubscription, prefs: SharedPreferences, month: Long) {
        val key = "budget-alert:${subscription.family}"
        if (prefs.getLong(key, 0) == month) return
        if (postNotification(prefs, subscription, monthlySpendingId, "Monthly spending reached the plan", "Open Kinrill to review confirmed payments.")) {
            prefs.edit().putLong(key, month).apply()
        }
    }

    private fun updateProposalAlert(prefs: SharedPreferences, subscription: AlertSubscription, waiting: Set<String>) {
        synchronized(alertLock) {
            val (family, wallet) = subscription
            if (prefs.alertWallet(family) != wallet) return
            val key = proposalAlertsKey(family)
            val seen = prefs.getStringSet(key, emptySet()).orEmpty()
            val newProposals = waiting - seen
            if (waiting.isEmpty()) {
                applicationContext.getSystemService(NotificationManager::class.java).cancel(family, proposalVoteId)
                prefs.edit().remove(key).apply()
            } else if (newProposals.isEmpty() || postNotification(prefs, subscription, proposalVoteId,
                    "Family proposal needs your vote", "Open Kinrill to review pending proposals.")) {
                prefs.edit().putStringSet(key, waiting).apply()
            }
        }
    }

    private suspend fun checkReserves(
        api: FamilyVaultApi, subscription: AlertSubscription, prefs: SharedPreferences,
        budget: BigInteger, monthly: MonthlySpending?, positions: JSONObject, snapshot: JSONObject,
    ): Boolean? {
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
            updateSpendingFundingAlert(prefs, subscription, monthly.startsAt, remaining - spending, coverage.canCover(remaining))
        }
        return coverage.canCover(budget)?.not()
    }

    private fun updateSpendingFundingAlert(
        prefs: SharedPreferences, subscription: AlertSubscription, month: Long, gap: BigInteger, reservesCoverPlan: Boolean?,
    ) {
        val family = subscription.family
        val key = "spending-funding-alert:$family"
        if (gap.signum() <= 0 || reservesCoverPlan == false) {
            synchronized(alertLock) {
                if (prefs.alertWallet(family) == subscription.wallet) {
                    prefs.edit().remove(key).apply()
                    applicationContext.getSystemService(NotificationManager::class.java).cancel(family, spendingFundingId)
                }
            }
        } else if (reservesCoverPlan == true && prefs.getLong(key, 0) != month &&
            postNotification(prefs, subscription, spendingFundingId, "Spending vault needs more USDC",
                "${formatAmount(gap)} USDC is needed in Spending. Estimated reserves cover the rest of the monthly plan.")) {
            prefs.edit().putLong(key, month).apply()
        }
    }

    private fun hasPermission() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun postNotification(
        prefs: SharedPreferences, subscription: AlertSubscription, id: Int, title: String, detail: String,
    ): Boolean = synchronized(alertLock) {
        val (family, wallet) = subscription
        if (prefs.alertWallet(family) != wallet || !hasPermission()) return@synchronized false
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channelId, "Family vault alerts", NotificationManager.IMPORTANCE_DEFAULT))
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return@synchronized false
        }
        val page = when (id) {
            creditRiskId -> FamilyAlertPage.Credit
            proposalVoteId -> FamilyAlertPage.Proposals
            else -> FamilyAlertPage.Budget
        }
        val open = Intent(applicationContext, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(IncomingLink.Alert(family, page).encode()))
        val pending = PendingIntent.getActivity(applicationContext, id, open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = SavedFamilies(prefs).list(wallet).firstOrNull { it.address == family }?.name
            ?: "Vault ${family.take(5)}…${family.takeLast(4)}"
        val alert = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title)
            .setSubText(label).setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        manager.notify(family, id, alert)
        true
    }
}
