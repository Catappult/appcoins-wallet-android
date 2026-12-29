package com.asfoundation.wallet.billing.vkpay.repository

import com.appcoins.wallet.core.network.microservices.api.broker.VkPayApi
import com.appcoins.wallet.core.network.microservices.model.VkPayPaymentRequest
import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.network.microservices.model.VkTransactionResponse
import com.asfoundation.wallet.util.FakeSchedulers
import com.google.gson.Gson
import com.google.gson.JsonObject
import io.reactivex.Single
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

internal class VkPayRepositoryTest {

  private val gson = Gson()

  @Test
  fun `hosted checkout request asks the broker for the web payload`() {
    val api = FakeVkPayApi(SDK_RESPONSE)

    create(api, hostedCheckout = true)

    assertEquals("ANDROID_WALLET_WEBVIEW", api.sentBody().get("channel").asString)
  }

  @Test
  fun `sdk request sends no channel`() {
    val api = FakeVkPayApi(SDK_RESPONSE)

    create(api, hostedCheckout = false)

    assertFalse(api.sentBody().has("channel"))
  }

  @Test
  fun `hosted checkout response becomes a percent-encoded co vkpay io url`() {
    val api = FakeVkPayApi("""{"uid":"tx1","data":"a+b/c=","signature":"0f9e","merchant_id":"123"}""")

    val transaction = create(api, hostedCheckout = true)

    assertEquals("tx1", transaction.uid)
    assertEquals(
      "https://co.vkpay.io/?data=a%2Bb%2Fc%3D&merchant_id=123&signature=0f9e",
      transaction.checkoutUrl
    )
  }

  @Test
  fun `sdk response has no checkout url`() {
    val transaction = create(FakeVkPayApi(SDK_RESPONSE), hostedCheckout = false)

    assertEquals("h4sh", transaction.hash)
    assertNull(transaction.checkoutUrl)
  }

  private fun create(api: VkPayApi, hostedCheckout: Boolean): VkPayTransaction {
    val schedulers = FakeSchedulers()
    val observer = VkPayRepository(api, schedulers).createTransaction(
      price = VkPrice("RUB", "100"),
      reference = null,
      walletAddress = "0xabc",
      origin = null,
      packageName = "com.appcoins.wallet",
      metadata = null,
      sku = null,
      callbackUrl = null,
      transactionType = "TOPUP",
      entityOemId = null,
      entityDomain = null,
      entityPromoCode = null,
      userWallet = null,
      referrerUrl = null,
      guestWalletId = null,
      method = "vk_pay",
      email = "",
      phone = "",
      hostedCheckout = hostedCheckout,
    ).test()
    schedulers.testScheduler.triggerActions()
    return observer.assertComplete().values().single()
  }

  /** Answers with the broker's JSON, parsed the way Retrofit's Gson converter parses it. */
  private inner class FakeVkPayApi(private val responseJson: String) : VkPayApi {
    private var request: VkPayPaymentRequest? = null

    /** The request as it goes on the wire. */
    fun sentBody(): JsonObject = gson.toJsonTree(request).asJsonObject

    override fun createTransaction(
      walletAddress: String,
      vkPayPaymentRequest: VkPayPaymentRequest
    ): Single<VkTransactionResponse> {
      request = vkPayPaymentRequest
      return Single.just(gson.fromJson(responseJson, VkTransactionResponse::class.java))
    }

    override fun changeVkTransactionStatusDev(
      transactionUid: String,
      walletAddress: String,
      status: String?
    ): Single<Boolean> = Single.just(true)
  }

  private companion object {
    const val SDK_RESPONSE =
      """{"uid":"tx1","hash":"h4sh","status":"PENDING_SERVICE_AUTHORIZATION","amount":100,"merchant_id":"123"}"""
  }
}
