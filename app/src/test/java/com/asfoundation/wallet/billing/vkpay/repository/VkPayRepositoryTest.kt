package com.asfoundation.wallet.billing.vkpay.repository

import com.appcoins.wallet.core.network.microservices.api.broker.VkPayApi
import com.appcoins.wallet.core.network.microservices.model.VkPayPaymentRequest
import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.network.microservices.model.VkTransactionResponse
import com.google.gson.Gson
import com.google.gson.JsonObject
import io.reactivex.Single
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response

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
  fun `a top-up request carries no email or phone`() {
    val api = FakeVkPayApi(SDK_RESPONSE)

    create(api, hostedCheckout = true)

    assertFalse(api.sentBody().has("email"))
    assertFalse(api.sentBody().has("phone_number"))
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

  @Test
  fun `a broker error becomes a transaction with no uid that carries the error`() {
    val error = HttpException(Response.error<Any>(400, """{"code":"Body.Invalid"}""".toResponseBody()))

    val transaction = create(FakeVkPayApi(SDK_RESPONSE, failure = error), hostedCheckout = true)

    assertNull(transaction.uid)
    assertEquals("400", transaction.merchantId)
    assertEquals("""{"code":"Body.Invalid"}""", transaction.errorCode)
  }

  private fun create(api: VkPayApi, hostedCheckout: Boolean): VkPayTransaction = runBlocking {
    VkPayRepository(api).createTransaction(
      price = VkPrice("RUB", "100"),
      walletAddress = "0xabc",
      packageName = "com.appcoins.wallet",
      transactionType = "TOPUP",
      method = "vk_pay",
      hostedCheckout = hostedCheckout,
    )
  }

  /** Answers with the broker's JSON, parsed the way Retrofit's Gson converter parses it. */
  private inner class FakeVkPayApi(
    private val responseJson: String,
    private val failure: Exception? = null,
  ) : VkPayApi {
    private var request: VkPayPaymentRequest? = null

    /** The request as it goes on the wire. */
    fun sentBody(): JsonObject = gson.toJsonTree(request).asJsonObject

    override suspend fun createTransaction(
      walletAddress: String,
      vkPayPaymentRequest: VkPayPaymentRequest
    ): VkTransactionResponse {
      request = vkPayPaymentRequest
      failure?.let { throw it }
      return gson.fromJson(responseJson, VkTransactionResponse::class.java)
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
