package com.asfoundation.wallet.ui.webview_payment

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri.parse
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.appcoins.wallet.core.utils.android_common.Log
import android.view.autofill.AutofillManager
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import com.appcoins.wallet.billing.AppcoinsBillingBinder
import com.appcoins.wallet.core.analytics.analytics.legacy.BillingAnalytics
import com.appcoins.wallet.core.network.base.interceptors.UserAgentInterceptor
import com.appcoins.wallet.core.utils.jvm_common.Logger
import com.appcoins.wallet.sharedpreferences.CommonsPreferencesDataSource
import com.appcoins.wallet.ui.common.theme.WalletColors.styleguide_blue_webview_payment
import com.appcoins.wallet.ui.common.theme.WalletColors.styleguide_light_grey
import com.appcoins.wallet.ui.widgets.GenericError
import com.asf.wallet.R
import com.asfoundation.wallet.entity.TransactionBuilder
import com.asfoundation.wallet.main.MainActivity
import com.asfoundation.wallet.ui.WebViewResults.RELAUNCH_WEBVIEW
import com.asfoundation.wallet.ui.iab.IabActivity.Companion.RESPONSE_CODE
import com.asfoundation.wallet.ui.iab.IabInteract.Companion.PRE_SELECTED_PAYMENT_METHOD_KEY
import com.asfoundation.wallet.ui.iab.InAppPurchaseInteractor
import com.asfoundation.wallet.ui.webview_payment.models.CloseBehaviorConfig
import com.asfoundation.wallet.ui.webview_payment.models.VerifyFlowWeb
import com.asfoundation.wallet.verification.ui.credit_card.VerificationCreditCardActivity
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

@AndroidEntryPoint
class WebViewPaymentActivity : AppCompatActivity() {

  @Inject
  lateinit var inAppPurchaseInteractor: InAppPurchaseInteractor

  @Inject
  lateinit var analytics: BillingAnalytics

  @Inject
  lateinit var logger: Logger

  private val viewModel: WebViewPaymentViewModel by viewModels()

  @Inject
  @ApplicationContext
  lateinit var context: Context

  @Inject
  lateinit var commonsPreferencesDataSource: CommonsPreferencesDataSource

  lateinit var userAgentInterceptor: UserAgentInterceptor

  private var shouldAllowExternalApps = true

  private var lockCloseView by mutableStateOf(false)
  private var lockBackButton by mutableStateOf(false)
  private val handler = Handler(Looper.getMainLooper())
  private var unlockRunnable: Runnable? = null

  companion object {
    private const val SUCCESS_SCHEMA = "https://wallet.dev.appcoins.io/iap/success"
    private const val RESULT_USER_CANCELED = 1
    const val TRANSACTION_BUILDER = "transactionBuilder"
    const val URL = "url"
    const val TYPE = "type"
    const val SDK_TRANSACTION = "sdkTransaction"
    const val OSP_TRANSACTION = "ospTransaction"
    private val TAG = "WebView"
    // Schemes the WebView loads itself; anything else is a deep link to an external app.
    private val WEBVIEW_SCHEMES = setOf("http", "https", "about", "javascript", "data", "blob", "file")
    val LOGIN_URLS = arrayOf(
      "iap/sign-in",
      "wallet/sign-in",
      "accounts.google.com",
      "/api/auth/google/callback"
    )
  }

  private val url: String by lazy {
    intent.getStringExtra(URL) ?: throw IllegalArgumentException("URL not provided")
  }

  private val transactionBuilder: TransactionBuilder by lazy<TransactionBuilder> {
    intent.getParcelableExtra(TRANSACTION_BUILDER)
      ?: throw IllegalArgumentException("TransactionBuilder not provided")
  }

  private val type: String by lazy {
    intent.getStringExtra(TYPE) ?: throw IllegalArgumentException("Type not provided")
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    PaymentOverlayHandle.register(this)
    // Only our own pages may get the JavaScript bridge.
    if (!isTrustedWebUrl(intent.getStringExtra(URL))) {
      finish()
      return
    }
    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
    overridePendingTransition(R.anim.slide_in_bottom, R.anim.stay)
    setKeyboardListener()
    userAgentInterceptor = UserAgentInterceptor(context, commonsPreferencesDataSource)

    setContent {
      MainContent(url)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    val data = intent.data?.toString().orEmpty()
    // The web is notified here; onResume must not notify it a second time.
    viewModel.runningCustomTab = false
    viewModel.webView?.post { viewModel.webView?.notifyPaymentStateUpdated(data) }
  }

  override fun onResume() {
    super.onResume()
    if (viewModel.isFirstRun) {
      viewModel.isFirstRun = false
    } else {
      if (viewModel.runningCustomTab) {
        viewModel.webView?.loadUrl("javascript:onPaymentStateUpdated()")
        viewModel.runningCustomTab = false
      }
    }
  }

  var isPortraitSpaceForWeb = mutableStateOf(false)
  fun setKeyboardListener() {
    val decorView = window.decorView
    decorView.viewTreeObserver.addOnGlobalLayoutListener {
      val rect = Rect()
      decorView.getWindowVisibleDisplayFrame(rect)
      val ratio = (rect.height() * 0.8f) / rect.width()
      if (ratio > 1.05) {
        isPortraitSpaceForWeb.value = true
      } else {
        isPortraitSpaceForWeb.value = false
      }
    }
  }

  private fun updateCloseBehavior(config: CloseBehaviorConfig) {
    this.lockCloseView = config.lockCloseView
    this.lockBackButton = config.lockBackButton

    unlockRunnable?.let { handler.removeCallbacks(it) }

    if ((config.lockCloseView || config.lockBackButton) && config.timeout > 0) {
      unlockRunnable = Runnable {
        this.lockCloseView = false
        this.lockBackButton = false
      }
      handler.postDelayed(unlockRunnable!!, config.timeout * 1000L)
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  @Composable
  fun MainContent(url: String) {
    Log.d("WebView", "starting url: $url")
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val webView = remember {
      viewModel.webView ?: WebView(context).apply {
        setBackgroundColor(context.resources.getColor(R.color.transparent))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.databaseEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        CookieManager.getInstance().setAcceptCookie(true)

        webViewClient = object : WebViewClient() {
          override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
          ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
              viewModel.onWebViewError()
            }
          }

          override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
          ): Boolean {
            val url = request?.url?.toString()
            if (url.isNullOrEmpty()) return false

            // Non-http schemes (tez://, upi://, phonepe://, paytmmp://, ...) are deep links to
            // external payment apps. They must be handed to Android from any frame: the UPI
            // checkout (TransactBridge) runs in an iframe, and the WebView cannot load them
            // itself (net::ERR_UNKNOWN_URL_SCHEME).
            val scheme = request.url.scheme?.lowercase()
            if (scheme != null && scheme !in WEBVIEW_SCHEMES) {
              if (!shouldAllowExternalApps) return false
              try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
              } catch (e: ActivityNotFoundException) {
                logger.log(TAG, "No app to handle external payment URL: $url", e)
              }
              return true
            }

            // Iframes (e.g. Google sign-in button, reCAPTCHA) must not swap the UA:
            // loadUrl() would load the iframe URL in the main frame and reload the login page.
            if (!request.isForMainFrame) return false

            if (LOGIN_URLS.any { url.contains(it, ignoreCase = true) }) {
              val newUa = buildUA()
              if (settings.userAgentString != newUa) {
                settings.userAgentString = newUa
                loadUrl(url)
                return true
              }
            } else {
              val defaultUa = WebSettings.getDefaultUserAgent(context)
              if (settings.userAgentString != defaultUa) {
                settings.userAgentString = defaultUa
                loadUrl(url)
                return true
              }
            }

            return false
          }
        }

        addJavascriptInterface(
          WebViewPaymentInterface(
            logger = logger,
            intercomCallback = { viewModel.showSupport() },
            allowExternalAppsCallback = {
              shouldAllowExternalApps = it
            },
            onPurchaseResultCallback = { webResult ->
              viewModel.sendPaymentSuccessEvent(
                webResult?.uid ?: "",
                webResult?.paymentMethod ?: "",
                webResult?.isStoredCard ?: false,
                webResult?.wasCvcRequired ?: false,
                transactionBuilder = transactionBuilder
              )
              viewModel.createSuccessBundleAndFinish(
                type = transactionBuilder.type,
                merchantName = transactionBuilder.domain,
                sku = transactionBuilder.skuId,
                purchaseUid = webResult?.uid ?: "",
                orderReference = webResult?.orderReference ?: "",
                hash = webResult?.hash ?: "",
                paymentMethod = webResult?.paymentMethod ?: "",
                transactionBuilder = transactionBuilder,
                successResult = webResult
              )
            },
            onErrorCallback = { webError ->
              viewModel.sendPaymentErrorEvent(
                errorCode = webError?.errorCode ?: "",
                errorReason = webError?.errorDetails ?: "",
                paymentMethod = webError?.paymentMethod ?: "",
                transactionBuilder = transactionBuilder
              )
            },
            onStartExternalPayment = { deepLink: String? ->
              val intent = CustomTabsIntent.Builder().build()
              intent.launchUrl(getContext(), parse(deepLink))
              viewModel.runningCustomTab = true
            },
            onOpenDeepLink = { deepLink: String? ->
              val intent = Intent(Intent.ACTION_VIEW, parse(deepLink))
              intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
              startActivity(intent)
            },
            openVerifyFlowCallback = { verifyFlow ->
              goToVerify(verifyFlow)
            },
            setPromoCodeCallback = { promoCode ->
              viewModel.setPromoCode(promoCode)
            },
            onLoginCallback = { authToken, safeLogin, email ->
              Log.d(TAG, "onLoginCallback called")
              viewModel.fetchUserKey(
                authToken = authToken,
                email = email?.ifBlank { null },
                type = type,
                transaction = transactionBuilder,
                context = this@WebViewPaymentActivity
              )
            },
            goToUrlCallback = { },
            updateCloseBehaviorCallback = ::updateCloseBehavior
          ),
          "WebViewPaymentInterface"
        )
        loadUrl(url)
        layoutParams = FrameLayout.LayoutParams(
          FrameLayout.LayoutParams.MATCH_PARENT,
          FrameLayout.LayoutParams.MATCH_PARENT
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          val autofillManager = context.getSystemService(AutofillManager::class.java)
          autofillManager?.notifyViewEntered(this)
        } else {
          settings.saveFormData = true
        }
        viewModel.webView = this
      }
    }

    val uiState by viewModel.uiState.collectAsState()
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val webViewWeight = if (isLandscape) 1f else if (isPortraitSpaceForWeb.value) 0.8f else 0.98f

    BackHandler(enabled = !lockBackButton) {
      if (!lockBackButton) finishWithCancel()
    }
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = if (isLandscape) 56.dp else 0.dp)
    ) {
      if (isLandscape) {
        Spacer(
          modifier = Modifier
            .height(36.dp)
            .fillMaxWidth()
            .clickable(enabled = !lockCloseView) { if (!lockCloseView) finishWithCancel() }
        )
      } else {
        Spacer(
          modifier = Modifier
            .fillMaxWidth()
            .weight(if (isPortraitSpaceForWeb.value) 0.2f else 0.02f)
            .clickable(enabled = !lockCloseView) { if (!lockCloseView) finishWithCancel() }
        )
      }
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(16.dp)
          .background(
            color = if (isDarkModeEnabled(context))
              styleguide_blue_webview_payment
            else
              styleguide_light_grey,
            shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
          )
      )
      if (uiState is WebViewPaymentViewModel.UiState.Error) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .weight(webViewWeight)
            .background(styleguide_light_grey)
        ) {
          GenericError(
            message = stringResource(R.string.connection_error_body),
            onSupportClick = { viewModel.showSupport() },
            onTryAgain = {
              viewModel.resetError()
              viewModel.webView?.reload()
            },
            fragmentName = "WebViewPaymentActivity",
            buttonAnalytics = null,
            isDarkTheme = isDarkModeEnabled(context)
          )
        }
      } else {
        AndroidView(
          modifier = Modifier
            .fillMaxWidth()
            .weight(webViewWeight)
            .background(styleguide_light_grey),
          factory = { webView }
        )
      }
      when (val state = uiState) {
        is WebViewPaymentViewModel.UiState.FinishActivity -> finishActivity(state.bundle)
        is WebViewPaymentViewModel.UiState.Finish -> finish()
        is WebViewPaymentViewModel.UiState.FinishWithBundle -> {
          viewModel.sendRevenueEvent(transactionBuilder)
          finish(state.bundle)
        }

        is WebViewPaymentViewModel.UiState.LoadUrl -> {
//          webView.loadUrl(state.url)
          context.restartWebViewPayment(state.url, transactionBuilder, type)
        }

        else -> {}
      }
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    PaymentOverlayHandle.unregister(this)
    unlockRunnable?.let { handler.removeCallbacks(it) }
  }

  fun finishWithCancel(){
    val intent = Intent()
    intent.putExtras(bundleOf(RESPONSE_CODE to RESULT_USER_CANCELED))
    setResult(RESULT_CANCELED, intent)
    finish()
  }

  override fun finish() {
    if (lockCloseView || lockBackButton) return // Prevent finishing if locked
    super.finish()
    overridePendingTransition(R.anim.stay, R.anim.slide_out_bottom)
  }

  fun finish(bundle: Bundle) =
    //This is not the activity finish, but a function to set the result and finish
    if (bundle.getInt(AppcoinsBillingBinder.RESPONSE_CODE) == AppcoinsBillingBinder.RESULT_OK) {
      viewModel.handleBackupNotifications(bundle, context = this)
      viewModel.handlePerkNotifications(bundle, context = this)
    } else {
      Log.i(TAG, "finish bundle: ${bundle.getInt(AppcoinsBillingBinder.RESPONSE_CODE)}")
      finishActivity(bundle)
    }

  private fun finishActivity(data: Bundle) {
    data.remove(PRE_SELECTED_PAYMENT_METHOD_KEY)
    setResult(RESULT_OK, Intent().putExtras(data))
    if (!lockCloseView && !lockBackButton) finish() // Check lock before finishing
  }

  private fun isDarkModeEnabled(context: Context): Boolean {
    return (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
  }

  private fun goToVerify(flow: VerifyFlowWeb) {
    when (flow) {
      VerifyFlowWeb.CREDIT_CARD -> {
        showCreditCardVerification(false)
      }

      VerifyFlowWeb.PAYPAL -> {
        showPayPalVerification()
      }
    }
  }

  fun showCreditCardVerification(isWalletVerified: Boolean) {
    val intent = VerificationCreditCardActivity.newIntent(this, isWalletVerified)
      .apply { intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
    startActivity(intent)
    if (!lockCloseView && !lockBackButton) finish()
  }

  fun showPayPalVerification() {
    val intent = MainActivity.newIntent(
      context = this,
      supportNotificationClicked = false,
      isPayPalVerificationRequired = true
    ).apply { intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
    startActivity(intent)
    if (!lockCloseView && !lockBackButton) finish()
  }

  private fun buildUA(): String {
    return WebSettings.getDefaultUserAgent(context)
      .replace("; wv", "")
      .replace(Regex("""\s*Version/\d+\.\d+\s*"""), "")
      .trim()
  }

  private fun Context.restartWebViewPayment(
    newUrl: String,
    transactionBuilder: TransactionBuilder,
    type: String
  ) {
    val current = this as Activity

    val next = Intent(current, WebViewPaymentActivity::class.java).apply {
      putExtra(URL, newUrl)
      putExtra(TRANSACTION_BUILDER, transactionBuilder)
      putExtra(TYPE, type)

      addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    current.setResult(RELAUNCH_WEBVIEW.code, next)

    current.overridePendingTransition(
      R.anim.slide_in_bottom,
      R.anim.slide_out_bottom
    )

    if (!lockCloseView && !lockBackButton) current.finish()
  }
}
