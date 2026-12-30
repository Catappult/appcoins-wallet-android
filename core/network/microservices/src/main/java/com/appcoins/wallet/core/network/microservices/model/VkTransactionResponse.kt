package com.appcoins.wallet.core.network.microservices.model

import com.google.gson.annotations.SerializedName

/** The broker's payload for VK's hosted checkout page. */
data class VkTransactionResponse(
  val uid: String,
  @SerializedName("merchant_id") val merchantId: String?,
  val data: String?,
  val signature: String?,
)
