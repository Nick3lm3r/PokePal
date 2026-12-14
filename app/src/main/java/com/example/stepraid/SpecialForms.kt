package com.example.stepraid

/**
 * Alternate forms of legendaries that appear as their own raid or battle bosses, such as Black Kyurem
 * or Crowned Sword Zacian. They have their own list (Dex.FORMS) and the "Fancy forms" alert category.
 *
 * A boss name matches a form when its words contain the species and every word of the form, in any
 * order, so "Black Kyurem", "Kyurem (Black)" and "Tornadus (Therian Forme)" all match.
 */
object SpecialForms {
    data class Form(val key: String, val num: Int, val species: String, val words: List<String>, val title: String)

    val all = listOf(
        Form("mewtwo-armored", 150, "mewtwo", listOf("armored"), "Armored Mewtwo"),
        Form("deoxys-attack", 386, "deoxys", listOf("attack"), "Deoxys (Attack Forme)"),
        Form("deoxys-defense", 386, "deoxys", listOf("defense"), "Deoxys (Defense Forme)"),
        Form("deoxys-speed", 386, "deoxys", listOf("speed"), "Deoxys (Speed Forme)"),
        Form("dialga-origin", 483, "dialga", listOf("origin"), "Origin Forme Dialga"),
        Form("palkia-origin", 484, "palkia", listOf("origin"), "Origin Forme Palkia"),
        Form("giratina-origin", 487, "giratina", listOf("origin"), "Origin Forme Giratina"),
        Form("shaymin-sky", 492, "shaymin", listOf("sky"), "Sky Forme Shaymin"),
        Form("tornadus-therian", 641, "tornadus", listOf("therian"), "Therian Forme Tornadus"),
        Form("thundurus-therian", 642, "thundurus", listOf("therian"), "Therian Forme Thundurus"),
        Form("landorus-therian", 645, "landorus", listOf("therian"), "Therian Forme Landorus"),
        Form("kyurem-black", 646, "kyurem", listOf("black"), "Black Kyurem"),
        Form("kyurem-white", 646, "kyurem", listOf("white"), "White Kyurem"),
        Form("zygarde-complete", 718, "zygarde", listOf("complete"), "Complete Forme Zygarde"),
        Form("hoopa-unbound", 720, "hoopa", listOf("unbound"), "Hoopa Unbound"),
        Form("necrozma-dusk", 800, "necrozma", listOf("dusk"), "Dusk Mane Necrozma"),
        Form("necrozma-dawn", 800, "necrozma", listOf("dawn"), "Dawn Wings Necrozma"),
        Form("zacian-crowned", 888, "zacian", listOf("crowned"), "Crowned Sword Zacian"),
        Form("zamazenta-crowned", 889, "zamazenta", listOf("crowned"), "Crowned Shield Zamazenta"),
        Form("eternatus-eternamax", 890, "eternatus", listOf("eternamax"), "Eternamax Eternatus"),
        Form("urshifu-rapid", 892, "urshifu", listOf("rapid"), "Rapid Strike Urshifu"),
        Form("calyrex-ice", 898, "calyrex", listOf("ice"), "Ice Rider Calyrex"),
        Form("calyrex-shadow", 898, "calyrex", listOf("shadow", "rider"), "Shadow Rider Calyrex"),
        Form("enamorus-therian", 905, "enamorus", listOf("therian"), "Therian Forme Enamorus"),
    )

    private val byKey = all.associateBy { it.key }
    fun byKey(key: String) = byKey[key]

    /** The special form named in [name], or null if it is a regular boss. */
    fun match(name: String): Form? {
        val words = name.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()
        // More specific forms first (Shadow Rider Calyrex needs two words)
        return all.sortedByDescending { it.words.size }
            .firstOrNull { it.species in words && words.containsAll(it.words) }
    }
}
