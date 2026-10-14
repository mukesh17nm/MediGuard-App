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
import com.mediguard.app.databinding.FragmentAccountSuspendedBinding
import kotlinx.coroutines.launch

class AccountSuspendedFragment : Fragment() {

    private var _binding: FragmentAccountSuspendedBinding? = null
    private val binding get() = _binding!!

    private val authViewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAccountSuspendedBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnSuspendedSignOut.setOnClickListener {
            binding.btnSuspendedSignOut.isEnabled = false
            authViewModel.forceLogout()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                authViewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.SignedOut -> {
                            authViewModel.resetState()
                            safeNavigateToWelcome()
                        }
                        is AuthState.Error -> {
                            binding.btnSuspendedSignOut.isEnabled = true
                            Toast.makeText(requireContext(), state.message, Toast.LENGTH_SHORT).show()
                            authViewModel.resetState()
                        }
                        is AuthState.Loading -> {
                            binding.btnSuspendedSignOut.isEnabled = false
                        }
                        else -> {
                            binding.btnSuspendedSignOut.isEnabled = true
                        }
                    }
                }
            }
        }
    }

    private fun safeNavigateToWelcome() {
        if (!isAdded) return
        val navController = findNavController()
        if (navController.currentDestination?.id == R.id.nav_account_suspended) {
            navController.navigate(R.id.action_suspended_to_welcome)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
