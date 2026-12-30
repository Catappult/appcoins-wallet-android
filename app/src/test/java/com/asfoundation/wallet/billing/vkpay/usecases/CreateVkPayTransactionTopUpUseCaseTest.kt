package com.asfoundation.wallet.billing.vkpay.usecases

import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.walletservices.WalletService
import com.asfoundation.wallet.billing.vkpay.repository.VkPayRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class CreateVkPayTransactionTopUpUseCaseTest {

  @Test
  fun `creates a VK Pay top-up for the user's wallet`() {
    val created = VkPayTransaction(uid = "tx1", checkoutUrl = "https://co.vkpay.io/?data=d")
    val repository = mockk<VkPayRepository> {
      coEvery {
        createTransaction(
          price = VkPrice("RUB", "100"), walletAddress = "0xabc", packageName = any(),
          transactionType = "TOPUP", method = "vk_pay",
        )
      } returns created
    }
    val walletService = mockk<WalletService> {
      every { getWalletAddress() } returns Single.just("0xabc")
    }

    val transaction = runBlocking {
      CreateVkPayTransactionTopUpUseCase(walletService, repository)(VkPrice("RUB", "100"))
    }

    assertEquals(created, transaction)
  }
}
