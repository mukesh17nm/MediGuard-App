package com.mediguard.app.ui.nearby

import android.Manifest
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentNearbyHealthcareBinding
import com.mediguard.app.util.LocationHelper
import kotlinx.coroutines.launch
import java.util.Locale

class NearbyHealthcareFragment : Fragment() {

    companion object {
        const val ARG_LATITUDE = "arg_latitude"
        const val ARG_LONGITUDE = "arg_longitude"
    }

    private var _binding: FragmentNearbyHealthcareBinding? = null
    private val binding get() = _binding!!

    private val viewModel: NearbyHealthcareViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.detectLocation(requireContext())
        } else {
            Toast.makeText(
                requireContext(),
                "Location permission denied. Search will use default Google Maps location.",
                Toast.LENGTH_SHORT
            ).show()
            viewModel.detectLocation(requireContext())
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNearbyHealthcareBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupNavigation()
        setupCategoryCards()
        setupLocationControls()
        processInitialArguments()
        observeViewModel()
    }

    private fun setupNavigation() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }
    }

    private fun setupCategoryCards() {
        binding.cardHospitals.setOnClickListener {
            NearbyMapsLauncher.launchCategorySearch(
                context = requireContext(),
                category = HealthcareCategory.HOSPITALS,
                latitude = viewModel.currentLatitude,
                longitude = viewModel.currentLongitude
            )
        }

        binding.cardClinics.setOnClickListener {
            NearbyMapsLauncher.launchCategorySearch(
                context = requireContext(),
                category = HealthcareCategory.CLINICS,
                latitude = viewModel.currentLatitude,
                longitude = viewModel.currentLongitude
            )
        }

        binding.cardPharmacies.setOnClickListener {
            NearbyMapsLauncher.launchCategorySearch(
                context = requireContext(),
                category = HealthcareCategory.PHARMACIES,
                latitude = viewModel.currentLatitude,
                longitude = viewModel.currentLongitude
            )
        }
    }

    private fun setupLocationControls() {
        binding.btnRefreshLocation.setOnClickListener {
            if (!LocationHelper.hasLocationPermission(requireContext())) {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            } else {
                viewModel.detectLocation(requireContext())
            }
        }
    }

    private fun processInitialArguments() {
        val args = arguments
        if (args != null && args.containsKey(ARG_LATITUDE) && args.containsKey(ARG_LONGITUDE)) {
            val lat = args.getDouble(ARG_LATITUDE)
            val lng = args.getDouble(ARG_LONGITUDE)
            viewModel.setInitialLocation(lat, lng)
        } else {
            viewModel.setInitialLocation(null, null)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.locationState.collect { state ->
                    renderLocationState(state)
                }
            }
        }
    }

    private fun renderLocationState(state: LocationUiState) {
        when (state) {
            is LocationUiState.Loading -> {
                binding.pbLocationLoading.visibility = View.VISIBLE
                binding.btnRefreshLocation.visibility = View.GONE
                binding.tvLocationStatusTitle.text = "Detecting your location..."
                binding.tvLocationStatusSubtitle.text = "Centering healthcare search around your area"
                binding.ivLocationStatusIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.brand_teal)
                )
            }
            is LocationUiState.Success -> {
                binding.pbLocationLoading.visibility = View.GONE
                binding.btnRefreshLocation.visibility = View.VISIBLE
                binding.btnRefreshLocation.text = "Refresh"
                binding.tvLocationStatusTitle.text = "Centered on your current location"
                binding.tvLocationStatusSubtitle.text = String.format(
                    Locale.US,
                    "Lat: %.4f, Lng: %.4f · Ready for Google Maps",
                    state.location.latitude,
                    state.location.longitude
                )
                binding.ivLocationStatusIcon.imageTintList = ColorStateList.valueOf(
                    Color.parseColor("#10B981")
                )
            }
            is LocationUiState.Unavailable -> {
                binding.pbLocationLoading.visibility = View.GONE
                binding.btnRefreshLocation.visibility = View.VISIBLE
                binding.btnRefreshLocation.text = "Enable"
                binding.tvLocationStatusTitle.text = "Using default area search"
                binding.tvLocationStatusSubtitle.text = "${state.reason} · Google Maps will search around you"
                binding.ivLocationStatusIcon.imageTintList = ColorStateList.valueOf(
                    Color.parseColor("#F59E0B")
                )
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
