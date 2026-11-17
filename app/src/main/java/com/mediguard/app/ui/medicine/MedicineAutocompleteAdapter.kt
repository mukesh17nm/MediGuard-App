package com.mediguard.app.ui.medicine

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Filter
import android.widget.Filterable
import com.mediguard.app.databinding.ItemMedicineAutocompleteBinding
import com.mediguard.app.domain.medical.PrescriptionDrugKnowledge
import com.mediguard.app.domain.medicine.DosageForm
import com.mediguard.app.domain.medicine.IndianMedicineCatalogue
import java.util.Locale

data class MedicineSuggestion(
    val displayName: String,
    val genericName: String,
    val brandName: String? = null,
    val dosageForm: DosageForm,
    val subtitle: String,
    val isCustom: Boolean = false,
    val catalogueId: String? = null,
    val therapeuticCategory: String? = null,
    val verificationNotes: String? = null
) {
    override fun toString(): String = displayName
}

class MedicineAutocompleteAdapter(
    context: Context
) : ArrayAdapter<MedicineSuggestion>(context, 0), Filterable {

    private val allCatalogueItems: List<MedicineSuggestion> = buildCatalogue()
    private var filteredSuggestions: List<MedicineSuggestion> = emptyList()

    private val customFilter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val results = FilterResults()
            val query = constraint?.toString()?.trim().orEmpty().lowercase(Locale.ROOT)

            if (query.length < 2) {
                results.values = emptyList<MedicineSuggestion>()
                results.count = 0
                return results
            }

            // Prefix matches rank first, followed by substring matches
            val prefixMatches = mutableListOf<MedicineSuggestion>()
            val partialMatches = mutableListOf<MedicineSuggestion>()

            val seenNames = mutableSetOf<String>()

            for (item in allCatalogueItems) {
                val nameLower = item.displayName.lowercase(Locale.ROOT)
                val genericLower = item.genericName.lowercase(Locale.ROOT)
                val categoryLower = item.therapeuticCategory?.lowercase(Locale.ROOT).orEmpty()

                if (nameLower.startsWith(query) || genericLower.startsWith(query)) {
                    if (seenNames.add(item.displayName)) {
                        prefixMatches.add(item)
                    }
                } else if (nameLower.contains(query) || genericLower.contains(query) || categoryLower.contains(query)) {
                    if (seenNames.add(item.displayName)) {
                        partialMatches.add(item)
                    }
                }

                if (prefixMatches.size + partialMatches.size >= 16) break
            }

            val combined = mutableListOf<MedicineSuggestion>()

            // Always add the custom typed option so the user is never forced to pick from catalogue
            val rawTyped = constraint.toString().trim()
            val isExactMatch = prefixMatches.any { it.displayName.equals(rawTyped, ignoreCase = true) }
            if (!isExactMatch && rawTyped.isNotBlank()) {
                combined.add(
                    MedicineSuggestion(
                        displayName = rawTyped,
                        genericName = rawTyped,
                        brandName = null,
                        dosageForm = DosageForm.resolve(null, null, rawTyped),
                        subtitle = "Use custom medicine name: \"$rawTyped\"",
                        isCustom = true
                    )
                )
            }

            combined.addAll(prefixMatches)
            combined.addAll(partialMatches)

            results.values = combined
            results.count = combined.size
            return results
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            filteredSuggestions = results?.values as? List<MedicineSuggestion> ?: emptyList()
            notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?): CharSequence {
            return (resultValue as? MedicineSuggestion)?.displayName ?: super.convertResultToString(resultValue)
        }
    }

    override fun getCount(): Int = filteredSuggestions.size

    override fun getItem(position: Int): MedicineSuggestion? = filteredSuggestions.getOrNull(position)

    override fun getFilter(): Filter = customFilter

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val binding: ItemMedicineAutocompleteBinding
        val view: View

        if (convertView == null) {
            binding = ItemMedicineAutocompleteBinding.inflate(LayoutInflater.from(context), parent, false)
            view = binding.root
            view.tag = binding
        } else {
            view = convertView
            binding = view.tag as ItemMedicineAutocompleteBinding
        }

        val item = getItem(position)
        if (item != null) {
            binding.tvSuggestionName.text = item.displayName
            binding.tvSuggestionSubtitle.text = item.subtitle

            item.dosageForm.applyToImageView(
                imageView = binding.ivSuggestionIcon,
                cardView = binding.cardSuggestionIcon,
                preferCataloguePng = true
            )
        }

        return view
    }

    companion object {
        private fun buildCatalogue(): List<MedicineSuggestion> {
            val list = mutableListOf<MedicineSuggestion>()
            val seen = mutableSetOf<String>()

            // 1. Primary Indian Generic Medicine Catalogue (262 entries with 35 dosage forms)
            val indianEntries = IndianMedicineCatalogue.getAll()
            for (entry in indianEntries) {
                val key = "${entry.genericName.lowercase(Locale.ROOT)}_${entry.dosageForm.name}"
                if (seen.add(key)) {
                    val subtitle = if (entry.therapeuticCategory.isNotBlank()) {
                        "${entry.therapeuticCategory} • ${entry.dosageForm.displayName}"
                    } else {
                        "Generic • ${entry.dosageForm.displayName}"
                    }
                    list.add(
                        MedicineSuggestion(
                            displayName = entry.genericName,
                            genericName = entry.genericName,
                            brandName = null,
                            dosageForm = entry.dosageForm,
                            subtitle = subtitle,
                            catalogueId = entry.id,
                            therapeuticCategory = entry.therapeuticCategory,
                            verificationNotes = entry.notes
                        )
                    )
                }
            }

            // 2. Comprehensive Drug Knowledge & Brands
            val drugs = PrescriptionDrugKnowledge.getAllCatalogueDrugs()
            for (drug in drugs) {
                val genericForm = DosageForm.resolve(
                    unit = drug.dosageForms.firstOrNull() ?: drug.defaultRoute,
                    instructions = drug.uses,
                    name = drug.genericName
                )

                // Generic entry (if not already added)
                val genericKey = "${drug.genericName.lowercase(Locale.ROOT)}_${genericForm.name}"
                if (seen.add(genericKey)) {
                    list.add(
                        MedicineSuggestion(
                            displayName = drug.genericName,
                            genericName = drug.genericName,
                            brandName = null,
                            dosageForm = genericForm,
                            subtitle = "Generic • ${genericForm.displayName} (${drug.defaultRoute})"
                        )
                    )
                }

                // Brand name entries
                for (brand in drug.brandNames) {
                    val brandKey = "${brand.lowercase(Locale.ROOT)}_${genericForm.name}"
                    if (seen.add(brandKey)) {
                        val brandForm = DosageForm.resolve(
                            unit = drug.dosageForms.firstOrNull() ?: drug.defaultRoute,
                            instructions = null,
                            name = brand
                        )
                        list.add(
                            MedicineSuggestion(
                                displayName = brand,
                                genericName = drug.genericName,
                                brandName = brand,
                                dosageForm = brandForm,
                                subtitle = "Brand name for ${drug.genericName}"
                            )
                        )
                    }
                }
            }

            return list
        }
    }
}
