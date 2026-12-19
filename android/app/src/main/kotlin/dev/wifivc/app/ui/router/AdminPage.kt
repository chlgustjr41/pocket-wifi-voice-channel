package dev.wifivc.app.ui.router

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.wifivc.app.R
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.engine.router.WebPage

/** The router's own page, for everything that this app does not offer. It ends when nobody sees it any more. */
@Composable
internal fun AdminPage(page: WebPage?, actions: RouterActions, onBack: () -> Unit) {
    LifecycleStartEffect(Unit) { onStopOrDispose { actions.closeWebPage() } }
    // Also after a lost connection.
    LifecycleStartEffect(page == null) {
        if (page == null) actions.openWebPage()
        onStopOrDispose {}
    }
    Screen(stringResource(R.string.router_admin), onBack, scrolls = false) {
        if (page == null) Hint(stringResource(R.string.router_loading)) else key(page.url) { Browser(page, Modifier.weight(1f).fillMaxWidth()) }
    }
}

@Composable
private fun Browser(page: WebPage, modifier: Modifier) {
    val context = LocalContext.current
    val browser = remember { browser(context, page) }
    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            // The address is of no use from here on, so nothing may be sent there.
            browser.stopLoading()
            browser.loadUrl("about:blank")
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
    }
    AndroidView(factory = { browser }, modifier = modifier, onRelease = WebView::destroy)
}

@SuppressLint("SetJavaScriptEnabled") // The page does not work without it, and only the router can be opened here.
private fun browser(context: Context, page: WebPage) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !request.url.toString().startsWith(page.url)
    }
    CookieManager.getInstance().setCookie(page.url, page.cookie) { loadUrl(page.url) }
}
