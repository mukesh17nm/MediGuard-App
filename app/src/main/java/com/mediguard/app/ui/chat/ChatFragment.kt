package com.mediguard.app.ui.chat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    private var tempCameraUri: Uri? = null

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            tempCameraUri?.let { handleSelectedAttachment(it) }
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            handleSelectedAttachment(uri)
        }
    }

    private val documentPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleSelectedAttachment(uri)
        }
    }

    private val speechRecognizerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val recognizedText = matches?.firstOrNull()
            if (!recognizedText.isNullOrBlank()) {
                binding.etMessage.setText(recognizedText)
                binding.etMessage.setSelection(recognizedText.length)
            }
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

        binding.rvChat.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                updateScrollToBottomButtonVisibility()
            }
        })

        binding.btnScrollToBottom.setOnClickListener {
            if (adapter.itemCount > 0) {
                binding.rvChat.smoothScrollToPosition(adapter.itemCount - 1)
            }
        }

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
            showAttachmentOptionsDialog()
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

        // Suggestions and Welcome initial state setup
        val dateFormat = SimpleDateFormat("'Today,' d MMM yyyy", Locale.getDefault())
        binding.tvChatDate.text = dateFormat.format(Date())
        val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
        binding.tvWelcomeTimestamp.text = timeFormat.format(Date())

        binding.cardSuggestMedicine.setOnClickListener {
            viewModel.sendMessage("Tell me about this medicine", null, null)
        }
        binding.cardSuggestReport.setOnClickListener {
            viewModel.sendMessage("Explain my lab report", null, null)
        }
        binding.cardSuggestSideEffects.setOnClickListener {
            viewModel.sendMessage("What are the side effects?", null, null)
        }
        binding.cardSuggestTips.setOnClickListener {
            viewModel.sendMessage("General health tips", null, null)
        }

        binding.btnMic.setOnClickListener {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask MediGuard AI...")
            }
            try {
                speechRecognizerLauncher.launch(intent)
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Voice input not supported on this device", Toast.LENGTH_SHORT).show()
            }
        }

        // Auto-scroll chat on keyboard appearance ONLY if user was already viewing the latest message
        binding.rvChat.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            if (bottom < oldBottom && adapter.itemCount > 0) {
                val lm = _binding?.rvChat?.layoutManager as? LinearLayoutManager
                val lastVisible = lm?.findLastVisibleItemPosition() ?: -1
                val totalItems = adapter.itemCount
                // Only scroll if user was already at or near the very bottom (within 1 item)
                if (lastVisible >= totalItems - 2) {
                    _binding?.rvChat?.post {
                        _binding?.rvChat?.scrollToPosition(totalItems - 1)
                    }
                }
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

    private fun showAttachmentOptionsDialog() {
        val options = arrayOf(
            "Take Photo (Camera)",
            "Choose from Gallery",
            "Browse Files (PDF / Documents)"
        )

        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle("Attach to Chat")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> takeCameraPhoto()
                    1 -> galleryLauncher.launch("image/*")
                    2 -> documentPickerLauncher.launch(arrayOf("image/*", "application/pdf", "text/*"))
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun takeCameraPhoto() {
        try {
            val cameraDir = File(requireContext().cacheDir, "camera_attachments")
            if (!cameraDir.exists()) cameraDir.mkdirs()
            val photoFile = File(cameraDir, "chat_capture_${System.currentTimeMillis()}.jpg")
            val uri = androidx.core.content.FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                photoFile
            )
            tempCameraUri = uri
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Unable to open camera: ${e.message}", Toast.LENGTH_SHORT).show()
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
                    if (nameIndex != -1) fileName = cursor.getString(nameIndex) ?: "document"
                    if (sizeIndex != -1) fileSize = cursor.getLong(sizeIndex)
                }
            }

            if (fileName == "document") {
                val mime = requireContext().contentResolver.getType(uri).orEmpty()
                fileName = if (mime.contains("pdf")) {
                    "document_${System.currentTimeMillis()}.pdf"
                } else {
                    "photo_${System.currentTimeMillis()}.jpg"
                }
            }

            // 10 MB limit
            if (fileSize > 10 * 1024 * 1024) {
                Toast.makeText(requireContext(), "File exceeds 10MB limit", Toast.LENGTH_SHORT).show()
                return
            }

            selectedAttachmentUri = uri
            selectedAttachmentName = fileName

            _binding?.let { b ->
                b.tvAttachmentName.text = fileName
                b.layoutAttachmentPreview.visibility = View.VISIBLE
            }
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
        val options = arrayOf("New Chat Session", "Clear Chat History", "Medical Safety Disclaimer")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Chat Options")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        viewModel.startNewChat()
                        Toast.makeText(requireContext(), "Started new conversation session", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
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
                    2 -> {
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
                        if (messages.isEmpty()) {
                            binding.layoutWelcomeSuggestions.visibility = View.VISIBLE
                            binding.rvChat.visibility = View.GONE
                        } else {
                            binding.layoutWelcomeSuggestions.visibility = View.GONE
                            binding.rvChat.visibility = View.VISIBLE
                        }

                        val layoutManager = binding.rvChat.layoutManager as? LinearLayoutManager
                        val lastVisible = layoutManager?.findLastVisibleItemPosition() ?: -1
                        val totalItems = adapter.itemCount
                        val isNearBottom = totalItems == 0 || lastVisible >= totalItems - 3
                        val isUserMessage = messages.lastOrNull()?.isFromUser == true

                        adapter.submitList(messages) {
                            val b = _binding ?: return@submitList
                            if (messages.isNotEmpty() && (isNearBottom || isUserMessage)) {
                                b.rvChat.smoothScrollToPosition(messages.size - 1)
                            }
                            updateScrollToBottomButtonVisibility()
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

    private fun updateScrollToBottomButtonVisibility() {
        val b = _binding ?: return
        val lm = b.rvChat.layoutManager as? LinearLayoutManager ?: return
        val totalItems = adapter.itemCount
        if (totalItems <= 1 || b.rvChat.visibility != View.VISIBLE) {
            b.btnScrollToBottom.visibility = View.GONE
            return
        }
        val lastVisible = lm.findLastVisibleItemPosition()
        val isScrolledUp = lastVisible < totalItems - 1
        if (isScrolledUp) {
            if (b.btnScrollToBottom.visibility != View.VISIBLE) {
                b.btnScrollToBottom.visibility = View.VISIBLE
                b.btnScrollToBottom.alpha = 0f
                b.btnScrollToBottom.animate().alpha(1f).setDuration(180).start()
            }
        } else {
            if (b.btnScrollToBottom.visibility == View.VISIBLE) {
                b.btnScrollToBottom.animate().alpha(0f).setDuration(180).withEndAction {
                    _binding?.btnScrollToBottom?.visibility = View.GONE
                }.start()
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