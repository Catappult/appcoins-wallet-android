package com.asfoundation.wallet.topup.vkPayment

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/** What a message posted by VK's checkout page means for the screen. */
enum class VkCheckoutEvent { PAID, FAILED, CLOSED }

/**
 * Reads a message VK's checkout page posts to its window, such as
 * `{"type":"billing","action":"paySuccess"}`. Anything else gives null.
 *
 * The message comes from a web page, so it is a hint about what to show and never proof of a
 * payment.
 */
fun parseVkCheckoutMessage(message: String): VkCheckoutEvent? {
  val json = try {
    JsonParser.parseString(message)
  } catch (e: JsonParseException) {
    return null
  }
  if (!json.isJsonObject) return null
  val fields = json.asJsonObject
  return when (fields.string("action")) {
    "paySuccess" -> VkCheckoutEvent.PAID
    "payFail" -> VkCheckoutEvent.FAILED
    "closeWindow" -> when (fields.string("status")) {
      "ok" -> VkCheckoutEvent.PAID
      "error", "timeout" -> VkCheckoutEvent.FAILED
      else -> VkCheckoutEvent.CLOSED
    }

    else -> null
  }
}

private fun JsonObject.string(name: String): String? =
  get(name)?.takeIf { it.isJsonPrimitive }?.asString
