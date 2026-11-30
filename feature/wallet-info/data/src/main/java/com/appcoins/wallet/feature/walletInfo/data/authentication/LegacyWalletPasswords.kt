package com.appcoins.wallet.feature.walletInfo.data.authentication

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Reads wallet passwords saved by the pre-Android 6 password store, so they can be moved to the
 * Android Keystore. That store kept each password in an "<address>-pwd" preference, encrypted
 * with AES/CBC and one of two fixed key/IV pairs.
 *
 * Why the keys are written here in plain text: they are not secrets any more, and hiding them
 * would not make them secret again.
 * - They are the fixed keys of the open-source Trust Wallet password manager this app was forked
 *   from. They used to ship inside `legacy/tn/trustnative.aar` (one pair as Java constants, the
 *   other as plain strings in `libnative-lib.so`), which is in this repository's history and in
 *   every released APK.
 * - They only protect entries written on Android 5 and older. The migration deletes each entry
 *   once its password is in the Keystore, and nothing writes new ones.
 * Keeping them in the code let us drop that prebuilt native library, which Google Play flags for
 * devices with 16 KB memory pages.
 *
 * Do not use these keys for anything new.
 */
internal object LegacyWalletPasswords {

  private val KEYS = listOf(
    "35TheTru5tWa11ets3cr3tK3y377123!" to "8201va0184a0md8i",
    "C0wb0ysR0amIgnite2FiresK1ngApple" to "Creature5Listen!",
  )

  /** Decrypts the Base64-decoded value of a "-pwd" preference. Throws if neither pair fits. */
  fun decrypt(encrypted: ByteArray): String {
    var failure: Exception? = null
    for ((key, iv) in KEYS) {
      try {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
          Cipher.DECRYPT_MODE,
          SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
          IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
      } catch (e: Exception) {
        failure = e
      }
    }
    throw failure ?: IllegalStateException("no legacy keys")
  }
}
