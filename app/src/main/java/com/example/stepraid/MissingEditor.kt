package com.example.stepraid

import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import kotlinx.coroutines.launch

/**
 * Bottom sheet for one starred list. Chips show what is on it; ✕ removes one.
 * The field is a dropdown of only the valid options for that list (every species for Regular and
 * Shadow, only species with that form for Mega and Gigantamax), so a typo can't be added.
 * Every change is saved immediately; [onChanged] runs after each one.
 */
object MissingEditor {

    private data class Entry(val key: String, val num: Int, val title: String)

    fun show(activity: AppCompatActivity, dex: Dex, onChanged: () -> Unit) {
        activity.lifecycleScope.launch {
            val options: List<Entry> = if (dex == Dex.FORMS) {
                SpecialForms.all.map { Entry(it.key, it.num, it.title) }
            } else try {
                val all = Species.dex(activity)          // number -> species slug
                val allowed: Set<String>? =
                    if (dex == Dex.MEGA || dex == Dex.GMAX) Species.formSpecies(activity, dex) else null
                all.entries
                    .filter { allowed == null || it.value in allowed }
                    .map { (num, slug) -> Entry(Species.key(slug), num, dex.prefix + Species.title(slug)) }
                    .distinctBy { it.key }
                    .sortedBy { it.num }
            } catch (e: Exception) {
                Toast.makeText(activity, "Could not load the Pokémon list: ${e.message}", Toast.LENGTH_LONG).show()
                return@launch
            }
            open(activity, dex, options, onChanged)
        }
    }

    private fun open(activity: AppCompatActivity, dex: Dex, options: List<Entry>, onChanged: () -> Unit) {
        val byKey = options.associateBy { it.key }
        val byTitle = options.associateBy { it.title.lowercase() }

        val view = LayoutInflater.from(activity).inflate(R.layout.sheet_missing, null)
        val title = view.findViewById<TextView>(R.id.sheetTitle)
        val caption = view.findViewById<TextView>(R.id.sheetCaption)
        val input = view.findViewById<MaterialAutoCompleteTextView>(R.id.sheetInput)
        val add = view.findViewById<Button>(R.id.sheetAdd)
        val empty = view.findViewById<TextView>(R.id.sheetEmpty)
        val chips = view.findViewById<ChipGroup>(R.id.sheetChips)

        caption.text = "${options.size} Pokémon can go on this list. Pick one from the dropdown to add it, " +
            "tap ✕ to remove one. Typing also filters the list below."
        input.setAdapter(ArrayAdapter(activity, android.R.layout.simple_list_item_1, options.map { it.title }))

        fun entries(): List<Entry> =
            Prefs.missing(activity, dex)
                .map { k -> byKey[k] ?: Entry(k, Int.MAX_VALUE, dex.prefix + k.replaceFirstChar(Char::uppercase)) }
                .sortedWith(compareBy({ it.num }, { it.title }))

        fun render() {
            val all = entries()
            val q = Species.key(input.text.toString())
            val shown = if (q.isEmpty()) all else all.filter { it.key.contains(q) }
            title.text = "${dex.label} list: ${all.size}"
            chips.removeAllViews()
            for (e in shown) {
                chips.addView(Chip(activity).apply {
                    text = if (e.num == Int.MAX_VALUE) e.title else "#%03d %s".format(e.num, e.title)
                    isCloseIconVisible = true
                    setOnCloseIconClickListener {
                        Prefs.setMissing(activity, dex, Prefs.missing(activity, dex) - e.key)
                        onChanged()
                        render()
                    }
                })
            }
            empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            empty.text = when {
                all.isEmpty() -> "Nothing on this list yet." +
                    (if (dex.scannable) " Scan the ${dex.label} Pokédex or pick one above." else " Pick one above.")
                else -> "Nothing on the list matches. Pick it from the dropdown to add it."
            }
        }

        fun addTyped() {
            val typed = input.text.toString().trim()
            if (typed.isEmpty()) return
            // Only exact options; a bare species name also works ("gengar" on the Mega list)
            val e = byTitle[typed.lowercase()] ?: byKey[Species.key(typed)]
            when {
                e == null -> Toast.makeText(activity, "Pick a Pokémon from the dropdown", Toast.LENGTH_SHORT).show()
                e.key in Prefs.missing(activity, dex) ->
                    Toast.makeText(activity, "${e.title} is already on the list", Toast.LENGTH_SHORT).show()
                else -> {
                    Prefs.setMissing(activity, dex, Prefs.missing(activity, dex) + e.key)
                    Toast.makeText(activity, "Added ${e.title}", Toast.LENGTH_SHORT).show()
                    input.setText("")
                    onChanged()
                }
            }
            render()
        }

        input.doAfterTextChanged { render() }
        input.setOnItemClickListener { _, _, _, _ -> addTyped() }
        input.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { addTyped(); true } else false }
        add.setOnClickListener { addTyped() }
        render()

        BottomSheetDialog(activity).apply {
            setContentView(view)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
            show()
        }
    }
}
