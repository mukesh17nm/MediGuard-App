package com.mediguard.app.ui.auth

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.databinding.ItemOnboardingPageBinding

data class OnboardingPill(
    @DrawableRes val iconRes: Int,
    val title: String
)

data class OnboardingPageData(
    val title: String,
    val subtitle: String,
    @DrawableRes val heroRes: Int,
    val pills: List<OnboardingPill>
)

class OnboardingAdapter : RecyclerView.Adapter<OnboardingAdapter.OnboardingViewHolder>() {

    private val pages = listOf(
        OnboardingPageData(
            title = "Your AI Health Assistant",
            subtitle = "Get trusted health answers, medicine information, and personalized guidance — anytime.",
            heroRes = R.drawable.onboarding_hero_ai,
            pills = listOf(
                OnboardingPill(R.drawable.ic_chat_bubble_green, "Ask about medicines"),
                OnboardingPill(R.drawable.ic_prescription_doc, "Explain prescriptions"),
                OnboardingPill(R.drawable.ic_medical_cross, "Check drug uses & side effects"),
                OnboardingPill(R.drawable.ic_sync_shield, "Get general health guidance")
            )
        ),
        OnboardingPageData(
            title = "Smart Prescription Scanner",
            subtitle = "Turn your doctor's handwritten prescription into a clear, actionable medicine plan.",
            heroRes = R.drawable.onboarding_hero_prescription,
            pills = listOf(
                OnboardingPill(R.drawable.ic_doc_report, "Prescription Summary"),
                OnboardingPill(R.drawable.ic_cam_rounded, "OCR Extraction"),
                OnboardingPill(R.drawable.ic_notification_bell, "Auto Reminder"),
                OnboardingPill(R.drawable.ic_pill_capsule, "Know Tablet Uses")
            )
        ),
        OnboardingPageData(
            title = "Never Miss a Dose",
            subtitle = "Set smart reminders, stay on schedule, and keep your treatment on track.",
            heroRes = R.drawable.onboarding_hero_reminder,
            pills = listOf(
                OnboardingPill(R.drawable.ic_admin_reports, "Adherence Tracking"),
                OnboardingPill(R.drawable.ic_stat_clock, "Medicine Schedule"),
                OnboardingPill(R.drawable.ic_nav_history, "Treatment History"),
                OnboardingPill(R.drawable.ic_check_circle_teal, "Track Progress")
            )
        ),
        OnboardingPageData(
            title = "Find Nearby Care",
            subtitle = "Discover nearby hospitals, clinics, and pharmacies, with directions and contact details.",
            heroRes = R.drawable.onboarding_hero_nearby,
            pills = listOf(
                OnboardingPill(R.drawable.ic_action_location_pin, "Find Nearby"),
                OnboardingPill(R.drawable.ic_filter, "Filter & Sort"),
                OnboardingPill(R.drawable.ic_lightbulb, "Ratings & Reviews"),
                OnboardingPill(R.drawable.ic_heart_medical_badge, "Save Favorites")
            )
        )
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OnboardingViewHolder {
        val binding = ItemOnboardingPageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return OnboardingViewHolder(binding)
    }

    override fun onBindViewHolder(holder: OnboardingViewHolder, position: Int) {
        holder.bind(pages[position])
    }

    override fun getItemCount(): Int = pages.size

    class OnboardingViewHolder(private val binding: ItemOnboardingPageBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(data: OnboardingPageData) {
            binding.tvOnboardingTitle.text = data.title
            binding.tvOnboardingSubtitle.text = data.subtitle
            binding.ivOnboardingHero.setImageResource(data.heroRes)

            if (data.pills.size >= 4) {
                binding.ivPill1Icon.setImageResource(data.pills[0].iconRes)
                binding.tvPill1Title.text = data.pills[0].title

                binding.ivPill2Icon.setImageResource(data.pills[1].iconRes)
                binding.tvPill2Title.text = data.pills[1].title

                binding.ivPill3Icon.setImageResource(data.pills[2].iconRes)
                binding.tvPill3Title.text = data.pills[2].title

                binding.ivPill4Icon.setImageResource(data.pills[3].iconRes)
                binding.tvPill4Title.text = data.pills[3].title
            }
        }
    }
}
