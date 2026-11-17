package com.mediguard.app.ui.auth

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.widget.ViewPager2
import com.mediguard.app.R
import com.mediguard.app.databinding.FragmentWelcomeBinding

class WelcomeFragment : Fragment() {

    private var _binding: FragmentWelcomeBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentWelcomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val adapter = OnboardingAdapter()
        binding.vpOnboarding.adapter = adapter

        binding.vpOnboarding.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                updateDots(position)
                if (position == 3) {
                    binding.btnGetStarted.text = "Get Started  →"
                } else {
                    binding.btnGetStarted.text = "Get Started  →"
                }
            }
        })

        binding.btnGetStarted.setOnClickListener {
            val currentPos = binding.vpOnboarding.currentItem
            if (currentPos < 3) {
                binding.vpOnboarding.currentItem = currentPos + 1
            } else {
                markOnboardingCompleted()
                findNavController().navigate(R.id.action_welcome_to_login)
            }
        }

        binding.btnLogin.setOnClickListener {
            markOnboardingCompleted()
            findNavController().navigate(R.id.action_welcome_to_login)
        }

        binding.btnRegister.setOnClickListener {
            markOnboardingCompleted()
            findNavController().navigate(R.id.action_welcome_to_register)
        }
    }

    private fun markOnboardingCompleted() {
        runCatching {
            requireContext().getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("has_completed_onboarding", true)
                .apply()
        }
    }

    private fun updateDots(activePosition: Int) {
        val dots = listOf(binding.dot1, binding.dot2, binding.dot3, binding.dot4)
        for (i in dots.indices) {
            val dot = dots[i]
            val params = dot.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(
                if (i == activePosition) dpToPx(24) else dpToPx(8),
                dpToPx(8)
            )
            if (i == activePosition) {
                dot.setBackgroundResource(R.drawable.dot_indicator_active)
                params.width = dpToPx(24)
            } else {
                dot.setBackgroundResource(R.drawable.dot_indicator_inactive)
                params.width = dpToPx(8)
            }
            params.height = dpToPx(8)
            params.marginStart = dpToPx(3)
            params.marginEnd = dpToPx(3)
            dot.layoutParams = params
        }
    }

    private fun dpToPx(dp: Int): Int {
        val density = resources.displayMetrics.density
        return (dp * density).toInt()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
