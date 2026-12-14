package com.example.stepraid

/**
 * The three Pokédex lists in Pokémon GO that the scanner reads.
 * The regular dex is continuous (#1, #2, #3, ...), so numbers missing from the recording count as missing.
 * The Mega and Gigantamax dexes only list species that have that form, so only tiles actually seen count.
 */
enum class Dex(val label: String, val prefKey: String, val fillGaps: Boolean) {
    REGULAR("Regular", "missing", true),
    MEGA("Mega", "missingMega", false),
    GMAX("Gigantamax", "missingGmax", false);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: REGULAR
    }
}

/** Missing species keys per dex (see Species.key). */
data class Missing(val regular: Set<String>, val mega: Set<String>, val gmax: Set<String>) {

    fun isEmpty() = regular.isEmpty() && mega.isEmpty() && gmax.isEmpty()

    /**
     * True if [name] (a raid boss or event name) is a Pokémon missing from the matching dex.
     * A regular gap matches any form ("Shadow Latias" counts for Latias).
     * A Mega gap only matches Mega/Primal bosses, a Gigantamax gap only Gigantamax bosses.
     */
    fun matches(name: String): Boolean {
        val key = Species.key(name)
        if (key.isEmpty()) return false
        if (key in regular) return true
        return when (Species.form(name)) {
            Species.Form.MEGA -> key in mega
            Species.Form.GMAX -> key in gmax
            Species.Form.OTHER -> false
        }
    }
}
