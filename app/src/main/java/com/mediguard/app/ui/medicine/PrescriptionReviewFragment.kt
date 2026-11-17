package com.mediguard.app.ui.medicine

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.databinding.DialogEditPrescriptionMedicineBinding
import com.mediguard.app.databinding.FragmentPrescriptionReviewBinding
import com.mediguard.app.domain.medical.PrescriptionDrugKnowledge
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.domain.model.PrescriptionSummary
import com.mediguard.app.util.PrescriptionParser
import io.github.jan.supabase.gotrue.auth
import java.util.Calendar
import java.util.Locale
import java.util.UUID

class PrescriptionReviewFragment : Fragment() {

    private var _binding: FragmentPrescriptionReviewBinding? = null
    private val binding get() = _binding!!

    private val medicineViewModel: MedicineViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    private val documentViewModel: DocumentViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    private lateinit var medicineAdapter: PrescriptionMedicineAdapter
    private val currentMedicines = mutableListOf<ExtractedMedicine>()
    private var currentSummary: PrescriptionSummary? = null

    private var documentId: String? = null
    private var isReopened: Boolean = false
    private var currentRawOcrText: String? = null

    private var isEditDetailsExpanded = false
    private var isStep3RemindersActive = false
    private var isSavingInProgress = false

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            Toast.makeText(requireContext(), "Notification permission granted", Toast.LENGTH_SHORT).show()
            executeSaveMedicines(includeReminders = true)
        } else {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Reminders Require Notifications")
                .setMessage("Notification permission was not granted. Would you like to save the medicines without reminder alerts, or grant permissions?")
                .setPositiveButton("Save Without Reminders") { _, _ ->
                    executeSaveMedicines(includeReminders = false)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPrescriptionReviewBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupTopBar()
        setupRecyclerView()
        setupActions()
        loadPrescriptionData()
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener {
            if (isStep3RemindersActive) {
                switchToStep2()
            } else {
                findNavController().navigateUp()
            }
        }

        binding.btnHelp.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Prescription Review Help")
                .setMessage(
                    "• Verify extracted medicines against your physical prescription.\n" +
                    "• Items marked 'Please verify' require your manual confirmation.\n" +
                    "• Tap 'Edit' to adjust dosage or instructions.\n" +
                    "• Choose whether you want to set automated reminder times."
                )
                .setPositiveButton("Understood", null)
                .show()
        }
    }

    private fun setupRecyclerView() {
        medicineAdapter = PrescriptionMedicineAdapter(
            onEditClick = { medicine, position ->
                showEditMedicineDialog(medicine, position)
            },
            onDeleteClick = { medicine, position ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Remove Medicine")
                    .setMessage("Remove '${medicine.medicineName}' from this prescription list?")
                    .setPositiveButton("Remove") { _, _ ->
                        currentMedicines.removeAt(position)
                        updateMedicinesUi()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            },
            onSelectionChanged = { medicine, isSelected ->
                medicine.isSelectedForReminder = isSelected
            },
            onAddReminderTime = { medicine, position ->
                showReminderTimePicker(medicine, position)
            },
            onRemoveReminderTime = { medicine, time, position ->
                medicine.reminderTimes.remove(time)
                medicineAdapter.notifyItemChanged(position)
            }
        )
        binding.rvExtractedMedicines.adapter = medicineAdapter
    }

    private fun setupActions() {
        // Collapsible details toggle
        binding.layoutEditDetailsHeader.setOnClickListener {
            isEditDetailsExpanded = !isEditDetailsExpanded
            binding.layoutEditDetailsContent.visibility = if (isEditDetailsExpanded) View.VISIBLE else View.GONE
            binding.ivEditDetailsChevron.rotation = if (isEditDetailsExpanded) 180f else 0f
        }

        // Primary 3 Action Buttons (ArogyaAI format)
        binding.btnSaveHistory.setOnClickListener {
            executeSaveToHistoryOnly()
        }

        binding.btnSetReminders.setOnClickListener {
            // Auto-assign smart default reminder times and save medicines & reminders directly
            for (med in currentMedicines) {
                if (med.reminderTimes.isEmpty()) {
                    val suggested = PrescriptionSummary.suggestTimesForFrequency(med.frequency)
                    med.reminderTimes.addAll(suggested)
                }
                med.isSelectedForReminder = true
            }
            validateAndSaveWithReminders()
        }

        binding.btnAskAi.setOnClickListener {
            val initialPrompt = "Please explain this medical report in simple language and identify anything that is unclear."

            val stableDocId = documentId ?: java.util.UUID.randomUUID().toString().also { documentId = it }
            val title = currentSummary?.doctorOrClinic ?: "Prescription Report"

            // Build comprehensive clinical report context including medications and OCR snippet
            val reportContext = currentSummary?.copy(medicines = currentMedicines.toList())?.generateMarkdownReport()
                ?: "Prescription Report"
            val fullContext = buildString {
                append(reportContext)
                val rawOcr = currentRawOcrText ?: currentSummary?.rawOcrText
                if (!rawOcr.isNullOrBlank()) {
                    append("\n\n=== EXTRACTED OCR TEXT ===\n")
                    append(rawOcr.take(1500))
                }
            }

            val imageUriStr = arguments?.getString("imageUri")
                ?: arguments?.getString("documentPath")

            val bundle = Bundle().apply {
                putString("prefill", initialPrompt)
                putString("prescriptionId", stableDocId)
                putString("prescriptionTitle", title)
                putString("prescriptionContext", fullContext)
                imageUriStr?.let { putString("imageUri", it) }
            }
            findNavController().navigate(R.id.nav_talk, bundle)
        }

        binding.btnAddMedicineManually.setOnClickListener {
            showAddMedicineManuallyDialog()
        }

        binding.btnNoReminders.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Save Without Reminders?")
                .setMessage("Medicines will be saved to your profile for reference, but no daily reminder alarms will be scheduled.")
                .setPositiveButton("Save Medicines") { _, _ ->
                    executeSaveMedicines(includeReminders = false)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.btnYesReminders.setOnClickListener {
            for (med in currentMedicines) {
                if (med.reminderTimes.isEmpty()) {
                    val suggested = PrescriptionSummary.suggestTimesForFrequency(med.frequency)
                    med.reminderTimes.addAll(suggested)
                }
                med.isSelectedForReminder = true
            }
            validateAndSaveWithReminders()
        }

        binding.btnBackToStep2.setOnClickListener {
            switchToStep2()
        }

        binding.btnSaveMedicinesAndReminders.setOnClickListener {
            validateAndSaveWithReminders()
        }
    }

    private fun loadPrescriptionData() {
        documentId = arguments?.getString("documentId")
        isReopened = arguments?.getBoolean("isReopened", false) ?: false

        val imageUriStr = arguments?.getString("imageUri")
        if (!imageUriStr.isNullOrBlank()) {
            binding.thumbWrap.visibility = View.VISIBLE
            runCatching {
                val parsedUri = android.net.Uri.parse(imageUriStr)
                binding.ivPreviewThumb.setImageURI(parsedUri)
                binding.thumbWrap.setOnClickListener {
                    showImagePreviewDialog(parsedUri)
                }
            }
        } else {
            binding.thumbWrap.visibility = View.GONE
        }

        val ocrText = arguments?.getString("ocrText")
        if (!ocrText.isNullOrBlank()) {
            currentRawOcrText = ocrText
            reparseText(ocrText)
        } else {
            // Empty / fallback state
            binding.layoutEmptyMedicines.visibility = View.VISIBLE
            binding.cardPrescriptionSummary.visibility = View.GONE
            binding.cardReminderPrompt.visibility = View.GONE
        }
    }

    private fun showImagePreviewDialog(uri: android.net.Uri) {
        val dialog = android.app.Dialog(requireContext(), android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val frame = android.widget.FrameLayout(requireContext()).apply {
            setBackgroundColor(0xEE000000.toInt())
            val iv = android.widget.ImageView(context).apply {
                setImageURI(uri)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            addView(iv)
            val closeHint = android.widget.TextView(context).apply {
                text = "Tap anywhere to close"
                setTextColor(0xAAFFFFFF.toInt())
                textSize = 14f
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = android.view.Gravity.BOTTOM
                    bottomMargin = 64
                }
            }
            addView(closeHint)
            setOnClickListener { dialog.dismiss() }
        }
        dialog.setContentView(frame)
        dialog.show()
    }

    private fun reparseText(rawText: String) {
        currentRawOcrText = rawText
        val summary = PrescriptionParser.parsePrescriptionText(rawText)
        currentSummary = summary
        currentMedicines.clear()
        currentMedicines.addAll(summary.medicines)

        // Persist parsed prescription metadata into local Room document entity
        documentId?.let { docId ->
            documentViewModel.updatePrescriptionData(
                documentId = docId,
                title = summary.doctorOrClinic ?: "Prescription Report",
                patientName = summary.patientName,
                diagnosis = summary.diagnosis,
                prescriptionDate = summary.prescriptionDate,
                ocrText = rawText,
                summaryJson = null,
                medicinesJson = null,
                medicinesCount = summary.medicines.size,
                status = if (isReopened) "SAVED" else "SCANNED"
            )
        }

        // Summary Header & Title
        val isDischargeSlip = !summary.surgeryOrProcedure.isNullOrBlank() ||
                !summary.ipNo.isNullOrBlank() ||
                !summary.dischargeDate.isNullOrBlank()

        binding.tvSummaryCardHeader.text = when (summary.documentType) {
            com.mediguard.app.domain.model.MedicalDocumentType.DISCHARGE_SUMMARY -> "Discharge Report"
            com.mediguard.app.domain.model.MedicalDocumentType.BLOOD_TEST -> "Blood Test / Lab Report"
            com.mediguard.app.domain.model.MedicalDocumentType.URINE_TEST -> "Urine Examination Report"
            com.mediguard.app.domain.model.MedicalDocumentType.IMAGING_REPORT -> "Imaging & Radiology Report"
            com.mediguard.app.domain.model.MedicalDocumentType.MEDICAL_EXAMINATION -> "Medical Examination Report"
            com.mediguard.app.domain.model.MedicalDocumentType.LABORATORY_REPORT -> "Laboratory Diagnostic Report"
            com.mediguard.app.domain.model.MedicalDocumentType.REFERRAL_NOTE -> "Referral Note"
            else -> if (isDischargeSlip) "Discharge Report" else "Prescription Report"
        }

        // Doctor / Clinic / Hospital
        binding.tvClinicDoctor.text = if (!summary.doctorOrClinic.isNullOrBlank()) {
            summary.doctorOrClinic
        } else {
            "Hospital / Clinic: Not detected"
        }

        // Department / Ward
        if (!summary.department.isNullOrBlank()) {
            binding.tvDepartment.visibility = View.VISIBLE
            binding.tvDepartment.text = summary.department
        } else {
            binding.tvDepartment.visibility = View.GONE
        }

        // Patient Name
        binding.tvPatientName.text = if (!summary.patientName.isNullOrBlank()) {
            "Patient: ${summary.patientName}"
        } else {
            "Patient: Not detected"
        }

        // Age & Sex
        val ageSexParts = listOfNotNull(
            summary.sex,
            summary.age?.let { if (it.contains("yr", ignoreCase = true)) it else "$it yrs" }
        )
        if (ageSexParts.isNotEmpty()) {
            binding.tvPatientAgeSex.visibility = View.VISIBLE
            binding.tvPatientAgeSex.text = ageSexParts.joinToString(" • ")
        } else {
            binding.tvPatientAgeSex.visibility = View.GONE
        }

        // IP No
        if (!summary.ipNo.isNullOrBlank()) {
            binding.tvIpNo.visibility = View.VISIBLE
            binding.tvIpNo.text = "IP No: ${summary.ipNo}"
        } else {
            binding.tvIpNo.visibility = View.GONE
        }

        // Dates
        binding.tvPrescriptionDate.text = when {
            !summary.admissionDate.isNullOrBlank() && !summary.dischargeDate.isNullOrBlank() ->
                "Admission: ${summary.admissionDate}  •  Discharge: ${summary.dischargeDate}"
            !summary.dischargeDate.isNullOrBlank() ->
                "Discharge Date: ${summary.dischargeDate}"
            !summary.prescriptionDate.isNullOrBlank() ->
                "Date: ${summary.prescriptionDate}"
            else ->
                "Date: Not detected"
        }

        // Diagnosis
        binding.tvPrescriptionDiagnosis.text = if (!summary.diagnosis.isNullOrBlank()) {
            "Diagnosis: ${summary.diagnosis}"
        } else {
            "Diagnosis: Not detected"
        }

        // Surgery / Procedure
        if (!summary.surgeryOrProcedure.isNullOrBlank()) {
            binding.tvSurgeryProcedure.visibility = View.VISIBLE
            binding.tvSurgeryProcedure.text = "Treatment Given: ${summary.surgeryOrProcedure}"
        } else {
            binding.tvSurgeryProcedure.visibility = View.GONE
        }

        // Follow-up / Suture Removal
        if (!summary.followUp.isNullOrBlank()) {
            binding.tvFollowUp.visibility = View.VISIBLE
            binding.tvFollowUp.text = "Follow-up: ${summary.followUp}"
        } else {
            binding.tvFollowUp.visibility = View.GONE
        }

        // Diagnosis Meaning Card
        if (!summary.diagnosisMeaning.isNullOrBlank()) {
            binding.cardDiagnosisMeaning.visibility = View.VISIBLE
            binding.tvDiagnosisMeaning.text = summary.diagnosisMeaning
        } else {
            binding.cardDiagnosisMeaning.visibility = View.GONE
        }

        // Render AI Analysis Report Card in Markdown format (ArogyaAI style)
        val markdownReport = summary.generateMarkdownReport()
        binding.tvReportMarkdown.text = com.mediguard.app.util.MarkdownRenderer.render(markdownReport)
        binding.cardReportSummary.visibility = View.VISIBLE

        updateMedicinesUi()
    }

    private fun updateMedicinesUi() {
        val count = currentMedicines.size
        binding.tvMedicineCountBadge.text = "$count ${if (count == 1) "Medicine" else "Medicines"}"
        binding.tvMedFoundText.text = "💊 $count medicine${if (count != 1) "s" else ""} detected — tap \"Set Medicine Reminders\" below to add ${if (count > 1) "them all" else "it"} automatically"
        binding.btnSetReminders.text = if (count > 0) "⏰ Set Medicine Reminders ($count)" else "⏰ Set Medicine Reminders"

        // Dynamically keep Markdown report synced with current medicines list and clinical safety screening
        currentSummary?.let { s ->
            val activeMeds = runCatching { medicineViewModel.allMedicines.value }.getOrDefault(emptyList())
                .filter { it.status == "Active" && it.deletedAt == null }
            val safety = com.mediguard.app.domain.medical.ClinicalSafetyEngine.evaluatePrescriptionSafety(
                newMedicines = currentMedicines.toList(),
                activeMedicines = activeMeds
            )
            val updated = s.copy(medicines = currentMedicines.toList(), clinicalSafetyReport = safety)
            binding.tvReportMarkdown.text = com.mediguard.app.util.MarkdownRenderer.render(updated.generateMarkdownReport())
        }

        if (count == 0) {
            binding.layoutEmptyMedicines.visibility = View.VISIBLE
            binding.rvExtractedMedicines.visibility = View.GONE
            binding.cardReminderPrompt.visibility = View.GONE
        } else {
            binding.layoutEmptyMedicines.visibility = View.GONE
            binding.rvExtractedMedicines.visibility = View.VISIBLE
            binding.cardReminderPrompt.visibility = if (isStep3RemindersActive) View.GONE else View.VISIBLE
        }

        medicineAdapter.submitList(currentMedicines.toList())
    }

    private fun switchToStep3() {
        isStep3RemindersActive = true
        binding.tvHeaderTitle.text = "Set Reminder Times"

        // Update Stepper
        binding.stepCircle2.backgroundTintList = ContextCompat.getColorStateList(requireContext(), R.color.brand_teal)
        binding.stepCircle2.text = "✓"
        binding.stepConnector2.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.brand_teal))
        binding.stepCircle3.backgroundTintList = ContextCompat.getColorStateList(requireContext(), R.color.brand_teal)
        binding.stepCircle3.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
        binding.tvStep3Label.setTextColor(ContextCompat.getColor(requireContext(), R.color.brand_teal))
        binding.tvStep3Label.setTypeface(null, android.graphics.Typeface.BOLD)

        // Update UI components
        binding.cardReminderPrompt.visibility = View.GONE
        binding.layoutStep3Actions.visibility = View.VISIBLE
        binding.tvMedicinesHeaderTitle.text = "Configure Reminder Times"

        medicineAdapter.isReminderSelectionMode = true

        // Ensure all medicines are selected and have default reminder times
        for (med in currentMedicines) {
            med.isSelectedForReminder = true
            if (med.reminderTimes.isEmpty()) {
                val suggested = PrescriptionSummary.suggestTimesForFrequency(med.frequency)
                med.reminderTimes.addAll(suggested)
            }
        }
        medicineAdapter.submitList(currentMedicines.toList())
        medicineAdapter.notifyDataSetChanged()

        // Smooth scroll to the medicines & reminder times section
        binding.root.post {
            binding.rvExtractedMedicines.parent?.let {
                binding.layoutStep3Actions.requestFocus()
            }
        }

        Toast.makeText(
            requireContext(),
            "Choose reminder times for each medication you want to schedule.",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun switchToStep2() {
        isStep3RemindersActive = false
        binding.tvHeaderTitle.text = "Review Prescription"

        // Reset Stepper
        binding.stepCircle2.text = "2"
        binding.stepConnector2.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_surfaceVariant))
        binding.stepCircle3.backgroundTintList = ContextCompat.getColorStateList(requireContext(), R.color.md_theme_light_surfaceVariant)
        binding.stepCircle3.setTextColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_onSurfaceVariant))
        binding.tvStep3Label.setTextColor(ContextCompat.getColor(requireContext(), R.color.md_theme_light_onSurfaceVariant))
        binding.tvStep3Label.setTypeface(null, android.graphics.Typeface.NORMAL)

        binding.cardReminderPrompt.visibility = View.VISIBLE
        binding.layoutStep3Actions.visibility = View.GONE
        binding.tvMedicinesHeaderTitle.text = "Extracted Medicines"

        medicineAdapter.isReminderSelectionMode = false
    }

    private fun showReminderTimePicker(medicine: ExtractedMedicine, position: Int) {
        val options = arrayOf(
            "Morning (08:00 AM)",
            "Afternoon (01:00 PM)",
            "Night (08:00 PM)",
            "Custom Time..."
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Add Reminder for ${medicine.medicineName}")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> addTimeSlot(medicine, "08:00 AM", position)
                    1 -> addTimeSlot(medicine, "01:00 PM", position)
                    2 -> addTimeSlot(medicine, "08:00 PM", position)
                    3 -> openCustomTimePicker(medicine, position)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addTimeSlot(medicine: ExtractedMedicine, time: String, position: Int) {
        if (medicine.reminderTimes.contains(time)) {
            Toast.makeText(requireContext(), "$time is already scheduled", Toast.LENGTH_SHORT).show()
        } else {
            medicine.reminderTimes.add(time)
            sortReminderTimes(medicine.reminderTimes)
            medicineAdapter.notifyItemChanged(position)
        }
    }

    private fun openCustomTimePicker(medicine: ExtractedMedicine, position: Int) {
        val cal = Calendar.getInstance()
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_12H)
            .setHour(cal.get(Calendar.HOUR_OF_DAY))
            .setMinute(cal.get(Calendar.MINUTE))
            .setTitleText("Select Reminder Time")
            .build()

        picker.addOnPositiveButtonClickListener {
            val hour = picker.hour
            val minute = picker.minute
            val isPm = hour >= 12
            val hour12 = if (hour % 12 == 0) 12 else hour % 12
            val formatted = String.format(Locale.US, "%02d:%02d %s", hour12, minute, if (isPm) "PM" else "AM")

            addTimeSlot(medicine, formatted, position)
        }
        picker.show(childFragmentManager, "CUSTOM_TIME_PICKER")
    }

    private fun sortReminderTimes(times: MutableList<String>) {
        times.sortWith { a, b ->
            val (hA, mA) = parseTime12H(a)
            val (hB, mB) = parseTime12H(b)
            (hA * 60 + mA).compareTo(hB * 60 + mB)
        }
    }

    private fun parseTime12H(timeStr: String): Pair<Int, Int> {
        val parsed = com.mediguard.app.util.TimeParser.parseTimeToHourMinute(timeStr)
        return Pair(parsed.hour24, parsed.minute)
    }

    private fun showEditMedicineDialog(medicine: ExtractedMedicine, position: Int) {
        val dialogBinding = DialogEditPrescriptionMedicineBinding.inflate(layoutInflater)

        dialogBinding.tvDialogTitle.text = "Edit Medicine"
        dialogBinding.etMedName.setText(medicine.medicineName)
        dialogBinding.etStrength.setText(medicine.strength.orEmpty())
        dialogBinding.etDosage.setText(medicine.dosage.orEmpty())
        dialogBinding.etFrequency.setText(medicine.frequency.orEmpty())
        dialogBinding.etDuration.setText(medicine.duration.orEmpty())
        dialogBinding.etRoute.setText(medicine.route.orEmpty())
        dialogBinding.etInstructions.setText(medicine.mealInstructions ?: medicine.specialInstructions.orEmpty())
        dialogBinding.tvSourceTextSnippet.text = "Source: ${medicine.sourceText.ifBlank { "Manually entered" }}"

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnCancelEdit.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnSaveEdit.setOnClickListener {
            val newName = dialogBinding.etMedName.text?.toString()?.trim().orEmpty()
            if (newName.isBlank()) {
                dialogBinding.tilMedName.error = "Medicine name is required"
                return@setOnClickListener
            }

            medicine.medicineName = newName
            medicine.strength = dialogBinding.etStrength.text?.toString()?.trim()?.ifEmpty { null }
            medicine.dosage = dialogBinding.etDosage.text?.toString()?.trim()?.ifEmpty { null }
            medicine.frequency = dialogBinding.etFrequency.text?.toString()?.trim()?.ifEmpty { null }
            medicine.duration = dialogBinding.etDuration.text?.toString()?.trim()?.ifEmpty { null }
            medicine.route = dialogBinding.etRoute.text?.toString()?.trim()?.ifEmpty { null } ?: (medicine.route ?: "Oral")
            medicine.mealInstructions = dialogBinding.etInstructions.text?.toString()?.trim()?.ifEmpty { null }

            // Re-ground clinical uses and warnings if available in knowledge base
            val clinicalInfo = PrescriptionDrugKnowledge.findDrugInfo(newName)
            if (clinicalInfo != null) {
                medicine.uses = clinicalInfo.uses
                medicine.warnings = clinicalInfo.warnings
            }

            // Since user explicitly edited and verified this medicine:
            medicine.needsConfirmation = false
            medicine.needsManualReview = false
            medicine.isUncertain = false
            medicine.uncertaintyFlags = emptyList()
            medicine.confidence = FieldConfidence.HIGH

            medicineAdapter.notifyItemChanged(position)
            dialog.dismiss()
            Toast.makeText(requireContext(), "Medicine updated", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun showAddMedicineManuallyDialog() {
        val dialogBinding = DialogEditPrescriptionMedicineBinding.inflate(layoutInflater)
        dialogBinding.tvDialogTitle.text = "Add Medicine"
        dialogBinding.tvSourceTextSnippet.text = "Source: Manual entry"

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnCancelEdit.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnSaveEdit.setOnClickListener {
            val name = dialogBinding.etMedName.text?.toString()?.trim().orEmpty()
            if (name.isBlank()) {
                dialogBinding.tilMedName.error = "Medicine name is required"
                return@setOnClickListener
            }

            val clinicalInfo = PrescriptionDrugKnowledge.findDrugInfo(name)
            val uses = clinicalInfo?.uses ?: PrescriptionDrugKnowledge.getFallbackUses()
            val warnings = clinicalInfo?.warnings ?: PrescriptionDrugKnowledge.getFallbackWarnings()
            val routeStr = dialogBinding.etRoute.text?.toString()?.trim()?.ifEmpty { null } ?: (clinicalInfo?.defaultRoute ?: "Oral")

            val newMed = ExtractedMedicine(
                id = UUID.randomUUID().toString(),
                medicineName = name,
                strength = dialogBinding.etStrength.text?.toString()?.trim()?.ifEmpty { null },
                dosage = dialogBinding.etDosage.text?.toString()?.trim()?.ifEmpty { null },
                dosageUnit = null,
                route = routeStr,
                frequency = dialogBinding.etFrequency.text?.toString()?.trim()?.ifEmpty { null },
                duration = dialogBinding.etDuration.text?.toString()?.trim()?.ifEmpty { null },
                startDate = System.currentTimeMillis(),
                endDate = null,
                mealInstructions = dialogBinding.etInstructions.text?.toString()?.trim()?.ifEmpty { null },
                specialInstructions = null,
                uses = uses,
                warnings = warnings,
                reminderTimes = mutableListOf(),
                confidence = FieldConfidence.HIGH,
                sourceText = "Manual Entry",
                needsConfirmation = false,
                isSelectedForReminder = true
            )

            currentMedicines.add(newMed)
            updateMedicinesUi()
            dialog.dismiss()
            Toast.makeText(requireContext(), "Medicine added", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun validateAndSaveWithReminders() {
        val selected = currentMedicines.filter { it.isSelectedForReminder }
        val toProcess = if (selected.isEmpty()) {
            currentMedicines.onEach { it.isSelectedForReminder = true }
        } else selected

        if (toProcess.isEmpty()) {
            Toast.makeText(requireContext(), "No medicines detected to save", Toast.LENGTH_LONG).show()
            return
        }

        // Only prompt if a medicine has unknown clinical info and is truly ambiguous
        val unconfirmed = toProcess.filter { med ->
            med.needsConfirmation && PrescriptionDrugKnowledge.findDrugInfo(med.medicineName) == null
        }
        if (unconfirmed.isNotEmpty()) {
            val names = unconfirmed.joinToString(", ") { it.medicineName }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Verification Required")
                .setMessage(
                    "The following medicine(s) were flagged with low confidence or unclear handwriting:\n\n" +
                    "$names\n\n" +
                    "Please verify the details before setting reminders."
                )
                .setPositiveButton("Confirm All") { _, _ ->
                    unconfirmed.forEach { it.needsConfirmation = false }
                    validateAndSaveWithReminders()
                }
                .setNegativeButton("Review / Edit", null)
                .show()
            return
        }

        // Ensure medicines with recognized frequency have default reminder times populated
        for (med in toProcess) {
            if (med.reminderTimes.isEmpty()) {
                val suggested = PrescriptionSummary.suggestTimesForFrequency(med.frequency)
                med.reminderTimes.addAll(suggested)
            }
        }

        // Safety-first: Check for medicines selected for reminders that still lack reminder times (e.g., unknown or missing frequency)
        val missingReminderTimes = toProcess.filter { it.isSelectedForReminder && it.reminderTimes.isEmpty() }
        if (missingReminderTimes.isNotEmpty()) {
            val names = missingReminderTimes.joinToString(", ") { it.medicineName }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Missing Reminder Times")
                .setMessage(
                    "The following medication(s) have no dosing frequency or reminder times set:\n\n" +
                    "$names\n\n" +
                    "To prevent missed or incorrect doses, please tap '+ Add Time' on each card or save without automated reminders."
                )
                .setPositiveButton("Configure Times", null)
                .setNegativeButton("Save Without Reminders") { _, _ ->
                    missingReminderTimes.forEach { it.isSelectedForReminder = false }
                    executeSaveMedicines(includeReminders = toProcess.any { it.isSelectedForReminder })
                }
                .show()
            return
        }

        // Clinical Safety & Interaction Screening check before committing to schedule
        val activeMeds = runCatching { medicineViewModel.allMedicines.value }.getOrDefault(emptyList())
            .filter { it.status == "Active" && it.deletedAt == null }
        val safety = com.mediguard.app.domain.medical.ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = toProcess,
            activeMedicines = activeMeds
        )

        if (safety.hasContraindications) {
            val inters = safety.interactions.filter { it.severity == com.mediguard.app.domain.medical.InteractionSeverity.CONTRAINDICATED }
            val details = inters.joinToString("\n\n") { "• ${it.medicineA} + ${it.medicineB}: ${it.clinicalEffect}" }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("🚨 Severe Interaction Warning")
                .setMessage(
                    "MediGuard detected one or more contraindicated combinations:\n\n$details\n\nDo NOT start or alter these medications without urgent consultation with your prescribing physician or pharmacist."
                )
                .setPositiveButton("I Will Consult Doctor First") { _, _ ->
                    proceedWithNotificationCheckAndSave()
                }
                .setNegativeButton("Review Medicines", null)
                .show()
            return
        }

        if (safety.duplicateIngredients.isNotEmpty()) {
            val dups = safety.duplicateIngredients.joinToString("\n\n") {
                "• ${it.medicineA} and ${it.medicineB} both contain ${it.activeIngredient}"
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("⚠️ Duplicate Active Ingredient")
                .setMessage(
                    "Duplicate active ingredient(s) detected:\n\n$dups\n\nTaking multiple medications with the same active constituent increases overdose toxicity risk. Please consult your doctor or pharmacist."
                )
                .setPositiveButton("Acknowledge & Save") { _, _ ->
                    proceedWithNotificationCheckAndSave()
                }
                .setNegativeButton("Review", null)
                .show()
            return
        }

        proceedWithNotificationCheckAndSave()
    }

    private fun proceedWithNotificationCheckAndSave() {
        // Notification permission check for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }

        executeSaveMedicines(includeReminders = true)
    }

    private fun executeSaveToHistoryOnly() {
        if (isSavingInProgress) return
        isSavingInProgress = true

        val summaryJson = currentSummary?.let {
            org.json.JSONObject().apply {
                put("doctorOrClinic", it.doctorOrClinic)
                put("patientName", it.patientName)
                put("prescriptionDate", it.prescriptionDate)
                put("diagnosis", it.diagnosis)
                put("surgeryOrProcedure", it.surgeryOrProcedure)
                put("department", it.department)
                put("documentType", it.documentType.name)
                put("markdown", it.generateMarkdownReport())
            }.toString()
        }

        val medicinesJson = org.json.JSONArray().apply {
            currentMedicines.forEach { med ->
                put(org.json.JSONObject().apply {
                    put("name", med.medicineName)
                    put("strength", med.strength)
                    put("dosage", med.dosage)
                    put("frequency", med.frequency)
                    put("duration", med.duration)
                    put("uses", med.uses)
                    put("warnings", med.warnings)
                })
            }
        }.toString()

        val stableDocId = documentId ?: UUID.randomUUID().toString().also { documentId = it }

        documentViewModel.updatePrescriptionData(
            documentId = stableDocId,
            title = currentSummary?.doctorOrClinic ?: "Prescription Report",
            patientName = currentSummary?.patientName,
            diagnosis = currentSummary?.diagnosis,
            prescriptionDate = currentSummary?.prescriptionDate,
            ocrText = currentRawOcrText ?: currentSummary?.rawOcrText,
            summaryJson = summaryJson,
            medicinesJson = medicinesJson,
            medicinesCount = currentMedicines.size,
            status = "SAVED"
        )

        isSavingInProgress = false

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Prescription Saved to History!")
            .setMessage("Your prescription document and clinical report have been saved to your health history. No active medicine reminders were scheduled.")
            .setPositiveButton("Done") { _, _ ->
                findNavController().navigateUp()
            }
            .setCancelable(false)
            .show()
    }

    private fun executeSaveMedicines(includeReminders: Boolean) {
        if (isSavingInProgress) return
        isSavingInProgress = true

        val medicinesToSave = currentMedicines.filter { it.isSelectedForReminder }
        if (medicinesToSave.isEmpty()) {
            Toast.makeText(requireContext(), "No medicines selected to save", Toast.LENGTH_SHORT).show()
            isSavingInProgress = false
            return
        }

        val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"

        var savedCount = 0
        for (med in medicinesToSave) {
            val doseStr = med.dosage ?: (med.strength ?: "1 dose")
            val strengthStr = med.strength ?: doseStr
            val frequencyStr = med.frequency ?: (if (med.reminderTimes.isNotEmpty()) "${med.reminderTimes.size} times/day" else "As directed")
            val instructionsStr = med.mealInstructions ?: (med.specialInstructions ?: "Take as prescribed")

            val diagnosisPart = if (!currentSummary?.diagnosis.isNullOrBlank()) " | Diagnosis: ${currentSummary?.diagnosis}" else ""
            val usesPart = if (!med.uses.isNullOrBlank()) " | Uses: ${med.uses}" else ""
            val notesStr = "Prescription Scan: ${currentSummary?.doctorOrClinic ?: "Verified"}$diagnosisPart$usesPart"

            val medicineEntity = MedicineEntity(
                id = UUID.randomUUID().toString(),
                userId = currentUserId,
                name = med.medicineName,
                strength = strengthStr,
                dose = doseStr,
                unit = med.dosageUnit ?: "",
                frequency = frequencyStr,
                startDate = med.startDate ?: System.currentTimeMillis(),
                endDate = med.endDate,
                instructions = instructionsStr,
                notes = notesStr,
                remindersEnabled = includeReminders && med.reminderTimes.isNotEmpty(),
                status = "Active",
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            )

            val schedules = if (includeReminders) med.reminderTimes else emptyList()
            medicineViewModel.saveMedicine(medicineEntity, schedules)
            savedCount++
        }

        // Persist prescription status as SAVED in local database
        documentId?.let { docId ->
            documentViewModel.updatePrescriptionData(
                documentId = docId,
                title = currentSummary?.doctorOrClinic ?: "Prescription Report",
                patientName = currentSummary?.patientName,
                diagnosis = currentSummary?.diagnosis,
                prescriptionDate = currentSummary?.prescriptionDate,
                ocrText = currentRawOcrText ?: currentSummary?.rawOcrText,
                summaryJson = null,
                medicinesJson = null,
                medicinesCount = currentMedicines.size,
                status = "SAVED"
            )
        }

        // Asynchronously extract and persist to Patient Medical Memory
        val docId = documentId ?: UUID.randomUUID().toString()
        val docTitle = currentSummary?.doctorOrClinic
        val prescDate = currentSummary?.prescriptionDate
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val app = activity?.application as? com.mediguard.app.MediGuardApplication ?: return@launch
                val db = com.mediguard.app.data.local.AppDatabase.getDatabase(app)
                val memoryRepo = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(db.medicalMemoryDao(), app)
                if (memoryRepo.isMemoryEnabled(currentUserId)) {
                    val erasedTimestamp = memoryRepo.getMemoryErasedTimestamp(currentUserId)
                    val memories = com.mediguard.app.domain.medicalmemory.MedicalMemoryProcessor.processPrescription(
                        userId = currentUserId,
                        documentId = docId,
                        doctorName = docTitle,
                        prescriptionDate = prescDate,
                        medicines = medicinesToSave,
                        memoryErasedAt = erasedTimestamp
                    )
                    if (memories.isNotEmpty()) {
                        memoryRepo.saveMemories(memories)
                    }
                }
            }
        }

        isSavingInProgress = false

        Toast.makeText(
            requireContext(),
            if (includeReminders) "Added $savedCount medication(s) with reminders!" else "Saved $savedCount medication(s) to history!",
            Toast.LENGTH_SHORT
        ).show()

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Prescription Saved!")
            .setMessage(
                if (includeReminders) {
                    "Successfully added $savedCount medication(s) and configured reminders."
                } else {
                    "Successfully saved $savedCount medication(s) to your medicine history."
                }
            )
            .setPositiveButton("View Medicines") { _, _ ->
                runCatching {
                    findNavController().navigate(R.id.nav_medicines)
                }.onFailure {
                    findNavController().navigateUp()
                }
            }
            .setNegativeButton("Done") { _, _ ->
                findNavController().navigateUp()
            }
            .setCancelable(false)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}