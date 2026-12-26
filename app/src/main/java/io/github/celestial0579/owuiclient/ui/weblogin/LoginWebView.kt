// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.weblogin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import io.github.celestial0579.owuiclient.BuildConfig

/** Callbacks from the hardened login WebView. */
interface LoginWebCallbacks {
    fun shouldOverride(url: String): Boolean
    fun onPageStarted(url: String)
    fun onPageFinished(url: String)
    fun onMainFrameError(url: String)
    fun onSslError()
    fun onProgress(progress: Int)

    /** May a user-opened popup show [url]? Only Open WebUI's identity confirmation qualifies. */
    fun allowPopup(url: String): Boolean

    /** Is [url] on the configured server's origin? */
    fun isServerOrigin(url: String): Boolean

    /** Host shown in the popup, or null when no popup is open. */
    fun onPopupHost(host: String?)
}

/**
 * Login-only WebView: JavaScript and DOM storage on (identity providers and the Open WebUI
 * device-login page are single page apps), no file/content access, no JavaScript interfaces,
 * no mixed content, third-party cookies off, permissions/geolocation/file chooser denied, TLS
 * errors always cancelled, Safe Browsing off (no URL lookups at Google). Never used to render
 * app content.
 *
 * Popups: Open WebUI asks the user to confirm their identity in a popup
 * (`window.open('/oauth/{provider}/reauth')`) when the IdP sign-in is older than a few
 * minutes. One popup is allowed, only from a user gesture, only for that same-origin path,
 * with the same hardening; it is shown above the login page and closed when the page closes
 * it or the server answers with its plain-text confirmation.
 *
 * @param closePopupSeq incrementing it closes an open popup (back button).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginWebView(
    loadUrl: String?,
    loadSeq: Int,
    closePopupSeq: Int,
    callbacks: LoginWebCallbacks,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
            val container = FrameLayout(context)
            val popups = PopupController(container, callbacks)
            val main = newHardenedWebView(context, multipleWindows = true).apply {
                webViewClient = HardenedWebViewClient(callbacks)
                webChromeClient = HardenedChromeClient(callbacks, popups)
                tag = 0
            }
            container.addView(main, matchParent())
            container.tag = PopupState(popups, closePopupSeq)
            container
        },
        update = { container ->
            val main = container.getChildAt(0) as WebView
            val url = loadUrl
            if (url != null && main.tag != loadSeq) {
                main.tag = loadSeq
                main.loadUrl(url)
            }
            val popupState = container.tag as PopupState
            if (popupState.closeSeq != closePopupSeq) {
                popupState.closeSeq = closePopupSeq
                popupState.popups.close()
            }
        },
        onRelease = { container ->
            (container.tag as? PopupState)?.popups?.close()
            val main = container.getChildAt(0) as? WebView
            container.removeAllViews()
            main?.stopLoading()
            main?.destroy()
        },
    )
}

private class PopupState(val popups: PopupController, var closeSeq: Int)

private fun matchParent() = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

@SuppressLint("SetJavaScriptEnabled")
private fun newHardenedWebView(context: Context, multipleWindows: Boolean): WebView =
    WebView(context).apply {
        layoutParams = matchParent()
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            // Popups only from a user gesture (window.open in a click handler).
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(multipleWindows)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            // Off: Safe Browsing would send visited URLs to Google, which the privacy policy rules out.
            safeBrowsingEnabled = false
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        setDownloadListener { _, _, _, _, _ -> /* downloads disabled */ }
    }

/** At most one popup WebView, stacked above the login page in the same container. */
private class PopupController(
    private val container: FrameLayout,
    private val callbacks: LoginWebCallbacks,
) {
    private var popup: WebView? = null
    private var firstPageChecked = false

    fun open(): WebView {
        close()
        firstPageChecked = false
        val child = newHardenedWebView(container.context, multipleWindows = false)
        child.webViewClient = PopupWebViewClient()
        child.webChromeClient = HardenedChromeClient(callbacks, popups = null, onClose = { closeLater(child) })
        container.addView(child, matchParent())
        popup = child
        return child
    }

    fun close() {
        val child = popup ?: return
        popup = null
        container.removeView(child)
        child.stopLoading()
        child.destroy()
        callbacks.onPopupHost(null)
    }

    /** Close from inside a callback of [child]: never destroy a WebView within its own callback. */
    private fun closeLater(child: WebView) {
        container.post { if (popup === child) close() }
    }

    private inner class PopupWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            callbacks.shouldOverride(request.url.toString())

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (view !== popup) return
            if (url == "about:blank") return
            if (!firstPageChecked) {
                firstPageChecked = true
                if (!callbacks.allowPopup(url)) {
                    view.stopLoading()
                    closeLater(view)
                    return
                }
            }
            callbacks.onPopupHost(url.toUri().host)
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view !== popup || !callbacks.isServerOrigin(url)) return
            // Open WebUI ends the confirmation with a plain-text page ("Identity confirmed");
            // closing the popup lets the device-login page continue.
            view.evaluateJavascript(CONFIRMATION_PROBE) { result ->
                val r = result.orEmpty().lowercase()
                if (view === popup && (r.contains("text/plain") || r.contains("identity confirmed"))) {
                    view.evaluateJavascript("window.close()", null)
                    container.postDelayed({ if (view === popup) close() }, CLOSE_FALLBACK_MS)
                }
            }
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            callbacks.onSslError()
        }
    }

    private companion object {
        const val CONFIRMATION_PROBE =
            "(function(){return document.contentType+'|'+(document.body?document.body.innerText.slice(0,200):'');})()"
        const val CLOSE_FALLBACK_MS = 500L
    }
}

private class HardenedWebViewClient(private val callbacks: LoginWebCallbacks) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
        callbacks.shouldOverride(request.url.toString())

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        callbacks.onPageStarted(url)
    }

    override fun onPageFinished(view: WebView, url: String) {
        callbacks.onPageFinished(url)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) callbacks.onMainFrameError(request.url.toString())
    }

    @SuppressLint("WebViewClientOnReceivedSslError")
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        callbacks.onSslError()
    }
}

/**
 * @param popups null for the popup itself (no nested popups).
 * @param onClose called when the page closes its own window (`window.close()`).
 */
private class HardenedChromeClient(
    private val callbacks: LoginWebCallbacks,
    private val popups: PopupController?,
    private val onClose: (() -> Unit)? = null,
) : WebChromeClient() {
    override fun onProgressChanged(view: WebView, newProgress: Int) {
        if (popups != null) callbacks.onProgress(newProgress)
    }

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        val controller = popups ?: return false
        if (!isUserGesture || isDialog) return false
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        transport.webView = controller.open()
        resultMsg.sendToTarget()
        return true
    }

    override fun onCloseWindow(window: WebView) {
        onClose?.invoke()
    }

    override fun onPermissionRequest(request: PermissionRequest) {
        request.deny()
    }

    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
        callback.invoke(origin, false, false)
    }

    override fun onShowFileChooser(
        webView: WebView,
        filePathCallback: ValueCallback<Array<android.net.Uri>>,
        fileChooserParams: FileChooserParams,
    ): Boolean {
        filePathCallback.onReceiveValue(null)
        return true
    }
}
