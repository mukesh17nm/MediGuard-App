package com.mediguard.app.ui.chat

import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentChatBinding
import kotlinx.coroutines.launch

class ChatFragment : Fragment() {
    private var _binding: FragmentChatBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ChatViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var adapter: ChatAdapter
    private var selectedAttachmentUri: Uri? = null
    private var selectedAttachmentName: String? = null

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val documentPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleSelectedAttachment(uri)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = ChatAdapter()
        binding.rvChat.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = true
        }
        binding.rvChat.adapter = adapter

        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnSearch.setOnClickListener {
            showSearchDialog()
        }

        binding.btnMenu.setOnClickListener {
            showChatMenu()
        }

        binding.btnAttach.setOnClickListener {
            documentPickerLauncher.launch(arrayOf("image/*", "application/pdf", "text/*"))
        }

        binding.btnRemoveAttachment.setOnClickListener {
            clearAttachment()
        }

        binding.btnClosePrescriptionContext.setOnClickListener {
            viewModel.clearPrescriptionContext()
        }

        binding.btnRetryMessage.setOnClickListener {
            viewModel.retryLastMessage()
        }

        binding.btnDismissChatError.setOnClickListener {
            viewModel.dismissError()
        }

        binding.btnSend.setOnClickListener {
            val text = binding.etMessage.text.toString().trim()
            if (text.isNotBlank() || !selectedAttachmentName.isNullOrBlank()) {
                viewModel.sendMessage(text, selectedAttachmentName, selectedAttachmentUri?.toString())
                binding.etMessage.text?.clear()
                clearAttachment()
            }
        }

        // Auto-scroll chat to latest message on layout resize (keyboard appearance) or focus
        binding.rvChat.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            if (bottom < oldBottom && adapter.itemCount > 0) {
                binding.rvChat.post {
                    binding.rvChat.smoothScrollToPosition(adapter.itemCount - 1)
                }
            }
        }

        binding.etMessage.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && adapter.itemCount > 0) {
                binding.rvChat.postDelayed({
                    binding.rvChat.smoothScrollToPosition(adapter.itemCount - 1)
                }, 150)
            }
        }

        setupNetworkMonitoring()
        observeViewModel()

        // Handle incoming prescription context from Prescription Review or History
        val pId = arguments?.getString("prescriptionId")
        val pTitle = arguments?.getString("prescriptionTitle")
        val pContext = arguments?.getString("prescriptionContext")
        val pImageUri = arguments?.getString("imageUri")

        if (!pId.isNullOrBlank() && !pContext.isNullOrBlank()) {
            viewModel.setPrescriptionContext(
                id = pId,
                title = pTitle ?: "Prescription",
                context = pContext,
                imageUri = pImageUri
            )
        }

        // Handle navigation prefill (e.g. from Prescription Review "Ask AI")
        arguments?.getString("prefill")?.takeIf { it.isNotBlank() }?.let { prefillMsg ->
            binding.etMessage.setText(prefillMsg)
            binding.etMessage.setSelection(prefillMsg.length)
            binding.etMessage.requestFocus()
        }
    }

    private fun setupNetworkMonitoring() {
        val cm = requireContext().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        connectivityManager = cm
        if (cm != null) {
            updateNetworkStatus(isNetworkAvailable(cm))

            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    activity?.runOnUiThread { updateNetworkStatus(true) }
                }

                override fun onLost(network: Network) {
                    activity?.runOnUiThread { updateNetworkStatus(false) }
                }
            }

            try {
                cm.registerNetworkCallback(request, networkCallback!!)
            } catch (_: Exception) {
                // Ignore if permission or capability issue
            }
        }
    }

    private fun isNetworkAvailable(cm: ConnectivityManager): Boolean {
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun updateNetworkStatus(isOnline: Boolean) {
        if (_binding == null) return
        if (isOnline) {
            binding.tvAssistantStatus.text = "Online"
            binding.tvAssistantStatus.setTextColor(Color.parseColor("#15803D"))
            binding.viewStatusDot.setBackgroundResource(com.mediguard.app.R.drawable.bg_circle_green)
        } else {
            binding.tvAssistantStatus.text = "Offline (Local)"
            binding.tvAssistantStatus.setTextColor(Color.parseColor("#B45309"))
            binding.viewStatusDot.setBackgroundColor(Color.parseColor("#F59E0B"))
        }
    }

    private fun handleSelectedAttachment(uri: Uri) {
        try {
            var fileName = "document"
            var fileSize = 0L

            requireContext().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) fileName = cursor.getString(nameIndex)
                    if (sizeIndex != -1) fileSize = cursor.getLong(sizeIndex)
                }
            }

            // 10 MB limit
            if (fileSize > 10 * 1024 * 1024) {
                Toast.makeText(requireContext(), "File exceeds 10MB limit", Toast.LENGTH_SHORT).show()
                return
            }

            selectedAttachmentUri = uri
            selectedAttachmentName = fileName

            binding.tvAttachmentName.text = fileName
            binding.layoutAttachmentPreview.visibility = View.VISIBLE
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Failed to attach file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearAttachment() {
        selectedAttachmentUri = null
        selectedAttachmentName = null
        binding.layoutAttachmentPreview.visibility = View.GONE
    }

    private fun showChatMenu() {
        val options = arrayOf("Clear Chat History", "Medical Safety Disclaimer")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Chat Options")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Clear Chat History?")
                            .setMessage("Are you sure you want to delete all messages in this conversation?")
                            .setPositiveButton("Clear") { _, _ ->
                                viewModel.clearChatHistory()
                                Toast.makeText(requireContext(), "Chat history cleared", Toast.LENGTH_SHORT).show()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    1 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Medical Disclaimer")
                            .setMessage("MediGuard AI provides general educational guidance and dose reminders only. It does not provide medical diagnoses or replace consultations with licensed healthcare providers. In medical emergencies, contact emergency services immediately.")
                            .setPositiveButton("Understood", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSearchDialog() {
        val input = EditText(requireContext()).apply {
            hint = "Search keywords..."
            setPadding(40, 20, 40, 20)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Search Messages")
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                val query = input.text.toString().trim()
                if (query.isNotEmpty()) {
                    val messages = viewModel.allMessages.value
                    val matchIndex = messages.indexOfLast { it.content.contains(query, ignoreCase = true) }
                    if (matchIndex != -1) {
                        binding.rvChat.smoothScrollToPosition(matchIndex)
                        Toast.makeText(requireContext(), "Found matching message", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(requireContext(), "No messages match \"$query\"", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.allMessages.collect { messages ->
                        val layoutManager = binding.rvChat.layoutManager as? LinearLayoutManager
                        val lastVisible = layoutManager?.findLastVisibleItemPosition() ?: -1
                        val totalItems = adapter.itemCount
                        val isNearBottom = totalItems == 0 || lastVisible >= totalItems - 3
                        val isUserMessage = messages.lastOrNull()?.isFromUser == true

                        adapter.submitList(messages) {
                            if (messages.isNotEmpty() && (isNearBottom || isUserMessage)) {
                                binding.rvChat.smoothScrollToPosition(messages.size - 1)
                            }
                        }
                    }
                }

                launch {
                    viewModel.isSending.collect { sending ->
                        if (sending) {
                            binding.progressBarSend.visibility = View.VISIBLE
                            binding.ivSendIcon.visibility = View.GONE
                            binding.btnSend.isEnabled = false
                            binding.btnSend.alpha = 0.6f
                        } else {
                            binding.progressBarSend.visibility = View.GONE
                            binding.ivSendIcon.visibility = View.VISIBLE
                            binding.btnSend.isEnabled = true
                            binding.btnSend.alpha = 1.0f
                        }
                    }
                }

                launch {
                    viewModel.activePrescription.collect { contextState ->
                        if (contextState != null) {
                            binding.layoutPrescriptionContext.visibility = View.VISIBLE
                            binding.tvPrescriptionContextTitle.text = contextState.title
                            val imageUriStr = contextState.imageUri
                            if (!imageUriStr.isNullOrBlank()) {
                                runCatching {
                                    val uri = Uri.parse(imageUriStr)
                                    val bmp = if (uri.scheme == "content") {
                                        requireContext().contentResolver.openInputStream(uri)?.use {
                                            android.graphics.BitmapFactory.decodeStream(it)
                                        }
                                    } else {
                                        val path = uri.path ?: imageUriStr
                                        android.graphics.BitmapFactory.decodeFile(path)
                                    }
                                    if (bmp != null) {
                                        binding.ivPrescriptionContextThumb.setImageBitmap(bmp)
                                    } else {
                                        binding.ivPrescriptionContextThumb.setImageResource(com.mediguard.app.R.drawable.ic_prescription_doc)
                                    }
                                }.onFailure {
                                    binding.ivPrescriptionContextThumb.setImageResource(com.mediguard.app.R.drawable.ic_prescription_doc)
                                }
                            } else {
                                binding.ivPrescriptionContextThumb.setImageResource(com.mediguard.app.R.drawable.ic_prescription_doc)
                            }
                        } else {
                            binding.layoutPrescriptionContext.visibility = View.GONE
                        }
                    }
                }

                launch {
                    viewModel.errorMessage.collect { errorMsg ->
                        if (!errorMsg.isNullOrBlank()) {
                            binding.tvChatErrorMessage.text = errorMsg
                            binding.layoutChatError.visibility = View.VISIBLE
                            binding.tvAssistantStatus.text = "Connection issue"
                            binding.tvAssistantStatus.setTextColor(Color.parseColor("#DC2626"))
                            binding.viewStatusDot.setBackgroundColor(Color.parseColor("#DC2626"))
                        } else {
                            binding.layoutChatError.visibility = View.GONE
                            connectivityManager?.let { cm -> updateNetworkStatus(isNetworkAvailable(cm)) }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        networkCallback?.let { cb ->
            try {
                connectivityManager?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
        }
        networkCallback = null
        connectivityManager = null
        super.onDestroyView()
        _binding = null
    }
}