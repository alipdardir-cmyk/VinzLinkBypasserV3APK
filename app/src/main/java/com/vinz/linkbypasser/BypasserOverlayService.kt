package com.vinz.linkbypasser

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs

class BypasserOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var bubbleFrame: FrameLayout? = null
    private var bubbleLabel: TextView? = null
    private var panelContainer: LinearLayout? = null

    private var tvOverlayProvider: TextView? = null
    private var etOverlayUrl: EditText? = null
    private var progressOverlay: ProgressBar? = null
    private var tvOverlayStatus: TextView? = null
    private var boxOverlayChallenge: LinearLayout? = null
    private var boxOverlayResult: LinearLayout? = null
    private var tvOverlayResultUrl: TextView? = null
    private var overlayWebView: WebView? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isExpanded = false
    private var isInputFocusable = false
    private var isResolving = false
    private var activeSourceUrl = ""
    private var resolvedUrl = ""
    private var defaultUserAgent = ""

    private val domInjectRunnable = object : Runnable {
        override fun run() {
            if (!isResolving) return
            overlayWebView?.evaluateJavascript(LinkResolverEngine.buildDomBypassScript(), null)
            mainHandler.postDelayed(this, 900L)
        }
    }

    private val configReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BypassHistoryStorage.ACTION_STATE_UPDATED) {
                applyBubbleSize()
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "vinz_bypasser_overlay_channel"
        private const val NOTIF_ID = 3092
        var isRunning = false
            private set
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        defaultUserAgent = runCatching { WebSettings.getDefaultUserAgent(this) }
            .getOrDefault("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
        startForegroundNotification()

        ContextCompat.registerReceiver(
            this,
            configReceiver,
            IntentFilter(BypassHistoryStorage.ACTION_STATE_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        showOverlay()
    }

    private fun startForegroundNotification() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Vinz Link Bypasser Bubble",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Vinz Bypasser Bubble Aktif")
            .setContentText("Ketuk bulatan VB untuk bypass link kapan saja")
            .setSmallIcon(R.drawable.ic_notif_bypass)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams", "SetJavaScriptEnabled")
    private fun showOverlay() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_bypasser_bubble, null)
        rootView = view

        bubbleFrame = view.findViewById(R.id.flBypasserBubble)
        bubbleLabel = view.findViewById(R.id.tvBypasserBubbleLabel)
        panelContainer = view.findViewById(R.id.llBypasserPanel)

        tvOverlayProvider = view.findViewById(R.id.tvOverlayProvider)
        etOverlayUrl = view.findViewById(R.id.etOverlayUrl)
        progressOverlay = view.findViewById(R.id.progressOverlay)
        tvOverlayStatus = view.findViewById(R.id.tvOverlayStatus)
        boxOverlayChallenge = view.findViewById(R.id.boxOverlayChallenge)
        boxOverlayResult = view.findViewById(R.id.boxOverlayResult)
        tvOverlayResultUrl = view.findViewById(R.id.tvOverlayResultUrl)
        overlayWebView = view.findViewById(R.id.overlayWebView)

        setupOverlayWebView()

        val density = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            buildWindowFlags(focusable = false, expanded = false),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (18 * density).toInt()
            y = (180 * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        layoutParams = params

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var dragged = false

        bubbleFrame?.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        dragged = true
                        params.x = startX + dx
                        params.y = startY + dy
                        if (view.isAttachedToWindow) {
                            windowManager.updateViewLayout(view, params)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        togglePanelExpanded()
                    }
                    true
                }
                else -> false
            }
        }

        etOverlayUrl?.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP && !isInputFocusable) {
                setOverlayFocusable(true)
                etOverlayUrl?.requestFocus()
            }
            false
        }

        view.findViewById<Button>(R.id.btnOverlayPasteBypass).setOnClickListener {
            setOverlayFocusable(false)
            grabClipboardWithFocus { clipText ->
                val extracted = LinkResolverEngine.extractFirstUrl(clipText)
                if (extracted.startsWith("http")) {
                    etOverlayUrl?.setText(extracted)
                    startOverlayBypass(extracted)
                } else {
                    tvOverlayStatus?.text = "Clipboard tidak berisi link valid."
                }
            }
        }

        view.findViewById<Button>(R.id.btnOverlayRun).setOnClickListener {
            setOverlayFocusable(false)
            val raw = etOverlayUrl?.text?.toString().orEmpty()
            val url = LinkResolverEngine.extractFirstUrl(raw)
            if (url.startsWith("http")) {
                etOverlayUrl?.setText(url)
                startOverlayBypass(url)
            } else {
                tvOverlayStatus?.text = "Masukkan atau tempel URL terlebih dahulu."
            }
        }

        view.findViewById<Button>(R.id.btnOverlayCopy).setOnClickListener {
            if (resolvedUrl.isNotBlank()) {
                copyToClipboard(resolvedUrl)
                tvOverlayStatus?.text = "URL tujuan disalin ke clipboard."
            }
        }

        view.findViewById<Button>(R.id.btnOverlayOpen).setOnClickListener {
            if (resolvedUrl.isNotBlank()) {
                runCatching {
                    val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(resolvedUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(openIntent)
                    if (isExpanded) togglePanelExpanded()
                }.onFailure {
                    tvOverlayStatus?.text = "Gagal membuka browser untuk URL ini."
                }
            }
        }

        view.findViewById<Button>(R.id.btnOverlayMinimize).setOnClickListener {
            if (isExpanded) togglePanelExpanded()
        }

        view.findViewById<Button>(R.id.btnOverlayStop).setOnClickListener {
            stopSelf()
        }

        applyBubbleSize()
        setBubbleAccent("#64D2FF")
        windowManager.addView(view, params)
    }

    private fun buildWindowFlags(focusable: Boolean, expanded: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!focusable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (expanded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        return flags
    }

    private fun syncWindowLayout() {
        val p = layoutParams ?: return
        val v = rootView ?: return
        p.flags = buildWindowFlags(isInputFocusable, isExpanded)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                p.blurBehindRadius = if (isExpanded) 28 else 0
            }
        }
        if (v.isAttachedToWindow) {
            windowManager.updateViewLayout(v, p)
        }
    }

    private fun setOverlayFocusable(focusable: Boolean) {
        if (isInputFocusable == focusable) return
        isInputFocusable = focusable
        syncWindowLayout()
    }

    private fun grabClipboardWithFocus(onClipRead: (String) -> Unit) {
        setOverlayFocusable(true)
        mainHandler.postDelayed({
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (boxOverlayChallenge?.visibility != View.VISIBLE) {
                setOverlayFocusable(false)
            }
            onClipRead(clipText)
        }, 80L)
    }

    private fun togglePanelExpanded() {
        isExpanded = !isExpanded
        panelContainer?.visibility = if (isExpanded) View.VISIBLE else View.GONE
        if (!isExpanded) {
            isInputFocusable = false
        } else {
            val cfg = BypassHistoryStorage.loadConfig(this)
            if (cfg.autoPasteOnExpand && !isResolving) {
                grabClipboardWithFocus { clipText ->
                    val candidate = LinkResolverEngine.extractFirstUrl(clipText)
                    if (candidate.startsWith("http") &&
                        LinkResolverEngine.isShortenerHost(candidate) &&
                        candidate != activeSourceUrl
                    ) {
                        etOverlayUrl?.setText(candidate)
                        startOverlayBypass(candidate)
                    }
                }
            }
        }
        syncWindowLayout()
    }

    private fun applyBubbleSize() {
        val cfg = BypassHistoryStorage.loadConfig(this)
        val density = resources.displayMetrics.density
        val px = (cfg.bubbleSizeDp * density).toInt()
        bubbleFrame?.let { frame ->
            val lp = frame.layoutParams
            lp.width = px
            lp.height = px
            frame.layoutParams = lp
        }
        bubbleLabel?.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            (cfg.bubbleSizeDp * 0.24f).coerceIn(10f, 18f)
        )
    }

    private fun setBubbleAccent(hexColor: String) {
        val layer = bubbleFrame?.background as? LayerDrawable
        val baseRing = (layer?.getDrawable(0) as? GradientDrawable)
            ?: (bubbleFrame?.background as? GradientDrawable)
        val density = resources.displayMetrics.density
        baseRing?.setStroke((1.5f * density).toInt(), Color.parseColor(hexColor))
        bubbleLabel?.setTextColor(Color.parseColor(hexColor))
    }

    private fun showChallengeBox(show: Boolean) {
        boxOverlayChallenge?.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            if (!isExpanded) togglePanelExpanded()
            setOverlayFocusable(true)
            tvOverlayStatus?.text = "Cloudflare terdeteksi — centang kotak verifikasi di bawah"
        } else {
            setOverlayFocusable(false)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupOverlayWebView() {
        val wv = overlayWebView ?: return
        val cookieMgr = CookieManager.getInstance()
        cookieMgr.setAcceptCookie(true)
        cookieMgr.setAcceptThirdPartyCookies(wv, true)

        val settings: WebSettings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(true)
        settings.userAgentString = defaultUserAgent

        wv.addJavascriptInterface(object {
            @JavascriptInterface
            fun onDestinationFound(url: String) {
                mainHandler.post {
                    if (isResolving && LinkResolverEngine.isValidDestination(url)) {
                        completeOverlayBypass(url, "Bubble DOM Hook")
                    }
                }
            }

            @JavascriptInterface
            fun onChallengeDetected() {
                mainHandler.post {
                    if (isResolving) {
                        showChallengeBox(true)
                    }
                }
            }
        }, "VinzBridge")

        wv.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean = false
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val nextUrl = request?.url?.toString().orEmpty()
                if (nextUrl.isEmpty()) return true
                if (LinkResolverEngine.isBlockedAdUrl(nextUrl)) return true
                if (LinkResolverEngine.isChallengeOrSystemUrl(nextUrl)) {
                    showChallengeBox(true)
                    return false
                }
                if (LinkResolverEngine.isSocialGateActionUrl(activeSourceUrl, nextUrl)) {
                    tvOverlayStatus?.text = "Melewati verifikasi Sub4Unlock..."
                    return true
                }
                if (LinkResolverEngine.isValidDestination(nextUrl)) {
                    completeOverlayBypass(nextUrl, "Bubble Redirect")
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val current = url.orEmpty()
                if (LinkResolverEngine.isChallengeOrSystemUrl(current)) {
                    showChallengeBox(true)
                    return
                }
                if (isResolving && LinkResolverEngine.isValidDestination(current)) {
                    completeOverlayBypass(current, "Bubble Navigation")
                    return
                }
                if (isResolving) {
                    overlayWebView?.evaluateJavascript(LinkResolverEngine.buildDomBypassScript(), null)
                }
            }
        }
    }

    private fun startOverlayBypass(url: String) {
        stopOverlayBypass()
        activeSourceUrl = url
        resolvedUrl = ""
        isResolving = true

        val provider = LinkResolverEngine.detectProvider(url)
        tvOverlayProvider?.text = provider
        tvOverlayStatus?.text = "Memproses $provider..."
        progressOverlay?.visibility = View.VISIBLE
        boxOverlayResult?.visibility = View.GONE
        showChallengeBox(false)
        setBubbleAccent("#FFD60A")

        executor.execute {
            val trace = LinkResolverEngine.traceHttpRedirects(url, defaultUserAgent)
            mainHandler.post {
                if (!isResolving) return@post
                if (!trace.resolvedUrl.isNullOrBlank()) {
                    completeOverlayBypass(trace.resolvedUrl, "Bubble HTTP Engine")
                } else {
                    tvOverlayStatus?.text = "Menjalankan auto-skip $provider..."
                    overlayWebView?.loadUrl(url)
                    mainHandler.postDelayed(domInjectRunnable, 1000L)
                }
            }
        }
    }

    private fun stopOverlayBypass() {
        isResolving = false
        mainHandler.removeCallbacks(domInjectRunnable)
        progressOverlay?.visibility = View.GONE
        showChallengeBox(false)
        runCatching { overlayWebView?.stopLoading() }
    }

    private fun completeOverlayBypass(finalUrl: String, engineName: String) {
        if (!isResolving && resolvedUrl == finalUrl) return
        stopOverlayBypass()
        resolvedUrl = finalUrl

        setBubbleAccent("#30D158")
        tvOverlayResultUrl?.text = finalUrl
        boxOverlayResult?.visibility = View.VISIBLE

        val cfg = BypassHistoryStorage.loadConfig(this)
        if (cfg.autoCopyResult) {
            copyToClipboard(finalUrl)
            tvOverlayStatus?.text = "Selesai & otomatis disalin ($engineName)"
        } else {
            tvOverlayStatus?.text = "Selesai ($engineName)"
        }

        BypassHistoryStorage.add(this, activeSourceUrl, finalUrl, engineName)
        Toast.makeText(this, "Bypass berhasil: $finalUrl", Toast.LENGTH_SHORT).show()
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Bypassed URL", text))
    }

    override fun onDestroy() {
        isRunning = false
        stopOverlayBypass()
        executor.shutdownNow()
        try {
            unregisterReceiver(configReceiver)
        } catch (_: Throwable) {
        }
        overlayWebView?.destroy()
        rootView?.let {
            if (it.isAttachedToWindow) {
                windowManager.removeView(it)
            }
        }
        super.onDestroy()
    }
}
