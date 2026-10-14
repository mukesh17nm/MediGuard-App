package com.mediguard.app.ui.medicine

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import io.github.jan.supabase.gotrue.auth
import com.mediguard.app.databinding.FragmentPrescriptionScannerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID

class PrescriptionScannerFragment : Fragment() {

    private var _binding: FragmentPrescriptionScannerBinding? = null
    private val binding get() = _binding!!

    private val documentViewModel: DocumentViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    private var isTipsExpanded = true
    private var selectedSource = SourceType.CAMERA
    private var hasPrescriptionLoaded = false

    private enum class SourceType {
        CAMERA, GALLERY, PDF
    }

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            takePicturePreviewLauncher.launch(null)
        } else {
            Toast.makeText(
                requireContext(),
                "Camera permission is required to capture prescriptions",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val takePicturePreviewLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            handleCapturedBitmap(bitmap)
        }
    }

    private val getContentLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleFileSelection(it) }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPrescriptionScannerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupTopBar()
        setupSourceSelection()
        setupTipsSection()
        setupRecentCards()
        setupNextButton()
        observeViewModel()
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnHelp.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Prescription Scanning Tips")
                .setMessage(
                    "• Ensure the prescription is placed flat under good lighting.\n" +
                    "• Make sure doctor's notes, clinic header, and medicine names are clearly readable.\n" +
                    "• You can snap a photo, pick an image from gallery, or upload a digital PDF."
                )
                .setPositiveButton("Got it", null)
                .show()
        }
    }

    private fun setupSourceSelection() {
        highlightSourceCard(SourceType.CAMERA)

        binding.cardCamera.setOnClickListener {
            highlightSourceCard(SourceType.CAMERA)
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                takePicturePreviewLauncher.launch(null)
            } else {
                requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        binding.cardGallery.setOnClickListener {
            highlightSourceCard(SourceType.GALLERY)
            getContentLauncher.launch("image/*")
        }

        binding.cardPdf.setOnClickListener {
            highlightSourceCard(SourceType.PDF)
            getContentLauncher.launch("application/pdf")
        }
    }

    private fun highlightSourceCard(source: SourceType) {
        selectedSource = source

        val tealColor = ContextCompat.getColor(requireContext(), R.color.brand_teal)
        val selectedBg = ContextCompat.getColor(requireContext(), R.color.md_theme_light_primaryContainer)

        // Helper to reset a card
        fun resetCard(card: MaterialCardView, iconView: android.widget.ImageView, titleView: android.widget.TextView, subView: android.widget.TextView) {
            card.strokeWidth = 1
            card.strokeColor = ContextCompat.getColor(requireContext(), R.color.md_theme_light_outlineVariant)
            card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_surface))
            iconView.imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.mockup_text_muted))
            titleView.setTextColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_onSurface))
            subView.setTextColor(ContextCompat.getColor(requireContext(), R.color.mockup_text_muted))
        }

        // Helper to activate a card
        fun activateCard(card: MaterialCardView, iconView: android.widget.ImageView, titleView: android.widget.TextView, subView: android.widget.TextView) {
            card.strokeWidth = 3
            card.strokeColor = tealColor
            card.setCardBackgroundColor(selectedBg)
            iconView.imageTintList = android.content.res.ColorStateList.valueOf(tealColor)
            titleView.setTextColor(tealColor)
            subView.setTextColor(tealColor)
        }

        resetCard(binding.cardCamera, binding.ivCameraIcon, binding.tvCameraTitle, binding.tvCameraSubtitle)
        resetCard(binding.cardGallery, binding.ivGalleryIcon, binding.tvGalleryTitle, binding.tvGallerySubtitle)
        resetCard(binding.cardPdf, binding.ivPdfIcon, binding.tvPdfTitle, binding.tvPdfSubtitle)

        when (source) {
            SourceType.CAMERA -> activateCard(binding.cardCamera, binding.ivCameraIcon, binding.tvCameraTitle, binding.tvCameraSubtitle)
            SourceType.GALLERY -> activateCard(binding.cardGallery, binding.ivGalleryIcon, binding.tvGalleryTitle, binding.tvGallerySubtitle)
            SourceType.PDF -> activateCard(binding.cardPdf, binding.ivPdfIcon, binding.tvPdfTitle, binding.tvPdfSubtitle)
        }
    }

    private fun setupTipsSection() {
        binding.layoutTipsHeader.setOnClickListener {
            isTipsExpanded = !isTipsExpanded
            binding.layoutTipsContent.visibility = if (isTipsExpanded) View.VISIBLE else View.GONE
            binding.ivTipsChevron.rotation = if (isTipsExpanded) 180f else 0f
        }
    }

    private lateinit var recentAdapter: RecentPrescriptionAdapter

    private fun setupRecentCards() {
        recentAdapter = RecentPrescriptionAdapter { doc ->
            hasPrescriptionLoaded = true
            val file = java.io.File(doc.objectPath)
            if (file.exists() && doc.mimeType.startsWith("image")) {
                val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    binding.ivCapturedPreview.setImageBitmap(bmp)
                } else {
                    binding.ivCapturedPreview.setImageResource(R.drawable.ic_prescription_doc)
                }
            } else {
                binding.ivCapturedPreview.setImageResource(R.drawable.ic_prescription_doc)
            }
            binding.ivCapturedPreview.visibility = View.VISIBLE
            binding.layoutViewfinderOverlay.visibility = View.GONE
            Toast.makeText(requireContext(), "Loaded ${doc.fileName}", Toast.LENGTH_SHORT).show()
        }
        binding.rvRecentPrescriptions.adapter = recentAdapter

        val userId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                documentViewModel.getRecentDocuments(userId).collect { docs ->
                    if (docs.isEmpty()) {
                        binding.rvRecentPrescriptions.visibility = View.GONE
                        binding.layoutRecentEmptyState.visibility = View.VISIBLE
                    } else {
                        binding.rvRecentPrescriptions.visibility = View.VISIBLE
                        binding.layoutRecentEmptyState.visibility = View.GONE
                        recentAdapter.submitList(docs)
                    }
                }
            }
        }

        binding.btnViewAllRecent.setOnClickListener {
            binding.rvRecentPrescriptions.smoothScrollToPosition(0)
        }
    }

    private fun setupNextButton() {
        binding.btnNextReview.setOnClickListener {
            if (hasPrescriptionLoaded) {
                findNavController().navigate(R.id.action_scanner_to_review)
            } else {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("No Prescription Selected")
                    .setMessage("Please take a photo, select an image from your gallery, or upload a PDF to continue.")
                    .setPositiveButton("Take Photo") { _, _ ->
                        binding.cardCamera.performClick()
                    }
                    .setNegativeButton("Choose File") { _, _ ->
                        binding.cardGallery.performClick()
                    }
                    .show()
            }
        }
    }

    private fun handleCapturedBitmap(bitmap: Bitmap) {
        binding.ivCapturedPreview.setImageBitmap(bitmap)
        binding.ivCapturedPreview.visibility = View.VISIBLE
        binding.layoutViewfinderOverlay.visibility = View.GONE
        hasPrescriptionLoaded = true

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
            val inputStream = ByteArrayInputStream(stream.toByteArray())
            val fileName = "prescription_${UUID.randomUUID()}.jpg"
            withContext(Dispatchers.Main) {
                documentViewModel.uploadPrescription(fileName, inputStream)
            }
        }
    }

    private fun handleFileSelection(uri: Uri) {
        val resolver = requireContext().contentResolver
        val inputStream = resolver.openInputStream(uri)

        if (inputStream != null) {
            val extension = resolver.getType(uri)?.split("/")?.lastOrNull() ?: "bin"
            val fileName = "prescription_${UUID.randomUUID()}.$extension"

            if (extension.contains("image", ignoreCase = true) || extension in listOf("jpg", "jpeg", "png", "webp")) {
                try {
                    val previewStream = resolver.openInputStream(uri)
                    val bmp = BitmapFactory.decodeStream(previewStream)
                    if (bmp != null) {
                        binding.ivCapturedPreview.setImageBitmap(bmp)
                        binding.ivCapturedPreview.visibility = View.VISIBLE
                        binding.layoutViewfinderOverlay.visibility = View.GONE
                    }
                } catch (_: Exception) {}
            } else {
                binding.ivCapturedPreview.setImageResource(R.drawable.ic_pdf_rounded)
                binding.ivCapturedPreview.visibility = View.VISIBLE
                binding.layoutViewfinderOverlay.visibility = View.GONE
            }

            hasPrescriptionLoaded = true
            documentViewModel.uploadPrescription(fileName, inputStream)
        } else {
            Toast.makeText(requireContext(), "Unable to open selected file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                documentViewModel.uploadState.collect { state ->
                    when (state) {
                        is UploadState.Idle -> {
                            binding.layoutScanLoading.visibility = View.GONE
                        }
                        is UploadState.Uploading -> {
                            binding.layoutScanLoading.visibility = View.VISIBLE
                            binding.tvLoadingMessage.text = "Uploading prescription to secure storage..."
                        }
                        is UploadState.Success -> {
                            binding.layoutScanLoading.visibility = View.GONE
                            Toast.makeText(
                                requireContext(),
                                "Prescription saved to cloud storage successfully!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        is UploadState.Error -> {
                            binding.layoutScanLoading.visibility = View.GONE
                            Toast.makeText(
                                requireContext(),
                                "Upload error: ${state.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}