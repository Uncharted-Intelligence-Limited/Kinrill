package com.uncharted.kinrill

import androidx.test.platform.app.InstrumentationRegistry
import com.uncharted.kinrill.data.DeviceDevnet
import com.uncharted.kinrill.data.FamilyVaultApi
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class DeviceDevnetTest {
    @Test
    fun clientCannotSubmitTransactionsOrReplaceSharedRequestChecks() {
        val read = JSONObject().put("method", "getAccountInfo").put("jsonrpc", "2.0")
        val send = JSONObject().put("method", "sendTransaction").put("jsonrpc", "2.0")
        DeviceDevnet.validateRpc(read.toString())
        assertTrue(runCatching { DeviceDevnet.validateRpc(send.toString()) }.isFailure)
        assertTrue(runCatching { DeviceDevnet.validateRpc(JSONArray().put(read).put(send).toString()) }.isFailure)
        assertTrue(DeviceDevnet.handles("/api/prepare", JSONObject().put("kind", "pay")))
        assertFalse(DeviceDevnet.handles("/api/prepare", JSONObject().put("approval", JSONObject())))
        assertFalse(DeviceDevnet.handles("/api/approval/inbox", JSONObject()))
    }

    @Test
    fun deviceReadsFinalizedFamilyAndSimulatesWithoutWalletOrBackend() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("devnet") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val api = FamilyVaultApi(context, "https://offline.invalid")
        val family = "82jJLZirPEqVoJBxC2iJmSQHaYmKjDws62afukYLd9Ez"
        val owner = "ETs955ed5AFCsBRmbQ8dKdTE9csdmBJkuJYxpqyc3rdh"
        val member = "4yDrrpMKLd6FGErY3k4TB5m3JAk5FCBGJ3kptm4TAmnj"
        val payment = "4hUDy3jt4TEooCUrJtALJqrqAVwT1VLRFwEwBELNv4ovWQMW9n6LDmfctvFdwpnuZ678yYt4BQfGgJeZ4Uyz9BjK"
        val revoked = "5eN1ScHQxu9ufRLjAiUrswVRfzvoab86dpMTREbn3jAkiTYrivsCkibCKnvzhQu3vz8SAPvuqzeZkfpMyYtVzyki"
        runBlocking {
            assertTrue(api.walletFunds(owner).solLamports.signum() > 0)
            val vault = api.family(family)
            assertEquals(owner, vault.getJSONArray("administrators").getString(0))
            val history = api.activity(family)
            assertFalse(history.getBoolean("detailsIncomplete"))
            val rows = history.getJSONArray("activity")
            val byId = JSONObject()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                byId.put(row.getString("signature"), row)
            }
            val debit = byId.getJSONObject(payment)
            assertEquals("-2500000", debit.getString("amount"))
            assertEquals(member, debit.getString("member"))
            assertEquals(owner, debit.getString("recipient"))
            assertEquals(debit.getString("allowance"), byId.getJSONObject(revoked).getString("allowance"))
            assertEquals("finalized", api.receipt(payment, 1))
            assertEquals("finalized", api.receipt(revoked, 1))
            val monthly = DeviceDevnet.request(context, "/api/budget?address=$family", null)
            assertTrue(java.math.BigInteger(monthly.getString("spend")).signum() >= 0)
            assertTrue(api.earnings(family).getBoolean("complete"))
            assertTrue(api.positions(family).getDouble("supplyApy") >= 0)
            val pay = JSONObject().put("kind", "pay").put("family", family).put("wallet", member)
                .put("recipient", owner).put("amount", "1000000")
            val rejection = runCatching { api.prepare(pay) }.exceptionOrNull()
            assertEquals("No active allowance for this wallet.", rejection?.message)
            val grant = JSONObject().put("kind", "limit").put("family", family).put("wallet", owner)
                .put("member", member).put("amount", "5000000").put("period", "Month").put("recipients", JSONArray().put(owner))
            val simulation = api.prepare(grant)
            assertEquals(owner, simulation.getString("feePayer"))
            assertEquals("solana:devnet", simulation.getString("cluster"))
            assertTrue(api.isBlockhashValid(simulation.getString("blockhash"), simulation.getInt("minContextSlot")))
        }
    }
}
