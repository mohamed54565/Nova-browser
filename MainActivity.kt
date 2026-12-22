package com.example.chromestyle

import android.app.*
import android.os.*
import android.content.*
import android.graphics.Bitmap
import android.net.Uri
import android.view.*
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import android.text.InputType
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.OpenableColumns
import java.net.URLEncoder

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var address: EditText
    private lateinit var tabsButton: Button
    private var activeView: WebView? = null
    private val tabs = mutableListOf<Tab>()
    private val bookmarks = linkedSetOf<String>()
    private val history = mutableListOf<String>()
    private var dark = false
    private var desktop = false
    private var blockAds = true
    private var homeUrl = "https://www.google.com"
    private var searchBase = "https://www.google.com/search?q="
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val FILE_PICK = 4102
    private val prefs by lazy { getSharedPreferences("nova", MODE_PRIVATE) }

    data class Tab(val view: WebView, var title: String, var url: String, val privateMode: Boolean)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = prefs.getBoolean("dark", false)
        desktop = prefs.getBoolean("desktop", false)
        blockAds = prefs.getBoolean("block_ads", true)
        homeUrl = prefs.getString("home", "https://www.google.com") ?: "https://www.google.com"
        searchBase = prefs.getString("search", "https://www.google.com/search?q=") ?: "https://www.google.com/search?q="
        bookmarks.addAll(prefs.getStringSet("bookmarks", emptySet()) ?: emptySet())
        history.addAll(prefs.getString("history", "").orEmpty().split("\n").filter { it.isNotBlank() })
        buildUi()
        createTab(homeUrl, false)
    }

    private fun bg() = if (dark) 0xFF202124.toInt() else Color.WHITE
    private fun fg() = if (dark) Color.WHITE else 0xFF202124.toInt()
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = radius.toFloat() }

    private fun buildUi() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg()) }
        toolbar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8, 6, 8, 4); setBackgroundColor(bg()) }
        val first = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val logo = TextView(this).apply { text = "◉"; textSize = 25f; setTextColor(0xFF4285F4.toInt()); setPadding(8,0,10,0) }
        address = EditText(this).apply {
            hint = "Search or type URL"; singleLine = true; textSize = 15f
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(14, 8, 14, 8)
            background = rounded(if (dark) 0xFF30343B.toInt() else 0xFFF0F2F5.toInt(), 26)
            setTextColor(fg()); setHintTextColor(if (dark) 0xFFB8C0CC.toInt() else 0xFF626A73.toInt())
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) { navigate(text.toString()); true } else false
            }
        }
        val menu = Button(this).apply { text = "⋮"; textSize = 22f; setTextColor(fg()); background = null; setOnClickListener { showMenu() } }
        first.addView(logo); first.addView(address, LinearLayout.LayoutParams(0, 48, 1f)); first.addView(menu)
        val second = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        second.addView(action("‹") { activeView?.let { if (it.canGoBack()) it.goBack() } })
        second.addView(action("›") { activeView?.let { if (it.canGoForward()) it.goForward() } })
        second.addView(action("↻") { activeView?.reload() })
        second.addView(action("⌂") { createTab(homeUrl, false) })
        tabsButton = action("1") { showTabs() }; second.addView(tabsButton)
        toolbar.addView(first); toolbar.addView(second)
        root.addView(toolbar)
        setContentView(root)
        updateTheme()
    }

    private fun action(label: String, fn: () -> Unit) = Button(this).apply {
        text = label; textSize = 18f; setTextColor(fg()); background = null; minWidth = 44
        setOnClickListener { fn() }
    }

    private fun updateTheme() {
        root.setBackgroundColor(bg()); toolbar.setBackgroundColor(bg())
        address.setTextColor(fg())
        address.setHintTextColor(if (dark) 0xFFB8C0CC.toInt() else 0xFF626A73.toInt())
    }

    private fun createTab(url: String, privateMode: Boolean) {
        val w = WebView(this)
        configure(w, privateMode)
        val t = Tab(w, "New tab", url, privateMode)
        tabs.add(t)
        activate(tabs.lastIndex)
        w.loadUrl(url)
        refreshTabCount()
    }

    private fun configure(w: WebView, privateMode: Boolean) {
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = true
            cacheMode = if (privateMode) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            userAgentString = if (desktop) WebSettings.getDefaultUserAgent(this@MainActivity)
                .replace("Mobile", "Desktop").replace("Android", "X11") else WebSettings.getDefaultUserAgent(this@MainActivity)
        }
        if (Build.VERSION.SDK_INT >= 21) {
            w.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, !privateMode)
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                if (v === activeView) address.setText(url ?: "")
            }
            override fun onPageFinished(v: WebView?, url: String?) {
                val t = tabs.find { it.view === v } ?: return
                t.url = url ?: t.url; t.title = v?.title ?: t.title
                if (v === activeView) address.setText(t.url)
                if (!t.privateMode && t.url.startsWith("http")) {
                    history.remove(t.url); history.add(0, t.url)
                    if (history.size > 500) history.removeAt(history.lastIndex)
                    saveHistory()
                }
            }
            override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                if (uri.scheme == "http" || uri.scheme == "https") return false
                return try { startActivity(Intent(Intent.ACTION_VIEW, uri)); true } catch (_: Exception) { true }
            }
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                if (!blockAds || request == null) return null
                val host = request.url.host?.lowercase() ?: return null
                if (AD_HOSTS.any { host == it || host.endsWith(".$it") }) {
                    return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArray(0).inputStream())
                }
                return null
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(v: WebView?, title: String?) {
                tabs.find { it.view === v }?.title = title ?: "Tab"
            }
            override fun onShowFileChooser(webView: WebView?, callback: ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
                    startActivityForResult(intent, FILE_PICK); true
                } catch (_: Exception) { fileCallback = null; false }
            }
        }
        w.setDownloadListener { url, ua, disposition, mime, _ -> download(url, ua, disposition, mime) }
    }

    private fun activate(index: Int) {
        if (index !in tabs.indices) return
        activeView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        active = index
        val t = tabs[index]
        activeView = t.view
        (t.view.parent as? android.view.ViewGroup)?.removeView(t.view)
        root.addView(t.view, LinearLayout.LayoutParams(-1, 0, 1f))
        address.setText(t.url)
        refreshTabCount()
    }
    private var active = 0
    private fun current() = tabs.getOrNull(active)

    private fun refreshTabCount() { if (::tabsButton.isInitialized) tabsButton.text = tabs.size.toString() }

    private fun navigate(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        val target = when {
            q.startsWith("https://") || q.startsWith("http://") -> q
            q.contains(".") && !q.contains(" ") -> "https://$q"
            else -> searchBase + URLEncoder.encode(q, "UTF-8")
        }
        current()?.let { it.url = target; it.view.loadUrl(target) }
    }

    private fun showTabs() {
        val rows = tabs.mapIndexed { i, t ->
            "${if (i == active) "● " else ""}${if (t.privateMode) "Incognito · " else ""}${t.title.take(30)}\n${t.url.take(58)}"
        }.toMutableList()
        rows.add("+ New tab")
        AlertDialog.Builder(this).setTitle("Tabs (${tabs.size})").setItems(rows.toTypedArray()) { _, n ->
            if (n == tabs.size) createTab(homeUrl, false) else activate(n)
        }.setNeutralButton("Close current") { _, _ -> closeCurrentTab() }.show()
    }

    private fun closeCurrentTab() {
        val t = current() ?: return
        tabs.removeAt(active)
        t.view.stopLoading()
        t.view.loadUrl("about:blank")
        t.view.clearHistory()
        t.view.destroy()
        if (tabs.isEmpty()) createTab(homeUrl, false)
        else activate((active - 1).coerceAtLeast(0))
        refreshTabCount()
        if (tabs.none { it.privateMode }) clearPrivateData()
    }

    private fun clearPrivateData() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    private fun showMenu() {
        val labels = arrayOf("New tab", "New incognito tab", "Add bookmark", "Bookmarks", "History", "Downloads",
            "Desktop site: ${if (desktop) "On" else "Off"}", "Ad blocking: ${if (blockAds) "On" else "Off"}", "Settings")
        AlertDialog.Builder(this).setTitle("Nova Browser").setItems(labels) { _, i ->
            when (i) {
                0 -> createTab(homeUrl, false)
                1 -> createTab(homeUrl, true)
                2 -> addBookmark()
                3 -> showSavedList("Bookmarks", bookmarks.toList())
                4 -> showSavedList("History", history)
                5 -> try { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } catch (_: Exception) { toast("Downloads unavailable") }
                6 -> { desktop = !desktop; prefs.edit().putBoolean("desktop", desktop).apply(); current()?.view?.reload() }
                7 -> { blockAds = !blockAds; prefs.edit().putBoolean("block_ads", blockAds).apply(); toast("Ad blocking ${if (blockAds) "on" else "off"}") }
                8 -> settings()
            }
        }.show()
    }

    private fun addBookmark() {
        val url = current()?.url ?: return
        if (url.startsWith("http")) bookmarks.add(url)
        prefs.edit().putStringSet("bookmarks", bookmarks).apply()
        toast("Bookmark saved")
    }

    private fun showSavedList(title: String, list: List<String>) {
        if (list.isEmpty()) { toast("No $title yet"); return }
        AlertDialog.Builder(this).setTitle(title).setItems(list.map { it.take(90) }.toTypedArray()) { _, i -> createTab(list[i], false) }
            .setPositiveButton("Clear") { _, _ ->
                if (title == "History") { history.clear(); saveHistory() }
                else { bookmarks.clear(); prefs.edit().remove("bookmarks").apply() }
            }.show()
    }

    private fun settings() {
        val choices = arrayOf("Choose search engine", "Set homepage", "Toggle dark mode", "Clear browsing data", "About Nova")
        AlertDialog.Builder(this).setTitle("Settings").setItems(choices) { _, i ->
            when (i) {
                0 -> AlertDialog.Builder(this).setTitle("Search engine")
                    .setItems(arrayOf("Google", "Bing", "DuckDuckGo")) { _, n ->
                        searchBase = when (n) { 1 -> "https://www.bing.com/search?q="; 2 -> "https://duckduckgo.com/?q="; else -> "https://www.google.com/search?q=" }
                        prefs.edit().putString("search", searchBase).apply()
                    }.show()
                1 -> {
                    val input = EditText(this).apply { hint = "https://example.com"; setText(homeUrl); inputType = InputType.TYPE_TEXT_VARIATION_URI }
                    AlertDialog.Builder(this).setTitle("Homepage").setView(input).setPositiveButton("Save") { _, _ ->
                        var value = input.text.toString().trim()
                        if (value.isNotBlank()) { if (!value.startsWith("http")) value = "https://$value"; homeUrl = value; prefs.edit().putString("home", value).apply() }
                    }.setNegativeButton("Cancel", null).show()
                }
                2 -> { dark = !dark; prefs.edit().putBoolean("dark", dark).apply(); updateTheme() }
                3 -> AlertDialog.Builder(this).setTitle("Clear browsing data").setMessage("Clear cookies, website storage, cache, and history?")
                    .setPositiveButton("Clear") { _, _ ->
                        CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush()
                        WebStorage.getInstance().deleteAllData()
                        tabs.forEach { it.view.clearCache(true); it.view.clearFormData() }
                        history.clear(); saveHistory(); toast("Browsing data cleared")
                    }.setNegativeButton("Cancel", null).show()
                4 -> AlertDialog.Builder(this).setTitle("Nova Browser").setMessage("Android WebView-based browser starter. Not affiliated with Google Chrome. Safe browsing reputation checks and full Chromium features are not included.")
                    .setPositiveButton("OK", null).show()
            }
        }.show()
    }

    private fun download(url: String, ua: String, disposition: String, mime: String) {
        try {
            val request = DownloadManager.Request(Uri.parse(url))
            request.setMimeType(mime)
            request.addRequestHeader("User-Agent", ua)
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, URLUtil.guessFileName(url, disposition, mime))
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            toast("Download started")
        } catch (_: Exception) { toast("Download failed to start") }
    }

    private fun saveHistory() { prefs.edit().putString("history", history.take(500).joinToString("\n")).apply() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_PICK) {
            val result = if (resultCode == RESULT_OK) WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
            fileCallback?.onReceiveValue(result); fileCallback = null
        }
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        val w = activeView
        if (w?.canGoBack() == true) w.goBack()
        else if (tabs.size > 1) closeCurrentTab()
        else super.onBackPressed()
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        tabs.forEach { it.view.stopLoading(); it.view.destroy() }
        if (tabs.none { it.privateMode }) clearPrivateData()
        super.onDestroy()
    }

    companion object {
        // Small starter blocklist only; this is not a full filter-list engine.
        private val AD_HOSTS = setOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "adservice.google.com", "adnxs.com", "ads.yahoo.com", "taboola.com",
            "outbrain.com", "scorecardresearch.com"
        )
    }
}
