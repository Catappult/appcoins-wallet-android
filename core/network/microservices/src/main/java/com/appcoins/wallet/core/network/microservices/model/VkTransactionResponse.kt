package com.appcoins.wallet.core.network.microservices.model

import com.google.gson.annotations.SerializedName

data class VkTransactionResponse(
  val uid: String, val hash: String?,
  @SerializedName("reference") val orderReference: String?,
  // The hosted-checkout payload has no status.
  val status: TransactionStatus?,
  val amount: Int?,
  @SerializedName("merchant_id") val merchantId: String?,
  // Hosted-checkout payload: sent instead of hash when the request names a web channel.
  val data: String? = null,
  val signature: String? = null,
)
