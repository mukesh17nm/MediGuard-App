package com.mediguard.app.ui.admin

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.remote.dto.AdminChatUserSummary
import com.mediguard.app.databinding.DialogAdminChatThreadBinding
import com.mediguard.app.databinding.FragmentAdminChatsBinding
import kotlinx.coroutines.launch
import java.util.Locale

class AdminChatsFragment : Fragment() {

    private var _binding: FragmentAdminChatsBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by activityViewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var adapter: AdminChatUserAdapter
    private var allChatUsers: List<AdminChatUserSummary> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminChatsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupListeners()
        observeViewModel()

        adminViewModel.loadAdminChatUsers()
    }

    private fun setupRecyclerView() {
        adapter = AdminChatUserAdapter { summary ->
            promptAuditReasonAndOpen(summary)
        }
        binding.rvChatUsers.layoutManager = LinearLayoutManager(requireContext())
        binding.rvChatUsers.adapter = adapter
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener {
            findNavController().popBackStack()
        }

        binding.btnRefresh.setOnClickListener {
            adminViewModel.loadAdminChatUsers()
        }

        binding.btnRetry.setOnClickListener {
            adminViewModel.loadAdminChatUsers()
        }

        binding.etSearchChat.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyLocalFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.adminChatUsers.collect { list ->
                        allChatUsers = list
                        applyLocalFilters()
                    }
                }

                launch {
                    adminViewModel.chatUsersLoading.collect { loading ->
                        binding.progressChats.visibility = if (loading) View.VISIBLE else View.GONE
                        if (loading) {
                            binding.layoutError.visibility = View.GONE
                            binding.layoutEmpty.visibility = View.GONE
                        }
                    }
                }

                launch {
                    adminViewModel.chatUsersError.collect { error ->
                        if (error != null) {
                            binding.layoutError.visibility = View.VISIBLE
                            binding.tvErrorMessage.text = error
                            binding.rvChatUsers.visibility = View.GONE
                            binding.layoutEmpty.visibility = View.GONE
                        } else {
                            binding.layoutError.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun applyLocalFilters() {
        val query = binding.etSearchChat.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()

        val filtered = allChatUsers.filter { user ->
            query.isBlank() ||
                user.userId.lowercase(Locale.ROOT).contains(query) ||
                (user.userDisplayName?.lowercase(Locale.ROOT)?.contains(query) == true) ||
                (user.userEmail?.lowercase(Locale.ROOT)?.contains(query) == true) ||
                (user.lastMessagePreview?.lowercase(Locale.ROOT)?.contains(query) == true)
        }

        adapter.submitList(filtered)
        binding.tvChatCount.text = "${filtered.size} Patient Conversation(s)"

        val isEmpty = filtered.isEmpty() && !adminViewModel.chatUsersLoading.value && adminViewModel.chatUsersError.value == null
        binding.layoutEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        binding.rvChatUsers.visibility = if (isEmpty) View.GONE else View.VISIBLE

        if (isEmpty) {
            if (allChatUsers.isEmpty()) {
                binding.tvEmptyMessage.text = "No cloud-synchronized conversations exist yet. Conversations are saved to the cloud when registered patients chat with MediGuard Talk while online."
            } else {
                binding.tvEmptyMessage.text = "No patient conversations match \"$query\"."
            }
        }
    }

    /**
     * Mandatory clinical review reason prompt before opening confidential patient dialogues.
     */
    private fun promptAuditReasonAndOpen(summary: AdminChatUserSummary) {
        val dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_audit_reason_prompt, null)
        val rgReasons = dialogView.findViewById<RadioGroup>(R.id.rgAuditReasons)
        val etCustomReason = dialogView.findViewById<EditText>(R.id.etCustomReason)

        rgReasons.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == R.id.rbReasonOther) {
                etCustomReason.requestFocus()
            }
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Audit Review: Reason Required")
            .setView(dialogView)
            .setPositiveButton("Authorize & Review", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveBtn.setOnClickListener {
                val selectedId = rgReasons.checkedRadioButtonId
                val reasonText = when (selectedId) {
                    R.id.rbReason1 -> "Patient requested dosage or prescription review"
                    R.id.rbReason2 -> "Investigating reported OCR prescription extraction error"
                    R.id.rbReason3 -> "Clinical inquiry regarding adverse drug interaction"
                    R.id.rbReason4 -> "Quality assurance & patient support inquiry"
                    else -> etCustomReason.text?.toString()?.trim().orEmpty()
                }

                if (reasonText.isBlank()) {
                    Toast.makeText(requireContext(), "A legitimate review reason is required to inspect conversations.", Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    openChatThreadViewer(summary, reasonText)
                }
            }
        }

        dialog.show()
    }

    private fun openChatThreadViewer(summary: AdminChatUserSummary, reason: String) {
        val dialogBinding = DialogAdminChatThreadBinding.inflate(layoutInflater)
        val displayName = summary.userDisplayName ?: "Patient (${summary.userId.take(8)})"
        dialogBinding.tvThreadUserName.text = "$displayName's Dialogue"
        dialogBinding.tvThreadUserEmail.text = summary.userEmail ?: "UID: ${summary.userId}"

        val dialogueAdapter = AdminChatDialogueAdapter()
        dialogBinding.rvThreadMessages.layoutManager = LinearLayoutManager(requireContext())
        dialogBinding.rvThreadMessages.adapter = dialogueAdapter

        val threadDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnThreadClose.setOnClickListener {
            threadDialog.dismiss()
        }

        val collectJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.adminChatMessages.collect { messages ->
                        dialogueAdapter.submitList(messages)
                        dialogBinding.layoutThreadEmpty.visibility = if (messages.isEmpty() && !adminViewModel.chatMessagesLoading.value) View.VISIBLE else View.GONE
                        if (messages.isNotEmpty()) {
                            dialogBinding.rvThreadMessages.scrollToPosition(messages.size - 1)
                        }
                    }
                }

                launch {
                    adminViewModel.chatMessagesLoading.collect { loading ->
                        dialogBinding.progressThreadLoading.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }
            }
        }

        threadDialog.setOnDismissListener {
            collectJob.cancel()
        }

        adminViewModel.loadAdminChatMessages(summary.userId, reason)
        threadDialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
