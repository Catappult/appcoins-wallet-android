package com.asfoundation.wallet.ui.webview_payment

import java.net.URI

private val TRUSTED_DOMAINS = listOf("aptoide.com", "appcoins.io", "catappult.io")

/**
 * True when [url] is an https page on one of our own domains. The WebView screens attach a
 * JavaScript bridge that can log in and report purchases, so they must only start on our pages.
 * Later navigation (3DS, bank and login pages) is not restricted by this.
 */
fun isTrustedWebUrl(url: String?): Boolean {
  val uri = try {
    URI(url ?: return false)
  } catch (e: Exception) {
    return false
  }
  val host = uri.host?.lowercase() ?: return false
  return uri.scheme.equals("https", ignoreCase = true) &&
      uri.userInfo == null &&
      TRUSTED_DOMAINS.any { host == it || host.endsWith(".$it") }
}
