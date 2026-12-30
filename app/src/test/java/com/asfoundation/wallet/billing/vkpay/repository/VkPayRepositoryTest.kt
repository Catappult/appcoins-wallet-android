package com.asfoundation.wallet.billing.vkpay.repository

import com.appcoins.wallet.core.network.microservices.api.broker.VkPayApi
import com.appcoins.wallet.core.network.microservices.model.VkPayPaymentRequest
import com.appcoins.wallet.core.network.microservices.model.VkPayTransaction
import com.appcoins.wallet.core.network.microservices.model.VkPrice
import com.appcoins.wallet.core.network.microservices.model.VkTransactionResponse
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response

internal class VkPayRepositoryTest {

  private val gson = Gson()

  @Test
  fun `the request asks the broker for the hosted checkout payload and nothing else`() {
    val api = FakeVkPayApi(HOSTED_RESPONSE)

    create(api)

    assertEquals(
      gson.fromJson(
        """{"domain":"com.appcoins.wallet","type":"TOPUP","price":{"currency":"RUB","value":"100"},
          |"method":"vk_pay","channel":"ANDROID_WALLET_WEBVIEW"}""".trimMargin(),
        JsonObject::class.java
      ),
      api.sentBody()
    )
  }

  @Test
  fun `the response becomes a percent-encoded co vkpay io url`() {
    val transaction = create(FakeVkPayApi(HOSTED_RESPONSE))

    assertEquals("tx1", transaction.uid)
    assertEquals(
      "https://co.vkpay.io/?data=a%2Bb%2Fc%3D&merchant_id=123&signature=0f9e",
      transaction.checkoutUrl
    )
  }

  @Test
  fun `a response without the checkout payload has no checkout url`() {
    val transaction = create(FakeVkPayApi("""{"uid":"tx1","merchant_id":"123"}"""))

    assertEquals("tx1", transaction.uid)
    assertNull(transaction.checkoutUrl)
  }

  @Test
  fun `a broker error becomes a transaction with no uid`() {
    val error = HttpException(Response.error<Any>(400, """{"code":"Body.Invalid"}""".toResponseBody()))

    val transaction = create(FakeVkPayApi(HOSTED_RESPONSE, failure = error))

    assertNull(transaction.uid)
    assertNull(transaction.checkoutUrl)
  }

  private fun create(api: VkPayApi): VkPayTransaction = runBlocking {
    VkPayRepository(api).createTransaction(
      price = VkPrice("RUB", "100"),
      walletAddress = "0xabc",
      packageName = "com.appcoins.wallet",
      transactionType = "TOPUP",
      method = "vk_pay",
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
  }

  private companion object {
    const val HOSTED_RESPONSE =
      """{"uid":"tx1","data":"a+b/c=","signature":"0f9e","merchant_id":"123"}"""
  }
}
