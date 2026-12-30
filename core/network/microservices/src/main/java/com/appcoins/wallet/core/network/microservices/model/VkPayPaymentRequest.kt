package com.appcoins.wallet.core.network.microservices.model

import com.google.gson.annotations.SerializedName

data class VkPayPaymentRequest(
  @SerializedName("domain") val domain: String?,
  @SerializedName("type") val type: String?,
  @SerializedName("price") val price: VkPrice,
  @SerializedName("method") val method: String?,
  // A web channel makes the broker answer with the payload for VK's hosted checkout page.
  @SerializedName("channel") val channel: String,
)

data class VkPrice(
  val currency: String,
  val value: String
)
