package com.asfoundation.wallet.billing.vkpay.repository

import com.appcoins.wallet.core.network.microservices.api.broker.VkPayApi
import com.appcoins.wallet.core.network.microservices.model.VkPayPaymentRequest
import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.network.microservices.model.VkTransactionResponse
import com.appcoins.wallet.core.utils.android_common.RxSchedulers
import com.appcoins.wallet.core.utils.properties.HostProperties
import io.reactivex.Single
import okhttp3.HttpUrl.Companion.toHttpUrl
import retrofit2.HttpException
import javax.inject.Inject

class VkPayRepository @Inject constructor(
  private val vkPayApi: VkPayApi,
  private val rxSchedulers: RxSchedulers,
) {

  // A top-up names only price, wallet, package, type and method. The rest describes an in-app
  // purchase; email and phone are read by the broker for the SDK payload only.
  fun createTransaction(
    price: VkPrice,
    reference: String? = null,
    walletAddress: String,
    origin: String? = null,
    packageName: String?,
    metadata: String? = null,
    sku: String? = null,
    callbackUrl: String? = null,
    transactionType: String,
    entityOemId: String? = null,
    entityDomain: String? = null,
    entityPromoCode: String? = null,
    userWallet: String? = null,
    referrerUrl: String? = null,
    guestWalletId: String? = null,
    method: String?,
    email: String = "",
    phone: String = "",
    hostedCheckout: Boolean = false,
  ): Single<VkPayTransaction> =
    vkPayApi.createTransaction(
      walletAddress = walletAddress,
      vkPayPaymentRequest = VkPayPaymentRequest(
        callbackUrl = callbackUrl,
        domain = packageName,
        metadata = metadata,
        origin = origin,
        sku = sku,
        reference = reference,
        type = transactionType,
        price = price,
        entityOemId = entityOemId,
        entityDomain = entityDomain,
        entityPromoCode = entityPromoCode,
        user = userWallet,
        referrerUrl = referrerUrl,
        guestWalletId = guestWalletId,
        method = method,
        email = email.ifBlank { null },
        phone = phone.ifBlank { null },
        channel = if (hostedCheckout) HOSTED_CHECKOUT_CHANNEL else null,
      )
    )
      .subscribeOn(rxSchedulers.io)
      .map { response: VkTransactionResponse ->
        VkPayTransaction(
          uid = response.uid,
          hash = response.hash,
          status = response.status,
          amount = response.amount,
          merchantId = response.merchantId ?: "0",
          checkoutUrl = checkoutUrl(response),
        )
      }
      .onErrorReturn {
        val httpException = (it as? HttpException)
        val errorCode = httpException?.code()
        val errorContent = httpException?.response()?.errorBody()?.string()
        VkPayTransaction(
          uid = null,
          hash = null,
          status = null,
          amount = null,
          merchantId = errorCode.toString(),
          errorCode = errorContent ?: "",
          errorMessage = null,
        )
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
