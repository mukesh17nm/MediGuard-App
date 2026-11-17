package com.mediguard.app.domain.medicine

import android.content.res.ColorStateList
import android.graphics.Color
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.cardview.widget.CardView
import com.mediguard.app.R
import java.util.Locale

/**
 * Visual classification of medication dosage forms with high-contrast MediGuard theme icons.
 * Supports both legacy vector drawables and the 35 authentic Indian Medicine Catalogue dosage-form icons.
 */
enum class DosageForm(
    val displayName: String,
    @DrawableRes val iconResId: Int,
    val bgColorHex: String,
    val tintColorHex: String,
    @DrawableRes val catalogueIconResId: Int = iconResId,
    val isVector: Boolean = true
) {
    // Legacy core forms with backwards-compatible iconResId references
    ROUND_TABLET(
        displayName = "Round Tablet",
        iconResId = R.drawable.ic_dosage_tablet_round,
        bgColorHex = "#E0F2F1",
        tintColorHex = "#00897B",
        catalogueIconResId = R.drawable.ic_form_round_tablet,
        isVector = true
    ),
    OVAL_TABLET(
        displayName = "Oval Tablet",
        iconResId = R.drawable.ic_dosage_tablet_oval,
        bgColorHex = "#FEF3E2",
        tintColorHex = "#D97706",
        catalogueIconResId = R.drawable.ic_form_oval_tablet,
        isVector = true
    ),
    CAPSULE(
        displayName = "Capsule",
        iconResId = R.drawable.ic_dosage_capsule,
        bgColorHex = "#DCFCE7",
        tintColorHex = "#059669",
        catalogueIconResId = R.drawable.ic_form_capsule,
        isVector = true
    ),
    SYRUP(
        displayName = "Syrup",
        iconResId = R.drawable.ic_dosage_syrup,
        bgColorHex = "#FEF9C3",
        tintColorHex = "#CA8A04",
        catalogueIconResId = R.drawable.ic_form_syrup,
        isVector = true
    ),
    INJECTION(
        displayName = "Injection",
        iconResId = R.drawable.ic_dosage_syringe,
        bgColorHex = "#E0E7FF",
        tintColorHex = "#4338CA",
        catalogueIconResId = R.drawable.ic_form_syringe,
        isVector = true
    ),
    TUBE_CREAM(
        displayName = "Cream / Ointment",
        iconResId = R.drawable.ic_dosage_tube,
        bgColorHex = "#FCE7F3",
        tintColorHex = "#BE185D",
        catalogueIconResId = R.drawable.ic_form_cream,
        isVector = true
    ),
    DROPS(
        displayName = "Drops",
        iconResId = R.drawable.ic_dosage_drops,
        bgColorHex = "#E0F2FE",
        tintColorHex = "#0284C7",
        catalogueIconResId = R.drawable.ic_form_drops,
        isVector = true
    ),
    INHALER(
        displayName = "Inhaler",
        iconResId = R.drawable.ic_dosage_inhaler,
        bgColorHex = "#F3E8FF",
        tintColorHex = "#7E22CE",
        catalogueIconResId = R.drawable.ic_form_inhaler,
        isVector = true
    ),
    GENERIC(
        displayName = "Medicine",
        iconResId = R.drawable.ic_dosage_generic,
        bgColorHex = "#F3F4F6",
        tintColorHex = "#4B5563",
        catalogueIconResId = R.drawable.ic_dosage_generic,
        isVector = true
    ),

    // Extended 35 Catalogue Visual Forms
    OBLONG_TABLET(
        displayName = "Oblong Tablet",
        iconResId = R.drawable.ic_form_oblong_tablet,
        bgColorHex = "#F0FDF4",
        tintColorHex = "#16A34A",
        catalogueIconResId = R.drawable.ic_form_oblong_tablet,
        isVector = false
    ),
    TRIANGULAR_TABLET(
        displayName = "Triangular Tablet",
        iconResId = R.drawable.ic_form_triangular_tablet,
        bgColorHex = "#FEF2F2",
        tintColorHex = "#DC2626",
        catalogueIconResId = R.drawable.ic_form_triangular_tablet,
        isVector = false
    ),
    SQUARE_TABLET(
        displayName = "Square Tablet",
        iconResId = R.drawable.ic_form_square_tablet,
        bgColorHex = "#EFF6FF",
        tintColorHex = "#2563EB",
        catalogueIconResId = R.drawable.ic_form_square_tablet,
        isVector = false
    ),
    DIAMOND_TABLET(
        displayName = "Diamond Tablet",
        iconResId = R.drawable.ic_form_diamond_tablet,
        bgColorHex = "#FAF5FF",
        tintColorHex = "#9333EA",
        catalogueIconResId = R.drawable.ic_form_diamond_tablet,
        isVector = false
    ),
    HEART_TABLET(
        displayName = "Heart Tablet",
        iconResId = R.drawable.ic_form_heart_tablet,
        bgColorHex = "#FDF2F8",
        tintColorHex = "#DB2777",
        catalogueIconResId = R.drawable.ic_form_heart_tablet,
        isVector = false
    ),
    SOFTGEL(
        displayName = "Softgel",
        iconResId = R.drawable.ic_form_softgel,
        bgColorHex = "#FEF9C3",
        tintColorHex = "#CA8A04",
        catalogueIconResId = R.drawable.ic_form_softgel,
        isVector = false
    ),
    LOZENGE(
        displayName = "Lozenge",
        iconResId = R.drawable.ic_form_lozenge,
        bgColorHex = "#FFFBEB",
        tintColorHex = "#D97706",
        catalogueIconResId = R.drawable.ic_form_lozenge,
        isVector = false
    ),
    EFFERVESCENT_TABLET(
        displayName = "Effervescent Tablet",
        iconResId = R.drawable.ic_form_effervescent_tablet,
        bgColorHex = "#E0F2FE",
        tintColorHex = "#0284C7",
        catalogueIconResId = R.drawable.ic_form_effervescent_tablet,
        isVector = false
    ),
    CHEWABLE_TABLET(
        displayName = "Chewable Tablet",
        iconResId = R.drawable.ic_form_chewable_tablet,
        bgColorHex = "#FEF3E2",
        tintColorHex = "#EA580C",
        catalogueIconResId = R.drawable.ic_form_chewable_tablet,
        isVector = false
    ),
    DISPERSIBLE_TABLET(
        displayName = "Dispersible Tablet",
        iconResId = R.drawable.ic_form_dispersible_tablet,
        bgColorHex = "#E0F2FE",
        tintColorHex = "#0284C7",
        catalogueIconResId = R.drawable.ic_form_dispersible_tablet,
        isVector = false
    ),
    ODT(
        displayName = "ODT",
        iconResId = R.drawable.ic_form_odt,
        bgColorHex = "#F5F3FF",
        tintColorHex = "#7C3AED",
        catalogueIconResId = R.drawable.ic_form_odt,
        isVector = false
    ),
    EXTENDED_RELEASE_TABLET(
        displayName = "Extended Release Tablet",
        iconResId = R.drawable.ic_form_extended_release_tablet,
        bgColorHex = "#ECFDF5",
        tintColorHex = "#059669",
        catalogueIconResId = R.drawable.ic_form_extended_release_tablet,
        isVector = false
    ),
    BILAYER_TABLET(
        displayName = "Bilayer Tablet",
        iconResId = R.drawable.ic_form_bilayer_multilayer_tablet,
        bgColorHex = "#FDF4FF",
        tintColorHex = "#C026D3",
        catalogueIconResId = R.drawable.ic_form_bilayer_multilayer_tablet,
        isVector = false
    ),
    ENTERIC_COATED_TABLET(
        displayName = "Enteric-Coated Tablet",
        iconResId = R.drawable.ic_form_enteric_coated_tablet,
        bgColorHex = "#FFF7ED",
        tintColorHex = "#C2410C",
        catalogueIconResId = R.drawable.ic_form_enteric_coated_tablet,
        isVector = false
    ),
    SUBLINGUAL_TABLET(
        displayName = "Sublingual Tablet",
        iconResId = R.drawable.ic_form_sublingual_tablet,
        bgColorHex = "#EFF6FF",
        tintColorHex = "#1D4ED8",
        catalogueIconResId = R.drawable.ic_form_sublingual_tablet,
        isVector = false
    ),
    BUCCAL_TABLET(
        displayName = "Buccal Tablet",
        iconResId = R.drawable.ic_form_buccal_tablet,
        bgColorHex = "#F0FDF4",
        tintColorHex = "#15803D",
        catalogueIconResId = R.drawable.ic_form_buccal_tablet,
        isVector = false
    ),
    SCORED_TABLET(
        displayName = "Scored Tablet",
        iconResId = R.drawable.ic_form_scored_tablet,
        bgColorHex = "#F8FAFC",
        tintColorHex = "#475569",
        catalogueIconResId = R.drawable.ic_form_scored_tablet,
        isVector = false
    ),
    CAPLET(
        displayName = "Caplet",
        iconResId = R.drawable.ic_form_caplet,
        bgColorHex = "#EFF6FF",
        tintColorHex = "#3B82F6",
        catalogueIconResId = R.drawable.ic_form_caplet,
        isVector = false
    ),
    INJECTION_VIAL(
        displayName = "Injection Vial",
        iconResId = R.drawable.ic_form_injection_vial,
        bgColorHex = "#E0E7FF",
        tintColorHex = "#4338CA",
        catalogueIconResId = R.drawable.ic_form_injection_vial,
        isVector = false
    ),
    CREAM(
        displayName = "Cream",
        iconResId = R.drawable.ic_form_cream,
        bgColorHex = "#FCE7F3",
        tintColorHex = "#BE185D",
        catalogueIconResId = R.drawable.ic_form_cream,
        isVector = false
    ),
    OINTMENT(
        displayName = "Ointment",
        iconResId = R.drawable.ic_form_ointment,
        bgColorHex = "#FDF2F8",
        tintColorHex = "#9D174D",
        catalogueIconResId = R.drawable.ic_form_ointment,
        isVector = false
    ),
    ORAL_POWDER(
        displayName = "Oral Powder",
        iconResId = R.drawable.ic_form_oral_powder,
        bgColorHex = "#F1F5F9",
        tintColorHex = "#64748B",
        catalogueIconResId = R.drawable.ic_form_oral_powder,
        isVector = false
    ),
    GRANULES(
        displayName = "Granules",
        iconResId = R.drawable.ic_form_granules,
        bgColorHex = "#F8FAFC",
        tintColorHex = "#64748B",
        catalogueIconResId = R.drawable.ic_form_granules,
        isVector = false
    ),
    SACHET(
        displayName = "Sachet",
        iconResId = R.drawable.ic_form_sachet,
        bgColorHex = "#F3F4F6",
        tintColorHex = "#4B5563",
        catalogueIconResId = R.drawable.ic_form_sachet,
        isVector = false
    ),
    NASAL_SPRAY(
        displayName = "Nasal Spray",
        iconResId = R.drawable.ic_form_nasal_spray,
        bgColorHex = "#ECFEFF",
        tintColorHex = "#0891B2",
        catalogueIconResId = R.drawable.ic_form_nasal_spray,
        isVector = false
    ),
    EYE_DROPS(
        displayName = "Eye Drops",
        iconResId = R.drawable.ic_form_eye_drops,
        bgColorHex = "#E0F2FE",
        tintColorHex = "#0369A1",
        catalogueIconResId = R.drawable.ic_form_eye_drops,
        isVector = false
    ),
    SUPPOSITORY(
        displayName = "Suppository",
        iconResId = R.drawable.ic_form_suppository,
        bgColorHex = "#FAF5FF",
        tintColorHex = "#7E22CE",
        catalogueIconResId = R.drawable.ic_form_suppository,
        isVector = false
    ),
    TRANSDERMAL_PATCH(
        displayName = "Transdermal Patch",
        iconResId = R.drawable.ic_form_transdermal_patch,
        bgColorHex = "#F0FDF4",
        tintColorHex = "#15803D",
        catalogueIconResId = R.drawable.ic_form_transdermal_patch,
        isVector = false
    );

    /**
     * Applies this dosage form icon and styling to an ImageView and optional CardView.
     * When [preferCataloguePng] is true or the icon is a PNG asset, tints are cleared
     * to preserve authentic multi-color photographic artwork.
     */
    fun applyToImageView(
        imageView: ImageView,
        cardView: CardView? = null,
        preferCataloguePng: Boolean = false
    ) {
        val targetIcon = if (preferCataloguePng && catalogueIconResId != 0) catalogueIconResId else iconResId
        imageView.setImageResource(targetIcon)

        val shouldTint = isVector && (!preferCataloguePng || catalogueIconResId == iconResId)
        if (shouldTint) {
            imageView.imageTintList = ColorStateList.valueOf(Color.parseColor(tintColorHex))
        } else {
            imageView.imageTintList = null
            imageView.clearColorFilter()
        }

        if (cardView != null) {
            cardView.setCardBackgroundColor(Color.parseColor(bgColorHex))
        }
    }

    companion object {
        /**
         * Resolves a dosage form from filename referenced in the catalogue Excel sheet.
         */
        fun fromCatalogueIconFile(iconFile: String?): DosageForm {
            val clean = iconFile?.trim()?.lowercase(Locale.ROOT)?.replace('-', '_') ?: return GENERIC
            return when {
                clean.contains("round_tablet") -> ROUND_TABLET
                clean.contains("oval_tablet") -> OVAL_TABLET
                clean.contains("oblong_tablet") -> OBLONG_TABLET
                clean.contains("triangular_tablet") -> TRIANGULAR_TABLET
                clean.contains("square_tablet") -> SQUARE_TABLET
                clean.contains("diamond_tablet") -> DIAMOND_TABLET
                clean.contains("heart_tablet") -> HEART_TABLET
                clean.contains("capsule") -> CAPSULE
                clean.contains("softgel") -> SOFTGEL
                clean.contains("lozenge") -> LOZENGE
                clean.contains("effervescent") -> EFFERVESCENT_TABLET
                clean.contains("chewable") -> CHEWABLE_TABLET
                clean.contains("dispersible") -> DISPERSIBLE_TABLET
                clean.contains("odt") -> ODT
                clean.contains("extended_release") -> EXTENDED_RELEASE_TABLET
                clean.contains("bilayer") -> BILAYER_TABLET
                clean.contains("enteric_coated") -> ENTERIC_COATED_TABLET
                clean.contains("sublingual") -> SUBLINGUAL_TABLET
                clean.contains("buccal") -> BUCCAL_TABLET
                clean.contains("scored") -> SCORED_TABLET
                clean.contains("caplet") -> CAPLET
                clean.contains("syrup") -> SYRUP
                clean.contains("eye_drops") -> EYE_DROPS
                clean.contains("drops") -> DROPS
                clean.contains("injection_vial") -> INJECTION_VIAL
                clean.contains("syringe") -> INJECTION
                clean.contains("inhaler") -> INHALER
                clean.contains("cream") -> CREAM
                clean.contains("ointment") -> OINTMENT
                clean.contains("oral_powder") -> ORAL_POWDER
                clean.contains("granules") -> GRANULES
                clean.contains("sachet") -> SACHET
                clean.contains("nasal_spray") -> NASAL_SPRAY
                clean.contains("suppository") -> SUPPOSITORY
                clean.contains("transdermal_patch") || clean.contains("patch") -> TRANSDERMAL_PATCH
                else -> GENERIC
            }
        }

        /**
         * Resolves a dosage form from display name or catalogue string.
         */
        fun fromFormName(formName: String?): DosageForm {
            val clean = formName?.trim()?.lowercase(Locale.ROOT) ?: return GENERIC
            return when {
                clean == "round tablet" -> ROUND_TABLET
                clean == "oval tablet" -> OVAL_TABLET
                clean == "oblong tablet" -> OBLONG_TABLET
                clean == "triangular tablet" -> TRIANGULAR_TABLET
                clean == "square tablet" -> SQUARE_TABLET
                clean == "diamond tablet" -> DIAMOND_TABLET
                clean == "heart tablet" -> HEART_TABLET
                clean == "capsule" -> CAPSULE
                clean == "softgel" -> SOFTGEL
                clean == "lozenge" -> LOZENGE
                clean == "effervescent tablet" || clean.contains("effervescent") -> EFFERVESCENT_TABLET
                clean == "chewable tablet" || clean.contains("chewable") -> CHEWABLE_TABLET
                clean == "dispersible tablet" || clean.contains("dispersible") -> DISPERSIBLE_TABLET
                clean == "odt" || clean.contains("disintegrat") -> ODT
                clean == "extended release tablet" || clean.contains("extended release") || clean.contains("sustained release") -> EXTENDED_RELEASE_TABLET
                clean.contains("bilayer") -> BILAYER_TABLET
                clean.contains("enteric") -> ENTERIC_COATED_TABLET
                clean.contains("sublingual") -> SUBLINGUAL_TABLET
                clean.contains("buccal") -> BUCCAL_TABLET
                clean.contains("scored") -> SCORED_TABLET
                clean == "caplet" -> CAPLET
                clean == "syrup" || clean.contains("syrup") || clean.contains("liquid") -> SYRUP
                clean == "eye drops" -> EYE_DROPS
                clean == "drops" || clean.contains("drops") -> DROPS
                clean.contains("vial") -> INJECTION_VIAL
                clean.contains("syringe") -> INJECTION
                clean.contains("inhaler") -> INHALER
                clean == "cream" -> CREAM
                clean == "ointment" -> OINTMENT
                clean.contains("powder") -> ORAL_POWDER
                clean.contains("granule") -> GRANULES
                clean.contains("sachet") -> SACHET
                clean.contains("nasal spray") -> NASAL_SPRAY
                clean.contains("suppository") -> SUPPOSITORY
                clean.contains("patch") -> TRANSDERMAL_PATCH
                clean.contains("tablet") || clean.contains("tab") -> ROUND_TABLET
                else -> GENERIC
            }
        }

        /**
         * Resolves dosage form from free-text prescription inputs.
         * Strictly preserves backward-compatibility with Phase 7 unit tests.
         */
        fun resolve(unit: String?, instructions: String? = null, name: String? = null): DosageForm {
            // 1. Direct exact enum name match stored by application (e.g. "ROUND_TABLET", "CAPSULE", "EXTENDED_RELEASE_TABLET")
            if (!unit.isNullOrBlank()) {
                val directEnumMatch = entries.firstOrNull { it.name == unit.trim() }
                if (directEnumMatch != null && directEnumMatch != CAPLET) return directEnumMatch
            }

            val combined = "${unit.orEmpty()} ${instructions.orEmpty()} ${name.orEmpty()}".lowercase(Locale.ROOT)

            return when {
                // Inhaler / Respules
                combined.contains("inhal") || combined.contains("rotahaler") || combined.contains("respule") ||
                    combined.contains("puff") || combined.contains("aerosol") -> INHALER

                // Syringe / Injection / Insulin / Vial
                combined.contains("inject") || combined.contains("syring") || combined.contains("vial") ||
                    combined.contains("ampoule") || combined.contains("insulin") || combined.contains("iv ") ||
                    combined.contains("im ") || combined.contains("subcutaneous") -> INJECTION

                // Eye drops specifically
                combined.contains("eye drop") || combined.contains("ophthalmic drop") -> EYE_DROPS

                // General drops (Ear, Eye, Pediatric)
                combined.contains("drop") || combined.contains("gtt") || combined.contains("ophthalmic") ||
                    combined.contains("otic") -> DROPS

                // Cream / Ointment / Gel / Tube
                combined.contains("cream") || combined.contains("ointment") || combined.contains(" gel") ||
                    combined.contains("tube") || combined.contains("lotion") || combined.contains("topical") -> TUBE_CREAM

                // Syrup / Suspension / Liquid / Solution / Elixir
                combined.contains("syrup") || combined.contains("suspension") || combined.contains("liquid") ||
                    combined.contains("solution") || combined.contains("elixir") || combined.contains("ml") ||
                    combined.contains("tsp") || combined.contains("tbsp") -> SYRUP

                // Oval / Oblong Tablet
                combined.contains("oval") || combined.contains("oblong") || combined.contains("caplet") -> OVAL_TABLET

                // Capsule
                combined.contains("capsule") || combined.contains("softgel") || combined.contains("cap") -> CAPSULE

                // Round Tablet / Pill
                combined.contains("tablet") || combined.contains("tab") || combined.contains("pill") ||
                    combined.contains("chewable") || combined.contains("dispersible") || combined.contains("mg") ||
                    combined.contains("mcg") -> ROUND_TABLET

                else -> {
                    if (!name.isNullOrBlank()) {
                        val catalogueMatches = IndianMedicineCatalogue.findByGenericName(name)
                        if (catalogueMatches.isNotEmpty()) {
                            return catalogueMatches.first().dosageForm
                        }
                    }
                    GENERIC
                }
            }
        }
    }
}
