package com.hubme.player.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.hubme.player.Graph
import com.hubme.player.data.tr

/**
 * Вход в YouTube: страница Google в окне приложения. Пароль вводится на странице Google — приложение его не видит и
 * не хранит. Как только вход выполнен, берём cookies youtube.com, прячем их в зашифрованное хранилище (Android Keystore)
 * и стираем из памяти окна.
 */
class LoginActivity : ComponentActivity() {
    private var web: WebView? = null
    private var done = false
    private var status by mutableStateOf<String?>(null)
    private var site by mutableStateOf("accounts.google.com")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val cm = CookieManager.getInstance()
        if (savedInstanceState == null) cm.removeAllCookies(null)
        Graph.prefs.put(OPEN, true); alive = true
        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            setBackgroundColor(android.graphics.Color.parseColor("#121417"))
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    if (allowed(req.url.scheme, req.url.host, req.isForMainFrame)) return false
                    // «Справка» и прочее — в браузере: в окне, где просят пароль, только страницы входа
                    if (req.isForMainFrame && req.hasGesture() && req.url.scheme == "https") runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, req.url)) }
                    return true
                }
                override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) { Uri.parse(url).host?.let { site = it } }
                override fun onPageFinished(view: WebView, url: String) { check(url) }
            }
            loadUrl(LOGIN)
        }
        web = wv
        setContent {
            HubmeTheme(dark = Ui.theme != "light") {
                val h = hx
                Column(Modifier.fillMaxSize().background(h.page)) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Вход в YouTube"), style = T.h2, color = h.ink)
                            Text(status ?: tr("Пароль вводится на странице Google — приложение его не видит"), style = T.small, color = h.faint, maxLines = 1)
                        }
                        IconBtn(Lucide.X, tr("Закрыть"), { finish() })
                    }
                    // адрес страницы — как в браузере: видно, что это Google
                    Text(site, style = T.meta, color = h.ink2, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.StartEllipsis, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                    Box(Modifier.weight(1f).navigationBarsPadding().imePadding()) { AndroidView({ wv }, Modifier.fillMaxSize()) }
                }
            }
        }
    }

    private fun check(url: String) {
        if (done) return
        val host = Uri.parse(url).host ?: return
        if (!(host == "youtube.com" || host.endsWith(".youtube.com"))) return
        val c = CookieManager.getInstance().getCookie("https://www.youtube.com") ?: return
        if (Graph.account.saveFromHeader(c)) {
            done = true
            status = tr("Вход выполнен")
            Graph.repo.onLoginChanged()
            Graph.engine.flash(tr("Вход в YouTube выполнен"))
            finish()
        }
    }

    override fun onDestroy() {
        // в окне входа cookies не остаются: только в зашифрованном хранилище приложения
        // (окно пересоздаёт система — не стираем: вход начинался бы заново)
        if (isFinishing) {
            web?.clearCache(true)
            wipe()
        }
        alive = false
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        private const val OPEN = "loginOpen"
        private var alive = false
        private fun wipe() {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            Graph.prefs.put(OPEN, false)
        }
        /** вход оборвался вместе с приложением: cookies Google остались в окне входа — стереть при следующем открытии */
        fun wipeLeft() { if (!alive && Graph.prefs.get(OPEN, false)) runCatching { wipe() } }

        private val SIGN = Regex("^(accounts|consent|myaccount|gds|families|www)\\.google\\.(com|[a-z]{2}|com?\\.[a-z]{2})$")
        /** само окно — только страницы входа Google и YouTube; вставки внутри них (проверка «я не робот») — с серверов Google */
        fun allowed(scheme: String?, host: String?, main: Boolean): Boolean {
            if (scheme != "https" || host == null) return false
            if (SIGN.matches(host) || host == "youtube.com" || host.endsWith(".youtube.com")) return true
            return !main && (host.endsWith(".google.com") || host.endsWith(".gstatic.com") || host.endsWith(".googleusercontent.com") || host.endsWith(".recaptcha.net"))
        }

        private val LOGIN get() = "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true&hl=${com.hubme.player.data.Lang.code}" +
            "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Dm%26hl%3D${com.hubme.player.data.Lang.code}%26next%3Dhttps%253A%252F%252Fm.youtube.com%252F"
    }
}
