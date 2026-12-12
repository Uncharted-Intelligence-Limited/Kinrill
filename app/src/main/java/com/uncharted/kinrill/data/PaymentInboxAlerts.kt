package com.uncharted.kinrill.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import com.uncharted.kinrill.domain.InboxAccess
import com.uncharted.kinrill.domain.IncomingLink
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val channelId = "kinrill-payment-requests"
private const val notificationId = 5

internal object PaymentInboxAlerts {
    private val lock = Any()
    private fun prefs(context: Context) = context.getSharedPreferences("familyvault", Context.MODE_PRIVATE)
    private fun workName(family: String) = "request-alerts:$family"
    private fun accessKey(family: String) = "request-alerts-access:$family"
    private fun seenKey(family: String, wallet: String) = "request-alerts-seen:$family:$wallet"
    private fun notifications(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun enable(context: Context, access: InboxAccess) = synchronized(lock) {
        require(access.notificationsOnly && access.expires > System.currentTimeMillis() / 1000)
        if (current(context, access.family)?.wallet != access.wallet) notifications(context).cancel(access.family, notificationId)
        prefs(context).edit().putString(accessKey(access.family), access.toJson().toString()).apply()
        val request = PeriodicWorkRequestBuilder<PaymentInboxAlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("family" to access.family)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(workName(access.family), ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun disable(context: Context, family: String) = synchronized(lock) {
        prefs(context).edit().remove(accessKey(family)).apply()
        WorkManager.getInstance(context).cancelUniqueWork(workName(family))
        notifications(context).cancel(family, notificationId)
    }

    fun current(context: Context, family: String): InboxAccess? = synchronized(lock) {
        val stored = prefs(context).getString(accessKey(family), null) ?: return@synchronized null
        val access = runCatching { InboxAccess.fromJson(JSONObject(stored)) }.getOrNull()?.takeIf {
            it.family == family && it.notificationsOnly && it.expires > System.currentTimeMillis() / 1000
        }
        if (access == null) disable(context, family)
        access
    }

    fun syncAccess(context: Context, family: String, wallet: String, administrators: List<String>): Boolean = synchronized(lock) {
        val access = current(context, family) ?: return@synchronized false
        if (access.wallet !in administrators) {
            disable(context, family)
            return@synchronized false
        }
        access.wallet == wallet
    }

    fun revokeIfCurrent(context: Context, access: InboxAccess) = synchronized(lock) {
        if (current(context, access.family) == access) disable(context, access.family)
    }

    fun update(context: Context, access: InboxAccess, ids: Set<String>) = synchronized(lock) {
        if (current(context, access.family) != access) return@synchronized
        val manager = notifications(context)
        val storage = prefs(context)
        val inbox = ReceivedPaymentRequests(storage)
        val visible = ids.filterNot { inbox.isHidden(access.wallet, access.family, it) }
        if (visible.isEmpty()) {
            manager.cancel(access.family, notificationId)
            return@synchronized
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@synchronized
        if (!manager.areNotificationsEnabled()) return@synchronized

        val now = System.currentTimeMillis() / 1000
        val key = seenKey(access.family, access.wallet)
        val seen = runCatching { JSONObject(storage.getString(key, "{}").orEmpty()) }.getOrDefault(JSONObject())
        val retained = JSONObject().apply {
            seen.keys().forEach { id -> seen.optLong(id).takeIf { it > now }?.let { put(id, it) } }
        }
        val newRequests = visible.filterNot(retained::has)
        if (newRequests.isEmpty()) return@synchronized

        manager.createNotificationChannel(NotificationChannel(channelId, "Family payment requests", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) return@synchronized
        val link = Uri.parse(IncomingLink.Alert(access.family, FamilyAlertPage.PaymentRequests).encode())
        val open = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(link)
        val pending = PendingIntent.getActivity(context, notificationId, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = if (newRequests.size == 1) "New family payment request" else "New family payment requests"
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title)
            .setContentText("Open Kinrill to review your family inbox.")
            .setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setTimeoutAfter(minOf(access.expires - now, 86_400) * 1_000).build()
        manager.notify(access.family, notificationId, notification)
        newRequests.forEach { retained.put(it, now + 86_400) }
        storage.edit().putString(key, retained.toString()).apply()
    }
}

class PaymentInboxAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val family = inputData.getString("family") ?: return Result.failure()
        val access = PaymentInboxAlerts.current(applicationContext, family) ?: return Result.success()
        return try {
            PaymentInboxAlerts.update(applicationContext, access, FamilyVaultApi(applicationContext).pendingPaymentAlertIds(access))
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (_: PaymentInboxAccessDenied) {
            PaymentInboxAlerts.revokeIfCurrent(applicationContext, access)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
