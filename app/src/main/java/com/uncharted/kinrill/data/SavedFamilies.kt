package com.uncharted.kinrill.data

import android.content.SharedPreferences

data class SavedFamily(val address: String, val name: String? = null)

internal class SavedFamilies(private val preferences: SharedPreferences) {
    fun current(wallet: String): String? = preferences.getString("family:$wallet", null)

    fun list(wallet: String): List<SavedFamily> = buildList {
        current(wallet)?.let(::add)
        addAll(preferences.getStringSet("known-families:$wallet", emptySet()).orEmpty().sorted())
    }.distinct().map { address -> SavedFamily(address, preferences.getString(nameKey(wallet, address), null)) }

    fun remember(wallet: String, family: String, activate: Boolean) {
        val addresses = preferences.getStringSet("known-families:$wallet", emptySet()).orEmpty() + family
        val previous = current(wallet)
        val editor = preferences.edit().putStringSet("known-families:$wallet", addresses + listOfNotNull(previous))
        if (activate) editor.putString("family:$wallet", family)
        editor.apply()
    }

    fun rename(wallet: String, family: String, input: String) {
        require(list(wallet).any { it.address == family }) { "Open this vault before naming it." }
        val name = input.trim()
        require(name.length <= 40 && name.none(Char::isISOControl)) { "Enter a vault name of up to 40 characters." }
        preferences.edit().putString(nameKey(wallet, family), name.takeIf(String::isNotEmpty)).apply()
    }

    private fun nameKey(wallet: String, family: String) = "family-name:$wallet:$family"
}
