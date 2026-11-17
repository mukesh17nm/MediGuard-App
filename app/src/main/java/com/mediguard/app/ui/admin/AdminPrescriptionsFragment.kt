package com.mediguard.app.ui.admin

import android.graphics.BitmapFactory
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
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.DocumentDto
import com.mediguard.app.databinding.DialogAdminViewPrescriptionBinding
import com.mediguard.app.databinding.FragmentAdminPrescriptionsBinding
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class AdminPrescriptionsFragment : Fragment() {

    private var _binding: FragmentAdminPrescriptionsBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by activityViewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var adapter: AdminPrescriptionAdapter
    private var allDocuments: List<DocumentDto> = emptyList()
    private var activeFilterType: String = "ALL" // ALL, IMAGE, PDF
    private var filterUserId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filterUserId = arguments?.getString("filterUserId")
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminPrescriptionsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupListeners()
        setupFilterChips()
        observeViewModel()

        adminViewModel.loadAdminDocuments(filterUserId = filterUserId)
    }

    private fun setupRecyclerView() {
        adapter = AdminPrescriptionAdapter { doc ->
            promptAuditReasonAndOpen(doc)
        }
        binding.rvPrescriptions.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPrescriptions.adapter = adapter
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener {
            findNavController().popBackStack()
        }

        binding.btnRefresh.setOnClickListener {
            adminViewModel.loadAdminDocuments(
                searchQuery = binding.etSearchPrescription.text?.toString(),
                filterUserId = filterUserId
            )
        }

        binding.btnRetry.setOnClickListener {
            adminViewModel.loadAdminDocuments(filterUserId = filterUserId)
        }

        binding.etSearchPrescription.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyLocalFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun setupFilterChips() {
        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            activeFilterType = when {
                checkedIds.contains(R.id.chipAll) -> "ALL"
                checkedIds.contains(R.id.chipImages) -> "IMAGE"
                checkedIds.contains(R.id.chipPdfs) -> "PDF"
                else -> "ALL"
            }
            applyLocalFilters()
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.adminDocuments.collect { list ->
                        allDocuments = list
                        applyLocalFilters()
                    }
                }

                launch {
                    adminViewModel.documentsLoading.collect { loading ->
                        binding.progressPrescriptions.visibility = if (loading) View.VISIBLE else View.GONE
                        if (loading) {
                            binding.layoutError.visibility = View.GONE
                            binding.layoutEmpty.visibility = View.GONE
                        }
                    }
                }

                launch {
                    adminViewModel.documentsError.collect { error ->
                        if (error != null) {
                            binding.layoutError.visibility = View.VISIBLE
                            binding.tvErrorMessage.text = error
                            binding.rvPrescriptions.visibility = View.GONE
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
        val query = binding.etSearchPrescription.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()

        val filtered = allDocuments.filter { doc ->
            val matchesQuery = query.isBlank() ||
                doc.fileName.lowercase(Locale.ROOT).contains(query) ||
                doc.userId.lowercase(Locale.ROOT).contains(query)

            val isPdf = doc.fileName.endsWith(".pdf", ignoreCase = true) || doc.mimeType.contains("pdf", ignoreCase = true)
            val matchesType = when (activeFilterType) {
                "IMAGE" -> !isPdf
                "PDF" -> isPdf
                else -> true
            }

            matchesQuery && matchesType
        }

        adapter.submitList(filtered)
        binding.tvPrescriptionCount.text = "${filtered.size} Patient Upload(s)"

        val isEmpty = filtered.isEmpty() && !adminViewModel.documentsLoading.value && adminViewModel.documentsError.value == null
        binding.layoutEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        binding.rvPrescriptions.visibility = if (isEmpty) View.GONE else View.VISIBLE
    }

    /**
     * Mandatory clinical review reason prompt before opening confidential medical data.
     */
    private fun promptAuditReasonAndOpen(doc: DocumentDto) {
        val dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_audit_reason_prompt, null)
        val rgReasons = dialogView.findViewById<RadioGroup>(R.id.rgAuditReasons)
        val etCustomReason = dialogView.findViewById<EditText>(R.id.etCustomReason)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Audit Review: Reason Required")
            .setView(dialogView)
            .setPositiveButton("Authorize & View", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveBtn.setOnClickListener {
                val selectedId = rgReasons.checkedRadioButtonId
                val reasonText = when (selectedId) {
                    R.id.rbReason1 -> "Patient requested prescription dosage or interaction review"
                    R.id.rbReason2 -> "Investigating reported OCR prescription extraction error"
                    R.id.rbReason3 -> "Clinical inquiry regarding adverse drug interaction"
                    R.id.rbReason4 -> "Quality assurance & patient support verification"
                    else -> etCustomReason.text?.toString()?.trim().orEmpty()
                }

                if (reasonText.isBlank()) {
                    Toast.makeText(requireContext(), "A legitimate review reason is required to access patient data.", Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    openPrescriptionViewer(doc, reasonText)
                }
            }
        }

        dialog.show()
    }

    private fun openPrescriptionViewer(doc: DocumentDto, reason: String) {
        val dialogBinding = DialogAdminViewPrescriptionBinding.inflate(layoutInflater)
        dialogBinding.tvDialogFileName.text = doc.fileName
        dialogBinding.tvDialogPatientUid.text = "Patient UID: ${doc.userId}"
        dialogBinding.tvDialogUploadDate.text = doc.createdAt.take(19).replace("T", " ")
        dialogBinding.tvDialogMimeBadge.text = doc.mimeType.uppercase(Locale.ROOT)
        dialogBinding.tvDialogStoragePath.text = doc.objectPath

        viewLifecycleOwner.lifecycleScope.launch {
            val localDoc = withContext(Dispatchers.IO) {
                try {
                    val db = com.mediguard.app.data.local.AppDatabase.getDatabase(requireContext())
                    db.documentDao().getDocumentByIdAny(doc.id)
                } catch (_: Exception) {
                    null
                }
            }
            if (localDoc != null) {
                dialogBinding.tvDialogDiagnosis.text = localDoc.diagnosis?.ifBlank { "Not specified" } ?: "Not specified"
                dialogBinding.tvDialogPrescriptionDate.text = localDoc.prescriptionDate?.ifBlank { "--" } ?: "--"
                dialogBinding.tvDialogMedicinesCount.text = "${localDoc.medicinesCount} meds"
                dialogBinding.tvDialogPatientName.text = localDoc.patientName?.ifBlank { "--" } ?: "--"
            } else {
                dialogBinding.tvDialogDiagnosis.text = "Cloud metadata synced (OCR report on device)"
                dialogBinding.tvDialogPrescriptionDate.text = "--"
                dialogBinding.tvDialogMedicinesCount.text = "0 meds"
                dialogBinding.tvDialogPatientName.text = "--"
            }
        }

        val previewDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnDialogClose.setOnClickListener {
            previewDialog.dismiss()
        }

        fun loadDocumentContent() {
            dialogBinding.progressLoadingPreview.visibility = View.VISIBLE
            dialogBinding.layoutPreviewError.visibility = View.GONE
            dialogBinding.ivPrescriptionPreview.visibility = View.GONE

            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    // 1. Authorize & generate short-lived signed URL (10 min)
                    val signedUrlResult = adminViewModel.getAdminSignedPrescriptionUrl(
                        objectPath = doc.objectPath,
                        targetUserId = doc.userId,
                        reason = reason
                    )

                    if (signedUrlResult.isFailure) {
                        dialogBinding.progressLoadingPreview.visibility = View.GONE
                        dialogBinding.layoutPreviewError.visibility = View.VISIBLE
                        val err = signedUrlResult.exceptionOrNull()
                        val msg = when {
                            err is java.io.FileNotFoundException || err?.message?.contains("not found", ignoreCase = true) == true ->
                                "Original prescription file (${doc.fileName}) is not available in cloud storage or local cache.\n\n" +
                                "Action required: The patient (${doc.userId.take(8)}) should open MediGuard on their device and tap 'Sync data with cloud' in More, or re-scan the prescription."
                            err?.message?.contains("Access Denied", ignoreCase = true) == true || err?.message?.contains("Unauthorized", ignoreCase = true) == true ->
                                "Access Denied: You do not have verified administrator privileges to view this patient's documents."
                            else ->
                                "Unable to retrieve document: ${err?.message ?: "Authorization failed"}"
                        }
                        dialogBinding.tvPreviewErrorMessage.text = msg
                        return@launch
                    }

                    // 2. Fetch authenticated bytes for secure in-app rendering
                    val cleanPath = doc.objectPath.trim().removePrefix("/").removePrefix("prescriptions/").removePrefix("/")
                    val bytes = withContext(Dispatchers.IO) {
                        try {
                            SupabaseService.client.storage["prescriptions"].downloadAuthenticated(cleanPath)
                        } catch (downloadEx: Exception) {
                            val signedUrl = signedUrlResult.getOrNull()
                            if (!signedUrl.isNullOrBlank()) {
                                java.net.URL(signedUrl).openStream().use { it.readBytes() }
                            } else {
                                throw downloadEx
                            }
                        }
                    }

                    val bmp = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }

                    dialogBinding.progressLoadingPreview.visibility = View.GONE
                    if (bmp != null) {
                        dialogBinding.ivPrescriptionPreview.setImageBitmap(bmp)
                        dialogBinding.ivPrescriptionPreview.visibility = View.VISIBLE
                        dialogBinding.tvZoomHint.visibility = View.VISIBLE
                        dialogBinding.btnResetZoom.visibility = View.VISIBLE

                        attachInteractiveZoom(dialogBinding.ivPrescriptionPreview, bmp, dialogBinding.btnResetZoom)
                    } else {
                        // PDF or unrenderable image
                        dialogBinding.layoutPreviewError.visibility = View.VISIBLE
                        dialogBinding.tvPreviewErrorMessage.text = "PDF or non-image format (${doc.mimeType}). Preserved securely in storage."
                    }
                } catch (e: Exception) {
                    dialogBinding.progressLoadingPreview.visibility = View.GONE
                    dialogBinding.layoutPreviewError.visibility = View.VISIBLE
                    val msg = when {
                        e is java.io.FileNotFoundException || e.message?.contains("not_found", ignoreCase = true) == true || e.message?.contains("NoSuchKey", ignoreCase = true) == true ->
                            "Original prescription file (${doc.fileName}) is not available in cloud storage or local cache.\n\n" +
                            "Action required: The patient (${doc.userId.take(8)}) should open MediGuard on their device and tap 'Sync data with cloud' in More, or re-scan the prescription."
                        e.message?.contains("Access Denied", ignoreCase = true) == true || e.message?.contains("Unauthorized", ignoreCase = true) == true ->
                            "Access Denied: Insufficient administrator permissions."
                        else ->
                            "Unable to load document: ${e.message ?: "Network or connection error"}"
                    }
                    dialogBinding.tvPreviewErrorMessage.text = msg
                }
            }
        }

        dialogBinding.btnReloadPreview.setOnClickListener {
            loadDocumentContent()
        }

        loadDocumentContent()
        previewDialog.show()
    }

    private fun attachInteractiveZoom(
        imageView: android.widget.ImageView,
        bitmap: android.graphics.Bitmap,
        btnReset: View?
    ) {
        imageView.scaleType = android.widget.ImageView.ScaleType.MATRIX
        val matrix = android.graphics.Matrix()
        val savedMatrix = android.graphics.Matrix()
        val startPoint = android.graphics.PointF()
        val midPoint = android.graphics.PointF()
        var oldDist = 1f
        var mode = 0 // 0: NONE, 1: DRAG, 2: ZOOM

        fun resetMatrix() {
            val viewWidth = imageView.width.toFloat().takeIf { it > 0 } ?: return
            val viewHeight = imageView.height.toFloat().takeIf { it > 0 } ?: return
            val bmpWidth = bitmap.width.toFloat()
            val bmpHeight = bitmap.height.toFloat()

            val scale = minOf(viewWidth / bmpWidth, viewHeight / bmpHeight)
            val dx = (viewWidth - bmpWidth * scale) / 2f
            val dy = (viewHeight - bmpHeight * scale) / 2f

            matrix.reset()
            matrix.postScale(scale, scale)
            matrix.postTranslate(dx, dy)
            imageView.imageMatrix = matrix
        }

        imageView.post { resetMatrix() }
        btnReset?.setOnClickListener { resetMatrix() }

        imageView.setOnTouchListener { v, event ->
            v.parent?.requestDisallowInterceptTouchEvent(true)
            when (event.action and android.view.MotionEvent.ACTION_MASK) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    savedMatrix.set(matrix)
                    startPoint.set(event.x, event.y)
                    mode = 1 // DRAG
                }
                android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                    val dx = event.getX(0) - event.getX(1)
                    val dy = event.getY(0) - event.getY(1)
                    oldDist = kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                    if (oldDist > 10f) {
                        savedMatrix.set(matrix)
                        midPoint.set((event.getX(0) + event.getX(1)) / 2f, (event.getY(0) + event.getY(1)) / 2f)
                        mode = 2 // ZOOM
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_POINTER_UP -> {
                    mode = 0
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (mode == 1) { // DRAG
                        matrix.set(savedMatrix)
                        matrix.postTranslate(event.x - startPoint.x, event.y - startPoint.y)
                    } else if (mode == 2) { // ZOOM
                        val dx = event.getX(0) - event.getX(1)
                        val dy = event.getY(0) - event.getY(1)
                        val newDist = kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                        if (newDist > 10f) {
                            matrix.set(savedMatrix)
                            val scale = newDist / oldDist
                            matrix.postScale(scale, scale, midPoint.x, midPoint.y)
                        }
                    }
                }
            }
            imageView.imageMatrix = matrix
            true
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
