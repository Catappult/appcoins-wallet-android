package com.asfoundation.wallet.onboarding_new_payment.use_cases

import com.appcoins.wallet.bdsbilling.repository.BdsRepository
import com.appcoins.wallet.core.analytics.analytics.partners.AttributionEntity
import com.appcoins.wallet.core.analytics.analytics.partners.PartnerAddressService
import com.appcoins.wallet.core.network.microservices.model.Gateway
import com.appcoins.wallet.core.network.microservices.model.PaymentMethodEntity
import com.appcoins.wallet.core.network.microservices.model.Value
import com.asfoundation.wallet.billing.googlepay.usecases.FilterValidGooglePayUseCase
import com.asfoundation.wallet.onboarding.CachedTransaction
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal

internal class GetFirstPaymentMethodsUseCaseTest {

  @Test
  fun `the first-payment method list does not offer VK Pay`() {
    val bdsRepository = mockk<BdsRepository> {
      every {
        getPaymentMethods(any(), any(), any(), any(), any(), any(), any(), any())
      } returns Single.just(mutableListOf(entity("credit_card"), entity("vk_pay")))
      every { replaceAppcPricesToOriginalPrices(any(), any(), any()) } answers { firstArg() }
    }
    val partnerAddressService = mockk<PartnerAddressService> {
      every { getAttribution(any()) } returns Single.just(AttributionEntity())
    }
    val googlePayFilter = mockk<FilterValidGooglePayUseCase> {
      every { this@mockk.invoke(any()) } answers { firstArg() }
    }
    val useCase =
      GetFirstPaymentMethodsUseCase(bdsRepository, partnerAddressService, googlePayFilter)

    val methods = useCase(TRANSACTION).blockingGet()

    assertEquals(listOf("credit_card"), methods.map { it.id })
  }

  private fun entity(id: String) = PaymentMethodEntity(
    id = id, label = id, iconUrl = "", availability = "AVAILABLE", gateway = Gateway.unknown(),
    async = false, price = Value(BigDecimal.TEN, "EUR"), fee = null, message = null,
  )

  private companion object {
    val TRANSACTION = CachedTransaction(
      referrerUrl = null, sku = "sku", packageName = "com.game", callbackUrl = null,
      currency = "EUR", orderReference = null, value = 10.0, signature = null, origin = null,
      type = "INAPP", oemId = null, wsPort = null, sdkVersion = null, metadata = null,
    )
  }
}
