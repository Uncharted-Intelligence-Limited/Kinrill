package com.uncharted.kinrill

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.uncharted.kinrill.data.SavedFamilies
import com.uncharted.kinrill.data.SavedFamily
import com.uncharted.kinrill.data.earningsSharePercent
import com.uncharted.kinrill.data.saveEarningsSharePercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SavedFamiliesTest {
    @Test
    fun savedEarningsSplitsAreScopedToEachVaultAndCanBeCleared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = "earnings-splits-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(key, Context.MODE_PRIVATE)
        try {
            preferences.saveEarningsSharePercent("household", 65)
            preferences.saveEarningsSharePercent("travel", 0)
            val restored = context.getSharedPreferences(key, Context.MODE_PRIVATE)
            assertEquals(65, restored.earningsSharePercent("household"))
            assertEquals(0, restored.earningsSharePercent("travel"))
            assertNull(restored.earningsSharePercent("another-vault"))
            restored.saveEarningsSharePercent("household", null)
            assertNull(context.getSharedPreferences(key, Context.MODE_PRIVATE).earningsSharePercent("household"))
            assertEquals(0, restored.earningsSharePercent("travel"))
        } finally {
            context.deleteSharedPreferences(key)
        }
    }

    @Test
    fun carriesForwardThePreviousSelectionAndKeepsVaultNamesPerWallet() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = "saved-families-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(key, Context.MODE_PRIVATE)
        try {
            preferences.edit().putString("family:alice", "family-one").apply()
            val directory = SavedFamilies(preferences)
            assertEquals(listOf(SavedFamily("family-one")), directory.list("alice"))

            directory.remember("alice", "family-two", activate = true)
            directory.rename("alice", "family-two", "  Travel budget  ")
            directory.remember("alice", "family-three", activate = false)
            directory.remember("bob", "family-two", activate = true)

            val restored = SavedFamilies(context.getSharedPreferences(key, Context.MODE_PRIVATE))
            assertEquals("family-two", restored.current("alice"))
            assertEquals(listOf(SavedFamily("family-two", "Travel budget"), SavedFamily("family-one"), SavedFamily("family-three")),
                restored.list("alice"))
            assertEquals(listOf(SavedFamily("family-two")), restored.list("bob"))
            restored.rename("alice", "family-two", " ")
            assertNull(restored.list("alice").first().name)
            restored.archive("alice", "family-two")
            assertNull(restored.current("alice"))
            assertEquals(SavedFamily("family-two", archived = true), restored.list("alice").last())
            restored.remember("alice", "family-two", activate = true)
            assertEquals(SavedFamily("family-two"), restored.list("alice").first())
            assertEquals("family-two", restored.current("bob"))
        } finally {
            context.deleteSharedPreferences(key)
        }
    }
}
