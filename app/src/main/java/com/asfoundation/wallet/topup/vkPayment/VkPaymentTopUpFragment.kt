package com.asfoundation.wallet.topup.vkPayment

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.appcoins.wallet.billing.AppcoinsBillingBinder
import com.appcoins.wallet.core.analytics.analytics.common.ButtonsAnalytics
import com.appcoins.wallet.core.arch.SingleStateFragment
import com.asfoundation.wallet.topup.adyen.TopUpNavigator
import com.wallet.appcoins.core.legacy_base.BasePageViewFragment
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Hosts [VkPaymentTopUpScreen] inside the top-up activity's fragment navigation: it hands the
 * screen the view model's state and does the navigation the view model asks for.
 */
@AndroidEntryPoint
class VkPaymentTopUpFragment : BasePageViewFragment(),
  SingleStateFragment<VkPaymentTopUpState, VkPaymentTopUpSideEffect> {

  private val viewModel: VkPaymentTopUpViewModel by viewModels()

  @Inject
  lateinit var navigator: TopUpNavigator

  @Inject
  lateinit var buttonsAnalytics: ButtonsAnalytics

  override fun onCreateView(
    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?
  ): View = ComposeView(requireContext()).apply {
    setContent {
      val state by viewModel.stateFlow.collectAsState()
      VkPaymentTopUpScreen(
        screen = state.screen,
        onCheckoutMessage = viewModel::onCheckoutMessage,
        onPageLoadFailed = viewModel::onPageLoadFailed,
        onBack = viewModel::onBackPressed,
        onSupportClick = { viewModel.launchChat() },
        onTryAgain = { navigator.navigateBack() },
        fragmentName = this@VkPaymentTopUpFragment::class.java.simpleName,
        buttonsAnalytics = buttonsAnalytics,
      )
    }
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    viewModel.collectStateAndEvents(lifecycle, viewLifecycleOwner.lifecycleScope)
    val imm =
      requireActivity().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(view.windowToken, 0)
  }

  // The screen is drawn from the state by VkPaymentTopUpScreen.
  override fun onStateChanged(state: VkPaymentTopUpState) = Unit

  override fun onSideEffect(sideEffect: VkPaymentTopUpSideEffect) {
    when (sideEffect) {
      VkPaymentTopUpSideEffect.ShowSuccess -> handleCompletePurchase()
      VkPaymentTopUpSideEffect.Close -> navigator.navigateBack()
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
  }
}
