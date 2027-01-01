package com.adguardtube.app

import java.net.URI

/**
 * Pure Kotlin native network-layer ad/tracker URL filter for WebViewClient.shouldInterceptRequest.
 * Complements system-level AdGuard HTTPS filtering and in-page JS/CSS YouTube ad removal.
 */
object YouTubeAdBlocker {

    private val BLOCKED_HOST_SUFFIXES = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "adservice.google.co.kr",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "google-analytics.com",
        "googletagmanager.com",
        "ad.doubleclick.net",
        "static.doubleclick.net",
        "pubads.g.doubleclick.net",
        "securepubads.g.doubleclick.net"
    )

    private val BLOCKED_YOUTUBE_PATH_PREFIXES = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/api/stats/atr",
        "/ptracking",
        "/get_midroll_info",
        "/youtubei/v1/log_event",
        "/error_204"
    )

    /**
     * Returns true when the given network request URL is a known ad or ad-tracking endpoint
     * that can be safely short-circuited without breaking YouTube playback or comments.
     */
    fun shouldBlockRequest(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path?.lowercase().orEmpty()

        if (BLOCKED_HOST_SUFFIXES.any { suffix -> host == suffix || host.endsWith(".$suffix") }) {
            return true
        }

        if (host == "youtube.com" || host.endsWith(".youtube.com")) {
            if (BLOCKED_YOUTUBE_PATH_PREFIXES.any { prefix -> path.startsWith(prefix) }) {
                return true
            }
            // Block ad-serving videoplayback requests carrying explicit ad parameters
            val query = uri.rawQuery?.lowercase().orEmpty()
            if (path.startsWith("/videoplayback") &&
                (query.contains("ctier=l") || query.contains("adformat=") || query.contains("oad="))
            ) {
                return true
            }
        }

        return false
    }
}
