package com.asfoundation.wallet.util

import com.appcoins.wallet.core.utils.android_common.extensions.urlEncoded
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UrlEncodedTest {

  @Test
  fun `a value cannot add query parameters`() {
    assertEquals("sku%26domain%3Dcom.evil%23x", "sku&domain=com.evil#x".urlEncoded())
  }

  @Test
  fun `ordinary skus and package names are unchanged`() {
    assertEquals("com.appcoins.trivialdrivesample", "com.appcoins.trivialdrivesample".urlEncoded())
    assertEquals("gas_pack-1", "gas_pack-1".urlEncoded())
  }

  @Test
  fun `null is empty and spaces are percent-encoded`() {
    assertEquals("", null.urlEncoded())
    assertEquals("a%20b", "a b".urlEncoded())
  }
}
