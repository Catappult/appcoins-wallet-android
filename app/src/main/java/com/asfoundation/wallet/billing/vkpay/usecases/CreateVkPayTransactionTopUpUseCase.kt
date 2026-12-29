package com.asfoundation.wallet.billing.vkpay.usecases

import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.walletservices.WalletService
import com.asf.wallet.BuildConfig
import com.asfoundation.wallet.billing.vkpay.repository.VkPayRepository
import kotlinx.coroutines.rx2.await
import javax.inject.Inject

class CreateVkPayTransactionTopUpUseCase @Inject constructor(
  private val walletService: WalletService,
  private val vkPayRepository: VkPayRepository,
) {

  suspend operator fun invoke(price: VkPrice): VkPayTransaction =
    vkPayRepository.createTransaction(
      price = price,
      // WalletService is RxJava for the whole app, so its answer is awaited here.
      walletAddress = walletService.getWalletAddress().await(),
      packageName = BuildConfig.APPLICATION_ID,
      transactionType = TOP_UP_TRANSACTION_TYPE,
      method = METHOD_VK_PAY,
      hostedCheckout = true,
    )

  private companion object {
    private const val TOP_UP_TRANSACTION_TYPE = "TOPUP"
    private const val METHOD_VK_PAY = "vk_pay"
  }

}