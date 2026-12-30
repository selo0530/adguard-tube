package com.adguardtube.app

import java.net.URI
import java.net.URLDecoder

/**
 * Pure Kotlin parser for identifying and canonicalizing YouTube video URLs
 * (regular videos, Shorts, live streams, youtu.be short links, and Android intent:// URIs).
 */
object YouTubeUrlParser {

    data class ParsedVideo(
        val videoId: String,
        val isShorts: Boolean,
        val isLive: Boolean,
        val startSeconds: String? = null,
        val playlistId: String? = null,
        val originalUrl: String
    ) {
        /**
         * Builds the canonical YouTube URL to hand off to AdGuard Player.
         * Converting Shorts URLs to standard /watch?v= improves compatibility across AdGuard versions.
         */
        fun toCanonicalUrl(convertShortsToWatch: Boolean = true): String {
            if (isShorts && !convertShortsToWatch) {
                return "https://www.youtube.com/shorts/$videoId"
            }
            val sb = StringBuilder("https://www.youtube.com/watch?v=").append(videoId)
            if (!playlistId.isNullOrBlank()) {
                sb.append("&list=").append(playlistId)
            }
            if (!startSeconds.isNullOrBlank()) {
                sb.append("&t=").append(startSeconds)
            }
            return sb.toString()
        }
    }

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val URL_IN_TEXT_REGEX = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)

    private val YOUTUBE_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com",
        "youtu.be",
        "www.youtu.be"
    )

    private val ALLOWED_IN_APP_HOST_SUFFIXES = listOf(
        "youtube.com",
        "youtu.be",
        "google.com",
        "google.co.kr",
        "gstatic.com",
        "googleapis.com",
        "googleusercontent.com",
        "ytimg.com",
        "ggpht.com"
    )

    /**
     * Extracts a YouTube video from a raw URL or shared plain text snippet (e.g., "Title https://youtu.be/abc").
     */
    fun parseFromTextOrUrl(rawInput: String?): ParsedVideo? {
        if (rawInput.isNullOrBlank()) return null
        val trimmed = rawInput.trim()

        // Try direct parsing first
        parseVideoUrl(trimmed)?.let { return it }

        // If it's a shared text message containing a URL, extract and parse each candidate URL
        URL_IN_TEXT_REGEX.findAll(trimmed).forEach { match ->
            val candidate = match.value.trimEnd('.', ',', ')', ']', '"', '\'')
            parseVideoUrl(candidate)?.let { return it }
        }
        return null
    }

    /**
     * Parses a URL (including relative m.youtube.com paths and intent:// links) into a [ParsedVideo],
     * or returns null if the URL is not a playable YouTube video (e.g., home feed, search, channel, auth).
     */
    fun parseVideoUrl(rawUrl: String?): ParsedVideo? {
        if (rawUrl.isNullOrBlank()) return null
        val normalized = normalizeInputUrl(rawUrl.trim()) ?: return null

        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            return null
        }

        val host = uri.host?.lowercase() ?: return null
        if (host !in YOUTUBE_HOSTS) return null

        val path = uri.path.orEmpty()
        val query = parseQueryParams(uri.rawQuery)

        // 1. Short domain: https://youtu.be/<videoId>
        if (host == "youtu.be" || host == "www.youtu.be") {
            val segments = path.split('/').filter { it.isNotBlank() }
            val candidateId = segments.firstOrNull() ?: return null
            if (!isValidVideoId(candidateId)) return null
            return ParsedVideo(
                videoId = candidateId,
                isShorts = false,
                isLive = false,
                startSeconds = query["t"] ?: query["start"],
                playlistId = query["list"],
                originalUrl = normalized
            )
        }

        // 2. Standard watch URL: /watch?v=<videoId>
        if (path == "/watch" || path == "/watch/") {
            val candidateId = query["v"] ?: return null
            if (!isValidVideoId(candidateId)) return null
            return ParsedVideo(
                videoId = candidateId,
                isShorts = false,
                isLive = false,
                startSeconds = query["t"] ?: query["start"],
                playlistId = query["list"],
                originalUrl = normalized
            )
        }

        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size >= 2) {
            val prefix = segments[0].lowercase()
            val candidateId = segments[1]
            if (isValidVideoId(candidateId)) {
                when (prefix) {
                    "shorts" -> return ParsedVideo(
                        videoId = candidateId,
                        isShorts = true,
                        isLive = false,
                        startSeconds = query["t"],
                        playlistId = query["list"],
                        originalUrl = normalized
                    )
                    "live" -> return ParsedVideo(
                        videoId = candidateId,
                        isShorts = false,
                        isLive = true,
                        startSeconds = query["t"],
                        playlistId = query["list"],
                        originalUrl = normalized
                    )
                    "embed", "v" -> return ParsedVideo(
                        videoId = candidateId,
                        isShorts = false,
                        isLive = false,
                        startSeconds = query["t"] ?: query["start"],
                        playlistId = query["list"],
                        originalUrl = normalized
                    )
                }
            }
        }

        return null
    }

    /**
     * Returns true if the URL belongs to YouTube or Google Sign-In/Consent and should stay inside the WebView.
     */
    fun isAllowedInAppUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https" && scheme != "http") return false
        val host = uri.host?.lowercase() ?: return false
        return ALLOWED_IN_APP_HOST_SUFFIXES.any { suffix ->
            host == suffix || host.endsWith(".$suffix")
        }
    }

    private fun normalizeInputUrl(input: String): String? {
        return when {
            input.startsWith("/") -> "https://m.youtube.com$input"
            input.startsWith("vnd.youtube://", ignoreCase = true) -> {
                val rest = input.substringAfter("://")
                if (rest.startsWith("watch") || rest.contains("/")) {
                    "https://www.youtube.com/$rest"
                } else {
                    "https://www.youtube.com/watch?v=${rest.substringBefore("?")}"
                }
            }
            input.startsWith("intent://", ignoreCase = true) -> extractFallbackOrHttpsFromIntent(input)
            input.startsWith("http://", ignoreCase = true) || input.startsWith("https://", ignoreCase = true) -> input
            else -> null
        }
    }

    private fun extractFallbackOrHttpsFromIntent(intentUri: String): String? {
        // Check S.browser_fallback_url=... first
        val fallbackPrefix = "S.browser_fallback_url="
        val fallbackIdx = intentUri.indexOf(fallbackPrefix)
        if (fallbackIdx != -1) {
            val encoded = intentUri.substring(fallbackIdx + fallbackPrefix.length).substringBefore(";")
            val decoded = try {
                URLDecoder.decode(encoded, "UTF-8")
            } catch (_: Exception) {
                encoded
            }
            if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                return decoded
            }
        }
        // Fallback: reconstruct https:// from intent://<host>/<path>#Intent;...
        val body = intentUri.removePrefix("intent://").substringBefore("#Intent")
        return if (body.isNotBlank()) "https://$body" else null
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = decodeSafe(rawKey)
            val value = decodeSafe(rawVal)
            if (key.isNotEmpty() && !map.containsKey(key)) {
                map[key] = value
            }
        }
        return map
    }

    private fun decodeSafe(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    fun isValidVideoId(id: String?): Boolean {
        return !id.isNullOrBlank() && VIDEO_ID_REGEX.matches(id)
    }
}
