package com.appcoins.wallet.feature.walletInfo.data.authentication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

/** The ciphertexts were produced with openssl (AES-256-CBC) and each of the two legacy key/IV pairs. */
class LegacyWalletPasswordsTest {

  private val password = "Tr0ub4dor&3 wallet password"

  @Test
  fun `decrypts an entry written with the first legacy key`() {
    assertEquals(password, LegacyWalletPasswords.decrypt(Base64.getDecoder().decode("ntiDvqkoqu2UxDa77+DCXVQVNroJJScbSzJHSDH1JyU=")))
  }

  @Test
  fun `decrypts an entry written with the second legacy key`() {
    assertEquals(password, LegacyWalletPasswords.decrypt(Base64.getDecoder().decode("47QdNSvQgEI1ycUwPxDN91Pin/gLjgWEBV1/I2CFZMI=")))
  }

  @Test
  fun `fails on data that neither key can decrypt`() {
    assertThrows(Exception::class.java) { LegacyWalletPasswords.decrypt(ByteArray(16) { 7 }) }
  }
}
