package com.asfoundation.wallet.billing.vkpay.repository

import com.appcoins.wallet.core.network.microservices.api.broker.VkPayApi
import com.appcoins.wallet.core.network.microservices.model.VkPayPaymentRequest
import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.network.microservices.model.VkTransactionResponse
import com.appcoins.wallet.core.utils.properties.HostProperties
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import javax.inject.Inject

class VkPayRepository @Inject constructor(
  private val vkPayApi: VkPayApi,
) {

  suspend fun createTransaction(
    price: VkPrice,
    walletAddress: String,
    packageName: String?,
    transactionType: String,
    method: String?,
  ): VkPayTransaction = try {
    val response = vkPayApi.createTransaction(
      walletAddress = walletAddress,
      vkPayPaymentRequest = VkPayPaymentRequest(
        domain = packageName,
        type = transactionType,
        price = price,
        method = method,
        channel = HOSTED_CHECKOUT_CHANNEL,
      )
    )
    VkPayTransaction(uid = response.uid, checkoutUrl = checkoutUrl(response))
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    // A failed request is reported as a transaction with no uid.
    VkPayTransaction(uid = null, checkoutUrl = null)
  }

  private fun checkoutUrl(response: VkTransactionResponse): String? {
    val data = response.data ?: return null
    val signature = response.signature ?: return null
    val merchantId = response.merchantId ?: return null
    return HostProperties.VK_PAY_CHECKOUT_URL.toHttpUrl().newBuilder()
      .addQueryParameter("data", data)
      .addQueryParameter("merchant_id", merchantId)
      .addQueryParameter("signature", signature)
      .build()
      .toString()
  }

  private companion object {
    // Any web channel makes the broker return the hosted-checkout payload. This is the one the
    // wallet's own WebView already uses; DOT-413 decides whether top-up gets a dedicated one.
    const val HOSTED_CHECKOUT_CHANNEL = "ANDROID_WALLET_WEBVIEW"
  }

}
