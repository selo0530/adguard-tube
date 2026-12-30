package com.adguardtube.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import com.adguardtube.app.databinding.BottomSheetSettingsBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Material 3 bottom sheet for checking AdGuard Player status and toggling interception options.
 */
class SettingsBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onSettingsConfigChanged()
        fun onRequestGoHome()
        fun onRequestReload()
        fun onRequestOpenLastVideo(videoUrl: String)
    }

    private var _binding: BottomSheetSettingsBinding? = null
    private val binding get() = _binding!!
    private lateinit var prefs: AppPreferences

    private val listener: Listener?
        get() = activity as? Listener

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPreferences(requireContext())
        bindAdGuardStatus()
        bindToggles()
        bindActions()
    }

    private fun bindAdGuardStatus() {
        val ctx = requireContext()
        val target = AdGuardLauncher.resolvePreferredTarget(ctx, prefs.selectedAdGuardPackage)
        if (target != null) {
            binding.tvAdguardStatus.text = getString(
                R.string.status_adguard_ready,
                target.displayLabel,
                target.packageName
            )
            binding.statusDot.backgroundTintList =
                ContextCompat.getColorStateList(ctx, R.color.adguard_green)
            binding.btnInstallAdguard.visibility = View.GONE
        } else {
            binding.tvAdguardStatus.text = getString(R.string.status_adguard_missing)
            binding.statusDot.backgroundTintList =
                ContextCompat.getColorStateList(ctx, R.color.status_warning)
            binding.btnInstallAdguard.visibility = View.VISIBLE
            binding.btnInstallAdguard.setOnClickListener {
                AdGuardLauncher.openAdGuardDownloadPage(ctx)
            }
        }
    }

    private fun bindToggles() {
        binding.switchIntercept.isChecked = prefs.interceptEnabled
        binding.switchShorts.isChecked = prefs.interceptShorts
        binding.switchConvertShorts.isChecked = prefs.convertShortsToWatchUrl

        binding.switchIntercept.setOnCheckedChangeListener { _, isChecked ->
            prefs.interceptEnabled = isChecked
            binding.switchShorts.isEnabled = isChecked
            binding.switchConvertShorts.isEnabled = isChecked && prefs.interceptShorts
            listener?.onSettingsConfigChanged()
        }

        binding.switchShorts.isEnabled = prefs.interceptEnabled
        binding.switchShorts.setOnCheckedChangeListener { _, isChecked ->
            prefs.interceptShorts = isChecked
            binding.switchConvertShorts.isEnabled = prefs.interceptEnabled && isChecked
            listener?.onSettingsConfigChanged()
        }

        binding.switchConvertShorts.isEnabled = prefs.interceptEnabled && prefs.interceptShorts
        binding.switchConvertShorts.setOnCheckedChangeListener { _, isChecked ->
            prefs.convertShortsToWatchUrl = isChecked
            listener?.onSettingsConfigChanged()
        }
    }

    private fun bindActions() {
        binding.btnHome.setOnClickListener {
            listener?.onRequestGoHome()
            dismiss()
        }
        binding.btnReload.setOnClickListener {
            listener?.onRequestReload()
            dismiss()
        }

        val lastUrl = prefs.lastVideoUrl
        if (!lastUrl.isNullOrBlank()) {
            binding.btnReopenLast.visibility = View.VISIBLE
            binding.btnReopenLast.setOnClickListener {
                listener?.onRequestOpenLastVideo(lastUrl)
                dismiss()
            }
        } else {
            binding.btnReopenLast.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "SettingsBottomSheet"
    }
}
