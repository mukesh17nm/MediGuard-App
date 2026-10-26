package com.mediguard.app.ui.auth

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.CountDownTimer
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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
    private var isDistributingCode: Boolean = false

    private lateinit var otpBoxes: List<EditText>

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

        otpBoxes = listOf(
            binding.etOtp1,
            binding.etOtp2,
            binding.etOtp3,
            binding.etOtp4,
            binding.etOtp5,
            binding.etOtp6
        )

        setupOtpBoxes()

        // Styled Title matching visual reference
        if (isForgotPassword) {
            binding.tvOtpTitle.text = Html.fromHtml("Password Reset <font color='#0D9488'>OTP</font>", Html.FROM_HTML_MODE_LEGACY)
        } else if (isSignup) {
            binding.tvOtpTitle.text = Html.fromHtml("Verify <font color='#0D9488'>Registration</font>", Html.FROM_HTML_MODE_LEGACY)
        } else {
            binding.tvOtpTitle.text = Html.fromHtml("Email <font color='#0D9488'>OTP</font> Sign-In", Html.FROM_HTML_MODE_LEGACY)
        }

        if (targetEmail.isNotBlank()) {
            binding.tvEmailBadge.text = targetEmail
            binding.layoutEmailBadge.visibility = View.VISIBLE
        } else {
            binding.layoutEmailBadge.visibility = View.GONE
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
                Toast.makeText(requireContext(), "New code sent to $targetEmail. Please check your inbox.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(requireContext(), "Email address is missing. Please go back and try again.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnVerify.setOnClickListener {
            performVerify()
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

    private fun setupOtpBoxes() {
        for (i in otpBoxes.indices) {
            val currentBox = otpBoxes[i]

            currentBox.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (isDistributingCode) return

                    val text = s?.toString().orEmpty()
                    if (text.length > 1) {
                        // User pasted multi-digit text (or clipboard code)
                        handlePastedOtp(text)
                        return
                    }

                    if (text.isNotEmpty()) {
                        if (i < otpBoxes.size - 1) {
                            otpBoxes[i + 1].requestFocus()
                        } else {
                            // Last digit filled
                            currentBox.clearFocus()
                            if (getOtpCode().length == 6) {
                                performVerify()
                            }
                        }
                    }
                }
            })

            currentBox.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DEL) {
                    if (currentBox.text.isEmpty() && i > 0) {
                        val prevBox = otpBoxes[i - 1]
                        isDistributingCode = true
                        prevBox.text.clear()
                        isDistributingCode = false
                        prevBox.requestFocus()
                        return@setOnKeyListener true
                    }
                }
                false
            }
        }

        // Set initial focus
        binding.etOtp1.post {
            binding.etOtp1.requestFocus()
        }
    }

    private fun handlePastedOtp(pasted: String) {
        val digits = pasted.filter { it.isDigit() }.take(6)
        if (digits.isEmpty()) return

        isDistributingCode = true
        for (i in otpBoxes.indices) {
            if (i < digits.length) {
                otpBoxes[i].setText(digits[i].toString())
            } else {
                otpBoxes[i].text.clear()
            }
        }
        isDistributingCode = false

        if (digits.length == 6) {
            otpBoxes.last().clearFocus()
            performVerify()
        } else {
            val nextFocusIndex = minOf(digits.length, otpBoxes.size - 1)
            otpBoxes[nextFocusIndex].requestFocus()
        }
    }

    private fun getOtpCode(): String {
        return otpBoxes.joinToString("") { it.text.toString().trim() }
    }

    private fun performVerify() {
        val otp = getOtpCode()
        if (otp.length < 6) {
            Toast.makeText(requireContext(), "Please enter the complete 6-digit verification code", Toast.LENGTH_SHORT).show()
            return
        }
        if (targetEmail.isBlank()) {
            Toast.makeText(requireContext(), "Email missing. Please navigate back and re-enter your email.", Toast.LENGTH_SHORT).show()
            return
        }

        viewModel.verifyOtp(targetEmail, otp, isSignup = isSignup, isForgotPassword = isForgotPassword)
    }

    private fun startResendCountdown(durationMs: Long) {
        resendTimer?.cancel()
        binding.tvResendBtn.isEnabled = false
        binding.tvResendBtn.alpha = 0.5f

        resendTimer = object : CountDownTimer(durationMs, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = millisUntilFinished / 1000
                _binding?.tvResendCountdown?.text = Html.fromHtml(
                    "Wait <font color='#0D9488'><b>${seconds}s</b></font> before requesting again",
                    Html.FROM_HTML_MODE_LEGACY
                )
            }

            override fun onFinish() {
                _binding?.tvResendCountdown?.text = "You can request a new code now"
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
