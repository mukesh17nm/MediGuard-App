package com.mediguard.app.ui.auth

import android.os.Bundle
import android.os.CountDownTimer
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
import com.mediguard.app.databinding.FragmentOtpBinding
import kotlinx.coroutines.launch

class OtpFragment : Fragment() {
    private var _binding: FragmentOtpBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private var targetEmail: String = ""
    private var isSignup: Boolean = false
    private var isForgotPassword: Boolean = false
    private var resendTimer: CountDownTimer? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOtpBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        targetEmail = arguments?.getString("email") ?: ""
        isSignup = arguments?.getBoolean("is_signup", false) ?: false
        isForgotPassword = arguments?.getBoolean("is_forgot_password", false) ?: false

        if (isForgotPassword) {
            binding.tvOtpTitle.text = "Password Reset OTP"
        } else if (isSignup) {
            binding.tvOtpTitle.text = "Verify Registration"
        } else {
            binding.tvOtpTitle.text = "Email OTP Sign-In"
        }

        if (targetEmail.isNotBlank()) {
            binding.tvOtpSubtitle.text = "Enter the verification code sent to:\n$targetEmail"
        } else {
            binding.tvOtpSubtitle.text = "Enter the verification code sent to your email inbox."
        }

        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        startResendCountdown(60000)

        binding.tvResendBtn.setOnClickListener {
            if (targetEmail.isNotBlank()) {
                if (isForgotPassword) {
                    viewModel.sendForgotPasswordOtp(targetEmail)
                } else {
                    viewModel.sendOtp(targetEmail, isSignup = isSignup)
                }
                startResendCountdown(60000)
                Toast.makeText(requireContext(), "New code requested. Please check your inbox.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(requireContext(), "Email address is missing. Please go back and try again.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnVerify.setOnClickListener {
            val otp = binding.etOtp.text.toString().trim()
            if (otp.isEmpty()) {
                Toast.makeText(requireContext(), "Please enter the verification code", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (targetEmail.isBlank()) {
                Toast.makeText(requireContext(), "Email missing. Please navigate back and re-enter your email.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            viewModel.verifyOtp(targetEmail, otp, isSignup = isSignup, isForgotPassword = isForgotPassword)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.Loading -> {
                            binding.btnVerify.isEnabled = false
                        }
                        is AuthState.Success -> {
                            binding.btnVerify.isEnabled = true
                            viewModel.resetState()
                            if (isForgotPassword) {
                                val bundle = Bundle().apply {
                                    putBoolean("open_change_password", true)
                                }
                                findNavController().navigate(R.id.action_otp_to_complete_profile, bundle)
                            } else if (isSignup) {
                                // For first time registration, take user directly to Complete Profile
                                findNavController().navigate(R.id.action_otp_to_complete_profile)
                            } else {
                                (activity as? com.mediguard.app.ui.MainActivity)?.triggerRoleNavigation()
                            }
                        }
                        is AuthState.Error -> {
                            binding.btnVerify.isEnabled = true
                            Toast.makeText(requireContext(), state.message, Toast.LENGTH_LONG).show()
                            viewModel.resetState()
                        }
                        else -> {
                            binding.btnVerify.isEnabled = true
                        }
                    }
                }
            }
        }
    }

    private fun startResendCountdown(durationMs: Long) {
        resendTimer?.cancel()
        binding.tvResendBtn.isEnabled = false
        binding.tvResendBtn.alpha = 0.5f

        resendTimer = object : CountDownTimer(durationMs, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = millisUntilFinished / 1000
                _binding?.tvResendCountdown?.text = "Wait ${seconds}s before requesting again"
            }

            override fun onFinish() {
                _binding?.tvResendCountdown?.text = ""
                _binding?.tvResendBtn?.isEnabled = true
                _binding?.tvResendBtn?.alpha = 1.0f
            }
        }.start()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        resendTimer?.cancel()
        resendTimer = null
        _binding = null
    }
}
