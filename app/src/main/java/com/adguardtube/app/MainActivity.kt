package com.adguardtube.app

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.adguardtube.app.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity(), SettingsBottomSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences

    private var lastLaunchedVideoId: String? = null
    private var lastLaunchedAtMs: Long = 0L
    private var bypassOnceVideoId: String? = null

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
            val newState = !prefs.interceptEnabled
            prefs.interceptEnabled = newState
            syncConfigToWebView()
            updateSettingsFabAppearance()
            val msgRes = if (newState) R.string.toast_intercept_enabled else R.string.toast_intercept_disabled
            Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun updateSettingsFabAppearance() {
        val tintColor = if (prefs.interceptEnabled) {
            ContextCompat.getColor(this, R.color.adguard_green)
        } else {
            ContextCompat.getColor(this, R.color.fab_disabled_bg)
        }
        binding.fabSettings.backgroundTintList = ColorStateList.valueOf(tintColor)
        binding.fabSettings.alpha = if (prefs.interceptEnabled) 0.92f else 0.72f
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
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
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false

                // Handle Android intent:// or vnd.youtube:// links gracefully
                if (url.startsWith("intent://", ignoreCase = true) ||
                    url.startsWith("vnd.youtube://", ignoreCase = true)
                ) {
                    val parsed = YouTubeUrlParser.parseVideoUrl(url)
                    if (parsed != null) {
                        if (shouldIntercept(parsed)) {
                            openParsedVideoInAdGuard(parsed, null)
                            return true
                        }
                        view?.loadUrl(parsed.toCanonicalUrl(convertShortsToWatch = false))
                        return true
                    }
                    return true
                }

                // Intercept YouTube video links before WebView loads the watch page
                val parsedVideo = YouTubeUrlParser.parseVideoUrl(url)
                if (parsedVideo != null && shouldIntercept(parsedVideo)) {
                    openParsedVideoInAdGuard(parsedVideo, null)
                    return true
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
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                binding.swipeRefresh.isRefreshing = false
                injectBootstrapScript()
                checkAndInterceptCurrentUrl(url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                injectBootstrapScript()
                checkAndInterceptCurrentUrl(url)
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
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
        if (binding.webView.url.isNullOrBlank()) {
            binding.webView.loadUrl(YOUTUBE_HOME_URL)
        }
        openParsedVideoInAdGuard(parsed, incomingIntent.getStringExtra(Intent.EXTRA_SUBJECT))
        return true
    }

    private fun checkAndInterceptCurrentUrl(url: String?) {
        val parsed = YouTubeUrlParser.parseVideoUrl(url) ?: return
        if (!shouldIntercept(parsed)) return

        binding.webView.evaluateJavascript(YouTubeWebScripts.PAUSE_ALL_MEDIA_SCRIPT, null)
        openParsedVideoInAdGuard(parsed, binding.webView.title)
        if (binding.webView.canGoBack()) {
            binding.webView.goBack()
        } else {
            binding.webView.loadUrl(YOUTUBE_HOME_URL)
        }
    }

    private fun shouldIntercept(video: YouTubeUrlParser.ParsedVideo): Boolean {
        if (bypassOnceVideoId == video.videoId) {
            bypassOnceVideoId = null
            return false
        }
        if (!prefs.interceptEnabled) return false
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
        syncConfigToWebView()
        updateSettingsFabAppearance()
    }

    override fun onRequestGoHome() {
        binding.webView.loadUrl(YOUTUBE_HOME_URL)
    }

    override fun onRequestReload() {
        binding.webView.reload()
    }

    override fun onRequestOpenLastVideo(videoUrl: String) {
        val parsed = YouTubeUrlParser.parseVideoUrl(videoUrl) ?: return
        lastLaunchedVideoId = null
        openParsedVideoInAdGuard(parsed, null)
    }

    private fun injectBootstrapScript() {
        val script = YouTubeWebScripts.buildBootstrapScript(
            interceptEnabled = prefs.interceptEnabled,
            interceptShorts = prefs.interceptShorts
        )
        binding.webView.evaluateJavascript(script, null)
    }

    private fun syncConfigToWebView() {
        val script = YouTubeWebScripts.buildUpdateConfigScript(
            interceptEnabled = prefs.interceptEnabled,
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
                if (shouldIntercept(parsed)) {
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
