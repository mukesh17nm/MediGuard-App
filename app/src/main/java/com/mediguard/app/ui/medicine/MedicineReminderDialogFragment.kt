package com.mediguard.app.ui.medicine

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.databinding.DialogMedicineReminderActionBinding
import com.mediguard.app.domain.medicine.DosageForm
import com.mediguard.app.notifications.ReminderManager
import com.mediguard.app.notifications.ReminderReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MedicineReminderDialogFragment : DialogFragment() {

    private var _binding: DialogMedicineReminderActionBinding? = null
    private val binding get() = _binding!!

    private var medicineId: String = ""
    private var timeOfDay: String = ""
    private var userId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            medicineId = it.getString(ARG_MEDICINE_ID).orEmpty()
            timeOfDay = it.getString(ARG_TIME_OF_DAY).orEmpty()
            userId = it.getString(ARG_USER_ID).orEmpty()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.window?.requestFeature(Window.FEATURE_NO_TITLE)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogMedicineReminderActionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.ivCloseDialog.setOnClickListener {
            dismiss()
        }

        loadMedicineDetails()
        setupActionButtons()
    }

    private fun loadMedicineDetails() {
        viewLifecycleOwner.lifecycleScope.launch {
            val medicine = withContext(Dispatchers.IO) {
                val db = AppDatabase.getDatabase(requireContext())
                if (userId.isNotBlank()) {
                    db.medicineDao().getMedicineById(medicineId, userId)
                } else {
                    db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                } ?: db.medicineDao().getMedicineByIdWithoutUser(medicineId)
            }

            if (medicine != null) {
                binding.tvMedicineName.text = medicine.name
                val dosageForm = DosageForm.resolve(medicine.unit, medicine.instructions, medicine.name)

                val strengthOrDose = medicine.strength.ifBlank { medicine.dose }
                binding.tvDosageStrength.text = if (strengthOrDose.isNotBlank()) {
                    "$strengthOrDose • ${dosageForm.displayName}"
                } else {
                    dosageForm.displayName
                }

                dosageForm.applyToImageView(
                    imageView = binding.ivDosageIcon,
                    cardView = binding.cardDosageIcon,
                    preferCataloguePng = true
                )

                val displayTime = timeOfDay.ifBlank { "Now" }
                binding.tvScheduledTime.text = "Scheduled for $displayTime"

                val instructions = medicine.instructions.orEmpty()
                    .replace(Regex("""IMG:[^|]+\|?"""), "")
                    .trim()
                if (instructions.isNotBlank()) {
                    binding.tvInstructions.text = "Instructions: $instructions"
                    binding.tvInstructions.visibility = View.VISIBLE
                } else {
                    binding.tvInstructions.visibility = View.GONE
                }
            } else {
                binding.tvMedicineName.text = "Medication Reminder"
                binding.tvDosageStrength.text = "Scheduled dose"
                binding.tvScheduledTime.text = "Scheduled for ${timeOfDay.ifBlank { "Now" }}"
                binding.tvInstructions.visibility = View.GONE
            }
        }
    }

    private fun setupActionButtons() {
        binding.btnActionTaken.setOnClickListener {
            val intent = Intent(requireContext(), ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_TAKEN
                putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
                putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
                putExtra(ReminderManager.EXTRA_USER_ID, userId)
            }
            requireContext().sendBroadcast(intent)
            Toast.makeText(requireContext(), "Dose marked as Taken", Toast.LENGTH_SHORT).show()
            dismiss()
        }

        binding.btnActionSnooze.setOnClickListener {
            val intent = Intent(requireContext(), ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_SNOOZE
                putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
                putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
                putExtra(ReminderManager.EXTRA_USER_ID, userId)
            }
            requireContext().sendBroadcast(intent)
            Toast.makeText(requireContext(), "Reminder snoozed for 15 minutes", Toast.LENGTH_SHORT).show()
            dismiss()
        }

        binding.btnActionSkip.setOnClickListener {
            val intent = Intent(requireContext(), ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_SKIP
                putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
                putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
                putExtra(ReminderManager.EXTRA_USER_ID, userId)
            }
            requireContext().sendBroadcast(intent)
            Toast.makeText(requireContext(), "Dose marked as Skipped", Toast.LENGTH_SHORT).show()
            dismiss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "MedicineReminderDialog"
        private const val ARG_MEDICINE_ID = "arg_medicine_id"
        private const val ARG_TIME_OF_DAY = "arg_time_of_day"
        private const val ARG_USER_ID = "arg_user_id"

        fun newInstance(medicineId: String, timeOfDay: String, userId: String): MedicineReminderDialogFragment {
            return MedicineReminderDialogFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_MEDICINE_ID, medicineId)
                    putString(ARG_TIME_OF_DAY, timeOfDay)
                    putString(ARG_USER_ID, userId)
                }
            }
        }
    }
}
