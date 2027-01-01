package com.adguardtube.app

/**
 * JavaScript & CSS snippets injected into m.youtube.com to support all 3 playback modes:
 * - IN_APP_ADBLOCK: Strips ad payloads (adPlacements/playerAds/adSlots), hides ad DOM elements,
 *   auto-skips fallback video ads, and lets the native YouTube watch page + comments work naturally.
 * - ADGUARD_WITH_COMMENTS: Opens external AdGuard Player while letting the watch page load muted/paused
 *   underneath so comments are immediately visible when AdGuard Player is shrunk to PiP.
 * - ADGUARD_FEED_ONLY: Intercepts taps before SPA navigation so feed scroll position is preserved.
 */
object YouTubeWebScripts {

    fun buildBootstrapScript(mode: PlaybackMode, interceptShorts: Boolean): String {
        val modeKey = mode.key
        return """
            (function() {
                window.__AGTUBE_CONFIG = {
                    mode: '$modeKey',
                    interceptShorts: $interceptShorts
                };

                function pruneAdsInPlace(obj, depth) {
                    if (!obj || typeof obj !== 'object' || depth > 12) return obj;
                    if (Array.isArray(obj)) {
                        for (var i = obj.length - 1; i >= 0; i--) {
                            var item = obj[i];
                            if (item && typeof item === 'object' && (
                                item.adSlotRenderer ||
                                item.promotedSparklesWebRenderer ||
                                item.promotedVideoRenderer ||
                                item.inFeedAdLayoutRenderer ||
                                item.displayAdRenderer
                            )) {
                                obj.splice(i, 1);
                            } else {
                                pruneAdsInPlace(item, depth + 1);
                            }
                        }
                        return obj;
                    }
                    if ('adPlacements' in obj) obj.adPlacements = [];
                    if ('playerAds' in obj) obj.playerAds = [];
                    if ('adSlots' in obj) obj.adSlots = [];
                    if ('adBreakHeartbeatParams' in obj) delete obj.adBreakHeartbeatParams;

                    var keys = Object.keys(obj);
                    for (var k = 0; k < keys.length; k++) {
                        var key = keys[k];
                        if (key === 'adSlotRenderer' || key === 'promotedSparklesWebRenderer' || key === 'promotedVideoRenderer') {
                            delete obj[key];
                        } else {
                            var val = obj[key];
                            if (val && typeof val === 'object') {
                                pruneAdsInPlace(val, depth + 1);
                            }
                        }
                    }
                    return obj;
                }

                function applyBrandingAndCleanUi() {
                    if (!document.getElementById('agtube-style')) {
                        var style = document.createElement('style');
                        style.id = 'agtube-style';
                        style.textContent = [
                            /* Hide YouTube mobile web "Open App" nag banners & ad containers */
                            'ytm-app-banner, ytm-mealbar-promo-renderer, .open-app-button,',
                            'ytm-promoted-sparkles-web-renderer, ytm-ad-slot-renderer,',
                            'ytm-promoted-video-renderer, ytm-companion-slot,',
                            'ytm-statement-banner-renderer, .smart-app-banner,',
                            '.ad-container, .ytp-ad-overlay-container, .ytp-ad-module,',
                            '.video-ads, ytm-in-feed-ad-layout-renderer {',
                            '    display: none !important;',
                            '}',
                            /* Prevent double bottom inset gap under YouTube bottom navigation bar */
                            'ytm-pivot-bar-renderer, .pivot-bar {',
                            '    bottom: 0 !important;',
                            '    padding-bottom: 0 !important;',
                            '    height: 48px !important;',
                            '}',
                            /* Smooth native-like feel */
                            'body { -webkit-tap-highlight-color: rgba(104, 188, 113, 0.16); }'
                        ].join('\n');
                        (document.head || document.documentElement).appendChild(style);
                    }

                    /* Recolor YouTube header logo red play badge to AdGuard green (#68BC71) */
                    try {
                        var logoPaths = document.querySelectorAll(
                            'ytm-home-logo svg path, #home-icon svg path, a.mobile-topbar-header-endpoint svg path, header svg path'
                        );
                        for (var i = 0; i < logoPaths.length; i++) {
                            var p = logoPaths[i];
                            var fill = (p.getAttribute('fill') || '').trim().toLowerCase();
                            if (fill === '#ff0000' || fill === '#f00' || fill === '#ff0033' || fill === '#e62117' || fill === 'red' || fill === 'rgb(255, 0, 0)') {
                                p.setAttribute('fill', '#68BC71');
                            }
                        }
                    } catch (e) {}
                }

                function isTargetVideoUrl(rawHref) {
                    if (!rawHref) return false;
                    var cfg = window.__AGTUBE_CONFIG || { mode: 'in_app_adblock', interceptShorts: true };
                    if (cfg.mode === 'in_app_adblock') return false;
                    try {
                        var u = new URL(rawHref, window.location.origin);
                        var host = u.hostname.toLowerCase();
                        if (host.indexOf('youtube.com') === -1 && host.indexOf('youtu.be') === -1) {
                            return false;
                        }
                        var path = u.pathname || '';
                        if (path === '/watch' && u.searchParams.get('v')) return true;
                        if (path.indexOf('/live/') === 0 && path.length > 6) return true;
                        if (path.indexOf('/shorts/') === 0 && path.length > 8) {
                            return !!cfg.interceptShorts;
                        }
                        if (host.indexOf('youtu.be') !== -1 && path.length > 1) return true;
                    } catch (e) {}
                    return false;
                }

                function pauseAllMedia() {
                    try {
                        var videos = document.querySelectorAll('video');
                        for (var i = 0; i < videos.length; i++) {
                            videos[i].pause();
                            videos[i].muted = true;
                        }
                    } catch (e) {}
                }

                function extractTitleFromElement(el) {
                    if (!el) return '';
                    try {
                        var card = el.closest(
                            'ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer, ytm-reel-item-renderer, ytm-shorts-lockup-view-model, ytm-playlist-video-renderer'
                        );
                        if (card) {
                            var heading = card.querySelector('h3, h4, .media-item-headline, .shortsLockupViewModelHostMetadataTitle');
                            if (heading && heading.textContent) {
                                return heading.textContent.trim();
                            }
                        }
                        return (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || '').trim().slice(0, 120);
                    } catch (e) {
                        return '';
                    }
                }

                function handoffToNative(url, title) {
                    pauseAllMedia();
                    if (window.AdGuardTubeBridge && typeof window.AdGuardTubeBridge.openVideo === 'function') {
                        window.AdGuardTubeBridge.openVideo(url, title || '');
                        return true;
                    }
                    return false;
                }

                function handleVideoAdFallback() {
                    var cfg = window.__AGTUBE_CONFIG;
                    if (!cfg) return;

                    /* In ADGUARD_WITH_COMMENTS mode, always keep background WebView video silent & paused */
                    if (cfg.mode === 'adguard_with_comments') {
                        pauseAllMedia();
                        return;
                    }

                    /* In IN_APP_ADBLOCK mode, immediately skip any video ad that bypassed payload pruning */
                    if (cfg.mode !== 'in_app_adblock') return;
                    try {
                        var player = document.querySelector('#movie_player, .html5-video-player');
                        var video = document.querySelector('video.html5-main-video, video');
                        var adShowing = player && (
                            player.classList.contains('ad-showing') ||
                            player.classList.contains('ad-interrupting')
                        );

                        if (adShowing) {
                            if (video) {
                                if (!window.__AGTUBE_AD_MUTED) {
                                    window.__AGTUBE_PREV_MUTED = video.muted;
                                    window.__AGTUBE_AD_MUTED = true;
                                }
                                video.muted = true;
                                if (isFinite(video.duration) && video.duration > 0) {
                                    video.currentTime = video.duration;
                                }
                            }
                            var skipBtns = document.querySelectorAll(
                                '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[id^="skip-button"]'
                            );
                            for (var i = 0; i < skipBtns.length; i++) {
                                skipBtns[i].click();
                            }
                        } else if (window.__AGTUBE_AD_MUTED && video) {
                            video.muted = !!window.__AGTUBE_PREV_MUTED;
                            window.__AGTUBE_AD_MUTED = false;
                        }
                    } catch (e) {}
                }

                if (!window.__AGTUBE_INSTALLED) {
                    window.__AGTUBE_INSTALLED = true;

                    /* Strip ads from initial server-rendered payload if present */
                    try {
                        if (window.ytInitialPlayerResponse) {
                            pruneAdsInPlace(window.ytInitialPlayerResponse, 0);
                        }
                        if (window.ytInitialData) {
                            pruneAdsInPlace(window.ytInitialData, 0);
                        }
                    } catch (e) {}

                    /* Override JSON.parse & Response.prototype.json to prune YouTube ad metadata */
                    try {
                        var origJsonParse = JSON.parse;
                        JSON.parse = function(text, reviver) {
                            var parsed = origJsonParse.apply(this, arguments);
                            if (parsed && typeof parsed === 'object' && (
                                'adPlacements' in parsed ||
                                'playerAds' in parsed ||
                                'adSlots' in parsed ||
                                'contents' in parsed
                            )) {
                                pruneAdsInPlace(parsed, 0);
                            }
                            return parsed;
                        };
                    } catch (e) {}

                    try {
                        var origRespJson = Response.prototype.json;
                        Response.prototype.json = function() {
                            return origRespJson.apply(this, arguments).then(function(data) {
                                if (data && typeof data === 'object' && (
                                    'adPlacements' in data ||
                                    'playerAds' in data ||
                                    'adSlots' in data ||
                                    'contents' in data
                                )) {
                                    pruneAdsInPlace(data, 0);
                                }
                                return data;
                            });
                        };
                    } catch (e) {}

                    /* Prevent inline WebView audio when user chose ADGUARD_WITH_COMMENTS mode */
                    try {
                        var origPlay = HTMLMediaElement.prototype.play;
                        HTMLMediaElement.prototype.play = function() {
                            var cfg = window.__AGTUBE_CONFIG;
                            if (cfg && cfg.mode === 'adguard_with_comments') {
                                this.pause();
                                this.muted = true;
                                return Promise.resolve();
                            }
                            return origPlay.apply(this, arguments);
                        };
                    } catch (e) {}

                    /* Layer 1: Capture-phase click interception for external AdGuard modes */
                    document.addEventListener('click', function(event) {
                        var cfg = window.__AGTUBE_CONFIG;
                        if (!cfg || cfg.mode === 'in_app_adblock') return;
                        var target = event.target;
                        if (!target || !target.closest) return;

                        if (target.closest('button[aria-label], ytm-menu-renderer, .media-item-menu, a[href^="/@"], a[href^="/channel/"], a[href^="/c/"]')) {
                            var anchorCheck = target.closest('a[href]');
                            if (!anchorCheck || !isTargetVideoUrl(anchorCheck.href)) {
                                return;
                            }
                        }

                        var anchor = target.closest('a[href]');
                        if (anchor && isTargetVideoUrl(anchor.href)) {
                            if (cfg.mode === 'adguard_feed_only') {
                                /* Preserve feed scroll position without opening watch page */
                                event.preventDefault();
                                event.stopPropagation();
                                if (event.stopImmediatePropagation) {
                                    event.stopImmediatePropagation();
                                }
                            }
                            /* In adguard_with_comments mode, let YouTube navigate to the watch/comments
                               page silently while launching AdGuard Player on top! */
                            handoffToNative(anchor.href, extractTitleFromElement(anchor));
                        }
                    }, true);

                    /* Layer 2: Hook SPA History pushState / replaceState */
                    var origPushState = history.pushState;
                    history.pushState = function(state, title, url) {
                        var cfg = window.__AGTUBE_CONFIG;
                        if (cfg && url && isTargetVideoUrl(url)) {
                            var fullUrl = new URL(url, window.location.origin).href;
                            if (cfg.mode === 'adguard_feed_only') {
                                if (handoffToNative(fullUrl, document.title || '')) {
                                    return;
                                }
                            } else if (cfg.mode === 'adguard_with_comments') {
                                handoffToNative(fullUrl, document.title || '');
                            }
                        }
                        return origPushState.apply(this, arguments);
                    };

                    var origReplaceState = history.replaceState;
                    history.replaceState = function(state, title, url) {
                        var cfg = window.__AGTUBE_CONFIG;
                        if (cfg && url && isTargetVideoUrl(url)) {
                            var fullUrl = new URL(url, window.location.origin).href;
                            if (cfg.mode === 'adguard_feed_only') {
                                if (handoffToNative(fullUrl, document.title || '')) {
                                    return;
                                }
                            } else if (cfg.mode === 'adguard_with_comments') {
                                handoffToNative(fullUrl, document.title || '');
                            }
                        }
                        return origReplaceState.apply(this, arguments);
                    };

                    /* Layer 3: DOM observer & lightweight ad/mute watchdog */
                    var observer = new MutationObserver(function() {
                        applyBrandingAndCleanUi();
                        handleVideoAdFallback();
                    });
                    observer.observe(document.documentElement, { childList: true, subtree: true });
                    window.setInterval(handleVideoAdFallback, 450);
                }

                applyBrandingAndCleanUi();
                handleVideoAdFallback();
            })();
        """.trimIndent()
    }

    fun buildUpdateConfigScript(mode: PlaybackMode, interceptShorts: Boolean): String {
        val pauseLine = if (mode == PlaybackMode.ADGUARD_WITH_COMMENTS) {
            "try { document.querySelectorAll('video').forEach(function(v){ v.pause(); v.muted = true; }); } catch(e) {}"
        } else {
            ""
        }
        return """
            window.__AGTUBE_CONFIG = {
                mode: '${mode.key}',
                interceptShorts: $interceptShorts
            };
            $pauseLine
        """.trimIndent()
    }

    const val PAUSE_ALL_MEDIA_SCRIPT: String = """
        (function() {
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
                try { videos[i].pause(); videos[i].muted = true; } catch (e) {}
            }
        })();
    """
}
