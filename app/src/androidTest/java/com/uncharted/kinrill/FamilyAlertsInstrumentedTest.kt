package com.uncharted.kinrill

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.funkatronics.encoders.Base58
import com.uncharted.kinrill.data.FamilyAlertWorker
import com.uncharted.kinrill.data.FamilyAlerts
import com.uncharted.kinrill.data.PaymentInboxAlerts
import com.uncharted.kinrill.data.PaymentInboxAlertWorker
import com.uncharted.kinrill.data.SavedFamilies
import com.uncharted.kinrill.data.SharedBudgetPlan
import com.uncharted.kinrill.domain.InboxAccess
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class FamilyAlertsInstrumentedTest {
    @Test
    fun requestAlertsKeepDetailsInTheAppAndStopAfterRevocation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("kinrillAlertVerification") == "true")
        val endpoint = URI(BuildConfig.API_URL)
        require(endpoint.scheme == "http" && endpoint.host == "127.0.0.1" && endpoint.port > 0)
        val context = instrumentation.targetContext
        val notifications = context.getSystemService(NotificationManager::class.java)
        assertTrue(notifications.areNotificationsEnabled())
        val work = WorkManager.getInstance(context)
        val family = Base58.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        val administrator = Base58.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        val access = InboxAccess.forNotifications(family, administrator).copy(signature = "local-test-signature")
        fun inboxAlert() = notifications.activeNotifications.singleOrNull { it.tag == family }
        fun checkAgain() {
            val request = OneTimeWorkRequestBuilder<PaymentInboxAlertWorker>().setInputData(workDataOf("family" to family)).build()
            try {
                work.enqueue(request).result.get(5, TimeUnit.SECONDS)
                await("request alert worker") {
                    work.getWorkInfoById(request.id).get(2, TimeUnit.SECONDS)?.state?.isFinished == true
                }
                assertEquals(WorkInfo.State.SUCCEEDED, work.getWorkInfoById(request.id).get(2, TimeUnit.SECONDS)?.state)
            } finally {
                work.cancelWorkById(request.id)
            }
        }

        AlertApi(endpoint.port, administrator).use { api ->
            try {
                api.requestIds = listOf("a".repeat(64))
                checkAgain()
                assertTrue(inboxAlert() == null)
                PaymentInboxAlerts.enable(context, access)
                await("new request alert") { inboxAlert() != null }
                val notification = requireNotNull(inboxAlert()).notification
                assertEquals("New family payment request", notification.extras.getString(Notification.EXTRA_TITLE))
                assertEquals("Open Kinrill to review your family inbox.", notification.extras.getString(Notification.EXTRA_TEXT))
                assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
                assertTrue(notification.contentIntent.isImmutable)
                notifications.cancel(family, requireNotNull(inboxAlert()).id)

                checkAgain()
                assertTrue("The same request should stay quiet", inboxAlert() == null)
                api.requestIds += "b".repeat(64)
                checkAgain()
                assertTrue("A second request should notify", inboxAlert() != null)
                api.requestIds = emptyList()
                checkAgain()
                assertTrue("Resolving the inbox clears the notification", inboxAlert() == null)

                api.requestIds = listOf("c".repeat(64))
                checkAgain()
                assertTrue(inboxAlert() != null)
                api.administrator = null
                checkAgain()
                assertTrue("Revocation stops reminders", PaymentInboxAlerts.current(context, family) == null && inboxAlert() == null)
            } finally {
                PaymentInboxAlerts.disable(context, family)
                context.getSharedPreferences("familyvault", Context.MODE_PRIVATE).edit()
                    .remove("request-alerts-seen:$family:$administrator").commit()
            }
        }
    }

    @Test
    fun workManagerPostsIndependentAlertsDeduplicatesAndRearmsThem() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("kinrillAlertVerification") == "true")
        val endpoint = URI(BuildConfig.API_URL)
        require(endpoint.scheme == "http" && endpoint.host == "127.0.0.1" && endpoint.port > 0)
        val context = instrumentation.targetContext
        val notifications = context.getSystemService(NotificationManager::class.java)
        assertTrue("Allow notifications on the dedicated test emulator", notifications.areNotificationsEnabled())
        val work = WorkManager.getInstance(context)
        val family = Base58.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        val administrator = Base58.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        val preferences = context.getSharedPreferences("familyvault", Context.MODE_PRIVATE)
        val monthly = "Monthly spending reached the plan"
        val collateral = "Collateral buffer is low"
        val reserves = "Family reserves cover less than one month"
        val funding = "Spending vault needs more USDC"
        val approval = "Family proposal needs your vote"
        fun proposal(index: Int, status: String = "Active", approved: List<String> = emptyList(),
            rejected: List<String> = emptyList(), reviewable: Boolean = true): JSONObject = JSONObject()
            .put("index", index.toString()).put("status", status).put("description", "Transfer 0.50 USDC")
            .put("approved", JSONArray(approved)).put("rejected", JSONArray(rejected))
            .put("reviewHash", if (reviewable) "a".repeat(64) else JSONObject.NULL)
        fun familyNotifications() = notifications.activeNotifications.filter { it.tag == family }
        fun titles() = familyNotifications().map { it.notification.extras.getString(Notification.EXTRA_TITLE) }.toSet()
        fun clearVisibleAlerts() = familyNotifications().forEach { notifications.cancel(it.tag, it.id) }
        fun checkAgain(retries: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<FamilyAlertWorker>().setInputData(workDataOf("family" to family)).build()
            try {
                work.enqueue(request).result.get(5, TimeUnit.SECONDS)
                await("one-time alert evaluation") {
                    val info = work.getWorkInfoById(request.id).get(2, TimeUnit.SECONDS) ?: return@await false
                    info.state.isFinished || (retries && info.state == WorkInfo.State.ENQUEUED && info.runAttemptCount > 0)
                }
                val expected = if (retries) WorkInfo.State.ENQUEUED else WorkInfo.State.SUCCEEDED
                assertEquals(expected, work.getWorkInfoById(request.id).get(2, TimeUnit.SECONDS)?.state)
            } finally {
                work.cancelWorkById(request.id)
            }
        }

        AlertApi(endpoint.port, administrator).use { api ->
            try {
                SavedFamilies(preferences).apply {
                    remember(administrator, family, activate = true)
                    rename(administrator, family, "Trip vault")
                }
                preferences.edit().putString("budget:$family", "300000000").putBoolean("alerts:$family", true).commit()
                checkAgain()
                assertTrue("An older setting without a verified wallet should stay quiet", familyNotifications().isEmpty())
                assertTrue(FamilyAlerts.syncAccess(context, family, administrator, listOf(administrator)))
                await("three separate Android notifications") {
                    titles() == setOf(monthly, collateral, reserves) && preferences.getString("risk:$family", null) == "1:1"
                }
                val periodicId = work.getWorkInfosForUniqueWork("alerts:$family").get(2, TimeUnit.SECONDS).single().id
                assertEquals(3, familyNotifications().size)
                assertEquals(3, familyNotifications().map { it.notification.contentIntent }.toSet().size)
                assertTrue(familyNotifications().all { it.notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT) == "Trip vault" })
                clearVisibleAlerts()
                checkAgain()
                assertTrue("The same budget period and risk states should stay quiet", familyNotifications().isEmpty())

                api.monthStart += 31 * 86_400
                checkAgain()
                assertEquals(setOf(monthly), titles())
                clearVisibleAlerts()

                api.atRisk = false
                checkAgain()
                assertTrue(familyNotifications().isEmpty())
                api.atRisk = true
                checkAgain()
                assertEquals(setOf(collateral, reserves), titles())
                clearVisibleAlerts()

                api.atRisk = false
                api.spend = 75_000_000
                api.spendingBalance = 100_000_000
                api.liquidSol = 5_000_000_000
                api.staleQuotes = true
                checkAgain(retries = true)
                assertTrue("Stale prices should not trigger a funding alert", familyNotifications().isEmpty())

                api.staleQuotes = false
                checkAgain()
                assertEquals(setOf(funding), titles())
                val detail = familyNotifications().single().notification.extras.getString(Notification.EXTRA_TEXT)
                assertTrue("The alert uses the remaining plan after $75 in confirmed payments", detail?.startsWith("125.00 USDC") == true)
                clearVisibleAlerts()
                checkAgain()
                assertTrue("An open gap should only notify once in the same month", familyNotifications().isEmpty())

                api.monthStart += 31 * 86_400
                checkAgain()
                assertEquals(setOf(funding), titles())
                api.solPrice = 20
                checkAgain()
                assertEquals(setOf(reserves), titles())
                clearVisibleAlerts()

                api.solPrice = 50
                checkAgain()
                assertEquals(setOf(funding), titles())
                api.spendingBalance = 225_000_000
                checkAgain()
                assertTrue("Funding to the exact remaining plan should clear the alert", familyNotifications().isEmpty())
                api.spendingBalance = 100_000_000
                checkAgain()
                assertEquals(setOf(funding), titles())
                clearVisibleAlerts()

                api.sharedPlan = SharedBudgetPlan(75_000_000.toBigInteger(), 2)
                checkAgain()
                assertEquals(setOf(monthly), titles())
                clearVisibleAlerts()

                api.monthStart += 31 * 86_400
                api.sharedPlan = SharedBudgetPlan(300_000_000.toBigInteger(), 1)
                checkAgain()
                assertEquals("An older response must not replace the shared plan", setOf(monthly), titles())
                clearVisibleAlerts()

                val alreadyHandled = listOf(proposal(20, approved = listOf(administrator)),
                    proposal(21, rejected = listOf(administrator)), proposal(22, status = "Approved"),
                    proposal(23, reviewable = false))
                api.proposals = alreadyHandled
                checkAgain()
                assertTrue("Handled or unreviewable proposals should stay quiet", familyNotifications().isEmpty())

                api.proposals = alreadyHandled + proposal(24)
                api.staleQuotes = true
                checkAgain(retries = true)
                assertEquals(setOf(approval), titles())
                val proposalAlert = familyNotifications().single().notification
                assertEquals(Notification.VISIBILITY_PRIVATE, proposalAlert.visibility)
                assertTrue(proposalAlert.contentIntent.isImmutable)
                assertEquals("Open Kinrill to review pending proposals.", proposalAlert.extras.getString(Notification.EXTRA_TEXT))
                clearVisibleAlerts()
                api.staleQuotes = false
                checkAgain()
                assertTrue("An already seen proposal should stay quiet", familyNotifications().isEmpty())

                api.proposals = alreadyHandled + listOf(proposal(24), proposal(25))
                checkAgain()
                assertEquals(setOf(approval), titles())
                api.proposals = alreadyHandled + listOf(proposal(24, status = "Approved"), proposal(25, rejected = listOf(administrator)))
                checkAgain()
                assertTrue("Voting or approval clears the pending reminder", familyNotifications().isEmpty())

                api.proposals += proposal(26)
                checkAgain()
                assertEquals(setOf(approval), titles())

                api.administrator = null
                checkAgain()
                await("revoked administrator's work to cancel and notifications to clear") {
                    familyNotifications().isEmpty() && work.getWorkInfoById(periodicId).get(2, TimeUnit.SECONDS)?.state == WorkInfo.State.CANCELLED
                }
                assertTrue("The revoked wallet's preference was disabled", !preferences.getBoolean("alerts:$family", true))
                checkAgain()
                assertTrue("A disabled family should stay quiet", familyNotifications().isEmpty())
            } finally {
                FamilyAlerts.setEnabled(context, family, null)
                preferences.edit().remove("alerts:$family").remove("budget:$family").remove("risk:$family")
                    .remove("budget-alert:$family").remove("spending-funding-alert:$family").remove("proposal-alerts:$family")
                    .remove("family:$administrator").remove("known-families:$administrator")
                    .remove("archived-families:$administrator").remove("family-name:$administrator:$family")
                    .remove("shared-budget:${BuildConfig.API_URL}:$family").commit()
            }
        }
    }

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $description." }
            SystemClock.sleep(100)
        }
    }

    private class AlertApi(port: Int, @Volatile var administrator: String?) : AutoCloseable {
        private val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
        @Volatile var monthStart = 1_796_083_200L
        @Volatile var atRisk = true
        @Volatile var spend = 300_000_000L
        @Volatile var spendingBalance = 500_000_000L
        @Volatile var liquidSol = 0L
        @Volatile var solPrice = 50
        @Volatile var staleQuotes = false
        @Volatile var sharedPlan: SharedBudgetPlan? = null
        @Volatile var requestIds: List<String> = emptyList()
        @Volatile var proposals: List<JSONObject> = emptyList()

        private val listener = thread(isDaemon = true, name = "Kinrill alert fixture") {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (error: SocketException) {
                    if (server.isClosed) break else throw error
                }
                client.use(::respond)
            }
        }

        private fun respond(socket: Socket) {
            socket.soTimeout = 2_000
            val request = socket.getInputStream().bufferedReader()
            val path = request.readLine()?.split(' ', limit = 3)?.getOrNull(1)?.substringBefore('?') ?: return
            var length = 0
            var header = request.readLine()
            while (!header.isNullOrEmpty()) {
                if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
                header = request.readLine()
            }
            val input = if (length > 0) JSONObject(CharArray(length).apply {
                var offset = 0
                while (offset < size) {
                    val read = request.read(this, offset, size - offset)
                    if (read < 0) return
                    offset += read
                }
            }.concatToString()) else JSONObject()
            val forbidden = path == "/api/approval/notifications" && administrator != input.optString("wallet")
            val response = when (path) {
                "/api/approval/notifications" -> {
                    if (forbidden) """{"message":"This action requires a Kinrill administrator."}"""
                    else JSONObject().put("family", input.getString("family")).put("wallet", input.getString("wallet"))
                        .put("requestIds", org.json.JSONArray(requestIds)).toString()
                }
                "/api/budget" -> {
                    val plan = sharedPlan?.let { """{"amount":"${it.amount}","revision":${it.revision}}""" } ?: "null"
                    """{"startsAt":$monthStart,"spend":"$spend","plan":$plan}"""
                }
                "/api/kamino/positions" -> """{"debt":"${if (atRisk) 200_000_000 else 0}","protocolLtv":0.75,
                    "liquidationLtv":0.8,"oraclePrices":{},"collateral":"0","supplied":"0"}"""
                "/api/family" -> {
                    val admins = administrator?.let { "\"$it\"" }.orEmpty()
                    """{"administrators":[$admins],"spending":"${if (atRisk) 100_000_000 else spendingBalance}","savings":"0","credit":"0",
                        "liquidSol":"$liquidSol","proposals":${JSONArray(proposals)}}"""
                }
                "/api/quotes" -> """{"quotes":[{"asset":"USDC","usd":"1","updatedAt":${System.currentTimeMillis()}},
                    {"asset":"SOL","usd":"$solPrice","updatedAt":${System.currentTimeMillis()}}],"stale":$staleQuotes}"""
                else -> null
            }
            val body = response ?: "{}"
            val status = when {
                forbidden -> "403 Forbidden"
                response == null -> "404 Not Found"
                else -> "200 OK"
            }
            socket.getOutputStream().apply {
                write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".encodeToByteArray())
                flush()
            }
        }

        override fun close() {
            server.close()
            listener.join(3_000)
        }
    }
}
