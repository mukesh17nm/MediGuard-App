package com.mediguard.app.ui.medicine

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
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
import com.google.android.material.chip.Chip
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.databinding.FragmentAddMedicineBinding
import com.mediguard.app.domain.medicine.DosageForm
import com.mediguard.app.domain.medicine.IndianMedicineCatalogue
import com.mediguard.app.ui.common.ImageCropDialogFragment
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

class AddMedicineFragment : Fragment() {
    private var _binding: FragmentAddMedicineBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MedicineViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    private val selectedReminderTimes = mutableListOf<String>()

    private var selectedStartDate: Long? = null
    private var selectedEndDate: Long? = null
    private val dateFormatter = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

    private var selectedTabletPhotoPath: String? = null
    private var editingMedicineId: String? = null
    private var editingMedicine: MedicineEntity? = null
    private var selectedDosageForm: DosageForm? = null

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleSelectedTabletPhoto(it) }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            binding.switchReminder.isChecked = false
            showNotificationPermissionDeniedDialog()
        } else {
            Toast.makeText(requireContext(), "Reminder notifications enabled", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAddMedicineBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        editingMedicineId = arguments?.getString("medicineId")

        binding.toolbar.setNavigationOnClickListener {
            findNavController().navigateUp()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.saveResult.collect { result ->
                    when (result) {
                        is SaveMedicineResult.Loading -> {
                            binding.btnSave.isEnabled = false
                        }
                        is SaveMedicineResult.Success -> {
                            binding.btnSave.isEnabled = true
                            viewModel.resetSaveResult()
                            Toast.makeText(
                                requireContext(),
                                if (result.isUpdate) "Medicine updated successfully!" else "Medicine saved successfully!",
                                Toast.LENGTH_SHORT
                            ).show()
                            findNavController().navigateUp()
                        }
                        is SaveMedicineResult.Error -> {
                            binding.btnSave.isEnabled = true
                            viewModel.resetSaveResult()
                            MaterialAlertDialogBuilder(requireContext())
                                .setTitle("Save Failed")
                                .setMessage(result.message)
                                .setPositiveButton("OK", null)
                                .show()
                        }
                        is SaveMedicineResult.Idle -> {
                            binding.btnSave.isEnabled = true
                        }
                    }
                }
            }
        }

        // Setup medicine name autocomplete with dosage form icons
        val autocompleteAdapter = MedicineAutocompleteAdapter(requireContext())
        binding.etMedicineName.setAdapter(autocompleteAdapter)
        binding.etMedicineName.setOnItemClickListener { parent, _, position, _ ->
            val suggestion = parent.getItemAtPosition(position) as? MedicineSuggestion
            if (suggestion != null) {
                updateDosageFormUi(suggestion.dosageForm)
                binding.etMedicineName.setText(suggestion.displayName, false)
                binding.etMedicineName.setSelection(suggestion.displayName.length)
                if (binding.etDosage.text.isNullOrBlank()) {
                    val defaultDose = when (suggestion.dosageForm) {
                        DosageForm.ROUND_TABLET, DosageForm.OVAL_TABLET, DosageForm.OBLONG_TABLET,
                        DosageForm.TRIANGULAR_TABLET, DosageForm.SQUARE_TABLET, DosageForm.DIAMOND_TABLET,
                        DosageForm.HEART_TABLET, DosageForm.EFFERVESCENT_TABLET, DosageForm.CHEWABLE_TABLET,
                        DosageForm.DISPERSIBLE_TABLET, DosageForm.ODT, DosageForm.EXTENDED_RELEASE_TABLET,
                        DosageForm.BILAYER_TABLET, DosageForm.ENTERIC_COATED_TABLET, DosageForm.SUBLINGUAL_TABLET,
                        DosageForm.BUCCAL_TABLET, DosageForm.SCORED_TABLET, DosageForm.CAPLET -> "1 Tablet"
                        DosageForm.CAPSULE, DosageForm.SOFTGEL -> "1 Capsule"
                        DosageForm.LOZENGE -> "1 Lozenge"
                        DosageForm.SYRUP -> "5 ml"
                        DosageForm.DROPS, DosageForm.EYE_DROPS -> "2 Drops"
                        DosageForm.INHALER -> "1 Puff"
                        DosageForm.NASAL_SPRAY -> "1 Spray"
                        DosageForm.INJECTION, DosageForm.INJECTION_VIAL -> "1 Dose"
                        DosageForm.TUBE_CREAM, DosageForm.CREAM, DosageForm.OINTMENT -> "Apply thin layer"
                        DosageForm.ORAL_POWDER, DosageForm.GRANULES, DosageForm.SACHET -> "1 Sachet"
                        DosageForm.SUPPOSITORY -> "1 Suppository"
                        DosageForm.TRANSDERMAL_PATCH -> "1 Patch"
                        else -> ""
                    }
                    if (defaultDose.isNotBlank()) {
                        binding.etDosage.setText(defaultDose)
                    }
                }
            }
        }

        binding.etMedicineName.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val text = s?.toString()?.trim().orEmpty()
                if (text.length >= 2) {
                    val matches = IndianMedicineCatalogue.findByGenericName(text)
                    if (matches.isNotEmpty()) {
                        updateDosageFormUi(matches.first().dosageForm)
                    } else if (selectedDosageForm == null) {
                        val resolved = DosageForm.resolve(unit = null, name = text)
                        if (resolved != DosageForm.GENERIC) {
                            updateDosageFormUi(resolved)
                        }
                    }
                }
            }
        })

        binding.btnChangeDosageForm.setOnClickListener {
            showDosageFormSelectionDialog()
        }

        // Setup reminder time picker and chips
        renderReminderChips()

        binding.btnAddReminderTime.setOnClickListener {
            showTimePicker(null, title = "Add Reminder Time")
        }

        binding.switchReminder.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                checkAndRequestNotificationPermission()
            }
        }

        binding.btnMorning.setOnClickListener {
            handleCategoryClick(TimeCategory.MORNING)
        }

        binding.btnAfternoon.setOnClickListener {
            handleCategoryClick(TimeCategory.AFTERNOON)
        }

        binding.btnNight.setOnClickListener {
            handleCategoryClick(TimeCategory.NIGHT)
        }

        // Setup date pickers
        binding.etStartDate.setOnClickListener {
            val picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText("Select Start Date")
                .setSelection(selectedStartDate ?: MaterialDatePicker.todayInUtcMilliseconds())
                .build()

            picker.addOnPositiveButtonClickListener { selection ->
                selectedStartDate = selection
                binding.etStartDate.setText(dateFormatter.format(Date(selection)))
                if (selectedEndDate != null && selectedEndDate!! < selection) {
                    selectedEndDate = null
                    binding.etEndDate.setText("")
                }
            }
            picker.show(childFragmentManager, "START_DATE_PICKER")
        }

        binding.etEndDate.setOnClickListener {
            val builder = MaterialDatePicker.Builder.datePicker()
                .setTitleText("Select End Date")
                .setSelection(selectedEndDate ?: (selectedStartDate ?: MaterialDatePicker.todayInUtcMilliseconds()))

            val picker = builder.build()
            picker.addOnPositiveButtonClickListener { selection ->
                selectedEndDate = selection
                binding.etEndDate.setText(dateFormatter.format(Date(selection)))
            }
            picker.show(childFragmentManager, "END_DATE_PICKER")
        }

        // Tablet Photo Picker
        binding.cardTabletPhoto.setOnClickListener {
            photoPickerLauncher.launch("image/*")
        }

        binding.btnRemoveTabletPhoto.setOnClickListener {
            selectedTabletPhotoPath = null
            binding.btnRemoveTabletPhoto.visibility = View.GONE
            if (selectedDosageForm != null) {
                updateDosageFormUi(selectedDosageForm!!)
            } else {
                binding.ivTabletPhotoPreview.visibility = View.GONE
                binding.layoutPhotoPlaceholder.visibility = View.VISIBLE
            }
        }

        // If editing an existing medicine, load its data
        if (editingMedicineId != null) {
            setupEditMode(editingMedicineId!!)
        }

        // Save Medicine button
        binding.btnSave.setOnClickListener {
            saveMedicine()
        }
    }

    private fun updateDosageFormUi(form: DosageForm) {
        selectedDosageForm = form
        binding.cardDosageFormPreview.visibility = View.VISIBLE
        binding.tvDosageFormName.text = form.displayName
        binding.tvDosageFormSubtitle.text = "Visual form from Indian Medicine Catalogue"

        form.applyToImageView(
            imageView = binding.ivDosageFormIcon,
            cardView = binding.cardDosageFormIcon,
            preferCataloguePng = true
        )

        // If user hasn't selected a custom camera photo, also show the authentic catalogue tablet image in the photo card!
        if (selectedTabletPhotoPath == null) {
            val targetRes = if (form.catalogueIconResId != 0) form.catalogueIconResId else form.iconResId
            binding.ivTabletPhotoPreview.setImageResource(targetRes)
            binding.ivTabletPhotoPreview.scaleType = ImageView.ScaleType.FIT_CENTER
            binding.ivTabletPhotoPreview.imageTintList = null
            binding.ivTabletPhotoPreview.clearColorFilter()
            binding.ivTabletPhotoPreview.visibility = View.VISIBLE
            binding.layoutPhotoPlaceholder.visibility = View.GONE
            binding.btnRemoveTabletPhoto.visibility = View.GONE
        }
    }

    private fun showDosageFormSelectionDialog() {
        val forms = DosageForm.entries.filter { it != DosageForm.GENERIC && it != DosageForm.CAPLET }.toList()
        val items = forms.map { it.displayName }.toTypedArray()
        val currentIndex = forms.indexOf(selectedDosageForm).let { if (it >= 0) it else 0 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Dosage Form / Tablet Shape")
            .setSingleChoiceItems(items, currentIndex) { dialog, which ->
                updateDosageFormUi(forms[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setupEditMode(medicineId: String) {
        binding.toolbar.title = "Edit Medicine"
        binding.btnSave.text = "Update Medicine"

        viewLifecycleOwner.lifecycleScope.launch {
            val medicine = viewModel.getMedicineById(medicineId) ?: return@launch
            editingMedicine = medicine
            val resolvedForm = DosageForm.resolve(medicine.unit, medicine.instructions, medicine.name)
            selectedDosageForm = resolvedForm
            updateDosageFormUi(resolvedForm)

            binding.etMedicineName.setText(medicine.name)
            binding.etDosage.setText(medicine.dose.ifEmpty { medicine.strength })
            binding.switchReminder.isChecked = medicine.remindersEnabled

            // Parse instructions and photo
            var noteText = medicine.notes
            if (medicine.instructions.startsWith("IMG:")) {
                val parts = medicine.instructions.removePrefix("IMG:").split("|", limit = 2)
                val photoPath = parts[0]
                if (parts.size > 1 && noteText.isNullOrBlank()) {
                    noteText = parts[1]
                }
                selectedTabletPhotoPath = photoPath
                val file = File(photoPath)
                if (file.exists()) {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) {
                        binding.ivTabletPhotoPreview.setImageBitmap(bmp)
                        binding.ivTabletPhotoPreview.visibility = View.VISIBLE
                        binding.btnRemoveTabletPhoto.visibility = View.VISIBLE
                        binding.layoutPhotoPlaceholder.visibility = View.GONE
                    }
                }
            }
            binding.etNotes.setText(noteText)

            // Dates
            if (medicine.startDate > 0) {
                selectedStartDate = medicine.startDate
                binding.etStartDate.setText(dateFormatter.format(Date(medicine.startDate)))
            }
            medicine.endDate?.let { end ->
                if (end > 0) {
                    selectedEndDate = end
                    binding.etEndDate.setText(dateFormatter.format(Date(end)))
                }
            }

            // Schedules
            val schedules = viewModel.getSchedulesForMedicine(medicineId)
            if (schedules.isNotEmpty()) {
                selectedReminderTimes.clear()
                for (sched in schedules) {
                    val normalized = normalizeTime12H(sched.timeOfDay)
                    if (!selectedReminderTimes.contains(normalized)) {
                        selectedReminderTimes.add(normalized)
                    }
                }
                sortReminderTimes()
                renderReminderChips()
            } else if (medicine.remindersEnabled) {
                // If schedules were missing, infer default times from frequency
                selectedReminderTimes.clear()
                val inferredTimes = com.mediguard.app.notifications.ReminderManager(requireContext())
                    .inferDefaultTimesFromFrequency(medicine.frequency)
                selectedReminderTimes.addAll(inferredTimes)
                sortReminderTimes()
                renderReminderChips()
            }
        }
    }

    private fun handleSelectedTabletPhoto(uri: Uri) {
        val userId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
        val userMedDir = File(requireContext().filesDir, "users/$userId/medicines")
        userMedDir.mkdirs()
        val targetFile = File(userMedDir, "med_${System.currentTimeMillis()}.jpg")

        childFragmentManager.setFragmentResultListener(
            ImageCropDialogFragment.REQUEST_KEY_CROP,
            viewLifecycleOwner
        ) { _, bundle ->
            val path = bundle.getString(ImageCropDialogFragment.BUNDLE_KEY_PATH)
            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.exists()) {
                    selectedTabletPhotoPath = file.absolutePath
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    binding.ivTabletPhotoPreview.setImageBitmap(bmp)
                    binding.ivTabletPhotoPreview.visibility = View.VISIBLE
                    binding.btnRemoveTabletPhoto.visibility = View.VISIBLE
                    binding.layoutPhotoPlaceholder.visibility = View.GONE
                    Toast.makeText(requireContext(), "Tablet photo saved", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val cropDialog = ImageCropDialogFragment.newInstance(
            uri,
            targetFile.absolutePath,
            "Crop Medicine Photo",
            isCircular = false
        )
        cropDialog.show(childFragmentManager, ImageCropDialogFragment.TAG)
    }

    enum class TimeCategory(
        val title: String,
        val defaultTime: String,
        val minHour: Int,
        val maxHour: Int
    ) {
        MORNING("Morning", "08:00 AM", 4, 11),
        AFTERNOON("Afternoon", "01:00 PM", 12, 16),
        NIGHT("Night", "08:00 PM", 17, 23);

        fun matches(hour: Int): Boolean {
            return if (this == NIGHT) {
                hour >= 17 || hour < 4
            } else {
                hour in minHour..maxHour
            }
        }
    }

    private fun findTimeInCategory(category: TimeCategory): String? {
        return selectedReminderTimes.firstOrNull { timeStr ->
            val (h, _) = parseTime12H(timeStr)
            category.matches(h)
        }
    }

    private fun handleCategoryClick(category: TimeCategory) {
        val existing = findTimeInCategory(category)
        if (existing != null) {
            val options = arrayOf("Edit ($existing)", "Remove ($existing)", "Add another time")
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("${category.title} Reminder")
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> showTimePicker(existing, title = "Edit ${category.title} Time")
                        1 -> {
                            selectedReminderTimes.remove(existing)
                            renderReminderChips()
                        }
                        2 -> showTimePicker(null, title = "Add ${category.title} Time", defaultTime = category.defaultTime)
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            showTimePicker(null, title = "Set ${category.title} Time", defaultTime = category.defaultTime)
        }
    }

    private fun checkAndRequestNotificationPermission() {
        // Exact Alarm Check (Android 12+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = requireContext().getSystemService(android.app.AlarmManager::class.java)
            if (alarmManager != null && !alarmManager.canScheduleExactAlarms()) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:${requireContext().packageName}")
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
            }
        }

        // Battery Optimization Check
        val powerManager = requireContext().getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        if (powerManager != null && !powerManager.isIgnoringBatteryOptimizations(requireContext().packageName)) {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${requireContext().packageName}")
            }
            try {
                startActivity(intent)
            } catch (e: Exception) {
                // Ignore if device doesn't support the intent
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            when {
                ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED -> {
                    // Already granted
                }
                shouldShowRequestPermissionRationale(permission) -> {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Enable Notifications")
                        .setMessage("MediGuard needs notification permission to remind you when it's time to take your scheduled medications.")
                        .setPositiveButton("Allow") { _, _ ->
                            notificationPermissionLauncher.launch(permission)
                        }
                        .setNegativeButton("Not Now") { _, _ ->
                            binding.switchReminder.isChecked = false
                        }
                        .show()
                }
                else -> {
                    notificationPermissionLauncher.launch(permission)
                }
            }
        }
    }

    private fun showNotificationPermissionDeniedDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Notification Permission Required")
            .setMessage("Reminders are disabled because notification permissions were not granted. You can enable them anytime in App Settings.")
            .setPositiveButton("App Settings") { _, _ ->
                try {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", requireContext().packageName, null)
                    }
                    startActivity(intent)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTimePicker(
        existingTime: String? = null,
        title: String? = null,
        defaultTime: String? = null
    ) {
        val initialHour: Int
        val initialMinute: Int
        val baseTime = existingTime ?: defaultTime
        if (baseTime != null) {
            val parsed = parseTime12H(baseTime)
            initialHour = parsed.first
            initialMinute = parsed.second
        } else {
            val cal = Calendar.getInstance()
            initialHour = cal.get(Calendar.HOUR_OF_DAY)
            initialMinute = cal.get(Calendar.MINUTE)
        }

        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_12H)
            .setHour(initialHour)
            .setMinute(initialMinute)
            .setTitleText(title ?: if (existingTime != null) "Edit Reminder Time" else "Add Reminder Time")
            .build()

        picker.addOnPositiveButtonClickListener {
            val hour = picker.hour
            val minute = picker.minute
            val isPm = hour >= 12
            val hour12 = if (hour % 12 == 0) 12 else hour % 12
            val formatted = String.format(Locale.US, "%02d:%02d %s", hour12, minute, if (isPm) "PM" else "AM")

            if (existingTime != null) {
                selectedReminderTimes.remove(existingTime)
            }

            if (selectedReminderTimes.contains(formatted)) {
                Toast.makeText(requireContext(), "This reminder time is already added", Toast.LENGTH_SHORT).show()
                if (existingTime != null) {
                    selectedReminderTimes.add(existingTime)
                }
            } else {
                selectedReminderTimes.add(formatted)
                sortReminderTimes()
                renderReminderChips()
            }
        }
        picker.show(childFragmentManager, "REMINDER_TIME_PICKER")
    }

    private fun parseTime12H(timeStr: String): Pair<Int, Int> {
        val parsed = com.mediguard.app.util.TimeParser.parseTimeToHourMinute(timeStr)
        return Pair(parsed.hour24, parsed.minute)
    }

    private fun normalizeTime12H(raw: String): String {
        return com.mediguard.app.util.TimeParser.normalizeTime12H(raw)
    }

    private fun sortReminderTimes() {
        selectedReminderTimes.sortWith { a, b ->
            val (hA, mA) = parseTime12H(a)
            val (hB, mB) = parseTime12H(b)
            (hA * 60 + mA).compareTo(hB * 60 + mB)
        }
    }

    private fun renderReminderChips() {
        binding.chipGroupReminderTimes.removeAllViews()
        for (time in selectedReminderTimes) {
            val chip = Chip(requireContext()).apply {
                text = time
                isCloseIconVisible = true
                chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#E0F2F1"))
                setTextColor(Color.parseColor("#004D40"))
                closeIconTint = ColorStateList.valueOf(Color.parseColor("#004D40"))
                chipStrokeWidth = 1f
                chipStrokeColor = ColorStateList.valueOf(Color.parseColor("#80CBC4"))
                setOnCloseIconClickListener {
                    selectedReminderTimes.remove(time)
                    renderReminderChips()
                }
                setOnClickListener {
                    showTimePicker(time, title = "Edit Reminder Time")
                }
            }
            binding.chipGroupReminderTimes.addView(chip)
        }
        updatePresetCards()
    }

    private fun updatePresetCards() {
        val morningTime = findTimeInCategory(TimeCategory.MORNING)
        val afternoonTime = findTimeInCategory(TimeCategory.AFTERNOON)
        val nightTime = findTimeInCategory(TimeCategory.NIGHT)

        binding.tvPresetMorningTime.text = morningTime ?: "8:00 AM"
        binding.tvPresetAfternoonTime.text = afternoonTime ?: "1:00 PM"
        binding.tvPresetNightTime.text = nightTime ?: "8:00 PM"

        applyToggleCardStyle(binding.btnMorning, morningTime != null)
        applyToggleCardStyle(binding.btnAfternoon, afternoonTime != null)
        applyToggleCardStyle(binding.btnNight, nightTime != null)
    }

    private fun applyToggleCardStyle(card: MaterialCardView, isSelected: Boolean) {
        val teal = ContextCompat.getColor(requireContext(), R.color.brand_teal)
        val surface = ContextCompat.getColor(requireContext(), R.color.badge_neutral_bg)
        val outline = ContextCompat.getColor(requireContext(), R.color.badge_neutral_text)
        val onSurface = ContextCompat.getColor(requireContext(), R.color.md_theme_light_onSurface)

        card.setCardBackgroundColor(if (isSelected) teal else surface)
        card.strokeWidth = if (isSelected) 0 else 1
        card.strokeColor = if (isSelected) teal else outline

        val layout = card.getChildAt(0) as? ViewGroup
        if (layout != null) {
            val titleTv = layout.getChildAt(0) as? TextView
            val timeTv = layout.getChildAt(1) as? TextView

            titleTv?.setTextColor(if (isSelected) Color.WHITE else onSurface)
            timeTv?.setTextColor(if (isSelected) Color.WHITE else teal)
        }
    }

    private fun saveMedicine() {
        val name = binding.etMedicineName.text?.toString()?.trim().orEmpty()
        val dosage = binding.etDosage.text?.toString()?.trim().orEmpty()
        val notes = binding.etNotes.text?.toString()?.trim().orEmpty()

        if (name.isEmpty()) {
            binding.etMedicineName.error = "Medicine name is required"
            return
        }

        if (dosage.isEmpty()) {
            binding.etDosage.error = "Dosage is required"
            return
        }

        if (selectedReminderTimes.isEmpty()) {
            Toast.makeText(requireContext(), "Please add at least one reminder time", Toast.LENGTH_SHORT).show()
            return
        }

        val frequencyText = "${selectedReminderTimes.size} times/day"
        val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"

        val baseInstructions = if (notes.isNotEmpty()) notes else "Take with water"
        val finalInstructions = if (selectedTabletPhotoPath != null) {
            "IMG:${selectedTabletPhotoPath}|${baseInstructions}"
        } else {
            baseInstructions
        }

        val existing = editingMedicine
        val formToSave = selectedDosageForm ?: DosageForm.resolve(
            unit = existing?.unit,
            instructions = finalInstructions,
            name = name
        )
        val unitToSave = formToSave.name

        if (existing != null) {
            val updatedMedicine = existing.copy(
                name = name,
                strength = dosage,
                dose = dosage,
                unit = unitToSave,
                frequency = frequencyText,
                startDate = selectedStartDate ?: existing.startDate,
                endDate = selectedEndDate,
                instructions = finalInstructions,
                notes = notes,
                remindersEnabled = binding.switchReminder.isChecked,
                syncStatus = "PENDING_UPDATE",
                updatedAt = System.currentTimeMillis()
            )
            viewModel.updateMedicine(updatedMedicine, selectedReminderTimes)
        } else {
            val medicine = MedicineEntity(
                id = UUID.randomUUID().toString(),
                userId = currentUserId,
                name = name,
                strength = dosage,
                dose = dosage,
                unit = unitToSave,
                frequency = frequencyText,
                startDate = selectedStartDate ?: System.currentTimeMillis(),
                endDate = selectedEndDate,
                instructions = finalInstructions,
                notes = notes,
                remindersEnabled = binding.switchReminder.isChecked,
                status = "Active",
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            )
            viewModel.saveMedicine(medicine, selectedReminderTimes)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}