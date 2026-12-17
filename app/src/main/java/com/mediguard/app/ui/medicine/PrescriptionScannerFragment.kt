package com.mediguard.app.ui.medicine

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.databinding.FragmentPrescriptionScannerBinding
import com.mediguard.app.domain.ocr.PrescriptionOcrEngine
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.mediguard.app.data.local.entity.DocumentEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

    // State to avoid duplicate uploads and to manage active document
    private var currentDocumentFile: File? = null
    private var currentDocumentUri: Uri? = null
    private var currentMimeType: String = "image/jpeg"
    private var currentFileName: String? = null
    private var currentDocumentId: String? = null
    private var uploadedObjectPath: String? = null
    private var isUploading = false
    private var cameraTempFile: File? = null

    private enum class SourceType {
        CAMERA, GALLERY, PDF
    }

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            launchCameraCapture()
        } else {
            Toast.makeText(
                requireContext(),
                "Camera permission is required to capture prescriptions",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // High-resolution camera capture launcher using FileProvider
    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success && cameraTempFile != null && cameraTempFile!!.exists()) {
            handleCapturedFile(cameraTempFile!!, "image/jpeg")
        } else {
            // If failed or cancelled, try preview fallback
            if (success) {
                Toast.makeText(requireContext(), "Camera capture incomplete", Toast.LENGTH_SHORT).show()
            }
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
                launchCameraCapture()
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

    private fun launchCameraCapture() {
        try {
            val cachePrescriptionDir = File(requireContext().cacheDir, "prescriptions").apply { mkdirs() }
            val file = File(cachePrescriptionDir, "camera_${System.currentTimeMillis()}.jpg")
            cameraTempFile = file
            val contentUri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                file
            )
            takePictureLauncher.launch(contentUri)
        } catch (_: Exception) {
            // Fallback to preview contract if FileProvider setup fails
            takePicturePreviewLauncher.launch(null)
        }
    }

    private fun highlightSourceCard(source: SourceType) {
        selectedSource = source

        val tealColor = ContextCompat.getColor(requireContext(), R.color.brand_teal)
        val selectedBg = ContextCompat.getColor(requireContext(), R.color.md_theme_light_primaryContainer)

        fun resetCard(card: MaterialCardView, iconView: android.widget.ImageView, titleView: android.widget.TextView, subView: android.widget.TextView) {
            card.strokeWidth = 1
            card.strokeColor = ContextCompat.getColor(requireContext(), R.color.md_theme_light_outlineVariant)
            card.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_surface))
            iconView.imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.mockup_text_muted))
            titleView.setTextColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_onSurface))
            subView.setTextColor(ContextCompat.getColor(requireContext(), R.color.mockup_text_muted))
        }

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
    private var recentDocumentsList: List<DocumentEntity> = emptyList()
    private var activeRecentDialog: com.google.android.material.bottomsheet.BottomSheetDialog? = null
    private var activeGridAdapter: RecentPrescriptionCardAdapter? = null
    private var activeDialogBinding: com.mediguard.app.databinding.DialogRecentPrescriptionsBinding? = null

    private fun setupRecentCards() {
        recentAdapter = RecentPrescriptionAdapter { doc ->
            loadPrescriptionDocument(doc)
        }
        binding.rvRecentPrescriptions.adapter = recentAdapter

        val userId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                documentViewModel.getRecentDocuments(userId).collect { docs ->
                    recentDocumentsList = docs
                    if (docs.isEmpty()) {
                        binding.rvRecentPrescriptions.visibility = View.GONE
                        binding.layoutRecentEmptyState.visibility = View.VISIBLE
                    } else {
                        binding.rvRecentPrescriptions.visibility = View.VISIBLE
                        binding.layoutRecentEmptyState.visibility = View.GONE
                        recentAdapter.submitList(docs)
                    }

                    activeGridAdapter?.submitList(docs)
                    activeDialogBinding?.let { b ->
                        b.tvDialogTitle.text = "Recent Prescriptions (${docs.size})"
                        if (docs.isEmpty()) {
                            activeRecentDialog?.dismiss()
                        }
                    }
                }
            }
        }

        binding.btnViewAllRecent.setOnClickListener {
            showAllRecentPrescriptionsDialog()
        }
    }

    private fun loadPrescriptionDocument(doc: DocumentEntity) {
        val localFile = doc.localPath?.let { File(it) }?.takeIf { it.exists() }
            ?: File(requireContext().filesDir, "prescriptions/${doc.fileName}").takeIf { it.exists() }
            ?: File(requireContext().cacheDir, "prescriptions/${doc.fileName}").takeIf { it.exists() }

        val localUri = localFile?.let { Uri.fromFile(it) }

        // If this prescription was already parsed or saved, reopen directly
        if (!doc.ocrText.isNullOrBlank()) {
            val bundle = Bundle().apply {
                putString("ocrText", doc.ocrText)
                putString("documentPath", doc.objectPath)
                putString("fileName", doc.fileName)
                putString("documentId", doc.id)
                putBoolean("isReopened", true)
                localUri?.let { putString("imageUri", it.toString()) }
            }
            findNavController().navigate(R.id.action_scanner_to_review, bundle)
            return
        }

        hasPrescriptionLoaded = true
        currentFileName = doc.fileName
        currentMimeType = doc.mimeType
        uploadedObjectPath = doc.objectPath
        currentDocumentId = doc.id

        if (localFile != null && localFile.exists()) {
            currentDocumentFile = localFile
            currentDocumentUri = localUri
            if (doc.mimeType.startsWith("image")) {
                val bmp = BitmapFactory.decodeFile(localFile.absolutePath)
                if (bmp != null) {
                    binding.ivCapturedPreview.setImageBitmap(bmp)
                } else {
                    binding.ivCapturedPreview.setImageResource(R.drawable.ic_prescription_doc)
                }
            } else {
                renderPdfPreviewFromFile(localFile)
            }
            binding.ivCapturedPreview.visibility = View.VISIBLE
            binding.layoutViewfinderOverlay.visibility = View.GONE
            runOcrAndNavigate()
        } else {
            binding.ivCapturedPreview.setImageResource(R.drawable.ic_prescription_doc)
            binding.ivCapturedPreview.visibility = View.VISIBLE
            binding.layoutViewfinderOverlay.visibility = View.GONE
            Toast.makeText(requireContext(), "Selected ${doc.title ?: doc.fileName}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAllRecentPrescriptionsDialog() {
        if (recentDocumentsList.isEmpty()) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Recent Prescriptions")
                .setMessage("No recent prescriptions found yet. Snap a photo or upload a prescription file above to start scanning.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(requireContext())
        val dialogBinding = com.mediguard.app.databinding.DialogRecentPrescriptionsBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        activeRecentDialog = dialog
        activeDialogBinding = dialogBinding

        dialogBinding.tvDialogTitle.text = "Recent Prescriptions (${recentDocumentsList.size})"

        val userId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"

        val gridAdapter = RecentPrescriptionCardAdapter(
            onItemClick = { doc ->
                dialog.dismiss()
                loadPrescriptionDocument(doc)
            },
            onDeleteClick = { doc ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Delete Prescription?")
                    .setMessage("Are you sure you want to delete \"${doc.title ?: doc.fileName}\"?")
                    .setPositiveButton("Delete") { _, _ ->
                        documentViewModel.deleteDocument(doc.id, userId)
                        Toast.makeText(requireContext(), "Prescription deleted", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        activeGridAdapter = gridAdapter

        dialogBinding.rvAllRecentPrescriptions.apply {
            layoutManager = androidx.recyclerview.widget.GridLayoutManager(requireContext(), 2)
            adapter = gridAdapter
        }
        gridAdapter.submitList(recentDocumentsList)

        dialogBinding.btnDeleteAllPrescriptions.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete All Prescriptions?")
                .setMessage("Are you sure you want to delete all recent prescriptions? This cannot be undone.")
                .setPositiveButton("Delete All") { _, _ ->
                    documentViewModel.deleteAllDocuments(userId)
                    dialog.dismiss()
                    Toast.makeText(requireContext(), "All prescriptions deleted", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        dialogBinding.btnCloseDialog.setOnClickListener {
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            activeRecentDialog = null
            activeGridAdapter = null
            activeDialogBinding = null
        }

        dialog.show()
    }

    private fun setupNextButton() {
        binding.btnNextReview.setOnClickListener {
            if (!hasPrescriptionLoaded || (currentDocumentFile == null && currentDocumentUri == null)) {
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
                return@setOnClickListener
            }

            runOcrAndNavigate()
        }
    }

    private fun runOcrAndNavigate() {
        viewLifecycleOwner.lifecycleScope.launch {
            binding.layoutScanLoading.visibility = View.VISIBLE
            binding.tvLoadingMessage.text = "Reading prescription text with OCR..."

            val ocrResult = withContext(Dispatchers.IO) {
                when {
                    currentDocumentUri != null -> {
                        PrescriptionOcrEngine.processDocument(
                            requireContext(),
                            currentDocumentUri!!,
                            currentMimeType
                        )
                    }
                    currentDocumentFile != null -> {
                        PrescriptionOcrEngine.processDocument(
                            requireContext(),
                            Uri.fromFile(currentDocumentFile!!),
                            currentMimeType
                        )
                    }
                    else -> PrescriptionOcrEngine.OcrResult.Empty()
                }
            }

            binding.layoutScanLoading.visibility = View.GONE

            when (ocrResult) {
                is PrescriptionOcrEngine.OcrResult.Success -> {
                    val bundle = Bundle().apply {
                        putString("ocrText", ocrResult.text)
                        putString("documentPath", uploadedObjectPath)
                        putString("fileName", currentFileName)
                        putString("documentId", currentDocumentId)
                        currentDocumentUri?.let { putString("imageUri", it.toString()) }
                    }
                    findNavController().navigate(R.id.action_scanner_to_review, bundle)
                }
                is PrescriptionOcrEngine.OcrResult.Empty -> {
                    promptCloudVisionFallbackDialog()
                }
                is PrescriptionOcrEngine.OcrResult.Error -> {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Scanning Notice")
                        .setMessage(ocrResult.message)
                        .setPositiveButton("Retry Local OCR") { _, _ ->
                            runOcrAndNavigate()
                        }
                        .setNeutralButton("Try Cloud AI") { _, _ ->
                            promptCloudVisionFallbackDialog()
                        }
                        .setNegativeButton("Dismiss", null)
                        .show()
                }
            }
        }
    }

    private fun promptCloudVisionFallbackDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("No Clear Text Detected")
            .setMessage(
                "Local on-device OCR could not detect clear printed text.\n\n" +
                "Would you like to try Cloud AI Vision to decipher cursive or difficult handwriting?\n\n" +
                "Privacy Notice: Explicit approval is required. If approved, this single image will be sent securely to Google Generative AI for transcription."
            )
            .setPositiveButton("Use Cloud AI") { _, _ ->
                runCloudVisionWithConsent()
            }
            .setNegativeButton("Retake / Choose Another", null)
            .show()
    }

    private fun runCloudVisionWithConsent() {
        val targetUri = currentDocumentUri ?: currentDocumentFile?.let { Uri.fromFile(it) } ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            binding.layoutScanLoading.visibility = View.VISIBLE
            binding.tvLoadingMessage.text = "Deciphering handwriting with Cloud AI Vision..."

            val authToken = runCatching {
                SupabaseService.client.auth.currentSessionOrNull()?.accessToken
            }.getOrNull()

            val ocrResult = PrescriptionOcrEngine.processWithCloudVision(
                context = requireContext(),
                uri = targetUri,
                userConsentGranted = true,
                authToken = authToken
            )

            binding.layoutScanLoading.visibility = View.GONE

            when (ocrResult) {
                is PrescriptionOcrEngine.OcrResult.Success -> {
                    val bundle = Bundle().apply {
                        putString("ocrText", ocrResult.text)
                        putString("documentPath", uploadedObjectPath)
                        putString("fileName", currentFileName)
                        putString("documentId", currentDocumentId)
                        currentDocumentUri?.let { putString("imageUri", it.toString()) }
                    }
                    findNavController().navigate(R.id.action_scanner_to_review, bundle)
                }
                is PrescriptionOcrEngine.OcrResult.Empty -> {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("No Readable Text")
                        .setMessage("Even with Cloud AI Vision, readable text could not be extracted. Please retake the photo under brighter lighting.")
                        .setPositiveButton("OK", null)
                        .show()
                }
                is PrescriptionOcrEngine.OcrResult.Error -> {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Cloud Vision Error")
                        .setMessage(ocrResult.message)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    private fun handleCapturedFile(file: File, mimeType: String) {
        val persistentDir = File(requireContext().filesDir, "prescriptions").apply { mkdirs() }
        val persistentFile = File(persistentDir, file.name)
        try {
            if (persistentFile.absolutePath != file.absolutePath) {
                file.copyTo(persistentFile, overwrite = true)
            }
        } catch (_: Exception) {}

        val targetFile = if (persistentFile.exists()) persistentFile else file
        currentDocumentFile = targetFile
        currentDocumentUri = Uri.fromFile(targetFile)
        currentMimeType = mimeType
        currentFileName = targetFile.name
        hasPrescriptionLoaded = true
        uploadedObjectPath = null

        val bmp = BitmapFactory.decodeFile(targetFile.absolutePath)
        if (bmp != null) {
            binding.ivCapturedPreview.setImageBitmap(bmp)
            binding.ivCapturedPreview.visibility = View.VISIBLE
            binding.layoutViewfinderOverlay.visibility = View.GONE
        }
    }

    private fun handleCapturedBitmap(bitmap: Bitmap) {
        binding.ivCapturedPreview.setImageBitmap(bitmap)
        binding.ivCapturedPreview.visibility = View.VISIBLE
        binding.layoutViewfinderOverlay.visibility = View.GONE
        hasPrescriptionLoaded = true
        uploadedObjectPath = null

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val persistentDir = File(requireContext().filesDir, "prescriptions").apply { mkdirs() }
            val fileName = "prescription_${UUID.randomUUID()}.jpg"
            val file = File(persistentDir, fileName)
            val stream = FileOutputStream(file)
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
            stream.flush()
            stream.close()

            currentDocumentFile = file
            currentDocumentUri = Uri.fromFile(file)
            currentMimeType = "image/jpeg"
            currentFileName = file.name
        }
    }

    private fun handleFileSelection(uri: Uri) {
        val resolver = requireContext().contentResolver
        val mimeType = resolver.getType(uri) ?: if (uri.toString().endsWith(".pdf")) "application/pdf" else "image/jpeg"
        val extension = if (mimeType.contains("pdf")) "pdf" else "jpg"
        val fileName = "prescription_${UUID.randomUUID()}.$extension"

        currentMimeType = mimeType
        currentFileName = fileName
        uploadedObjectPath = null

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val persistentDir = File(requireContext().filesDir, "prescriptions").apply { mkdirs() }
            val localCachedFile = File(persistentDir, fileName)

            try {
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(localCachedFile).use { output ->
                        input.copyTo(output)
                    }
                }

                currentDocumentFile = localCachedFile
                currentDocumentUri = Uri.fromFile(localCachedFile)
                hasPrescriptionLoaded = true

                withContext(Dispatchers.Main) {
                    if (mimeType.contains("pdf")) {
                        renderPdfPreviewFromFile(localCachedFile)
                    } else {
                        val bmp = BitmapFactory.decodeFile(localCachedFile.absolutePath)
                        if (bmp != null) {
                            binding.ivCapturedPreview.setImageBitmap(bmp)
                            binding.ivCapturedPreview.visibility = View.VISIBLE
                            binding.layoutViewfinderOverlay.visibility = View.GONE
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "Failed to read file: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun renderPdfPreviewFromFile(pdfFile: File) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount > 0) {
                val page = renderer.openPage(0)
                val width = page.width
                val height = page.height
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()

                binding.ivCapturedPreview.setImageBitmap(bmp)
                binding.ivCapturedPreview.visibility = View.VISIBLE
                binding.layoutViewfinderOverlay.visibility = View.GONE
                return
            }
        } catch (_: Exception) {
            // Fallback to pdf icon
        } finally {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
        binding.ivCapturedPreview.setImageResource(R.drawable.ic_pdf_rounded)
        binding.ivCapturedPreview.visibility = View.VISIBLE
        binding.layoutViewfinderOverlay.visibility = View.GONE
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                documentViewModel.uploadState.collect { state ->
                    when (state) {
                        is UploadState.Idle -> {
                            isUploading = false
                        }
                        is UploadState.Uploading -> {
                            isUploading = true
                        }
                        is UploadState.Success -> {
                            isUploading = false
                            currentDocumentId = state.path
                        }
                        is UploadState.Error -> {
                            isUploading = false
                            // Non-fatal for local OCR, but inform user
                            Toast.makeText(
                                requireContext(),
                                "Cloud backup note: ${state.message}",
                                Toast.LENGTH_SHORT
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