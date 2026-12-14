package com.example.stepraid

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.Normalizer

object Species {
    private val PREFIX = Regex("^(shadow|mega|primal|alolan|galarian|hisuian|paldean|dynamax|gigantamax)\\s+")

    /** Normalizes a Pokemon name or slug to a comparable key: "Shadow Mr. Mime" and "mr-mime" both give "mrmime". */
    fun key(raw: String): String {
        var s = raw.lowercase().replace("♀", "f").replace("♂", "m")
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        s = s.replace(Regex("\\(.*?\\)"), " ").trim()
        var mega = false
        while (true) {
            val m = PREFIX.find(s) ?: break
            if (m.groupValues[1] == "mega" || m.groupValues[1] == "primal") mega = true
            s = s.removeRange(m.range).trim()
        }
        if (mega) s = s.replace(Regex("\\s+[xy]$"), "")
        return s.replace(Regex("[^a-z0-9]"), "")
    }

    enum class Form { MEGA, GMAX, SHADOW, OTHER }

    /** Which special form a boss name refers to: "Mega Gengar", "Primal Kyogre", "Gigantamax Snorlax", "Shadow Dialga". */
    fun form(raw: String): Form {
        val s = raw.lowercase()
        return when {
            Regex("\\b(mega|primal)\\b").containsMatchIn(s) -> Form.MEGA
            Regex("\\b(gigantamax|g-max|gmax)\\b").containsMatchIn(s) -> Form.GMAX
            Regex("\\bshadow\\b").containsMatchIn(s) -> Form.SHADOW
            else -> Form.OTHER
        }
    }

    /** Species slug for every Pokémon that has a form of [dex] (Mega/Primal or Gigantamax). Downloaded once, then cached. */
    suspend fun formSpecies(ctx: Context, dex: Dex): Set<String> = withContext(Dispatchers.IO) {
        var cache = Prefs.formsCache(ctx)
        if (cache == null) {
            val json = JSONObject(URL("https://pokeapi.co/api/v2/pokemon?limit=3000").readText())
            val results = json.getJSONArray("results")
            cache = (0 until results.length()).joinToString("\n") { results.getJSONObject(it).getString("name") }
            Prefs.setFormsCache(ctx, cache)
        }
        val species = dex(ctx).values.toSet()
        // "toxtricity-amped-gmax" -> "toxtricity": the longest leading part that is a species slug
        fun speciesOf(base: String): String? {
            val parts = base.split('-')
            for (n in parts.size downTo 1) {
                val s = parts.take(n).joinToString("-")
                if (s in species) return s
            }
            return null
        }
        val megaRe = Regex("^(.+?)-(mega(-[xy])?|primal)$")
        cache.lines().mapNotNull { slug ->
            when (dex) {
                Dex.MEGA -> megaRe.find(slug)?.groupValues?.get(1)?.let(::speciesOf)
                Dex.GMAX -> if (slug.endsWith("-gmax")) speciesOf(slug.removeSuffix("-gmax")) else null
                else -> null
            }
        }.toSet()
    }

    fun title(slug: String) = slug.split("-").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    /** Dex number to PokeAPI species slug. Downloaded once, then cached. */
    suspend fun dex(ctx: Context): Map<Int, String> = withContext(Dispatchers.IO) {
        var cache = Prefs.dexCache(ctx)
        if (cache == null) {
            val json = JSONObject(URL("https://pokeapi.co/api/v2/pokemon-species?limit=2000").readText())
            val results = json.getJSONArray("results")
            cache = (0 until results.length()).joinToString("\n") {
                val o = results.getJSONObject(it)
                val id = o.getString("url").trimEnd('/').substringAfterLast('/')
                "$id:${o.getString("name")}"
            }
            Prefs.setDexCache(ctx, cache)
        }
        cache.lines().filter { ':' in it }.associate {
            it.substringBefore(':').toInt() to it.substringAfter(':')
        }
    }
}
