package com.example.stepraid

import org.junit.Assert.assertEquals
import org.junit.Test

class AlertRulesTest {
    private fun lists(regular: Set<String> = emptySet(), forms: Set<String> = emptySet()) =
        Missing(regular, emptySet(), emptySet(), emptySet(), forms)

    @Test
    fun fancyFormsAlertOnlyForSelectedFormEvenWhenSpeciesIsStarred() {
        val rules = AlertRules(setOf(AlertCat.FORMS), lists(setOf("kyurem"), setOf("kyurem-black")))

        assertEquals(listOf(AlertCat.FORMS), rules.reasons("Kyurem (Black)", "5-Star"))
        assertEquals(emptyList<AlertCat>(), rules.reasons("Kyurem (White)", "5-Star"))
    }

    @Test
    fun selectedFormAlertsWithoutRegularSpecies() {
        val rules = AlertRules(setOf(AlertCat.FORMS), lists(forms = setOf("kyurem-white")))
        assertEquals(listOf(AlertCat.FORMS), rules.reasons("White Kyurem", "5-Star"))
    }

    @Test
    fun otherCategoriesStillMatchRegularSpecies() {
        val rules = AlertRules(setOf(AlertCat.FORMS, AlertCat.ALL), lists(setOf("kyurem")))
        assertEquals(listOf(AlertCat.ALL), rules.reasons("Kyurem (White)", "5-Star"))
    }
}
