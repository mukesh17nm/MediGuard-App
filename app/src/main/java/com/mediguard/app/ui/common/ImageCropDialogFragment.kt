package com.mediguard.app.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import com.mediguard.app.databinding.DialogImageCropBinding
import java.io.File
import java.io.FileOutputStream

class ImageCropDialogFragment : DialogFragment() {

    private var _binding: DialogImageCropBinding? = null
    private val binding get() = _binding!!

    private var currentBitmap: Bitmap? = null
    private var sourceUriString: String? = null
    private var outputPathString: String? = null
    private var isCircularMode: Boolean = true

    companion object {
        const val TAG = "ImageCropDialogFragment"
        const val REQUEST_KEY_CROP = "request_key_crop"
        const val BUNDLE_KEY_PATH = "bundle_key_path"

        private const val ARG_SOURCE_URI = "arg_source_uri"
        private const val ARG_OUTPUT_PATH = "arg_output_path"
        private const val ARG_TITLE = "arg_title"
        private const val ARG_IS_CIRCULAR = "arg_is_circular"

        fun newInstance(
            sourceUri: Uri,
            outputPath: String,
            title: String = "Crop & Rotate Photo",
            isCircular: Boolean = true
        ): ImageCropDialogFragment {
            return ImageCropDialogFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_SOURCE_URI, sourceUri.toString())
                    putString(ARG_OUTPUT_PATH, outputPath)
                    putString(ARG_TITLE, title)
                    putBoolean(ARG_IS_CIRCULAR, isCircular)
                }
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = DialogImageCropBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sourceUriString = arguments?.getString(ARG_SOURCE_URI)
        outputPathString = arguments?.getString(ARG_OUTPUT_PATH)
        val title = arguments?.getString(ARG_TITLE) ?: "Crop & Position Photo"
        isCircularMode = arguments?.getBoolean(ARG_IS_CIRCULAR, true) ?: true

        binding.tvCropTitle.text = title
        binding.touchCropView.isCircular = isCircularMode

        if (sourceUriString.isNullOrBlank() || outputPathString.isNullOrBlank()) {
            Toast.makeText(requireContext(), "Invalid image source", Toast.LENGTH_SHORT).show()
            dismiss()
            return
        }

        loadBitmap()

        binding.btnRotate.setOnClickListener {
            binding.touchCropView.rotate90()
        }

        binding.btnZoomIn.setOnClickListener {
            binding.touchCropView.zoomIn()
        }

        binding.btnZoomOut.setOnClickListener {
            binding.touchCropView.zoomOut()
        }

        binding.btnCancel.setOnClickListener {
            dismiss()
        }

        binding.btnConfirm.setOnClickListener {
            saveCroppedImage()
        }
    }

    private fun loadBitmap() {
        try {
            val uri = Uri.parse(sourceUriString)
            val resolver = requireContext().contentResolver

            // Sample down if needed
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }

            val maxDimension = 1500
            var sampleSize = 1
            while (options.outWidth / sampleSize > maxDimension || options.outHeight / sampleSize > maxDimension) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            currentBitmap = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOptions)
            }

            if (currentBitmap == null) {
                Toast.makeText(requireContext(), "Failed to decode image file", Toast.LENGTH_SHORT).show()
                dismiss()
                return
            }

            binding.touchCropView.setImageBitmap(currentBitmap!!)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Unable to open image: ${e.message}", Toast.LENGTH_SHORT).show()
            dismiss()
        }
    }

    private fun saveCroppedImage() {
        val path = outputPathString ?: return

        try {
            val croppedBmp = binding.touchCropView.cropImage()
            if (croppedBmp == null) {
                Toast.makeText(requireContext(), "Failed to crop image", Toast.LENGTH_SHORT).show()
                return
            }

            val outputFile = File(path)
            outputFile.parentFile?.mkdirs()

            FileOutputStream(outputFile).use { out ->
                croppedBmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
            }

            setFragmentResult(REQUEST_KEY_CROP, bundleOf(BUNDLE_KEY_PATH to outputFile.absolutePath))
            dismiss()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error saving image: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
