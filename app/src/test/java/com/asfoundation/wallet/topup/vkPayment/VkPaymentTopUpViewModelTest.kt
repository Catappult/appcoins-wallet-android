package com.asfoundation.wallet.topup.vkPayment

import com.appcoins.wallet.core.network.microservices.model.Transaction
import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.asfoundation.wallet.billing.vkpay.usecases.CreateVkPayTransactionTopUpUseCase
import com.asfoundation.wallet.home.usecases.DisplayChatUseCase
import com.asfoundation.wallet.onboarding_new_payment.use_cases.GetTransactionStatusUseCase
import com.asfoundation.wallet.topup.TopUpPaymentData
import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.reactivex.Single
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.math.BigDecimal

// The project default is one instance per class, which would share the virtual clock, the
// broker's answer and the still-polling view models of earlier tests.
@TestInstance(TestInstance.Lifecycle.PER_METHOD)
@OptIn(ExperimentalCoroutinesApi::class)
internal class VkPaymentTopUpViewModelTest {

  private val scheduler = TestCoroutineScheduler()
  private val dispatcher = UnconfinedTestDispatcher(scheduler)
  private val collectorScope = CoroutineScope(dispatcher)

  /** What the broker answers when asked for the transaction's status. */
  private var brokerStatus = Transaction.Status.PENDING_SERVICE_AUTHORIZATION
  private var created = checkout(uid = "tx1", url = CHECKOUT_URL)

  /** How the broker answers the request to create the transaction. */
  private var creation: suspend () -> VkPayTransaction = { created }

  private val createTransaction = mockk<CreateVkPayTransactionTopUpUseCase> {
    coEvery { this@mockk.invoke(any()) } coAnswers { creation() }
  }
  private val getTransactionStatus = mockk<GetTransactionStatusUseCase> {
    every { this@mockk.invoke("tx1") } answers { Single.just(transaction(brokerStatus)) }
  }

  private val displayChat = mockk<DisplayChatUseCase>(relaxed = true)

  @BeforeEach
  fun setUp() = Dispatchers.setMain(dispatcher)

  @AfterEach
  fun tearDown() {
    collectorScope.cancel()
    Dispatchers.resetMain()
  }

  @Test
  fun `opens the checkout page the broker returns`() {
    val screen = startedScreen()

    assertEquals(VkTopUpScreen.Checkout(CHECKOUT_URL), screen.viewModel.state.screen)
    assertEquals(emptyList<VkPaymentTopUpSideEffect>(), screen.effects)
  }

  @Test
  fun `the transaction is created with the currency code, not its symbol`() {
    startedScreen()

    coVerify { createTransaction(VkPrice(currency = "RUB", value = "100")) }
  }

  @Test
  fun `shows the error when the broker returns no checkout page`() {
    created = checkout(uid = null, url = null)

    val screen = startedScreen()

    assertEquals(VkTopUpScreen.Error, screen.viewModel.state.screen)
  }

  @Test
  fun `a paid message from the page only shows the waiting screen`() {
    val screen = startedScreen()

    screen.viewModel.onCheckoutMessage(PAY_SUCCESS)
    advance(POLL_INTERVAL_MS)

    assertEquals(VkTopUpScreen.Confirming, screen.viewModel.state.screen)
    assertEquals(emptyList<VkPaymentTopUpSideEffect>(), screen.effects)
  }

  @Test
  fun `success comes from the broker status, with no page message at all`() {
    val screen = startedScreen()

    brokerStatus = Transaction.Status.COMPLETED
    advance(POLL_INTERVAL_MS)

    assertEquals(listOf(VkPaymentTopUpSideEffect.ShowSuccess), screen.effects)
  }

  @Test
  fun `success is reported once`() {
    val screen = startedScreen()

    brokerStatus = Transaction.Status.COMPLETED
    screen.viewModel.onBackPressed()
    advance(10 * POLL_INTERVAL_MS)

    assertEquals(listOf(VkPaymentTopUpSideEffect.ShowSuccess), screen.effects)
  }

  @Test
  fun `the waiting screen gives up when the broker never confirms`() {
    val screen = startedScreen()

    screen.viewModel.onCheckoutMessage(PAY_SUCCESS)
    advance(CONFIRM_TIMEOUT_MS)

    assertEquals(VkTopUpScreen.Error, screen.viewModel.state.screen)
    assertEquals(emptyList<VkPaymentTopUpSideEffect>(), screen.effects)
  }

  @Test
  fun `a failed message shows the error`() {
    val screen = startedScreen()

    screen.viewModel.onCheckoutMessage(PAY_FAIL)
    advance(0)

    assertEquals(VkTopUpScreen.Error, screen.viewModel.state.screen)
    assertEquals(emptyList<VkPaymentTopUpSideEffect>(), screen.effects)
  }

  @Test
  fun `a failed message still ends in success when the payment settled`() {
    val screen = startedScreen()

    brokerStatus = Transaction.Status.COMPLETED
    screen.viewModel.onCheckoutMessage(PAY_FAIL)
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.ShowSuccess), screen.effects)
  }

  @Test
  fun `a page that fails to load shows the error`() {
    val screen = startedScreen()

    screen.viewModel.onPageLoadFailed()
    advance(0)

    assertEquals(VkTopUpScreen.Error, screen.viewModel.state.screen)
  }

  @Test
  fun `cancelling in the page closes the screen`() {
    val screen = startedScreen()

    screen.viewModel.onCheckoutMessage(CLOSE_CANCEL)
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.Close), screen.effects)
  }

  @Test
  fun `back closes the screen when nothing was paid`() {
    val screen = startedScreen()

    screen.viewModel.onBackPressed()
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.Close), screen.effects)
  }

  @Test
  fun `back after paying still ends in success`() {
    val screen = startedScreen()

    brokerStatus = Transaction.Status.COMPLETED
    screen.viewModel.onBackPressed()
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.ShowSuccess), screen.effects)
  }

  @Test
  fun `back while the transaction is still being created closes the screen`() {
    creation = { awaitCancellation() }
    val screen = startedScreen()

    screen.viewModel.onBackPressed()
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.Close), screen.effects)
  }

  @Test
  fun `back on the waiting screen closes it`() {
    val screen = startedScreen()

    screen.viewModel.onCheckoutMessage(PAY_SUCCESS)
    screen.viewModel.onBackPressed()
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.Close), screen.effects)
  }

  @Test
  fun `the page cannot take back a paid message`() {
    val screen = startedScreen()

    screen.viewModel.onCheckoutMessage(PAY_SUCCESS)
    screen.viewModel.onCheckoutMessage(PAY_FAIL)
    screen.viewModel.onCheckoutMessage(CLOSE_CANCEL)
    advance(0)

    assertEquals(VkTopUpScreen.Confirming, screen.viewModel.state.screen)
    assertEquals(emptyList<VkPaymentTopUpSideEffect>(), screen.effects)
  }

  @Test
  fun `back on the error screen closes it`() {
    created = checkout(uid = null, url = null)
    val screen = startedScreen()

    screen.viewModel.onBackPressed()
    advance(0)

    assertEquals(listOf(VkPaymentTopUpSideEffect.Close), screen.effects)
  }

  @Test
  fun `the state carries the transaction, and support chat is opened with it`() {
    val screen = startedScreen()

    screen.viewModel.launchChat()

    assertEquals("tx1", screen.viewModel.state.transactionUid)
    verify { displayChat("tx1") }
  }

  @Test
  fun `a transaction the broker failed shows the error`() {
    val screen = startedScreen()

    brokerStatus = Transaction.Status.FAILED
    advance(POLL_INTERVAL_MS)

    assertEquals(VkTopUpScreen.Error, screen.viewModel.state.screen)
    assertEquals(emptyList<VkPaymentTopUpSideEffect>(), screen.effects)
  }

  @Test
  fun `an open checkout page gives up after the checkout timeout`() {
    val screen = startedScreen()

    advance(CHECKOUT_TIMEOUT_MS)

    assertEquals(VkTopUpScreen.Error, screen.viewModel.state.screen)
  }

  private class Screen(
    val viewModel: VkPaymentTopUpViewModel,
    val effects: List<VkPaymentTopUpSideEffect>
  )

  private fun startedScreen(): Screen {
    val viewModel = VkPaymentTopUpViewModel(
      createVkPayTransactionTopUpUseCase = createTransaction,
      getTransactionStatusUseCase = getTransactionStatus,
      displayChatUseCase = displayChat,
      analytics = mockk(relaxed = true),
      savedStateHandle = SavedStateHandle(mapOf(VkPaymentTopUpFragment.PAYMENT_DATA to PAYMENT_DATA)),
    )
    val effects = mutableListOf<VkPaymentTopUpSideEffect>()
    collectorScope.launch { viewModel.sideEffectsFlow.toList(effects) }
    scheduler.runCurrent()
    return Screen(viewModel, effects)
  }

  private fun advance(millis: Long) {
    scheduler.advanceTimeBy(millis)
    scheduler.runCurrent()
  }

  private companion object {
    const val CHECKOUT_URL = "https://co.vkpay.io/?data=d&merchant_id=1&signature=s"
    const val PAY_SUCCESS = """{"type":"billing","action":"paySuccess"}"""
    const val PAY_FAIL = """{"type":"billing","action":"payFail"}"""
    const val CLOSE_CANCEL = """{"type":"billing","action":"closeWindow","status":"cancel"}"""

    val PAYMENT_DATA = TopUpPaymentData(
      fiatValue = "100",
      fiatCurrencyCode = "RUB",
      selectedCurrencyType = "FIAT",
      bonusValue = BigDecimal.ZERO,
      fiatCurrencySymbol = "₽",
      appcValue = "10",
      transactionType = "TOPUP",
      gamificationLevel = 0,
    )

    fun transaction(status: Transaction.Status) = Transaction(
      uid = "tx1",
      status = status,
      gateway = null,
      hash = null,
      metadata = null,
      orderReference = null,
      price = null,
      type = "TOPUP",
      wallets = null,
    )

    fun checkout(uid: String?, url: String?) = VkPayTransaction(
      uid = uid,
      hash = null,
      status = null,
      amount = null,
      merchantId = "1",
      checkoutUrl = url,
    )
  }
}
