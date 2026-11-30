package com.asfoundation.wallet.ui.webview_payment

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TrustedWebUrlTest {

  @Test
  fun `the pages the app opens are trusted`() {
    listOf(
      "https://developers.catappult.io/iap?product=gas&domain=com.game",
      "https://wallet.dev.appcoins.io/iap?token=abc",
      "https://wallet.aptoide.com/en/wallet/sign-in",
      "https://wallet.dev.aptoide.com/gamification-value-prop",
    ).forEach { assertTrue(isTrustedWebUrl(it), it) }
  }

  @Test
  fun `other hosts and schemes are rejected`() {
    listOf(
      null,
      "",
      "not a url",
      "http://wallet.aptoide.com/en/wallet/sign-in",
      "https://evil.com/iap",
      "https://aptoide.com.evil.com/iap",
      "https://evilaptoide.com/iap",
      "https://wallet.aptoide.com@evil.com/iap",
      "javascript:alert(1)",
      "file:///data/data/com.appcoins.wallet/shared_prefs/x.xml",
    ).forEach { assertFalse(isTrustedWebUrl(it), it.toString()) }
  }
}
