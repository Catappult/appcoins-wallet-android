package com.asfoundation.wallet.topup.vkPayment

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.appcoins.wallet.billing.AppcoinsBillingBinder
import com.appcoins.wallet.core.analytics.analytics.common.ButtonsAnalytics
import com.appcoins.wallet.core.arch.SingleStateFragment
import com.appcoins.wallet.core.utils.android_common.extensions.getSerializableExtra
import com.appcoins.wallet.core.utils.properties.HostProperties
import com.appcoins.wallet.ui.common.theme.WalletColors.styleguide_dark
import com.appcoins.wallet.ui.widgets.GenericError
import com.appcoins.wallet.ui.widgets.component.Animation
import com.asf.wallet.R
import com.asfoundation.wallet.topup.TopUpPaymentData
import com.asfoundation.wallet.topup.adyen.TopUpNavigator
import com.asfoundation.wallet.ui.webview_payment.WebViewPaymentActivity
import com.wallet.appcoins.core.legacy_base.BasePageViewFragment
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * VK Pay top-up through VK's hosted checkout page, shown in a WebView.
 *
 * The page only tells this screen what to show. The top-up counts as paid when the broker says
 * so, which [VkPaymentTopUpViewModel] learns by polling the transaction status.
 */
@AndroidEntryPoint
class VkPaymentTopUpFragment : BasePageViewFragment(),
  SingleStateFragment<VkPaymentTopUpState, VkPaymentTopUpSideEffect> {

  private val viewModel: VkPaymentTopUpViewModel by viewModels()

  @Inject
  lateinit var navigator: TopUpNavigator

  @Inject
  lateinit var buttonsAnalytics: ButtonsAnalytics
  private val fragmentName = this::class.java.simpleName

  override fun onCreateView(
    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?
  ): View {
    getSerializableExtra<TopUpPaymentData>(PAYMENT_DATA)?.let { viewModel.start(it) }
    return ComposeView(requireContext()).apply { setContent { MainContent() } }
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    viewModel.collectStateAndEvents(lifecycle, viewLifecycleOwner.lifecycleScope)
    val imm =
      requireActivity().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(view.windowToken, 0)
  }

  // The screen is drawn from the state by MainContent.
  override fun onStateChanged(state: VkPaymentTopUpState) = Unit

  override fun onSideEffect(sideEffect: VkPaymentTopUpSideEffect) {
    when (sideEffect) {
      VkPaymentTopUpSideEffect.ShowSuccess -> handleCompletePurchase()
      VkPaymentTopUpSideEffect.Close -> navigator.navigateBack()
    }
  }

  @Composable
  private fun MainContent() {
    val state by viewModel.stateFlow.collectAsState()
    BackHandler { viewModel.onBackPressed() }
    // No padding for the status and navigation bars here: EdgeToEdgeInsets already pads every
    // activity's content for them. If this screen ever draws under a bar, look there first.
    Surface(modifier = Modifier.fillMaxSize(), color = styleguide_dark) {
      when (val screen = state.screen) {
        VkTopUpScreen.Loading,
        VkTopUpScreen.Confirming -> Loading()

        is VkTopUpScreen.Checkout -> Checkout(screen.url)

        VkTopUpScreen.Error -> GenericError(
          message = stringResource(R.string.activity_iab_error_message),
          onSupportClick = { viewModel.launchChat() },
          onTryAgain = { navigator.navigateBack() },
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
  private fun Checkout(url: String) {
    val context = LocalContext.current
    val webView = remember(url) {
      WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = checkoutClient
        // Called on a WebView thread, so the message is handed over to the main thread.
        addJavascriptInterface(
          VkCheckoutBridge { message -> post { viewModel.onCheckoutMessage(message) } },
          BRIDGE_NAME
        )
        loadUrl(url)
      }
    }
    DisposableEffect(webView) { onDispose { webView.destroy() } }
    // Back first walks out of the bank's pages, then leaves the checkout.
    BackHandler { if (webView.canGoBack()) webView.goBack() else viewModel.onBackPressed() }
    AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
  }

  private val checkoutClient = object : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
      val url = request?.url ?: return false
      val scheme = url.scheme?.lowercase() ?: return false
      if (scheme in WebViewPaymentActivity.WEBVIEW_SCHEMES) return false
      // Bank and SBP apps are opened through their own schemes, which the WebView cannot load.
      try {
        startActivity(Intent(Intent.ACTION_VIEW, url))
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
      if (request?.isForMainFrame == true) viewModel.onPageLoadFailed()
    }
  }

  /**
   * The only thing the page can do to the wallet: hand it a string. Every page loaded in this
   * WebView can reach it, a bank's 3-D Secure page included, so it must never be trusted to mean
   * that a payment happened.
   */
  private class VkCheckoutBridge(private val onMessage: (String) -> Unit) {
    @JavascriptInterface
    fun onMessage(message: String?) {
      message?.let(onMessage)
    }
  }

  private fun handleCompletePurchase() {
    val bundle = Bundle().apply {
      putInt(AppcoinsBillingBinder.RESPONSE_CODE, AppcoinsBillingBinder.RESULT_OK)
      putString(TOP_UP_AMOUNT, viewModel.paymentData.fiatValue)
      putString(TOP_UP_CURRENCY, viewModel.paymentData.fiatCurrencyCode)
      putString(BONUS, viewModel.paymentData.bonusValue.toString())
      putString(TOP_UP_CURRENCY_SYMBOL, viewModel.paymentData.fiatCurrencySymbol)
    }
    navigator.popView(bundle)
  }

  companion object {
    const val PAYMENT_DATA = "data"
    internal const val TOP_UP_AMOUNT = "top_up_amount"
    internal const val TOP_UP_CURRENCY = "currency"
    internal const val TOP_UP_CURRENCY_SYMBOL = "currency_symbol"
    internal const val BONUS = "bonus"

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
  }
}
