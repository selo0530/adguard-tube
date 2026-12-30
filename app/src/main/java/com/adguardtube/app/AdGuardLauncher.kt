package com.adguardtube.app

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build

/**
 * Discovers installed AdGuard apps that expose an ACTION_SEND (text/plain) YouTube Player /
 * Video Browser activity, and launches videos directly into AdGuard Player without showing a chooser.
 */
object AdGuardLauncher {

    const val ADGUARD_DOWNLOAD_URL = "https://adguard.com/adguard-android/overview.html"

    /**
     * Ordered preference of known AdGuard Android packages.
     */
    private val KNOWN_ADGUARD_PACKAGES = listOf(
        "com.adguard.android",                // AdGuard for Android (Release / Beta / Nightly)
        "com.adguard.android.beta",           // Legacy/separate beta package if installed
        "com.adguard.android.nightly",        // Legacy/separate nightly package if installed
        "com.adguard.android.contentblocker"  // AdGuard Mini for Android (Video Browser)
    )

    data class AdGuardTarget(
        val packageName: String,
        val activityName: String,
        val displayLabel: String
    ) {
        fun toComponentName(): ComponentName = ComponentName(packageName, activityName)
    }

    sealed class LaunchResult {
        data class Launched(val target: AdGuardTarget) : LaunchResult()
        data object AdGuardNotInstalled : LaunchResult()
        data class Error(val throwable: Throwable) : LaunchResult()
    }

    /**
     * Finds all installed AdGuard ACTION_SEND (text/plain) receiver activities.
     */
    fun findAdGuardTargets(context: Context): List<AdGuardTarget> {
        val pm = context.packageManager
        val probeIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
        }

        val resolved: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                probeIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }

        return resolved
            .filter { info ->
                val pkg = info.activityInfo?.packageName?.lowercase().orEmpty()
                pkg.startsWith("com.adguard.android") || pkg.contains("adguard")
            }
            .sortedWith(
                compareBy<ResolveInfo>(
                    { packagePriority(it.activityInfo.packageName) },
                    { activityPlayerScore(it, pm) }
                )
            )
            .map { info ->
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrDefault(info.activityInfo.packageName)
                AdGuardTarget(
                    packageName = info.activityInfo.packageName,
                    activityName = info.activityInfo.name,
                    displayLabel = label
                )
            }
    }

    /**
     * Returns the preferred AdGuard Player target, honoring any user-selected package preference.
     */
    fun resolvePreferredTarget(context: Context, preferredPackage: String = AppPreferences.PACKAGE_AUTO): AdGuardTarget? {
        val targets = findAdGuardTargets(context)
        if (targets.isEmpty()) return null
        if (preferredPackage != AppPreferences.PACKAGE_AUTO) {
            targets.firstOrNull { it.packageName == preferredPackage }?.let { return it }
        }
        return targets.first()
    }

    /**
     * Launches a YouTube video directly in AdGuard Player using an explicit ACTION_SEND Intent.
     */
    fun launchInAdGuardPlayer(
        context: Context,
        videoUrl: String,
        videoTitle: String? = null,
        preferredPackage: String = AppPreferences.PACKAGE_AUTO
    ): LaunchResult {
        val target = resolvePreferredTarget(context, preferredPackage)
            ?: return LaunchResult.AdGuardNotInstalled

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            component = target.toComponentName()
            putExtra(Intent.EXTRA_TEXT, videoUrl)
            if (!videoTitle.isNullOrBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, videoTitle)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(sendIntent)
            LaunchResult.Launched(target)
        } catch (e: ActivityNotFoundException) {
            LaunchResult.AdGuardNotInstalled
        } catch (e: SecurityException) {
            // If explicit component fails due to permission changes, fall back to package-scoped ACTION_SEND
            try {
                val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(target.packageName)
                    putExtra(Intent.EXTRA_TEXT, videoUrl)
                    if (!videoTitle.isNullOrBlank()) {
                        putExtra(Intent.EXTRA_SUBJECT, videoTitle)
                    }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
                LaunchResult.Launched(target)
            } catch (fallbackError: Throwable) {
                LaunchResult.Error(fallbackError)
            }
        } catch (e: Throwable) {
            LaunchResult.Error(e)
        }
    }

    /**
     * Opens the Android system share sheet with the YouTube URL as a manual fallback.
     */
    fun openSystemShareChooser(context: Context, videoUrl: String, chooserTitle: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, videoUrl)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /**
     * Opens the AdGuard for Android download page in the system browser.
     */
    fun openAdGuardDownloadPage(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(ADGUARD_DOWNLOAD_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun packagePriority(packageName: String): Int {
        val idx = KNOWN_ADGUARD_PACKAGES.indexOf(packageName)
        return if (idx >= 0) idx else KNOWN_ADGUARD_PACKAGES.size
    }

    /**
     * Lower score = higher priority. Prefers activities explicitly named for YouTube/Video/Player.
     */
    private fun activityPlayerScore(info: ResolveInfo, pm: PackageManager): Int {
        val name = info.activityInfo.name.lowercase()
        val label = runCatching { info.loadLabel(pm).toString().lowercase() }.getOrDefault("")
        val combined = "$name $label"
        return when {
            combined.contains("player") || combined.contains("youtube") -> 0
            combined.contains("video") || combined.contains("watch") -> 1
            combined.contains("tv") -> 2
            else -> 3
        }
    }
}
