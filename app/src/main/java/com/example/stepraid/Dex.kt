package com.example.stepraid

/**
 * The starred lists, one per form. Each can be filled by a scan of that Pokédex section in
 * Pokémon GO, edited by hand, or added to with the star on a live raid.
 * [fillGaps]: the regular dex is continuous (#1, #2, ...), so numbers never seen count as missing.
 * [prefix]: shown before the species name, e.g. "Mega Gengar".
 */
enum class Dex(val label: String, val prefKey: String, val fillGaps: Boolean, val scannable: Boolean, val prefix: String) {
    REGULAR("Regular", "missing", true, true, ""),
    MEGA("Mega", "missingMega", false, true, "Mega "),
    GMAX("Gigantamax", "missingGmax", false, true, "Gigantamax "),
    SHADOW("Shadow", "missingShadow", false, true, "Shadow "),
    // Special legendary forms (Black Kyurem, Crowned Sword Zacian...); keys are SpecialForms keys, filled by hand
    FORMS("Forms", "missingForms", false, false, "");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: REGULAR
    }
}

/** Starred species keys per list (see Species.key). */
data class Missing(
    val regular: Set<String>, val mega: Set<String>, val gmax: Set<String>, val shadow: Set<String>,
    val forms: Set<String> = emptySet()
) {

    fun isEmpty() = regular.isEmpty() && mega.isEmpty() && gmax.isEmpty() && shadow.isEmpty() && forms.isEmpty()

    /**
     * True if [name] (a raid boss or event name) is on the matching list.
     * The Regular list matches any form ("Shadow Latias" counts for Latias).
     * The Mega, Gigantamax and Shadow lists only match that form; the Forms list only that special form.
     */
    fun matches(name: String): Boolean {
        SpecialForms.match(name)?.let { if (it.key in forms) return true }
        val key = Species.key(name)
        if (key.isEmpty()) return false
        if (key in regular) return true
        return when (Species.form(name)) {
            Species.Form.MEGA -> key in mega
            Species.Form.GMAX -> key in gmax
            Species.Form.SHADOW -> key in shadow
            Species.Form.OTHER -> false
        }
    }
}
