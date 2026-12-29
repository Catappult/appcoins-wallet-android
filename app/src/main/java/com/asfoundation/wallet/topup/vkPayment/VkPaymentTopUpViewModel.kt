package com.asfoundation.wallet.topup.vkPayment

import androidx.lifecycle.viewModelScope
import com.appcoins.wallet.core.arch.BaseViewModel
import com.appcoins.wallet.core.arch.SideEffect
import com.appcoins.wallet.core.arch.ViewState
import com.appcoins.wallet.core.network.microservices.model.Transaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.asfoundation.wallet.billing.adyen.PaymentType
import com.asfoundation.wallet.billing.vkpay.usecases.CreateVkPayTransactionTopUpUseCase
import com.asfoundation.wallet.home.usecases.DisplayChatUseCase
import com.asfoundation.wallet.onboarding_new_payment.use_cases.GetTransactionStatusUseCase
import com.asfoundation.wallet.topup.TopUpAnalytics
import com.asfoundation.wallet.topup.TopUpPaymentData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

internal const val POLL_INTERVAL_MS = 5_000L

// VK's checkout page expires after 15 minutes by default, so nothing can settle much later.
internal const val CHECKOUT_TIMEOUT_MS = 20 * 60_000L

// How long the waiting screen stays after the page said the payment went through.
internal const val CONFIRM_TIMEOUT_MS = 2 * 60_000L

sealed class VkTopUpScreen {
  object Loading : VkTopUpScreen()
  data class Checkout(val url: String) : VkTopUpScreen()

  /** The page said the payment went through; waiting for the broker to say the same. */
  object Confirming : VkTopUpScreen()
  object Error : VkTopUpScreen()
}

sealed class VkPaymentTopUpSideEffect : SideEffect {
  object ShowSuccess : VkPaymentTopUpSideEffect()
  object Close : VkPaymentTopUpSideEffect()
}

data class VkPaymentTopUpState(
  val screen: VkTopUpScreen = VkTopUpScreen.Loading
) : ViewState

/**
 * Two sources report on the payment. VK's page posts messages, which are instant but come from a
 * web page, so they only choose what the screen shows. The broker's transaction status is the
 * proof: [VkPaymentTopUpSideEffect.ShowSuccess] is sent only when it says COMPLETED.
 */
@HiltViewModel
class VkPaymentTopUpViewModel @Inject constructor(
  private val createVkPayTransactionTopUpUseCase: CreateVkPayTransactionTopUpUseCase,
  private val getTransactionStatusUseCase: GetTransactionStatusUseCase,
  private val displayChatUseCase: DisplayChatUseCase,
  private val analytics: TopUpAnalytics
) : BaseViewModel<VkPaymentTopUpState, VkPaymentTopUpSideEffect>(VkPaymentTopUpState()) {

  lateinit var paymentData: TopUpPaymentData
    private set

  @Volatile
  private var transactionUid: String? = null

  @Volatile
  private var pollingJob: Job? = null

  @Volatile
  private var confirmTimeoutJob: Job? = null

  // Success, error and close each end the flow, and only the first one counts.
  private val finished = AtomicBoolean(false)

  fun start(paymentData: TopUpPaymentData) {
    // The view is created again on rotation; the transaction must not be.
    if (this::paymentData.isInitialized) return
    this.paymentData = paymentData
    val price = VkPrice(value = paymentData.fiatValue, currency = paymentData.fiatCurrencySymbol)
    createVkPayTransactionTopUpUseCase(price).scopedSubscribe(
      onSuccessAction = { transaction ->
        val uid = transaction.uid
        val url = transaction.checkoutUrl
        if (uid == null || url == null) {
          showError("no_checkout_page")
        } else {
          transactionUid = uid
          setState { copy(screen = VkTopUpScreen.Checkout(url)) }
          startPolling()
        }
      },
      onErrorAction = { showError("no_checkout_page") }
    )
  }

  fun onCheckoutMessage(message: String) {
    // Once the page has had its say, only the broker or the back button moves the screen.
    if (state.screen !is VkTopUpScreen.Checkout) return
    when (parseVkCheckoutMessage(message)) {
      VkCheckoutEvent.PAID -> awaitConfirmation()
      VkCheckoutEvent.FAILED -> checkStatus { showError("page_reported_failure") }
      VkCheckoutEvent.CLOSED -> leave()
      null -> Unit
    }
  }

  fun onPageLoadFailed() {
    if (state.screen !is VkTopUpScreen.Checkout) return
    checkStatus { showError("page_load_failed") }
  }

  fun onBackPressed() = leave()

  fun launchChat() = displayChatUseCase()

  // The page is watched from the moment it opens: a payment can settle without any message
  // from it, for example when the user pays in a bank's app and never comes back to the page.
  private fun startPolling() {
    pollingJob = viewModelScope.launch {
      withTimeoutOrNull<Unit>(CHECKOUT_TIMEOUT_MS) {
        while (true) {
          checkStatus { status -> if (status in FAILED_STATUSES) showError("status_$status") }
          delay(POLL_INTERVAL_MS)
        }
      }
      showError("checkout_timeout")
    }
  }

  private fun awaitConfirmation() {
    setState { copy(screen = VkTopUpScreen.Confirming) }
    confirmTimeoutJob = viewModelScope.launch {
      delay(CONFIRM_TIMEOUT_MS)
      showError("not_confirmed_in_time")
    }
  }

  // The status is checked first, so paying and pressing back straight away still ends in success.
  private fun leave() {
    if (state.screen == VkTopUpScreen.Error) {
      sendSideEffect { VkPaymentTopUpSideEffect.Close }
      return
    }
    checkStatus {
      if (finished.compareAndSet(false, true)) {
        stopWaiting()
        sendSideEffect { VkPaymentTopUpSideEffect.Close }
      }
    }
  }

  /** Asks the broker once. A settled payment ends in success; anything else goes to [otherwise]. */
  private fun checkStatus(otherwise: (Transaction.Status?) -> Unit) {
    val uid = transactionUid ?: return otherwise(null)
    getTransactionStatusUseCase(uid).scopedSubscribe(
      onSuccessAction = { transaction ->
        if (transaction.status == Transaction.Status.COMPLETED) showSuccess()
        else otherwise(transaction.status)
      },
      onErrorAction = { otherwise(null) }
    )
  }

  private fun showSuccess() {
    if (!finished.compareAndSet(false, true)) return
    stopWaiting()
    analytics.sendConfirmationEvent(
      paymentData.appcValue.toDouble(), "top_up", PaymentType.VKPAY.name
    )
    sendSideEffect { VkPaymentTopUpSideEffect.ShowSuccess }
  }

  private fun showError(reason: String) {
    if (!finished.compareAndSet(false, true)) return
    stopWaiting()
    analytics.sendErrorEvent(
      value = paymentData.appcValue.toDouble(),
      paymentMethod = PaymentType.VKPAY.name,
      status = "error",
      errorCode = "",
      errorDetails = reason
    )
    setState { copy(screen = VkTopUpScreen.Error) }
  }

  private fun stopWaiting() {
    pollingJob?.cancel()
    confirmTimeoutJob?.cancel()
  }

  private companion object {
    val FAILED_STATUSES = setOf(
      Transaction.Status.INVALID_TRANSACTION,
      Transaction.Status.FAILED,
      Transaction.Status.CANCELED,
      Transaction.Status.FRAUD
    )
  }
}
