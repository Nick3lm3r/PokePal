package com.example.stepraid

import android.content.Context

/**
 * What makes a raid send a notification. A raid only alerts when you are missing that Pokémon
 * (it is on one of your lists); then any switched-on category that matches is enough.
 */
enum class AlertCat(val label: String) {
    ALL("All"),
    LEGENDARY("Legendary"),
    MEGA("Mega"),
    GMAX("Gigantamax"),
    SHADOW("Shadow"),
    FORMS("Forms");
}

/**
 * Alert settings and the starred lists, loaded once, then used to test each raid.
 * The starred lists are the per-dex missing lists: filled by Pokédex scans, edited by hand,
 * and by the star button on a live raid.
 */
class AlertRules(val cats: Set<AlertCat>, private val lists: Missing) {
    companion object {
        fun load(c: Context) = AlertRules(Prefs.alertCats(c), Prefs.missing(c))
        private val SHADOW = Regex("\\bshadow\\b", RegexOption.IGNORE_CASE)

        /** The dex list a raid boss belongs to: Mega bosses go on the Mega list, and so on. */
        fun dexFor(name: String) = if (SpecialForms.match(name) != null) Dex.FORMS else when (Species.form(name)) {
            Species.Form.MEGA -> Dex.MEGA
            Species.Form.GMAX -> Dex.GMAX
            Species.Form.SHADOW -> Dex.SHADOW
            Species.Form.OTHER -> Dex.REGULAR
        }

        /**
         * Star or unstar a boss. Starring adds the species to its form's list.
         * Unstarring removes it from every list that made it match (Regular, plus its form's list).
         */
        fun toggleStar(c: Context, name: String) {
            // A special form is starred on the Forms list under its own key
            SpecialForms.match(name)?.let { f ->
                val list = Prefs.missing(c, Dex.FORMS)
                if (Prefs.missing(c).matches(name)) {
                    Prefs.setMissing(c, Dex.FORMS, list - f.key)
                    Prefs.setMissing(c, Dex.REGULAR, Prefs.missing(c, Dex.REGULAR) - Species.key(name))
                } else Prefs.setMissing(c, Dex.FORMS, list + f.key)
                return
            }
            val key = Species.key(name)
            if (key.isEmpty()) return
            if (Prefs.missing(c).matches(name)) {
                for (d in setOf(Dex.REGULAR, dexFor(name)))
                    Prefs.setMissing(c, d, Prefs.missing(c, d) - key)
            } else {
                val d = dexFor(name)
                Prefs.setMissing(c, d, Prefs.missing(c, d) + key)
            }
        }
    }

    fun isStarred(name: String) = lists.matches(name)

    /**
     * The categories that make [name] alert. [tier] is the feed tier without " Raids"
     * ("1-Star", "5-Star", "Mega"), or null when unknown (upcoming events).
     */
    fun reasons(name: String, tier: String?): List<AlertCat> {
        // Nothing alerts for a Pokémon you already have, whatever the category
        if (!isStarred(name)) return emptyList()
        val out = mutableListOf<AlertCat>()
        val form = Species.form(name)
        if (AlertCat.LEGENDARY in cats && tier?.startsWith("5") == true) out += AlertCat.LEGENDARY
        if (AlertCat.MEGA in cats && (form == Species.Form.MEGA || tier?.startsWith("Mega") == true)) out += AlertCat.MEGA
        if (AlertCat.GMAX in cats && form == Species.Form.GMAX) out += AlertCat.GMAX
        if (AlertCat.SHADOW in cats && SHADOW.containsMatchIn(name) && SpecialForms.match(name)?.key != "calyrex-shadow") out += AlertCat.SHADOW
        if (AlertCat.FORMS in cats && SpecialForms.match(name)?.key in lists.forms) out += AlertCat.FORMS
        if (AlertCat.ALL in cats && out.isEmpty()) out += AlertCat.ALL
        return out
    }

    fun matches(name: String, tier: String?) = reasons(name, tier).isNotEmpty()
}
