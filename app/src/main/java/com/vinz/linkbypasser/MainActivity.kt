package com.vinz.linkbypasser

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var etShortUrl: EditText
    private lateinit var tvProviderBadge: TextView
    private lateinit var tvStatusText: TextView
    private lateinit var progressBypass: ProgressBar

    private lateinit var btnToggleBubble: Button
    private lateinit var seekBubbleSize: SeekBar
    private lateinit var tvBubbleSizeVal: TextView
    private lateinit var swAutoCopy: SwitchMaterial
    private lateinit var swAutoPasteExpand: SwitchMaterial

    private lateinit var cardResult: LinearLayout
    private lateinit var tvResolvedUrl: TextView
    private lateinit var tvTraceLog: TextView

    private lateinit var swShowWebView: SwitchMaterial
    private lateinit var cardWebView: LinearLayout
    private lateinit var webViewResolver: WebView

    private lateinit var llHistoryContainer: LinearLayout
    private lateinit var tvEmptyHistory: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeSourceUrl: String = ""
    private var resolvedDestinationUrl: String = ""
    private var isResolving: Boolean = false
    private var syncingUi: Boolean = false
    private var defaultUserAgent: String = ""
    private val traceLines = mutableListOf<String>()

    private val domInjectRunnable = object : Runnable {
        override fun run() {
            if (!isResolving) return
            webViewResolver.evaluateJavascript(LinkResolverEngine.buildDomBypassScript(), null)
            mainHandler.postDelayed(this, 900L)
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BypassHistoryStorage.ACTION_STATE_UPDATED && !syncingUi) {
                renderHistory()
                bindBubbleControls()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applyAmbientGlassBackdrop()

        defaultUserAgent = runCatching { WebSettings.getDefaultUserAgent(this) }
            .getOrDefault("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")

        etShortUrl = findViewById(R.id.etShortUrl)
        tvProviderBadge = findViewById(R.id.tvProviderBadge)
        tvStatusText = findViewById(R.id.tvStatusText)
        progressBypass = findViewById(R.id.progressBypass)

        btnToggleBubble = findViewById(R.id.btnToggleBubble)
        seekBubbleSize = findViewById(R.id.seekBubbleSize)
        tvBubbleSizeVal = findViewById(R.id.tvBubbleSizeVal)
        swAutoCopy = findViewById(R.id.swAutoCopy)
        swAutoPasteExpand = findViewById(R.id.swAutoPasteExpand)

        cardResult = findViewById(R.id.cardResult)
        tvResolvedUrl = findViewById(R.id.tvResolvedUrl)
        tvTraceLog = findViewById(R.id.tvTraceLog)

        swShowWebView = findViewById(R.id.swShowWebView)
        cardWebView = findViewById(R.id.cardWebView)
        webViewResolver = findViewById(R.id.webViewResolver)

        llHistoryContainer = findViewById(R.id.llHistoryContainer)
        tvEmptyHistory = findViewById(R.id.tvEmptyHistory)

        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(BypassHistoryStorage.ACTION_STATE_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setupWebView()
        setupListeners()
        bindBubbleControls()
        renderHistory()

        handleIncomingIntent(intent)
    }

    private fun applyAmbientGlassBackdrop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            findViewById<View>(R.id.ambientBackdropLayer)?.setRenderEffect(
                RenderEffect.createBlurEffect(90f, 90f, Shader.TileMode.CLAMP)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        bindBubbleControls()
        renderHistory()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action == Intent.ACTION_SEND && incoming.type == "text/plain") {
            val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val extracted = LinkResolverEngine.extractFirstUrl(sharedText)
            if (extracted.isNotEmpty()) {
                etShortUrl.setText(extracted)
                startBypassFlow(extracted)
            }
        }
    }

    private fun bindBubbleControls() {
        syncingUi = true
        val cfg = BypassHistoryStorage.loadConfig(this)
        seekBubbleSize.progress = (cfg.bubbleSizeDp - 38).coerceIn(0, seekBubbleSize.max)
        tvBubbleSizeVal.text = "${cfg.bubbleSizeDp} dp"
        swAutoCopy.isChecked = cfg.autoCopyResult
        swAutoPasteExpand.isChecked = cfg.autoPasteOnExpand

        if (BypasserOverlayService.isRunning) {
            btnToggleBubble.text = "Matikan Bubble Mengambang"
            btnToggleBubble.setBackgroundResource(R.drawable.bg_ios_pill_red)
        } else {
            btnToggleBubble.text = "Aktifkan Bubble Mengambang"
            btnToggleBubble.setBackgroundResource(R.drawable.bg_ios_pill_blue)
        }
        syncingUi = false
    }

    private fun setupListeners() {
        btnToggleBubble.setOnClickListener {
            toggleFloatingBubbleService()
        }

        seekBubbleSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !syncingUi) {
                    val dp = progress + 38
                    tvBubbleSizeVal.text = "$dp dp"
                    val current = BypassHistoryStorage.loadConfig(this@MainActivity)
                    BypassHistoryStorage.saveConfig(this@MainActivity, current.copy(bubbleSizeDp = dp))
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        swAutoCopy.setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) {
                val current = BypassHistoryStorage.loadConfig(this)
                BypassHistoryStorage.saveConfig(this, current.copy(autoCopyResult = checked))
            }
        }

        swAutoPasteExpand.setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) {
                val current = BypassHistoryStorage.loadConfig(this)
                BypassHistoryStorage.saveConfig(this, current.copy(autoPasteOnExpand = checked))
            }
        }

        findViewById<Button>(R.id.btnPasteClipboard).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (clipText.isBlank()) {
                Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val url = LinkResolverEngine.extractFirstUrl(clipText)
            etShortUrl.setText(url)
            tvProviderBadge.text = LinkResolverEngine.detectProvider(url)
            Toast.makeText(this, "Link ditempel dari clipboard", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnClearInput).setOnClickListener {
            stopBypassFlow()
            etShortUrl.setText("")
            cardResult.visibility = View.GONE
            tvProviderBadge.text = "Multi-Domain"
            tvStatusText.text = "Mendukung SFL, Move2Link, Sub4Unlock, Paid4Link & Linkvertise"
        }

        findViewById<Button>(R.id.btnBypassNow).setOnClickListener {
            val raw = etShortUrl.text.toString()
            val url = LinkResolverEngine.extractFirstUrl(raw)
            if (url.isBlank() || !url.startsWith("http")) {
                Toast.makeText(this, "Masukkan URL shortlink yang valid", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            etShortUrl.setText(url)
            startBypassFlow(url)
        }

        swShowWebView.setOnCheckedChangeListener { _, isChecked ->
            cardWebView.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        findViewById<Button>(R.id.btnCopyResult).setOnClickListener {
            if (resolvedDestinationUrl.isBlank()) return@setOnClickListener
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Bypassed URL", resolvedDestinationUrl))
            Toast.makeText(this, "URL tujuan disalin ke clipboard", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnOpenBrowser).setOnClickListener {
            if (resolvedDestinationUrl.isBlank()) return@setOnClickListener
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(resolvedDestinationUrl)))
            }.onFailure {
                Toast.makeText(this, "Tidak dapat membuka browser untuk URL ini", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnClearHistory).setOnClickListener {
            BypassHistoryStorage.clear(this)
            renderHistory()
            Toast.makeText(this, "Riwayat bypass dihapus", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleFloatingBubbleService() {
        if (BypasserOverlayService.isRunning) {
            stopService(Intent(this, BypasserOverlayService::class.java))
            btnToggleBubble.postDelayed({ bindBubbleControls() }, 160L)
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            Toast.makeText(this, "Izinkan tampil di atas aplikasi lain terlebih dahulu", Toast.LENGTH_LONG).show()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 3095)
        }

        startForegroundService(Intent(this, BypasserOverlayService::class.java))
        btnToggleBubble.postDelayed({ bindBubbleControls() }, 160L)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cookieMgr = CookieManager.getInstance()
        cookieMgr.setAcceptCookie(true)
        cookieMgr.setAcceptThirdPartyCookies(webViewResolver, true)

        val settings: WebSettings = webViewResolver.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(true)
        settings.userAgentString = defaultUserAgent

        webViewResolver.addJavascriptInterface(object {
            @JavascriptInterface
            fun onDestinationFound(url: String) {
                mainHandler.post {
                    if (isResolving && LinkResolverEngine.isValidDestination(url)) {
                        appendTrace("DOM Extractor: Menemukan URL tujuan -> $url")
                        completeBypassSuccess(url, "WebView DOM Hook")
                    }
                }
            }

            @JavascriptInterface
            fun onChallengeDetected() {
                mainHandler.post {
                    if (isResolving) {
                        swShowWebView.isChecked = true
                        cardWebView.visibility = View.VISIBLE
                        tvStatusText.text = "Cloudflare terdeteksi — centang kotak verifikasi di WebView"
                        appendTrace("Cloudflare Challenge: Menunggu centang verifikasi")
                    }
                }
            }
        }, "VinzBridge")

        webViewResolver.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean = false
        }

        webViewResolver.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val nextUrl = request?.url?.toString().orEmpty()
                if (nextUrl.isEmpty()) return true

                if (LinkResolverEngine.isBlockedAdUrl(nextUrl)) {
                    appendTrace("Blokir iklan/pop-up: ${nextUrl.take(55)}...")
                    return true
                }

                if (LinkResolverEngine.isChallengeOrSystemUrl(nextUrl)) {
                    swShowWebView.isChecked = true
                    cardWebView.visibility = View.VISIBLE
                    tvStatusText.text = "Cloudflare terdeteksi — centang kotak verifikasi di WebView"
                    return false
                }

                if (LinkResolverEngine.isSocialGateActionUrl(activeSourceUrl, nextUrl)) {
                    appendTrace("Lewati redirect sosial Sub4Unlock: ${nextUrl.take(50)}")
                    return true
                }

                if (LinkResolverEngine.isValidDestination(nextUrl)) {
                    appendTrace("Redirect tertangkap: $nextUrl")
                    completeBypassSuccess(nextUrl, "WebView Redirect Interceptor")
                    return true
                }

                appendTrace("Langkah safelink: ${nextUrl.take(60)}")
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val current = url.orEmpty()
                if (LinkResolverEngine.isChallengeOrSystemUrl(current)) {
                    swShowWebView.isChecked = true
                    cardWebView.visibility = View.VISIBLE
                    tvStatusText.text = "Cloudflare terdeteksi — centang kotak verifikasi di WebView"
                    return
                }
                if (isResolving && LinkResolverEngine.isValidDestination(current)) {
                    completeBypassSuccess(current, "WebView Navigation")
                    return
                }
                if (isResolving) {
                    webViewResolver.evaluateJavascript(LinkResolverEngine.buildDomBypassScript(), null)
                }
            }
        }
    }

    private fun startBypassFlow(url: String) {
        stopBypassFlow()
        activeSourceUrl = url
        resolvedDestinationUrl = ""
        isResolving = true
        traceLines.clear()

        val provider = LinkResolverEngine.detectProvider(url)
        tvProviderBadge.text = provider
        tvStatusText.text = "Memproses $provider..."
        progressBypass.visibility = View.VISIBLE
        cardResult.visibility = View.GONE

        appendTrace("Target [$provider]: $url")

        executor.execute {
            val trace = LinkResolverEngine.traceHttpRedirects(url, defaultUserAgent)
            mainHandler.post {
                if (!isResolving) return@post
                trace.hops.forEach { appendTrace(it) }

                if (!trace.resolvedUrl.isNullOrBlank()) {
                    completeBypassSuccess(trace.resolvedUrl, "HTTP / Base64 Engine")
                } else {
                    tvStatusText.text = "Menjalankan auto-skip timer & DOM WebView ($provider)..."
                    webViewResolver.loadUrl(url)
                    mainHandler.postDelayed(domInjectRunnable, 1000L)
                }
            }
        }
    }

    private fun stopBypassFlow() {
        isResolving = false
        mainHandler.removeCallbacks(domInjectRunnable)
        progressBypass.visibility = View.GONE
        runCatching { webViewResolver.stopLoading() }
    }

    private fun completeBypassSuccess(finalUrl: String, engineName: String) {
        if (!isResolving && resolvedDestinationUrl == finalUrl) return
        stopBypassFlow()
        resolvedDestinationUrl = finalUrl

        tvResolvedUrl.text = finalUrl
        cardResult.visibility = View.VISIBLE

        val cfg = BypassHistoryStorage.loadConfig(this)
        if (cfg.autoCopyResult) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Bypassed URL", finalUrl))
            tvStatusText.text = "Bypass berhasil & URL disalin ($engineName)"
        } else {
            tvStatusText.text = "Bypass berhasil via $engineName"
        }

        BypassHistoryStorage.add(this, activeSourceUrl, finalUrl, engineName)
        renderHistory()
    }

    private fun appendTrace(line: String) {
        traceLines.add("• $line")
        if (traceLines.size > 14) {
            traceLines.removeAt(0)
        }
        tvTraceLog.text = traceLines.joinToString("\n")
    }

    private fun renderHistory() {
        val records = BypassHistoryStorage.loadAll(this)
        llHistoryContainer.removeAllViews()

        if (records.isEmpty()) {
            tvEmptyHistory.visibility = View.VISIBLE
            return
        }
        tvEmptyHistory.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        for (rec in records) {
            val itemView = inflater.inflate(R.layout.item_bypass_history, llHistoryContainer, false)
            itemView.findViewById<TextView>(R.id.tvHistMeta).text = "${rec.engineType}  •  ${rec.timestamp}"
            itemView.findViewById<TextView>(R.id.tvHistSource).text = rec.sourceUrl
            itemView.findViewById<TextView>(R.id.tvHistDest).text = rec.destinationUrl

            itemView.findViewById<Button>(R.id.btnHistCopy).setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Bypassed URL", rec.destinationUrl))
                Toast.makeText(this, "Link tujuan disalin", Toast.LENGTH_SHORT).show()
            }

            itemView.findViewById<Button>(R.id.btnHistOpen).setOnClickListener {
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rec.destinationUrl)))
                }
            }

            llHistoryContainer.addView(itemView)
        }
    }

    override fun onDestroy() {
        stopBypassFlow()
        executor.shutdownNow()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Throwable) {
        }
        webViewResolver.destroy()
        super.onDestroy()
    }
}
