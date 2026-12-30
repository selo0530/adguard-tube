package com.adguardtube.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight SharedPreferences wrapper storing AdGuard Tube user preferences.
 */
class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var interceptEnabled: Boolean
        get() = prefs.getBoolean(KEY_INTERCEPT_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_INTERCEPT_ENABLED, value).apply()

    var interceptShorts: Boolean
        get() = prefs.getBoolean(KEY_INTERCEPT_SHORTS, true)
        set(value) = prefs.edit().putBoolean(KEY_INTERCEPT_SHORTS, value).apply()

    var convertShortsToWatchUrl: Boolean
        get() = prefs.getBoolean(KEY_CONVERT_SHORTS, true)
        set(value) = prefs.edit().putBoolean(KEY_CONVERT_SHORTS, value).apply()

    var selectedAdGuardPackage: String
        get() = prefs.getString(KEY_SELECTED_PACKAGE, PACKAGE_AUTO) ?: PACKAGE_AUTO
        set(value) = prefs.edit().putString(KEY_SELECTED_PACKAGE, value).apply()

    var lastVideoUrl: String?
        get() = prefs.getString(KEY_LAST_VIDEO_URL, null)
        set(value) = prefs.edit().putString(KEY_LAST_VIDEO_URL, value).apply()

    companion object {
        private const val PREFS_NAME = "adguard_tube_prefs"
        private const val KEY_INTERCEPT_ENABLED = "intercept_enabled"
        private const val KEY_INTERCEPT_SHORTS = "intercept_shorts"
        private const val KEY_CONVERT_SHORTS = "convert_shorts_to_watch"
        private const val KEY_SELECTED_PACKAGE = "selected_adguard_package"
        private const val KEY_LAST_VIDEO_URL = "last_video_url"
        const val PACKAGE_AUTO = "auto"
    }
}
