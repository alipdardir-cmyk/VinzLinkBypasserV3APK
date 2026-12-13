package com.vinz.linkbypasser

import android.net.Uri
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

object LinkResolverEngine {

    val SHORTENER_HOSTS = setOf(
        "sfl.com", "www.sfl.com",
        "sfl.gl", "www.sfl.gl",
        "sfl.ink", "www.sfl.ink",
        "safelinku.com", "www.safelinku.com",
        "idsly.bid", "www.idsly.bid",
        "idsly.net", "www.idsly.net",
        "move2link.com", "www.move2link.com",
        "move2link.co", "www.move2link.co",
        "go.move2link.com", "go.move2link.co",
        "sub4unlock.com", "www.sub4unlock.com",
        "sub4unlock.io", "www.sub4unlock.io",
        "sub4unlock.net", "www.sub4unlock.net",
        "sub4unlock.id", "www.sub4unlock.id",
        "sub2unlock.com", "www.sub2unlock.com",
        "sub2unlock.net", "www.sub2unlock.net",
        "rekonise.com", "www.rekonise.com",
        "boost.ink", "www.boost.ink",
        "mboost.me", "www.mboost.me",
        "letsboost.net", "www.letsboost.net",
        "social-unlock.com", "www.social-unlock.com",
        "paid4link.com", "www.paid4link.com",
        "paid4link.net", "www.paid4link.net",
        "go.paid4link.com", "go.paid4link.net",
        "snacklink.co", "www.snacklink.co",
        "tutwuri.id", "www.tutwuri.id",
        "semawur.com", "www.semawur.com",
        "duit.cc", "www.duit.cc",
        "ponselkelas.com", "www.ponselkelas.com",
        "cararegistrasi.com", "www.cararegistrasi.com",
        "linkvertise.com", "www.linkvertise.com",
        "linkvertise.net", "www.linkvertise.net",
        "link-to.net", "www.link-to.net",
        "link-center.net", "www.link-center.net",
        "link-hub.net", "www.link-hub.net",
        "link-target.net", "www.link-target.net",
        "direct-link.net", "www.direct-link.net",
        "file-link.net", "www.file-link.net",
        "up-to-down.net", "www.up-to-down.net",
        "ouo.io", "ouo.press",
        "shrinkme.io", "exe.io", "fc.lc",
        "gplinks.co", "droplink.co",
        "bit.ly", "tinyurl.com", "s.id"
    )

    private val SOCIAL_GATE_HOSTS = listOf(
        "youtube.com", "youtu.be", "m.youtube.com",
        "t.me", "telegram.me",
        "instagram.com", "www.instagram.com",
        "tiktok.com", "www.tiktok.com",
        "discord.com", "discord.gg",
        "twitter.com", "x.com"
    )

    private val CHALLENGE_OR_SYSTEM_KEYWORDS = listOf(
        "challenges.cloudflare.com",
        "cloudflare.com/cdn-cgi",
        "/cdn-cgi/challenge-platform",
        "/cdn-cgi/l/chk_",
        "hcaptcha.com",
        "newassets.hcaptcha.com",
        "recaptcha.net",
        "google.com/recaptcha",
        "gstatic.com/recaptcha"
    )

    private val AD_OR_TRACKER_KEYWORDS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adsterra",
        "propellerads",
        "popads",
        "popcash",
        "monetag",
        "hilltopads",
        "exoclick",
        "juicyads",
        "onclickalgo",
        "syndication.realsrv",
        "facebook.com/tr",
        "mc.yandex.ru",
        "admaven",
        "adfoc.us"
    )

    private val URL_REGEX = Pattern.compile("(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)", Pattern.CASE_INSENSITIVE)

    fun extractFirstUrl(rawText: String): String {
        val trimmed = rawText.trim()
        val matcher = URL_REGEX.matcher(trimmed)
        if (matcher.find()) {
            return matcher.group(1) ?: trimmed
        }
        if (trimmed.isNotEmpty() && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "https://$trimmed"
        }
        return trimmed
    }

    fun detectProvider(url: String): String {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        return when {
            host.contains("sfl.") || host.contains("safelinku") || host.contains("idsly") -> "SFL / Safelinku"
            host.contains("move2link") -> "Move2Link"
            host.contains("sub4unlock") || host.contains("sub2unlock") || host.contains("rekonise") ||
                host.contains("boost.ink") || host.contains("mboost") || host.contains("social-unlock") -> "Sub4Unlock"
            host.contains("paid4link") || host.contains("snacklink") || host.contains("tutwuri") ||
                host.contains("semawur") || host.contains("duit.cc") -> "Paid4Link"
            host.contains("linkvertise") || host.contains("link-to.net") || host.contains("link-center.net") ||
                host.contains("link-hub.net") || host.contains("link-target.net") || host.contains("direct-link.net") ||
                host.contains("file-link.net") -> "Linkvertise"
            else -> "Universal"
        }
    }

    fun isShortenerHost(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isEmpty()) return false
        return SHORTENER_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    fun isChallengeOrSystemUrl(url: String): Boolean {
        val lower = url.lowercase()
        return CHALLENGE_OR_SYSTEM_KEYWORDS.any { lower.contains(it) }
    }

    fun isSocialGateActionUrl(sourceShortenerUrl: String, candidateUrl: String): Boolean {
        val srcProvider = detectProvider(sourceShortenerUrl)
        if (srcProvider != "Sub4Unlock") return false
        val host = runCatching { Uri.parse(candidateUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        return SOCIAL_GATE_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    fun isBlockedAdUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return true
        return AD_OR_TRACKER_KEYWORDS.any { lower.contains(it) }
    }

    fun tryExtractDirectParameter(inputUrl: String): String? {
        val uri = runCatching { Uri.parse(inputUrl) }.getOrNull() ?: return null
        val candidateKeys = listOf(
            "r", "o", "url", "go", "link", "target", "dest",
            "destination", "u", "redirect", "to", "next", "data", "s"
        )

        for (key in candidateKeys) {
            val rawVal = uri.getQueryParameter(key) ?: continue
            val decoded = decodeCandidateString(rawVal)
            if (decoded != null && isValidDestination(decoded)) {
                return decoded
            }
        }

        for (segment in uri.pathSegments) {
            if (segment.length >= 16) {
                val decoded = decodeCandidateString(segment)
                if (decoded != null && isValidDestination(decoded)) {
                    return decoded
                }
            }
        }
        return null
    }

    private fun decodeCandidateString(raw: String): String? {
        var current = raw.trim()
        repeat(3) {
            if (current.startsWith("http://") || current.startsWith("https://")) {
                return current
            }
            val urlDecoded = runCatching {
                URLDecoder.decode(current, StandardCharsets.UTF_8.name())
            }.getOrDefault(current)

            if (urlDecoded.startsWith("http://") || urlDecoded.startsWith("https://")) {
                return urlDecoded
            }

            val b64 = tryDecodeBase64(urlDecoded)
            if (b64 != null) {
                current = b64.trim()
            } else {
                return null
            }
        }
        return if (current.startsWith("http://") || current.startsWith("https://")) current else null
    }

    private fun tryDecodeBase64(value: String): String? {
        val clean = value.replace("-", "+").replace("_", "/")
        val padded = when (clean.length % 4) {
            2 -> "$clean=="
            3 -> "$clean="
            else -> clean
        }
        return runCatching {
            val bytes = Base64.decode(padded, Base64.DEFAULT)
            val text = String(bytes, StandardCharsets.UTF_8)
            val urlMatcher = URL_REGEX.matcher(text)
            if (urlMatcher.find()) urlMatcher.group(1) else null
        }.getOrNull()
    }

    fun isValidDestination(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        if (isBlockedAdUrl(url)) return false
        if (isChallengeOrSystemUrl(url)) return false
        return !isShortenerHost(url)
    }

    data class HttpTraceResult(
        val resolvedUrl: String?,
        val hops: List<String>,
        val needsWebView: Boolean
    )

    fun traceHttpRedirects(startUrl: String, userAgent: String, maxHops: Int = 8): HttpTraceResult {
        val hops = mutableListOf<String>()
        var currentUrl = startUrl

        repeat(maxHops) { step ->
            val direct = tryExtractDirectParameter(currentUrl)
            if (direct != null) {
                hops.add("Hop ${step + 1}: Dekode parameter langsung -> $direct")
                return HttpTraceResult(direct, hops, needsWebView = false)
            }

            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 9000
                    readTimeout = 9000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", userAgent)
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                }

                val code = conn.responseCode
                val location = conn.getHeaderField("Location")

                if (code in 300..399 && !location.isNullOrBlank()) {
                    val nextUrl = URL(URL(currentUrl), location).toString()
                    hops.add("Hop ${step + 1} [$code]: $nextUrl")
                    if (isValidDestination(nextUrl)) {
                        return HttpTraceResult(nextUrl, hops, needsWebView = false)
                    }
                    currentUrl = nextUrl
                    return@repeat
                }

                val refreshHeader = conn.getHeaderField("Refresh")
                if (!refreshHeader.isNullOrBlank()) {
                    val idx = refreshHeader.lowercase().indexOf("url=")
                    if (idx != -1) {
                        val rawNext = refreshHeader.substring(idx + 4).trim().trim('"', '\'')
                        val nextUrl = URL(URL(currentUrl), rawNext).toString()
                        hops.add("Hop ${step + 1} [Refresh]: $nextUrl")
                        if (isValidDestination(nextUrl)) {
                            return HttpTraceResult(nextUrl, hops, needsWebView = false)
                        }
                        currentUrl = nextUrl
                        return@repeat
                    }
                }

                if (code == 200) {
                    val html = conn.inputStream.bufferedReader().use { it.readText().take(150_000) }
                    if (html.contains("cf-turnstile") || html.contains("challenge-platform") || html.contains("Just a moment")) {
                        hops.add("Hop ${step + 1} [Cloudflare]: Membuka verifikasi WebView")
                        return HttpTraceResult(null, hops, needsWebView = true)
                    }
                    val extractedFromHtml = extractUrlFromHtml(currentUrl, html)
                    if (extractedFromHtml != null) {
                        hops.add("Hop ${step + 1} [HTML/JS]: $extractedFromHtml")
                        if (isValidDestination(extractedFromHtml)) {
                            return HttpTraceResult(extractedFromHtml, hops, needsWebView = false)
                        }
                        currentUrl = extractedFromHtml
                        return@repeat
                    }
                    hops.add("Hop ${step + 1} [200]: Lanjut WebView DOM Engine")
                    return HttpTraceResult(null, hops, needsWebView = true)
                } else {
                    hops.add("Hop ${step + 1} [HTTP $code]: Beralih ke WebView (Cloudflare/JS)")
                    return HttpTraceResult(null, hops, needsWebView = true)
                }
            } catch (e: Exception) {
                hops.add("Hop ${step + 1} [Error]: ${e.message ?: "Koneksi terputus"}")
                return HttpTraceResult(null, hops, needsWebView = true)
            } finally {
                conn?.disconnect()
            }
        }

        return HttpTraceResult(null, hops, needsWebView = true)
    }

    private fun extractUrlFromHtml(baseUrl: String, html: String): String? {
        val metaMatcher = Pattern.compile(
            "<meta[^>]+http-equiv=[\"']?refresh[\"']?[^>]+content=[\"'][^\"']*url=([^\"'\\s>]+)",
            Pattern.CASE_INSENSITIVE
        ).matcher(html)
        if (metaMatcher.find()) {
            val raw = metaMatcher.group(1)
            if (!raw.isNullOrBlank()) {
                val resolved = runCatching { URL(URL(baseUrl), raw).toString() }.getOrNull()
                if (resolved != null && !isBlockedAdUrl(resolved) && !isChallengeOrSystemUrl(resolved)) return resolved
            }
        }

        val jsMatcher = Pattern.compile(
            "(?:window\\.)?location(?:\\.href)?\\s*=\\s*[\"'](https?://[^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE
        ).matcher(html)
        while (jsMatcher.find()) {
            val candidate = jsMatcher.group(1) ?: continue
            if (isValidDestination(candidate)) return candidate
        }

        return null
    }

    fun buildDomBypassScript(): String {
        return """
            (function() {
                const titleLower = (document.title || '').toLowerCase();
                const hasCloudflare = titleLower.includes('just a moment') ||
                    titleLower.includes('attention required') ||
                    !!document.querySelector('#challenge-running, #challenge-stage, .cf-turnstile, iframe[src*="challenges.cloudflare.com"], iframe[src*="hcaptcha.com"]');

                if (hasCloudflare) {
                    if (window.VinzBridge && !window.__vinzCfReported) {
                        window.__vinzCfReported = true;
                        window.VinzBridge.onChallengeDetected();
                    }
                    return;
                } else {
                    window.__vinzCfReported = false;
                }

                if (!window.__vinzTimerHooked) {
                    window.__vinzTimerHooked = true;
                    const origSetTimeout = window.setTimeout;
                    const origSetInterval = window.setInterval;
                    window.setTimeout = function(fn, delay) {
                        const fast = (typeof delay === 'number' && delay > 150) ? Math.max(45, Math.floor(delay / 14)) : delay;
                        return origSetTimeout.apply(this, [fn, fast]);
                    };
                    window.setInterval = function(fn, delay) {
                        const fast = (typeof delay === 'number' && delay > 150) ? Math.max(70, Math.floor(delay / 12)) : delay;
                        return origSetInterval.apply(this, [fn, fast]);
                    };
                }

                const host = (window.location.hostname || '').toLowerCase();
                const isSub4UnlockPage = host.includes('sub4unlock') || host.includes('sub2unlock') || host.includes('rekonise') || host.includes('boost');
                const isLinkvertisePage = host.includes('linkvertise') || host.includes('link-to.net') || host.includes('link-target.net') || host.includes('link-center.net');

                const junkSelectors = [
                    '#gads', '.adbox', '.ads-container', '.modal-backdrop',
                    '[id*="popup"]', '[class*="popup"]', '[id*="overlay"]',
                    'iframe[src*="ads"]', 'iframe[src*="doubleclick"]', 'iframe[src*="adsterra"]'
                ];
                junkSelectors.forEach(sel => {
                    document.querySelectorAll(sel).forEach(el => {
                        el.style.setProperty('display', 'none', 'important');
                    });
                });

                document.querySelectorAll('#timer, .timer, #countdown, .countdown, [id*="count"], [class*="count"]').forEach(el => {
                    if (/^\\d+$/.test((el.textContent || '').trim())) {
                        el.textContent = '0';
                    }
                });

                if (isSub4UnlockPage) {
                    const socialKeywords = ['subscribe', 'like', 'join', 'follow', 'telegram', 'youtube', 'instagram', 'tiktok', 'discord', 'step'];
                    const socialBtns = Array.from(document.querySelectorAll('a, button, .btn, [onclick]'));
                    for (const sb of socialBtns) {
                        const label = ((sb.innerText || '') + ' ' + (sb.id || '') + ' ' + (sb.className || '')).toLowerCase();
                        const matchesSocial = socialKeywords.some(k => label.includes(k));
                        if (matchesSocial && !sb.dataset.vinzSocialDone && sb.offsetParent !== null) {
                            sb.dataset.vinzSocialDone = '1';
                            sb.click();
                            break;
                        }
                    }
                }

                if (isLinkvertisePage) {
                    const lvKeywords = ['free access', 'continue', 'discover interesting articles', 'i\'m interested', 'skip', 'open'];
                    const lvBtns = Array.from(document.querySelectorAll('button, a, [role="button"], .lv-btn'));
                    for (const lb of lvBtns) {
                        const label = (lb.innerText || '').toLowerCase();
                        if (lvKeywords.some(k => label.includes(k)) && !lb.dataset.vinzLvClicked && lb.offsetParent !== null) {
                            lb.dataset.vinzLvClicked = '1';
                            setTimeout(() => { lb.dataset.vinzLvClicked = ''; }, 2500);
                            lb.click();
                            return;
                        }
                    }
                }

                const actionKeywords = [
                    'continue', 'verify', 'next', 'get link', 'go to link',
                    'visit link', 'open link', 'unlock link', 'unlock',
                    'lanjut', 'menuju link', 'dapatkan link', 'klik disini',
                    'click here to continue', 'human verification'
                ];
                const clickables = Array.from(document.querySelectorAll('button, a, input[type="button"], input[type="submit"], .btn'));
                for (const el of clickables) {
                    if (el.disabled) el.disabled = false;
                    el.removeAttribute('disabled');

                    const txt = ((el.innerText || el.value || '') + ' ' + (el.id || '') + ' ' + (el.className || '')).toLowerCase();
                    const href = (el.getAttribute('href') || '').trim();

                    if (href.startsWith('http://') || href.startsWith('https://')) {
                        const lowerHref = href.toLowerCase();
                        const isSameShortener = lowerHref.includes('sfl.') || lowerHref.includes('safelinku') ||
                            lowerHref.includes('move2link') || lowerHref.includes('idsly') ||
                            lowerHref.includes('paid4link') || lowerHref.includes('sub4unlock') ||
                            lowerHref.includes('sub2unlock') || lowerHref.includes('linkvertise') ||
                            lowerHref.includes('link-to.net') || lowerHref.includes('link-target.net') ||
                            lowerHref.includes('tutwuri') || lowerHref.includes('snacklink');
                        const isAd = lowerHref.includes('doubleclick') || lowerHref.includes('adsterra') ||
                            lowerHref.includes('monetag') || lowerHref.includes('popads');
                        const isChallenge = lowerHref.includes('challenges.cloudflare.com') ||
                            lowerHref.includes('/cdn-cgi/') || lowerHref.includes('hcaptcha.com') ||
                            lowerHref.includes('recaptcha');
                        const isSocialGate = isSub4UnlockPage && (
                            lowerHref.includes('youtube.com') || lowerHref.includes('youtu.be') ||
                            lowerHref.includes('t.me') || lowerHref.includes('instagram.com') ||
                            lowerHref.includes('tiktok.com') || lowerHref.includes('discord.gg')
                        );

                        if (!isSameShortener && !isAd && !isChallenge && !isSocialGate && window.VinzBridge) {
                            window.VinzBridge.onDestinationFound(href);
                            return;
                        }
                    }

                    const matchesAction = actionKeywords.some(k => txt.includes(k));
                    if (matchesAction && el.offsetParent !== null) {
                        if (!el.dataset.vinzClicked) {
                            el.dataset.vinzClicked = '1';
                            setTimeout(() => { el.dataset.vinzClicked = ''; }, 2400);
                            el.click();
                            break;
                        }
                    }
                }
            })();
        """.trimIndent()
    }
}
