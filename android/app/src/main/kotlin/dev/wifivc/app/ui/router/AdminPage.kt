package dev.wifivc.app.ui.router

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import dev.wifivc.app.R
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Screen

/** The router's own page, for everything that this app does not offer. */
@SuppressLint("SetJavaScriptEnabled") // The page does not work without it, and only the router can be opened here.
@Composable
internal fun AdminPage(pages: RouterPages, actions: RouterActions, onBack: () -> Unit) {
    LaunchedEffect(Unit) { actions.openWebPage() }
    Screen(stringResource(R.string.router_admin), onBack, scrolls = false) {
        val page = pages.webPage ?: return@Screen Hint(stringResource(R.string.router_loading))
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !request.url.toString().startsWith(page)
                    }
                    loadUrl(page)
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = WebView::destroy,
        )
    }
}
