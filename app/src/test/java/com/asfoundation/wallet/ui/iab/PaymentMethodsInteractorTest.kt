package com.asfoundation.wallet.ui.iab

import com.asfoundation.wallet.billing.googlepay.usecases.FilterValidGooglePayUseCase
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class PaymentMethodsInteractorTest {

  @Test
  fun `the purchase method list does not offer VK Pay`() {
    val inAppPurchaseInteractor = mockk<InAppPurchaseInteractor> {
      every { getPaymentMethods(any(), any(), any()) } returns
          Single.just(listOf(method("credit_card"), method("vk_pay"), method("paypal_v2")))
    }
    val googlePayFilter = mockk<FilterValidGooglePayUseCase> {
      every { this@mockk.invoke(any()) } answers { firstArg() }
    }
    val interactor = PaymentMethodsInteractor(
      mockk(), mockk(), mockk(), inAppPurchaseInteractor, googlePayFilter,
      mockk(), mockk(), mockk(), mockk(), mockk()
    )

    val methods = interactor.getPaymentMethods(mockk(), "1", "EUR").blockingGet()

    assertEquals(listOf("credit_card", "paypal_v2"), methods.map { it.id })
  }

  private fun method(id: String) = PaymentMethod(id, id, "", false, null)
}
