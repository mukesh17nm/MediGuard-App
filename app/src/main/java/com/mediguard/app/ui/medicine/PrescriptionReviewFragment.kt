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
import androidx.navigation.fragment.findNavController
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

    private lateinit var medicineAdapter: PrescriptionMedicineAdapter
    private val currentMedicines = mutableListOf<ExtractedMedicine>()
    private var currentSummary: PrescriptionSummary? = null

    private var isOcrSectionExpanded = false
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
        setupOcrTextSection()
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

    private fun setupOcrTextSection() {
        binding.layoutOcrHeader.setOnClickListener {
            isOcrSectionExpanded = !isOcrSectionExpanded
            binding.layoutOcrContent.visibility = if (isOcrSectionExpanded) View.VISIBLE else View.GONE
            binding.ivOcrChevron.rotation = if (isOcrSectionExpanded) 180f else 0f
        }

        binding.btnReparseOcr.setOnClickListener {
            val editedText = binding.etRawOcrText.text?.toString()?.trim().orEmpty()
            if (editedText.isBlank()) {
                Toast.makeText(requireContext(), "OCR text cannot be empty", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            reparseText(editedText)
            Toast.makeText(requireContext(), "Prescription re-parsed successfully", Toast.LENGTH_SHORT).show()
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
            switchToStep3()
        }

        binding.btnBackToStep2.setOnClickListener {
            switchToStep2()
        }

        binding.btnSaveMedicinesAndReminders.setOnClickListener {
            validateAndSaveWithReminders()
        }
    }

    private fun loadPrescriptionData() {
        val ocrText = arguments?.getString("ocrText")
        if (!ocrText.isNullOrBlank()) {
            binding.etRawOcrText.setText(ocrText)
            reparseText(ocrText)
        } else {
            // Empty / fallback state
            binding.layoutEmptyMedicines.visibility = View.VISIBLE
            binding.cardPrescriptionSummary.visibility = View.GONE
            binding.cardReminderPrompt.visibility = View.GONE
        }
    }

    private fun reparseText(rawText: String) {
        val summary = PrescriptionParser.parsePrescriptionText(rawText)
        currentSummary = summary
        currentMedicines.clear()
        currentMedicines.addAll(summary.medicines)

        // Summary Header & Title
        val isDischargeSlip = !summary.surgeryOrProcedure.isNullOrBlank() ||
                !summary.ipNo.isNullOrBlank() ||
                !summary.dischargeDate.isNullOrBlank()

        binding.tvSummaryCardHeader.text = if (isDischargeSlip) "Discharge Report" else "Prescription Report"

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

        updateMedicinesUi()
    }

    private fun updateMedicinesUi() {
        val count = currentMedicines.size
        binding.tvMedicineCountBadge.text = "$count ${if (count == 1) "Medicine" else "Medicines"}"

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
        val trimmed = timeStr.trim().uppercase(Locale.US)
        val match = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""").matchEntire(trimmed)
        if (match != null) {
            var hour = match.groupValues[1].toIntOrNull() ?: 8
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val amPm = match.groupValues[3]
            if (amPm == "PM" && hour < 12) hour += 12
            if (amPm == "AM" && hour == 12) hour = 0
            return Pair(hour, minute)
        }
        return Pair(8, 0)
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
        if (selected.isEmpty()) {
            Toast.makeText(requireContext(), "Please select at least one medicine to save", Toast.LENGTH_LONG).show()
            return
        }

        // Validate that selected medicines have reminder times configured
        val missingReminder = selected.firstOrNull { it.reminderTimes.isEmpty() }
        if (missingReminder != null) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Missing Reminder Times")
                .setMessage("Please configure at least one reminder time for '${missingReminder.medicineName}' or uncheck it.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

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

        isSavingInProgress = false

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
                findNavController().navigate(R.id.nav_medicines)
            }
            .setCancelable(false)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}