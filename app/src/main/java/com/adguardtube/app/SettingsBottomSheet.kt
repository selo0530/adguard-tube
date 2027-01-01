package com.adguardtube.app

import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.adguardtube.app.databinding.BottomSheetSettingsBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/**
 * Material 3 bottom sheet for selecting playback mode (In-App AdBlock + Comments,
 * AdGuard Player + Comments PiP, or AdGuard Player Feed-Only), checking AdGuard status,
 * viewing app version, and checking/downloading/installing updates from GitHub Releases.
 */
class SettingsBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onSettingsConfigChanged()
        fun onRequestGoHome()
        fun onRequestReload()
        fun getCurrentVideoUrl(): String?
        fun onRequestOpenVideoInAdGuard(videoUrl: String)
    }

    private var _binding: BottomSheetSettingsBinding? = null
    private val binding get() = _binding!!
    private lateinit var prefs: AppPreferences

    private var availableRelease: AppUpdater.ReleaseInfo? = null
    private var downloadedApkFile: File? = null
    private var activeDownload: AppUpdater.DownloadHandle? = null

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val ctx = context ?: return@registerForActivityResult
        val pendingFile = downloadedApkFile ?: return@registerForActivityResult
        if (pendingFile.exists() && AppUpdater.canInstallPackages(ctx)) {
            AppUpdater.installApk(ctx, pendingFile)
        } else {
            Toast.makeText(ctx, R.string.toast_install_permission_needed, Toast.LENGTH_SHORT).show()
        }
    }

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
        bindVersionInfo()
        bindAdGuardStatus()
        bindPlaybackModePicker()
        bindShortsToggles()
        bindUpdateSection()
        bindActions()
    }

    private fun bindVersionInfo() {
        val versionText = AppUpdater.normalizeVersionLabel(BuildConfig.VERSION_NAME)
        binding.tvVersionBadge.text = versionText
        binding.tvVersionLabel.text = getString(
            R.string.version_current_label,
            versionText,
            BuildConfig.VERSION_CODE
        )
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

    private fun bindPlaybackModePicker() {
        val checkedId = when (prefs.playbackMode) {
            PlaybackMode.IN_APP_ADBLOCK -> R.id.rbModeInApp
            PlaybackMode.ADGUARD_WITH_COMMENTS -> R.id.rbModeAdGuardComments
            PlaybackMode.ADGUARD_FEED_ONLY -> R.id.rbModeAdGuardFeed
        }
        binding.rgPlaybackMode.check(checkedId)
        updateModeDependentUi(prefs.playbackMode)

        binding.rgPlaybackMode.setOnCheckedChangeListener { _, id ->
            val newMode = when (id) {
                R.id.rbModeInApp -> PlaybackMode.IN_APP_ADBLOCK
                R.id.rbModeAdGuardComments -> PlaybackMode.ADGUARD_WITH_COMMENTS
                R.id.rbModeAdGuardFeed -> PlaybackMode.ADGUARD_FEED_ONLY
                else -> PlaybackMode.IN_APP_ADBLOCK
            }
            if (prefs.playbackMode != newMode) {
                prefs.playbackMode = newMode
                updateModeDependentUi(newMode)
                listener?.onSettingsConfigChanged()
            }
        }
    }

    private fun updateModeDependentUi(mode: PlaybackMode) {
        val descRes = when (mode) {
            PlaybackMode.IN_APP_ADBLOCK -> R.string.mode_in_app_desc
            PlaybackMode.ADGUARD_WITH_COMMENTS -> R.string.mode_adguard_comments_desc
            PlaybackMode.ADGUARD_FEED_ONLY -> R.string.mode_adguard_feed_desc
        }
        binding.tvModeDescription.text = getString(descRes)

        val externalMode = mode != PlaybackMode.IN_APP_ADBLOCK
        binding.switchShorts.isEnabled = externalMode
        binding.switchConvertShorts.isEnabled = externalMode && prefs.interceptShorts
    }

    private fun bindShortsToggles() {
        binding.switchShorts.isChecked = prefs.interceptShorts
        binding.switchConvertShorts.isChecked = prefs.convertShortsToWatchUrl

        binding.switchShorts.setOnCheckedChangeListener { _, isChecked ->
            prefs.interceptShorts = isChecked
            binding.switchConvertShorts.isEnabled = prefs.isExternalAdGuardMode && isChecked
            listener?.onSettingsConfigChanged()
        }

        binding.switchConvertShorts.setOnCheckedChangeListener { _, isChecked ->
            prefs.convertShortsToWatchUrl = isChecked
            listener?.onSettingsConfigChanged()
        }
    }

    private fun bindUpdateSection() {
        binding.btnCheckUpdate.setOnClickListener {
            runUpdateCheck()
        }

        binding.btnDownloadInstall.setOnClickListener {
            val cached = downloadedApkFile
            if (cached != null && cached.exists()) {
                launchApkInstaller(cached)
                return@setOnClickListener
            }
            val release = availableRelease ?: return@setOnClickListener
            startApkDownload(release)
        }
    }

    private fun runUpdateCheck() {
        binding.btnCheckUpdate.isEnabled = false
        binding.btnDownloadInstall.visibility = View.GONE
        binding.progressUpdate.visibility = View.VISIBLE
        binding.progressUpdate.isIndeterminate = true
        binding.tvUpdateStatus.text = getString(R.string.update_status_checking)

        AppUpdater.checkForUpdate { result ->
            if (_binding == null || !isAdded) return@checkForUpdate
            binding.btnCheckUpdate.isEnabled = true
            binding.progressUpdate.visibility = View.GONE
            binding.progressUpdate.isIndeterminate = false

            when (result) {
                is AppUpdater.CheckResult.UpToDate -> {
                    availableRelease = null
                    downloadedApkFile = null
                    binding.tvUpdateStatus.text =
                        getString(R.string.update_status_up_to_date, result.currentVersion)
                    binding.btnDownloadInstall.visibility = View.GONE
                }
                is AppUpdater.CheckResult.UpdateAvailable -> {
                    availableRelease = result.release
                    downloadedApkFile = null
                    val sizeText = if (result.release.apkSizeBytes > 0L) {
                        " (${Formatter.formatShortFileSize(requireContext(), result.release.apkSizeBytes)})"
                    } else {
                        ""
                    }
                    binding.tvUpdateStatus.text = getString(
                        R.string.update_status_available,
                        result.release.versionName,
                        sizeText
                    )
                    binding.btnDownloadInstall.text = getString(
                        R.string.action_download_and_install_version,
                        result.release.versionName
                    )
                    binding.btnDownloadInstall.isEnabled = true
                    binding.btnDownloadInstall.visibility = View.VISIBLE
                }
                is AppUpdater.CheckResult.Error -> {
                    binding.tvUpdateStatus.text =
                        getString(R.string.update_status_error, result.message)
                }
            }
        }
    }

    private fun startApkDownload(release: AppUpdater.ReleaseInfo) {
        activeDownload?.cancel()
        binding.btnCheckUpdate.isEnabled = false
        binding.btnDownloadInstall.isEnabled = false
        binding.progressUpdate.visibility = View.VISIBLE
        binding.progressUpdate.isIndeterminate = true
        binding.tvUpdateStatus.text = getString(R.string.update_status_downloading_start)

        activeDownload = AppUpdater.downloadApk(
            context = requireContext(),
            release = release,
            callback = object : AppUpdater.DownloadCallback {
                override fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long) {
                    if (_binding == null || !isAdded) return
                    if (percent >= 0) {
                        binding.progressUpdate.isIndeterminate = false
                        binding.progressUpdate.setProgressCompat(percent, true)
                        binding.tvUpdateStatus.text = getString(
                            R.string.update_status_downloading_percent,
                            percent
                        )
                    } else {
                        binding.progressUpdate.isIndeterminate = true
                        binding.tvUpdateStatus.text = getString(
                            R.string.update_status_downloading_bytes,
                            Formatter.formatShortFileSize(requireContext(), downloadedBytes)
                        )
                    }
                }

                override fun onSuccess(apkFile: File) {
                    if (_binding == null || !isAdded) return
                    downloadedApkFile = apkFile
                    binding.btnCheckUpdate.isEnabled = true
                    binding.progressUpdate.visibility = View.GONE
                    binding.btnDownloadInstall.isEnabled = true
                    binding.btnDownloadInstall.text = getString(R.string.action_install_downloaded)
                    binding.tvUpdateStatus.text =
                        getString(R.string.update_status_downloaded, release.versionName)
                    launchApkInstaller(apkFile)
                }

                override fun onError(message: String) {
                    if (_binding == null || !isAdded) return
                    binding.btnCheckUpdate.isEnabled = true
                    binding.progressUpdate.visibility = View.GONE
                    binding.btnDownloadInstall.isEnabled = true
                    binding.tvUpdateStatus.text =
                        getString(R.string.update_status_download_error, message)
                }
            }
        )
    }

    private fun launchApkInstaller(apkFile: File) {
        val ctx = context ?: return
        if (AppUpdater.canInstallPackages(ctx)) {
            AppUpdater.installApk(ctx, apkFile)
        } else {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.dialog_install_permission_title)
                .setMessage(R.string.dialog_install_permission_message)
                .setPositiveButton(R.string.action_open_settings) { _, _ ->
                    unknownSourcesLauncher.launch(AppUpdater.createUnknownSourcesSettingsIntent(ctx))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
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

        val currentOrLastUrl = listener?.getCurrentVideoUrl()
        if (!currentOrLastUrl.isNullOrBlank()) {
            binding.btnOpenInAdGuard.visibility = View.VISIBLE
            binding.btnOpenInAdGuard.setOnClickListener {
                listener?.onRequestOpenVideoInAdGuard(currentOrLastUrl)
                dismiss()
            }
        } else {
            binding.btnOpenInAdGuard.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        activeDownload?.cancel()
        activeDownload = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "SettingsBottomSheet"
    }
}
