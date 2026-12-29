package com.asfoundation.wallet.topup.vkPayment

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.appcoins.wallet.core.analytics.analytics.common.ButtonsAnalytics
import com.appcoins.wallet.core.utils.properties.HostProperties
import com.appcoins.wallet.ui.common.theme.WalletColors.styleguide_dark
import com.appcoins.wallet.ui.widgets.GenericError
import com.appcoins.wallet.ui.widgets.component.Animation
import com.asf.wallet.R
import com.asfoundation.wallet.ui.webview_payment.WebViewPaymentActivity

/**
 * VK Pay top-up through VK's hosted checkout page. Draws [screen] and reports what happens
 * through the callbacks; it holds no payment state and knows nothing about the view model.
 */
@Composable
fun VkPaymentTopUpScreen(
  screen: VkTopUpScreen,
  onCheckoutMessage: (String) -> Unit,
  onPageLoadFailed: () -> Unit,
  onBack: () -> Unit,
  onSupportClick: () -> Unit,
  onTryAgain: () -> Unit,
  fragmentName: String,
  buttonsAnalytics: ButtonsAnalytics?,
) {
  BackHandler(onBack = onBack)
  // No padding for the status and navigation bars here: EdgeToEdgeInsets already pads every
  // activity's content for them. If this screen ever draws under a bar, look there first.
  Surface(modifier = Modifier.fillMaxSize(), color = styleguide_dark) {
    when (screen) {
      VkTopUpScreen.Loading,
      VkTopUpScreen.Confirming -> Loading()

      is VkTopUpScreen.Checkout -> CheckoutPage(
        url = screen.url,
        onMessage = onCheckoutMessage,
        onLoadFailed = onPageLoadFailed,
        onBack = onBack
      )

      VkTopUpScreen.Error -> GenericError(
        message = stringResource(R.string.activity_iab_error_message),
        onSupportClick = onSupportClick,
        onTryAgain = onTryAgain,
        fragmentName = fragmentName,
        buttonAnalytics = buttonsAnalytics
      )
    }
  }
}

@Composable
private fun Loading() {
  Row(
    modifier = Modifier.fillMaxSize(),
    verticalAlignment = CenterVertically,
    horizontalArrangement = Arrangement.Center
  ) {
    Animation(modifier = Modifier.size(104.dp), animationRes = R.raw.loading_wallet)
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CheckoutPage(
  url: String,
  onMessage: (String) -> Unit,
  onLoadFailed: () -> Unit,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  // The WebView outlives recompositions, so it calls whichever callbacks are current.
  val currentOnMessage by rememberUpdatedState(onMessage)
  val currentOnLoadFailed by rememberUpdatedState(onLoadFailed)
  val webView = remember(url) {
    WebView(context).apply {
      settings.javaScriptEnabled = true
      settings.domStorageEnabled = true
      CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
      webViewClient = CheckoutClient { currentOnLoadFailed() }
      addJavascriptInterface(VkCheckoutBridge { currentOnMessage(it) }, BRIDGE_NAME)
      loadUrl(url)
    }
  }
  DisposableEffect(webView) { onDispose { webView.destroy() } }
  // Back first walks out of the bank's pages, then leaves the checkout.
  BackHandler { if (webView.canGoBack()) webView.goBack() else onBack() }
  AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
}

private class CheckoutClient(private val onLoadFailed: () -> Unit) : WebViewClient() {
  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
    val url = request?.url ?: return false
    val scheme = url.scheme?.lowercase() ?: return false
    if (scheme in WebViewPaymentActivity.WEBVIEW_SCHEMES) return false
    // Bank and SBP apps are opened through their own schemes, which the WebView cannot load.
    try {
      view?.context?.startActivity(Intent(Intent.ACTION_VIEW, url))
    } catch (e: ActivityNotFoundException) {
      // No app for this link: stay on the page, which offers the other ways to pay.
    }
    return true
  }

  override fun onPageFinished(view: WebView?, url: String?) {
    // VK's page reports its result with window.postMessage and knows nothing about the wallet,
    // so the wallet adds the listener that passes those messages to the bridge. The flow can
    // leave for a bank's page and come back, hence on every load of VK's page.
    if (url?.startsWith(HostProperties.VK_PAY_CHECKOUT_URL) == true) {
      view?.evaluateJavascript(MESSAGE_LISTENER_SCRIPT, null)
    }
  }

  override fun onReceivedError(
    view: WebView?,
    request: WebResourceRequest?,
    error: WebResourceError?
  ) {
    if (request?.isForMainFrame == true) onLoadFailed()
  }
}

/**
 * The only thing the page can do to the wallet: hand it a string, on a WebView thread. Every page
 * loaded in this WebView can reach it, a bank's 3-D Secure page included, so it must never be
 * trusted to mean that a payment happened.
 */
private class VkCheckoutBridge(private val onMessage: (String) -> Unit) {
  @JavascriptInterface
  fun onMessage(message: String?) {
    message?.let(onMessage)
  }
}

private const val BRIDGE_NAME = "VkPayBridge"
private val CHECKOUT_ORIGIN = HostProperties.VK_PAY_CHECKOUT_URL.trimEnd('/')
private val MESSAGE_LISTENER_SCRIPT = """
  (function () {
    if (window.__walletVkPayListener) return;
    window.__walletVkPayListener = true;
    window.addEventListener('message', function (event) {
      if (event.origin !== '$CHECKOUT_ORIGIN') return;
      var data = event.data;
      $BRIDGE_NAME.onMessage(typeof data === 'string' ? data : JSON.stringify(data));
    });
  })();
""".trimIndent()
