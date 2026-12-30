package com.appcoins.wallet.core.network.microservices.model

/** Both are null when the transaction could not be created. */
data class VkPayTransaction(
  val uid: String?,
  val checkoutUrl: String?,
)
