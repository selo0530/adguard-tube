package com.adguardtube.app

/**
 * JavaScript & CSS snippets injected into m.youtube.com to:
 * 1. Intercept video & Shorts taps BEFORE YouTube SPA navigation loads the watch page,
 *    preserving scroll position and immediately handing off the URL to AdGuard Player.
 * 2. Hook history.pushState / replaceState / yt-navigate-start as a fallback for non-anchor JS taps.
 * 3. Recolor YouTube's header icon red (#FF0000 / #F00 / #FF0033) to AdGuard brand green (#68BC71)
 *    and hide "Open in YouTube App" promotional web banners.
 */
object YouTubeWebScripts {

    fun buildBootstrapScript(interceptEnabled: Boolean, interceptShorts: Boolean): String {
        return """
            (function() {
                window.__AGTUBE_CONFIG = {
                    interceptEnabled: $interceptEnabled,
                    interceptShorts: $interceptShorts
                };

                function applyBrandingAndCleanUi() {
                    if (!document.getElementById('agtube-style')) {
                        var style = document.createElement('style');
                        style.id = 'agtube-style';
                        style.textContent = [
                            /* Hide YouTube mobile web "Open App" nag banners & promos */
                            'ytm-app-banner, ytm-mealbar-promo-renderer, .open-app-button,',
                            'ytm-promoted-sparkles-web-renderer, ytm-ad-slot-renderer,',
                            'ytm-statement-banner-renderer, .smart-app-banner {',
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
                    var cfg = window.__AGTUBE_CONFIG || { interceptEnabled: true, interceptShorts: true };
                    if (!cfg.interceptEnabled) return false;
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

                if (!window.__AGTUBE_INSTALLED) {
                    window.__AGTUBE_INSTALLED = true;

                    /* Layer 1: Capture-phase click interception on video links */
                    document.addEventListener('click', function(event) {
                        var cfg = window.__AGTUBE_CONFIG;
                        if (!cfg || !cfg.interceptEnabled) return;
                        var target = event.target;
                        if (!target || !target.closest) return;

                        /* Ignore explicit menu/overflow/channel/action buttons inside video cards */
                        if (target.closest('button[aria-label], ytm-menu-renderer, .media-item-menu, a[href^="/@"], a[href^="/channel/"], a[href^="/c/"]')) {
                            var anchorCheck = target.closest('a[href]');
                            if (!anchorCheck || !isTargetVideoUrl(anchorCheck.href)) {
                                return;
                            }
                        }

                        var anchor = target.closest('a[href]');
                        if (anchor && isTargetVideoUrl(anchor.href)) {
                            event.preventDefault();
                            event.stopPropagation();
                            if (event.stopImmediatePropagation) {
                                event.stopImmediatePropagation();
                            }
                            handoffToNative(anchor.href, extractTitleFromElement(anchor));
                        }
                    }, true);

                    /* Layer 2: Hook SPA History pushState / replaceState */
                    var origPushState = history.pushState;
                    history.pushState = function(state, title, url) {
                        if (url && isTargetVideoUrl(url)) {
                            var fullUrl = new URL(url, window.location.origin).href;
                            if (handoffToNative(fullUrl, document.title || '')) {
                                return;
                            }
                        }
                        return origPushState.apply(this, arguments);
                    };

                    var origReplaceState = history.replaceState;
                    history.replaceState = function(state, title, url) {
                        if (url && isTargetVideoUrl(url)) {
                            var fullUrl = new URL(url, window.location.origin).href;
                            if (handoffToNative(fullUrl, document.title || '')) {
                                return;
                            }
                        }
                        return origReplaceState.apply(this, arguments);
                    };

                    /* Layer 3: Observe DOM mutations to keep AdGuard green logo styled across SPA navigation */
                    var observer = new MutationObserver(function() {
                        applyBrandingAndCleanUi();
                    });
                    observer.observe(document.documentElement, { childList: true, subtree: true });
                }

                applyBrandingAndCleanUi();
            })();
        """.trimIndent()
    }

    fun buildUpdateConfigScript(interceptEnabled: Boolean, interceptShorts: Boolean): String {
        return """
            window.__AGTUBE_CONFIG = {
                interceptEnabled: $interceptEnabled,
                interceptShorts: $interceptShorts
            };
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
