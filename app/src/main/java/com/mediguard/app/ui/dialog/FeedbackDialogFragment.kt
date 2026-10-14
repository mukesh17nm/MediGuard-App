package com.mediguard.app.ui.dialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.mediguard.app.R
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.databinding.DialogFeedbackBinding
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.launch

class FeedbackDialogFragment : DialogFragment() {

    private var _binding: DialogFeedbackBinding? = null
    private val binding get() = _binding!!
    private var isSubmitting = false

    companion object {
        const val TAG = "FeedbackDialogFragment"
        fun newInstance() = FeedbackDialogFragment()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = DialogFeedbackBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val categories = arrayOf(
            getString(R.string.feedback_category_general),
            getString(R.string.feedback_category_bug),
            getString(R.string.feedback_category_feature),
            getString(R.string.feedback_category_usability)
        )
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, categories)
        binding.actvCategory.setAdapter(adapter)

        binding.btnCloseFeedback.setOnClickListener {
            dismiss()
        }

        binding.btnSubmitFeedback.setOnClickListener {
            submitFeedback()
        }
    }

    private fun submitFeedback() {
        if (isSubmitting) return

        val subject = binding.etFeedbackSubject.text?.toString()?.trim().orEmpty()
        val message = binding.etFeedbackMessage.text?.toString()?.trim().orEmpty()
        val categoryText = binding.actvCategory.text?.toString().orEmpty()
        val rating = binding.ratingBarFeedback.rating.toInt().coerceIn(1, 5)

        var hasError = false
        if (subject.length < 3) {
            binding.tilSubject.error = "Subject must be at least 3 characters"
            hasError = true
        } else {
            binding.tilSubject.error = null
        }

        if (message.length < 10) {
            binding.tilMessage.error = "Message must be at least 10 characters"
            hasError = true
        } else {
            binding.tilMessage.error = null
        }

        if (hasError) return

        val categoryCode = when {
            categoryText.contains("Bug", ignoreCase = true) || categoryText.contains("பிழை", ignoreCase = true) || categoryText.contains("बग", ignoreCase = true) -> "BUG_REPORT"
            categoryText.contains("Feature", ignoreCase = true) || categoryText.contains("புதிய", ignoreCase = true) || categoryText.contains("सुविधा", ignoreCase = true) -> "FEATURE_REQUEST"
            categoryText.contains("Usability", ignoreCase = true) || categoryText.contains("பயன்பாட்டு", ignoreCase = true) || categoryText.contains("उपयोगिता", ignoreCase = true) -> "USABILITY"
            else -> "GENERAL"
        }

        val authUser = SupabaseService.client.auth.currentSessionOrNull()?.user
        if (authUser == null) {
            Toast.makeText(requireContext(), "You must be signed in to submit feedback", Toast.LENGTH_SHORT).show()
            return
        }

        val feedback = FeedbackDto(
            userId = authUser.id,
            category = categoryCode,
            subject = subject,
            message = message,
            rating = rating,
            status = "PENDING"
        )

        isSubmitting = true
        binding.btnSubmitFeedback.isEnabled = false
        binding.progressFeedback.visibility = View.VISIBLE

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                SupabaseService.client.postgrest["feedback"].insert(feedback)
                Toast.makeText(requireContext(), getString(R.string.feedback_success), Toast.LENGTH_LONG).show()
                dismiss()
            } catch (e: Exception) {
                isSubmitting = false
                binding.btnSubmitFeedback.isEnabled = true
                binding.progressFeedback.visibility = View.GONE
                Toast.makeText(requireContext(), "${getString(R.string.feedback_error)} (${e.message ?: "Network error"})", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
