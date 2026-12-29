package com.asfoundation.wallet.topup.vkPayment

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.appcoins.wallet.core.arch.NewBaseViewModel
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.await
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
  val screen: VkTopUpScreen = VkTopUpScreen.Loading,
  /** The broker's transaction, from the moment it exists. Support chat is opened with it. */
  val transactionUid: String? = null,
) : ViewState

/**
 * Two sources report on the payment. VK's page posts messages, which are instant but come from a
 * web page, so they only choose what the screen shows. The broker's transaction status is the
 * proof: [VkPaymentTopUpSideEffect.ShowSuccess] is sent only when it says COMPLETED.
 *
 * The only thing that changes over time is the immutable [VkPaymentTopUpState] in the state
 * flow. The whole checkout is one coroutine, started once in [init]: the polling and the timeouts
 * are its children, and the first [Outcome] ends the flow and cancels them.
 */
@HiltViewModel
class VkPaymentTopUpViewModel @Inject constructor(
  private val createVkPayTransactionTopUpUseCase: CreateVkPayTransactionTopUpUseCase,
  private val getTransactionStatusUseCase: GetTransactionStatusUseCase,
  private val displayChatUseCase: DisplayChatUseCase,
  private val analytics: TopUpAnalytics,
  savedStateHandle: SavedStateHandle,
) : NewBaseViewModel<VkPaymentTopUpState, VkPaymentTopUpSideEffect>(VkPaymentTopUpState()) {

  val paymentData: TopUpPaymentData =
    requireNotNull(savedStateHandle.get<TopUpPaymentData>(VkPaymentTopUpFragment.PAYMENT_DATA))

  // What the page and the user report, from whichever thread it happens on. The checkout
  // coroutine is the only reader.
  private val signals = Channel<Signal>(Channel.BUFFERED)

  init {
    viewModelScope.launch {
      when (val outcome = checkout().first()) {
        Outcome.Paid -> {
          analytics.sendConfirmationEvent(
            paymentData.appcValue.toDouble(), "top_up", PaymentType.VKPAY.name
          )
          sendSideEffect { VkPaymentTopUpSideEffect.ShowSuccess }
        }

        Outcome.Left -> sendSideEffect { VkPaymentTopUpSideEffect.Close }

        is Outcome.Failed -> {
          analytics.sendErrorEvent(
            value = paymentData.appcValue.toDouble(),
            paymentMethod = PaymentType.VKPAY.name,
            status = "error",
            errorCode = "",
            errorDetails = outcome.reason
          )
          setState { copy(screen = VkTopUpScreen.Error) }
          awaitBack()
          sendSideEffect { VkPaymentTopUpSideEffect.Close }
        }
      }
    }
  }

  // The message is parsed here, on the WebView thread that delivers it.
  fun onCheckoutMessage(message: String) {
    when (parseVkCheckoutMessage(message)) {
      VkCheckoutEvent.PAID -> signals.trySend(Signal.PAID)
      VkCheckoutEvent.FAILED -> signals.trySend(Signal.FAILED)
      VkCheckoutEvent.CLOSED -> signals.trySend(Signal.CLOSED)
      null -> Unit
    }
  }

  fun onPageLoadFailed() {
    signals.trySend(Signal.LOAD_FAILED)
  }

  fun onBackPressed() {
    signals.trySend(Signal.BACK)
  }

  fun launchChat() = displayChatUseCase(state.transactionUid)

  private fun checkout(): Flow<Outcome> = channelFlow {
    // Until the page is open, back is the only thing that can happen.
    val earlyBack = launch {
      awaitBack()
      send(Outcome.Left)
    }
    val price = VkPrice(value = paymentData.fiatValue, currency = paymentData.fiatCurrencySymbol)
    val transaction = orNull { createVkPayTransactionTopUpUseCase(price) }
    earlyBack.cancelAndJoin()

    val uid = transaction?.uid
    val url = transaction?.checkoutUrl
    if (uid == null || url == null) {
      send(Outcome.Failed("no_checkout_page"))
    } else {
      setState { copy(screen = VkTopUpScreen.Checkout(url), transactionUid = uid) }
      merge(brokerOutcomes(uid), pageOutcomes(uid)).collect { send(it) }
    }
  }

  // The broker is asked from the moment the page opens: a payment can settle without any message
  // from the page, for example when the user pays in a bank's app and never comes back to it.
  private fun brokerOutcomes(uid: String): Flow<Outcome> = merge(
    flow {
      while (true) {
        emit(statusOf(uid))
        delay(POLL_INTERVAL_MS)
      }
    }.mapNotNull { status ->
      when (status) {
        Transaction.Status.COMPLETED -> Outcome.Paid
        in FAILED_STATUSES -> Outcome.Failed("status_$status")
        else -> null
      }
    },
    flow {
      delay(CHECKOUT_TIMEOUT_MS)
      emit(Outcome.Failed("checkout_timeout"))
    }
  )

  private fun pageOutcomes(uid: String): Flow<Outcome> = channelFlow {
    for (signal in signals) {
      when (signal) {
        Signal.PAID -> {
          setState { copy(screen = VkTopUpScreen.Confirming) }
          launch {
            delay(CONFIRM_TIMEOUT_MS)
            send(Outcome.Failed("not_confirmed_in_time"))
          }
          // Once the page has said "paid", only the broker or the back button moves the screen.
          awaitBack()
          send(settledOr(uid, Outcome.Left))
        }

        Signal.FAILED -> send(settledOr(uid, Outcome.Failed("page_reported_failure")))
        Signal.LOAD_FAILED -> send(settledOr(uid, Outcome.Failed("page_load_failed")))
        Signal.CLOSED, Signal.BACK -> send(settledOr(uid, Outcome.Left))
      }
    }
  }

  // The status is asked first, so paying and pressing back straight away still ends in success.
  private suspend fun settledOr(uid: String, otherwise: Outcome): Outcome =
    if (statusOf(uid) == Transaction.Status.COMPLETED) Outcome.Paid else otherwise

  private suspend fun statusOf(uid: String): Transaction.Status? =
    orNull { getTransactionStatusUseCase(uid).await().status }

  private suspend fun awaitBack() {
    signals.receiveAsFlow().first { it == Signal.BACK }
  }

  // A failed request is "no answer"; a cancelled coroutine must stay cancelled.
  private suspend fun <T> orNull(block: suspend () -> T): T? = try {
    block()
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    null
  }

  private enum class Signal { PAID, FAILED, LOAD_FAILED, CLOSED, BACK }

  private sealed class Outcome {
    object Paid : Outcome()
    object Left : Outcome()
    data class Failed(val reason: String) : Outcome()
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
