package com.sbrowser.app

import android.app.*
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private var files: ValueCallback<Array<Uri>>? = null
    private val prefs by lazy { getSharedPreferences("privacy", MODE_PRIVATE) }
    private val allowed get() = prefs.getBoolean("allowed", false)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        buildUi()
        setupWeb()
        applyPrivacy()
        if (!allowed) clearData()
        open(intent)
        if (!prefs.contains("allowed")) askPrivacy { askDefault() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(text: String, action: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(Color.BLACK)
        setOnClickListener { action() }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
        val logo = ImageView(this).apply { setImageResource(R.drawable.logo); contentDescription = "الشعار" }
        address = EditText(this).apply {
            hint = "ابحث أو اكتب رابط"
            setSingleLine()
            setSelectAllOnFocus(true)
            textDirection = View.TEXT_DIRECTION_LTR
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
        }
        top.addView(logo, LinearLayout.LayoutParams(dp(40), dp(44)))
        top.addView(TextView(this).apply { text = "®"; setTextColor(Color.BLACK) }, LinearLayout.LayoutParams(-2, dp(44)))
        top.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        web = WebView(this)
        val bar = LinearLayout(this)
        listOf(
            button("→") { if (web.canGoBack()) web.goBack() },
            button("←") { if (web.canGoForward()) web.goForward() },
            button("⌂") { home() },
            button("↻") { web.reload() },
            button("🛡") { askPrivacy() },
            button("⋮") { askDefault() }
        ).forEach { bar.addView(it, LinearLayout.LayoutParams(0, dp(52), 1f)) }
        root.addView(top)
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(bar)
        setContentView(root)
    }

    private fun setupWeb() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // هوية عامة لا تحتوي اسم أو طراز الجهاز
            userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "http" || uri.scheme == "https") return false
                if (uri.scheme in listOf("tel", "mailto", "sms", "market", "whatsapp"))
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                return true
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, reload: Boolean) {
                if (!address.hasFocus()) address.setText(if (url.startsWith("data:") || url == "about:blank") "" else url)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) {
                progress.progress = value
                progress.visibility = if (value == 100) View.INVISIBLE else View.VISIBLE
            }
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                files?.onReceiveValue(null)
                files = callback
                return runCatching { startActivityForResult(params.createIntent(), 1) }.isSuccess
                    .also { if (!it) { callback.onReceiveValue(null); files = null } }
            }
        }
        web.setDownloadListener { url, agent, disposition, mime, _ ->
            if (Build.VERSION.SDK_INT >= 29 && url.startsWith("http")) {
                val name = URLUtil.guessFileName(url, disposition, mime)
                val request = DownloadManager.Request(Uri.parse(url))
                    .addRequestHeader("User-Agent", agent)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                getSystemService(DownloadManager::class.java).enqueue(request)
                Toast.makeText(this, "جاري التحميل: $name", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this, "التحميل غير مدعوم هنا", Toast.LENGTH_SHORT).show()
        }
    }

    private fun askPrivacy(after: () -> Unit = {}) {
        val saved = prefs.getString("device", null)
        AlertDialog.Builder(this)
            .setTitle("الخصوصية")
            .setMessage("هل تريد القبول بحفظ الكوكيز الخاصة بك واسم جهازك (بصمة الجهاز)؟\nالاسم يُحفظ داخل جهازك فقط." +
                    if (saved != null) "\nالمحفوظ الآن: $saved" else "")
            .setCancelable(false)
            .setPositiveButton("أوافق") { _, _ -> choose(true); after() }
            .setNegativeButton("لا أوافق") { _, _ -> choose(false); after() }
            .show()
    }

    private fun choose(yes: Boolean) {
        val name = Settings.Global.getString(contentResolver, "device_name") ?: Build.MODEL
        prefs.edit().putBoolean("allowed", yes).apply {
            if (yes) putString("device", name) else remove("device")
        }.apply()
        applyPrivacy()
        if (!yes) clearData()
        web.reload()
    }

    private fun applyPrivacy() {
        CookieManager.getInstance().setAcceptCookie(allowed)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
    }

    private fun clearData() {
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        web.clearCache(true)
    }

    private fun askDefault() {
        AlertDialog.Builder(this)
            .setTitle("المتصفح الافتراضي")
            .setMessage("هل تريد تعيين هذا التطبيق كمتصفح افتراضي؟")
            .setPositiveButton("تعيين") { _, _ -> requestDefault() }
            .setNegativeButton("لاحقًا", null)
            .show()
    }

    private fun requestDefault() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                Toast.makeText(this, "هو المتصفح الافتراضي بالفعل", Toast.LENGTH_SHORT).show()
            } else startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 2)
        } else runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    private fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            "." in t && " " !in t -> "https://$t"
            else -> "https://duckduckgo.com/?q=" + Uri.encode(t)
        }
        address.clearFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            .hideSoftInputFromWindow(address.windowToken, 0)
        web.loadUrl(url)
    }

    private fun home() {
        address.setText("")
        web.loadDataWithBaseURL(null,
            "<body dir='rtl' style='text-align:center;font-family:sans-serif;padding-top:30vh'><h1>متصفح S</h1><p>تصفحك بخصوصية</p></body>",
            "text/html", "UTF-8", null)
    }

    private fun open(i: Intent) {
        val data = i.data
        if (data != null && (data.scheme == "http" || data.scheme == "https")) web.loadUrl(data.toString()) else home()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.data != null) open(intent)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == 1) {
            files?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data))
            files = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
