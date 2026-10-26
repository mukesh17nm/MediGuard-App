package com.mediguard.app.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentRegisterBinding
import kotlinx.coroutines.launch

class RegisterFragment : Fragment() {
    private var _binding: FragmentRegisterBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRegisterBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnSignUp.setOnClickListener {
            val fullName = binding.etFullName.text.toString()
            val email = binding.etEmail.text.toString()
            val password = binding.etPassword.text.toString()
            val confirm = binding.etConfirmPassword.text.toString()
            
            if (fullName.isBlank() || email.isBlank() || password.isBlank()) {
                Toast.makeText(requireContext(), "Please fill all fields", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (password != confirm) {
                Toast.makeText(requireContext(), "Passwords do not match", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            
            viewModel.register(fullName, email, password)
        }

        binding.btnGoogle.setOnClickListener {
            viewModel.signInWithGoogle()
        }

        binding.tvLoginLink.setOnClickListener {
            findNavController().navigate(R.id.action_register_to_login)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.Loading -> {
                            binding.btnSignUp.isEnabled = false
                            binding.btnGoogle.isEnabled = false
                        }
                        is AuthState.OtpSent -> {
                            binding.btnSignUp.isEnabled = true
                            binding.btnGoogle.isEnabled = true
                            Toast.makeText(requireContext(), "OTP sent to ${state.email}. Please verify.", Toast.LENGTH_LONG).show()
                            val bundle = Bundle().apply {
                                putString("email", state.email)
                                putBoolean("is_signup", true)
                            }
                            viewModel.resetState()
                            findNavController().navigate(R.id.action_register_to_otp, bundle)
                        }
                        is AuthState.Success -> {
                            binding.btnSignUp.isEnabled = true
                            binding.btnGoogle.isEnabled = true
                            viewModel.resetState()
                            findNavController().navigate(R.id.action_register_to_complete_profile)
                        }
                        is AuthState.Error -> {
                            binding.btnSignUp.isEnabled = true
                            binding.btnGoogle.isEnabled = true
                            Toast.makeText(requireContext(), state.message, Toast.LENGTH_LONG).show()
                            viewModel.resetState()
                        }
                        else -> {
                            binding.btnSignUp.isEnabled = true
                            binding.btnGoogle.isEnabled = true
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
