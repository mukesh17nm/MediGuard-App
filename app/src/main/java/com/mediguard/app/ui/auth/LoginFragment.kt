package com.mediguard.app.ui.auth

import android.content.Context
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
import com.mediguard.app.databinding.FragmentLoginBinding
import kotlinx.coroutines.launch

class LoginFragment : Fragment() {
    private var _binding: FragmentLoginBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val prefs = requireContext().getSharedPreferences("mediguard_auth_prefs", Context.MODE_PRIVATE)
        val savedEmail = prefs.getString("saved_email", null)
        if (!savedEmail.isNullOrBlank()) {
            binding.etEmail.setText(savedEmail)
            binding.cbRememberMe.isChecked = true
        }

        binding.btnSignIn.setOnClickListener {
            val email = binding.etEmail.text.toString().trim()
            val password = binding.etPassword.text.toString()
            if (email.isNotBlank() && password.isNotBlank()) {
                if (binding.cbRememberMe.isChecked) {
                    prefs.edit().putString("saved_email", email).apply()
                } else {
                    prefs.edit().remove("saved_email").apply()
                }
                viewModel.login(email, password)
            } else {
                Toast.makeText(requireContext(), "Please enter email and password", Toast.LENGTH_SHORT).show()
            }
        }

        binding.tvForgotPassword.setOnClickListener {
            val email = binding.etEmail.text.toString().trim()
            if (email.isNotBlank()) {
                viewModel.sendForgotPasswordOtp(email)
            } else {
                Toast.makeText(requireContext(), "Please enter your email address first", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnSignInOtp.setOnClickListener {
            val email = binding.etEmail.text.toString().trim()
            if (email.isNotBlank()) {
                viewModel.sendOtp(email, isSignup = false)
            } else {
                Toast.makeText(requireContext(), "Please enter your email to receive an OTP", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnGoogle.setOnClickListener {
            viewModel.signInWithGoogle()
        }

        binding.btnPhoneOtp.setOnClickListener {
            findNavController().navigate(R.id.action_login_to_otp)
        }

        binding.tvSignUpLink.setOnClickListener {
            findNavController().navigate(R.id.nav_register)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.Loading -> {
                            binding.btnSignIn.isEnabled = false
                            binding.btnSignInOtp.isEnabled = false
                        }
                        is AuthState.OtpSent -> {
                            binding.btnSignIn.isEnabled = true
                            binding.btnSignInOtp.isEnabled = true
                            val message = if (state.isForgotPassword) {
                                "Password reset code sent to ${state.email}!"
                            } else {
                                "OTP code sent to ${state.email}!"
                            }
                            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                            val bundle = Bundle().apply {
                                putString("email", state.email)
                                putBoolean("is_signup", state.isSignup)
                                putBoolean("is_forgot_password", state.isForgotPassword)
                            }
                            viewModel.resetState()
                            findNavController().navigate(R.id.action_login_to_otp, bundle)
                        }
                        is AuthState.Success -> {
                            binding.btnSignIn.isEnabled = true
                            binding.btnSignInOtp.isEnabled = true
                            viewModel.resetState()
                            (activity as? com.mediguard.app.ui.MainActivity)?.triggerRoleNavigation()
                        }
                        is AuthState.PasswordResetSuccess -> {
                            binding.btnSignIn.isEnabled = true
                            binding.btnSignInOtp.isEnabled = true
                            Toast.makeText(requireContext(), "Password reset email sent!", Toast.LENGTH_LONG).show()
                            viewModel.resetState()
                        }
                        is AuthState.Error -> {
                            binding.btnSignIn.isEnabled = true
                            binding.btnSignInOtp.isEnabled = true
                            Toast.makeText(requireContext(), state.message, Toast.LENGTH_LONG).show()
                            viewModel.resetState()
                        }
                        else -> { 
                            binding.btnSignIn.isEnabled = true
                            binding.btnSignInOtp.isEnabled = true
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