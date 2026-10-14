package com.mediguard.app.ui.more

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.mediguard.app.R
import com.mediguard.app.databinding.FragmentEditProfileBinding

class EditProfileFragment : Fragment() {

    private var _binding: FragmentEditProfileBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentEditProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Populate dropdown adapters
        val genderOptions = listOf("Male", "Female", "Other", "Prefer not to say")
        val genderAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, genderOptions)
        binding.actvGender.setAdapter(genderAdapter)

        val bloodTypeOptions = listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")
        val bloodAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, bloodTypeOptions)
        binding.actvBloodType.setAdapter(bloodAdapter)

        // Pre-fill demo data
        binding.etFullName.setText("Jane Doe")
        binding.etPhone.setText("+91 98765 43210")
        binding.etDob.setText("01 Jan 1990")

        // Back button
        binding.btnBack.setOnClickListener {
            findNavController().popBackStack()
        }

        // Save button
        binding.btnSaveProfile.setOnClickListener {
            val name = binding.etFullName.text.toString()
            if (name.isBlank()) {
                binding.etFullName.error = "Name cannot be empty"
                return@setOnClickListener
            }
            Toast.makeText(requireContext(), "Profile updated successfully!", Toast.LENGTH_SHORT).show()
            findNavController().popBackStack()
        }

        // Photo click
        binding.ivProfilePhoto.setOnClickListener {
            Toast.makeText(requireContext(), "Change profile photo (Demo)", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
