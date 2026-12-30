package com.adguardtube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlParserTest {

    @Test
    fun parsesStandardMobileAndDesktopWatchUrls() {
        val mobile = YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=42s")
        assertNotNull(mobile)
        assertEquals("dQw4w9WgXcQ", mobile!!.videoId)
        assertFalse(mobile.isShorts)
        assertFalse(mobile.isLive)
        assertEquals("42s", mobile.startSeconds)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s", mobile.toCanonicalUrl())

        val desktop = YouTubeUrlParser.parseVideoUrl("https://www.youtube.com/watch?list=PL12345&v=abc_123-XYZ")
        assertNotNull(desktop)
        assertEquals("abc_123-XYZ", desktop!!.videoId)
        assertEquals("PL12345", desktop.playlistId)
        assertEquals(
            "https://www.youtube.com/watch?v=abc_123-XYZ&list=PL12345",
            desktop.toCanonicalUrl()
        )
    }

    @Test
    fun parsesRelativeWatchPathFromMobileWeb() {
        val parsed = YouTubeUrlParser.parseVideoUrl("/watch?v=9bZkp7q19f0&pp=ygUIZ2FuZ25hbQ%3D%3D")
        assertNotNull(parsed)
        assertEquals("9bZkp7q19f0", parsed!!.videoId)
        assertEquals("https://www.youtube.com/watch?v=9bZkp7q19f0", parsed.toCanonicalUrl())
    }

    @Test
    fun parsesShortsAndConvertsToWatchUrlWhenRequested() {
        val parsed = YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/shorts/aqz-KE-bpKQ?feature=share")
        assertNotNull(parsed)
        assertTrue(parsed!!.isShorts)
        assertEquals("aqz-KE-bpKQ", parsed.videoId)
        assertEquals(
            "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            parsed.toCanonicalUrl(convertShortsToWatch = true)
        )
        assertEquals(
            "https://www.youtube.com/shorts/aqz-KE-bpKQ",
            parsed.toCanonicalUrl(convertShortsToWatch = false)
        )
    }

    @Test
    fun parsesYoutuBeAndLiveAndIntentUrls() {
        val shortLink = YouTubeUrlParser.parseVideoUrl("https://youtu.be/M7lc1UVf-VE?t=15")
        assertNotNull(shortLink)
        assertEquals("M7lc1UVf-VE", shortLink!!.videoId)
        assertEquals("15", shortLink.startSeconds)

        val live = YouTubeUrlParser.parseVideoUrl("https://www.youtube.com/live/jfKfPfyJRdk?si=xyz")
        assertNotNull(live)
        assertTrue(live!!.isLive)
        assertEquals("jfKfPfyJRdk", live.videoId)

        val intentUri = "intent://m.youtube.com/watch?v=dQw4w9WgXcQ#Intent;scheme=https;package=com.google.android.youtube;end"
        val fromIntent = YouTubeUrlParser.parseVideoUrl(intentUri)
        assertNotNull(fromIntent)
        assertEquals("dQw4w9WgXcQ", fromIntent!!.videoId)

        val vnd = YouTubeUrlParser.parseVideoUrl("vnd.youtube://dQw4w9WgXcQ")
        assertNotNull(vnd)
        assertEquals("dQw4w9WgXcQ", vnd!!.videoId)
    }

    @Test
    fun extractsVideoFromSharedTextSnippet() {
        val shared = "Check out this video! https://youtu.be/dQw4w9WgXcQ?si=abc123"
        val parsed = YouTubeUrlParser.parseFromTextOrUrl(shared)
        assertNotNull(parsed)
        assertEquals("dQw4w9WgXcQ", parsed!!.videoId)
    }

    @Test
    fun ignoresNonVideoYouTubePagesAndExternalUrls() {
        assertNull(YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/"))
        assertNull(YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/results?search_query=adguard"))
        assertNull(YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/feed/subscriptions"))
        assertNull(YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/@Google"))
        assertNull(YouTubeUrlParser.parseVideoUrl("https://m.youtube.com/watch?v=too_short"))
        assertNull(YouTubeUrlParser.parseVideoUrl("https://accounts.google.com/ServiceLogin"))
        assertNull(YouTubeUrlParser.parseVideoUrl("https://example.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun allowsYouTubeAndGoogleAuthInsideWebView() {
        assertTrue(YouTubeUrlParser.isAllowedInAppUrl("https://m.youtube.com/feed/subscriptions"))
        assertTrue(YouTubeUrlParser.isAllowedInAppUrl("https://accounts.google.com/v3/signin/identifier"))
        assertTrue(YouTubeUrlParser.isAllowedInAppUrl("https://consent.youtube.com/m"))
        assertFalse(YouTubeUrlParser.isAllowedInAppUrl("https://adguard.com/en/welcome.html"))
        assertFalse(YouTubeUrlParser.isAllowedInAppUrl("javascript:alert(1)"))
    }
}
