package com.adguardtube.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeAdBlockerTest {

    @Test
    fun blocksKnownAdDomainsAndYouTubeAdEndpoints() {
        assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://googleads.g.doubleclick.net/pagead/id"))
        assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/pagead/adview?ai=123"))
        assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://www.youtube.com/api/stats/ads?ns=yt"))
        assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/get_midroll_info?v=abc"))
        assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/videoplayback?ctier=L&id=123"))
    }

    @Test
    fun allowsNormalYouTubeVideosCommentsAndSignIn() {
        assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/youtubei/v1/player?key=abc"))
        assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/youtubei/v1/next?key=abc"))
        assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://rr1---sn-abc.googlevideo.com/videoplayback?expire=999"))
        assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://accounts.google.com/v3/signin/identifier"))
        assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"))
    }
}
