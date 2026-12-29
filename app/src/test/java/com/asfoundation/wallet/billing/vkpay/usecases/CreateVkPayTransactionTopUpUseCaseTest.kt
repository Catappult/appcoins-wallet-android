package com.asfoundation.wallet.billing.vkpay.usecases

import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.walletservices.WalletService
import com.asfoundation.wallet.billing.vkpay.repository.VkPayRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.reactivex.Single
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class CreateVkPayTransactionTopUpUseCaseTest {

  @Test
  fun `top-up asks for the hosted checkout`() {
    val hostedCheckout = slot<Boolean>()
    val repository = mockk<VkPayRepository> {
      coEvery {
        createTransaction(
          price = any(), reference = any(), walletAddress = "0xabc", origin = any(),
          packageName = any(), metadata = any(), sku = any(), callbackUrl = any(),
          transactionType = "TOPUP", entityOemId = any(), entityDomain = any(),
          entityPromoCode = any(), userWallet = any(), referrerUrl = any(),
          guestWalletId = any(), method = "vk_pay", email = any(), phone = any(),
          hostedCheckout = capture(hostedCheckout),
        )
      } returns mockk()
    }
    val walletService = mockk<WalletService> {
      every { getWalletAddress() } returns Single.just("0xabc")
    }

    runBlocking {
      CreateVkPayTransactionTopUpUseCase(walletService, repository)(VkPrice("RUB", "100"))
    }

    assertTrue(hostedCheckout.captured)
  }
}
