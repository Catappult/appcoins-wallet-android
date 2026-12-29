package com.asfoundation.wallet.topup.vkPayment

import com.asfoundation.wallet.topup.vkPayment.VkCheckoutEvent.CLOSED
import com.asfoundation.wallet.topup.vkPayment.VkCheckoutEvent.FAILED
import com.asfoundation.wallet.topup.vkPayment.VkCheckoutEvent.PAID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

internal class VkCheckoutMessageTest {

  @Test
  fun `paySuccess means paid`() {
    assertEquals(PAID, parseVkCheckoutMessage("""{"type":"billing","action":"paySuccess"}"""))
  }

  @Test
  fun `closing with status ok means paid`() {
    assertEquals(PAID, parseVkCheckoutMessage("""{"action":"closeWindow","status":"ok"}"""))
  }

  @Test
  fun `payFail means failed`() {
    assertEquals(FAILED, parseVkCheckoutMessage("""{"type":"billing","action":"payFail"}"""))
  }

  @Test
  fun `closing with error or timeout means failed`() {
    assertEquals(FAILED, parseVkCheckoutMessage("""{"action":"closeWindow","status":"error"}"""))
    assertEquals(FAILED, parseVkCheckoutMessage("""{"action":"closeWindow","status":"timeout"}"""))
  }

  @Test
  fun `closing with cancel, an unknown status or none means closed`() {
    assertEquals(CLOSED, parseVkCheckoutMessage("""{"action":"closeWindow","status":"cancel"}"""))
    assertEquals(CLOSED, parseVkCheckoutMessage("""{"action":"closeWindow","status":"later"}"""))
    assertEquals(CLOSED, parseVkCheckoutMessage("""{"action":"closeWindow"}"""))
  }

  @Test
  fun `other actions and anything that is not a message are ignored`() {
    assertNull(parseVkCheckoutMessage("""{"type":"billing","action":"formLoad"}"""))
    assertNull(parseVkCheckoutMessage("""{"type":"billing"}"""))
    assertNull(parseVkCheckoutMessage("""{"action":{"nested":true}}"""))
    assertNull(parseVkCheckoutMessage("""["paySuccess"]"""))
    assertNull(parseVkCheckoutMessage("paySuccess"))
    assertNull(parseVkCheckoutMessage("{not json"))
    assertNull(parseVkCheckoutMessage(""))
  }
}
