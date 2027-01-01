package com.adguardtube.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Defines how AdGuardTube handles tapped YouTube videos.
 */
enum class PlaybackMode(val key: String) {
    /**
     * Plays videos inside AdGuardTube's YouTube watch page with AdGuard HTTPS filtering +
     * built-in JS/CSS/network ad blocking so video playback and comments work together natively.
     */
    IN_APP_ADBLOCK("in_app_adblock"),

    /**
     * Opens the video in external AdGuard Player while loading the muted/paused watch page
     * behind it so comments are ready immediately when shrinking AdGuard Player to PiP.
     */
    ADGUARD_WITH_COMMENTS("adguard_with_comments"),

    /**
     * Launches external AdGuard Player immediately while keeping the YouTube feed scroll position.
     */
    ADGUARD_FEED_ONLY("adguard_feed_only");

    companion object {
        fun fromKey(raw: String?): PlaybackMode {
            return entries.firstOrNull { it.key == raw } ?: IN_APP_ADBLOCK
        }
    }
}

/**
 * Lightweight SharedPreferences wrapper storing AdGuardTube user preferences.
 */
class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var playbackMode: PlaybackMode
        get() {
            val saved = prefs.getString(KEY_PLAYBACK_MODE, null)
            if (saved != null) return PlaybackMode.fromKey(saved)
            // Seamless default: in-app ad-blocked watch page (video + comments together)
            return PlaybackMode.IN_APP_ADBLOCK
        }
        set(value) {
            prefs.edit()
                .putString(KEY_PLAYBACK_MODE, value.key)
                .putBoolean(KEY_INTERCEPT_ENABLED, value != PlaybackMode.IN_APP_ADBLOCK)
                .apply()
        }

    /**
     * Returns true when tapping a video should launch external AdGuard Player automatically.
     */
    val isExternalAdGuardMode: Boolean
        get() = playbackMode != PlaybackMode.IN_APP_ADBLOCK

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
        private const val KEY_PLAYBACK_MODE = "playback_mode"
        private const val KEY_INTERCEPT_ENABLED = "intercept_enabled"
        private const val KEY_INTERCEPT_SHORTS = "intercept_shorts"
        private const val KEY_CONVERT_SHORTS = "convert_shorts_to_watch"
        private const val KEY_SELECTED_PACKAGE = "selected_adguard_package"
        private const val KEY_LAST_VIDEO_URL = "last_video_url"
        const val PACKAGE_AUTO = "auto"
    }
}
