package com.adguardtube.app

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.adguardtube.app.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity(), SettingsBottomSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences

    private var lastLaunchedVideoId: String? = null
    private var lastLaunchedAtMs: Long = 0L
    private var bypassOnceVideoId: String? = null

    private var fullscreenCustomView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = AppPreferences(this)

        setupWindowInsets()
        setupSwipeRefresh()
        setupSettingsFab()
        setupWebView()
        setupBackNavigation()

        val handledIncoming = handleIncomingIntent(intent)
        if (!handledIncoming) {
            if (savedInstanceState != null) {
                binding.webView.restoreState(savedInstanceState)
            } else {
                binding.webView.loadUrl(YOUTUBE_HOME_URL)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        binding.webView.onResume()
        updateSettingsFabAppearance()
    }

    override fun onPause() {
        binding.webView.evaluateJavascript(YouTubeWebScripts.PAUSE_ALL_MEDIA_SCRIPT, null)
        binding.webView.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.webView.saveState(outState)
    }

    override fun onDestroy() {
        exitFullscreenIfActive()
        binding.webView.apply {
            stopLoading()
            removeJavascriptInterface(JS_BRIDGE_NAME)
            destroy()
        }
        super.onDestroy()
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun setupSwipeRefresh() {
        val adGuardGreen = ContextCompat.getColor(this, R.color.adguard_green)
        binding.swipeRefresh.setColorSchemeColors(adGuardGreen)
        binding.swipeRefresh.setOnRefreshListener {
            binding.webView.reload()
        }
        binding.swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            binding.webView.scrollY > 0
        }
    }

    private fun setupSettingsFab() {
        updateSettingsFabAppearance()
        binding.fabSettings.setOnClickListener {
            showSettingsBottomSheet()
        }
        binding.fabSettings.setOnLongClickListener {
            val nextMode = when (prefs.playbackMode) {
                PlaybackMode.IN_APP_ADBLOCK -> PlaybackMode.ADGUARD_WITH_COMMENTS
                PlaybackMode.ADGUARD_WITH_COMMENTS -> PlaybackMode.ADGUARD_FEED_ONLY
                PlaybackMode.ADGUARD_FEED_ONLY -> PlaybackMode.IN_APP_ADBLOCK
            }
            prefs.playbackMode = nextMode
            onSettingsConfigChanged()
            val msgRes = when (nextMode) {
                PlaybackMode.IN_APP_ADBLOCK -> R.string.toast_mode_in_app
                PlaybackMode.ADGUARD_WITH_COMMENTS -> R.string.toast_mode_adguard_comments
                PlaybackMode.ADGUARD_FEED_ONLY -> R.string.toast_mode_adguard_feed
            }
            Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun updateSettingsFabAppearance() {
        val tintColor = ContextCompat.getColor(this, R.color.adguard_green)
        binding.fabSettings.backgroundTintList = ColorStateList.valueOf(tintColor)
        binding.fabSettings.alpha = 0.90f
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = prefs.isExternalAdGuardMode
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Strip "; wv" token so Google Sign-In works cleanly inside m.youtube.com
            userAgentString = buildCleanMobileUserAgent(userAgentString)
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(binding.webView.settings, true)
        }

        binding.webView.addJavascriptInterface(AdGuardTubeBridge(), JS_BRIDGE_NAME)

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.progressBar.progress = newProgress
                if (newProgress >= 100) {
                    binding.progressBar.visibility = View.GONE
                    binding.swipeRefresh.isRefreshing = false
                } else {
                    binding.progressBar.visibility = View.VISIBLE
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (fullscreenCustomView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenCustomView = view
                fullscreenCallback = callback
                binding.fullscreenContainer.apply {
                    removeAllViews()
                    addView(
                        view,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    visibility = View.VISIBLE
                }
                binding.rootContainer.visibility = View.GONE
                setImmersiveSystemBars(true)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            }

            override fun onHideCustomView() {
                exitFullscreenIfActive()
            }
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString()
                if (YouTubeAdBlocker.shouldBlockRequest(url)) {
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false

                // Handle Android intent:// or vnd.youtube:// links gracefully
                if (url.startsWith("intent://", ignoreCase = true) ||
                    url.startsWith("vnd.youtube://", ignoreCase = true)
                ) {
                    val parsed = YouTubeUrlParser.parseVideoUrl(url)
                    if (parsed != null) {
                        if (shouldLaunchExternalAdGuard(parsed)) {
                            openParsedVideoInAdGuard(parsed, null)
                            if (prefs.playbackMode == PlaybackMode.ADGUARD_WITH_COMMENTS) {
                                view?.loadUrl(parsed.toCanonicalUrl(convertShortsToWatch = false))
                            }
                            return true
                        }
                        view?.loadUrl(parsed.toCanonicalUrl(convertShortsToWatch = false))
                        return true
                    }
                    return true
                }

                // Handle YouTube video links according to selected PlaybackMode
                val parsedVideo = YouTubeUrlParser.parseVideoUrl(url)
                if (parsedVideo != null) {
                    prefs.lastVideoUrl = parsedVideo.toCanonicalUrl(
                        convertShortsToWatch = prefs.convertShortsToWatchUrl
                    )
                    if (shouldLaunchExternalAdGuard(parsedVideo)) {
                        openParsedVideoInAdGuard(parsedVideo, null)
                        return prefs.playbackMode == PlaybackMode.ADGUARD_FEED_ONLY
                    }
                }

                // Keep YouTube and Google auth/consent URLs inside WebView
                if (YouTubeUrlParser.isAllowedInAppUrl(url)) {
                    return false
                }

                // Open external third-party links (video descriptions, sponsors, etc.) in system browser
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                binding.progressBar.visibility = View.VISIBLE
                injectBootstrapScript()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                binding.swipeRefresh.isRefreshing = false
                injectBootstrapScript()
                handleVisitedVideoUrl(url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                injectBootstrapScript()
                handleVisitedVideoUrl(url)
            }
        }
    }

    private fun exitFullscreenIfActive() {
        val customView = fullscreenCustomView ?: return
        binding.fullscreenContainer.removeView(customView)
        binding.fullscreenContainer.visibility = View.GONE
        binding.rootContainer.visibility = View.VISIBLE
        fullscreenCustomView = null
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        setImmersiveSystemBars(false)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private fun setImmersiveSystemBars(immersive: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (immersive) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreenCustomView != null) {
                    exitFullscreenIfActive()
                } else if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun handleIncomingIntent(incomingIntent: Intent?): Boolean {
        if (incomingIntent == null) return false
        val rawText = when (incomingIntent.action) {
            Intent.ACTION_SEND -> incomingIntent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> incomingIntent.dataString
            else -> null
        } ?: return false

        val parsed = YouTubeUrlParser.parseFromTextOrUrl(rawText) ?: return false
        if (prefs.playbackMode == PlaybackMode.IN_APP_ADBLOCK) {
            binding.webView.loadUrl(parsed.toCanonicalUrl(convertShortsToWatch = false))
            return true
        }
        if (prefs.playbackMode == PlaybackMode.ADGUARD_WITH_COMMENTS) {
            binding.webView.loadUrl(parsed.toCanonicalUrl(convertShortsToWatch = false))
        } else if (binding.webView.url.isNullOrBlank()) {
            binding.webView.loadUrl(YOUTUBE_HOME_URL)
        }
        openParsedVideoInAdGuard(parsed, incomingIntent.getStringExtra(Intent.EXTRA_SUBJECT))
        return true
    }

    private fun handleVisitedVideoUrl(url: String?) {
        val parsed = YouTubeUrlParser.parseVideoUrl(url) ?: return
        prefs.lastVideoUrl = parsed.toCanonicalUrl(convertShortsToWatch = prefs.convertShortsToWatchUrl)

        if (!shouldLaunchExternalAdGuard(parsed)) return

        binding.webView.evaluateJavascript(YouTubeWebScripts.PAUSE_ALL_MEDIA_SCRIPT, null)
        openParsedVideoInAdGuard(parsed, binding.webView.title)

        // Only navigate back in ADGUARD_FEED_ONLY; in ADGUARD_WITH_COMMENTS keep watch/comments open!
        if (prefs.playbackMode == PlaybackMode.ADGUARD_FEED_ONLY) {
            if (binding.webView.canGoBack()) {
                binding.webView.goBack()
            } else {
                binding.webView.loadUrl(YOUTUBE_HOME_URL)
            }
        }
    }

    private fun shouldLaunchExternalAdGuard(video: YouTubeUrlParser.ParsedVideo): Boolean {
        if (bypassOnceVideoId == video.videoId) {
            bypassOnceVideoId = null
            return false
        }
        if (!prefs.isExternalAdGuardMode) return false
        if (video.isShorts && !prefs.interceptShorts) return false
        return true
    }

    private fun openParsedVideoInAdGuard(video: YouTubeUrlParser.ParsedVideo, title: String?) {
        val now = SystemClock.elapsedRealtime()
        if (video.videoId == lastLaunchedVideoId && (now - lastLaunchedAtMs) < LAUNCH_DEBOUNCE_MS) {
            return
        }
        lastLaunchedVideoId = video.videoId
        lastLaunchedAtMs = now

        val targetUrl = video.toCanonicalUrl(convertShortsToWatch = prefs.convertShortsToWatchUrl)
        prefs.lastVideoUrl = targetUrl

        when (val result = AdGuardLauncher.launchInAdGuardPlayer(
            context = this,
            videoUrl = targetUrl,
            videoTitle = title,
            preferredPackage = prefs.selectedAdGuardPackage
        )) {
            is AdGuardLauncher.LaunchResult.Launched -> {
                // Smoothly handed off directly to AdGuard Player
            }
            is AdGuardLauncher.LaunchResult.AdGuardNotInstalled -> {
                showAdGuardMissingDialog(video, targetUrl)
            }
            is AdGuardLauncher.LaunchResult.Error -> {
                Toast.makeText(
                    this,
                    getString(R.string.toast_launch_error, result.throwable.localizedMessage ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
                AdGuardLauncher.openSystemShareChooser(
                    this,
                    targetUrl,
                    getString(R.string.share_chooser_title)
                )
            }
        }
    }

    private fun showAdGuardMissingDialog(video: YouTubeUrlParser.ParsedVideo, targetUrl: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_adguard_missing_title)
            .setMessage(R.string.dialog_adguard_missing_message)
            .setPositiveButton(R.string.action_install_adguard) { _, _ ->
                AdGuardLauncher.openAdGuardDownloadPage(this)
            }
            .setNeutralButton(R.string.action_open_share_sheet) { _, _ ->
                AdGuardLauncher.openSystemShareChooser(
                    this,
                    targetUrl,
                    getString(R.string.share_chooser_title)
                )
            }
            .setNegativeButton(R.string.action_watch_in_web) { _, _ ->
                bypassOnceVideoId = video.videoId
                binding.webView.loadUrl(video.originalUrl)
            }
            .show()
    }

    private fun showSettingsBottomSheet() {
        if (supportFragmentManager.findFragmentByTag(SettingsBottomSheet.TAG) == null) {
            SettingsBottomSheet().show(supportFragmentManager, SettingsBottomSheet.TAG)
        }
    }

    override fun onSettingsConfigChanged() {
        binding.webView.settings.mediaPlaybackRequiresUserGesture = prefs.isExternalAdGuardMode
        syncConfigToWebView()
        updateSettingsFabAppearance()
    }

    override fun onRequestGoHome() {
        binding.webView.loadUrl(YOUTUBE_HOME_URL)
    }

    override fun onRequestReload() {
        binding.webView.reload()
    }

    override fun getCurrentVideoUrl(): String? {
        val current = YouTubeUrlParser.parseVideoUrl(binding.webView.url)
        if (current != null) {
            return current.toCanonicalUrl(convertShortsToWatch = prefs.convertShortsToWatchUrl)
        }
        return prefs.lastVideoUrl
    }

    override fun onRequestOpenVideoInAdGuard(videoUrl: String) {
        val parsed = YouTubeUrlParser.parseVideoUrl(videoUrl) ?: return
        binding.webView.evaluateJavascript(YouTubeWebScripts.PAUSE_ALL_MEDIA_SCRIPT, null)
        lastLaunchedVideoId = null
        openParsedVideoInAdGuard(parsed, binding.webView.title)
    }

    private fun injectBootstrapScript() {
        val script = YouTubeWebScripts.buildBootstrapScript(
            mode = prefs.playbackMode,
            interceptShorts = prefs.interceptShorts
        )
        binding.webView.evaluateJavascript(script, null)
    }

    private fun syncConfigToWebView() {
        val script = YouTubeWebScripts.buildUpdateConfigScript(
            mode = prefs.playbackMode,
            interceptShorts = prefs.interceptShorts
        )
        binding.webView.evaluateJavascript(script, null)
    }

    private fun buildCleanMobileUserAgent(originalUa: String): String {
        return originalUa
            .replace("; wv)", ")")
            .replace("Version/4.0 ", "")
    }

    inner class AdGuardTubeBridge {
        @JavascriptInterface
        fun openVideo(rawUrl: String?, title: String?) {
            val parsed = YouTubeUrlParser.parseVideoUrl(rawUrl) ?: return
            runOnUiThread {
                if (shouldLaunchExternalAdGuard(parsed)) {
                    openParsedVideoInAdGuard(parsed, title)
                }
            }
        }
    }

    companion object {
        const val YOUTUBE_HOME_URL = "https://m.youtube.com/"
        private const val JS_BRIDGE_NAME = "AdGuardTubeBridge"
        private const val LAUNCH_DEBOUNCE_MS = 1200L
    }
}
