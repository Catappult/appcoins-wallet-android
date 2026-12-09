package com.appcoins.wallet.feature.walletInfo.data.authentication

import android.content.Context
import android.preference.PreferenceManager
import android.util.Base64
import android.widget.Toast
import com.appcoins.wallet.core.utils.jvm_common.Logger
import com.appcoins.wallet.feature.walletInfo.data.authentication.KS.ANDROID_KEY_STORE
import dagger.hilt.android.qualifiers.ApplicationContext
import io.reactivex.Completable
import io.reactivex.Single
import java.io.IOException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.util.Enumeration
import java.util.Locale.getDefault
import javax.inject.Inject

class TrustPasswordStore @Inject constructor(
  @ApplicationContext private val context: Context,
  private val logger: Logger
) :
  PasswordStore {
  companion object {
    private val TAG = TrustPasswordStore::class.java.simpleName
    private const val DEFAULT_WALLET = "0x123456789"
    private const val LEGACY_SUFFIX = "-pwd"
  }

  init {
    migrate()
  }

  /**
   * Moves passwords saved by the pre-Android 6 store ("<address>-pwd" preferences) into the
   * Keystore, then deletes the old entry so this runs once per wallet.
   */
  private fun migrate() {
    val pref =
      PreferenceManager.getDefaultSharedPreferences(context)
    for ((key, value) in pref.all) {
      if (!key.endsWith(LEGACY_SUFFIX) || value !is String) continue
      val address = key.removeSuffix(LEGACY_SUFFIX)
      try {
        val password = LegacyWalletPasswords.decrypt(Base64.decode(value, Base64.DEFAULT))
        KS.put(context, address.lowercase(getDefault()), password)
        pref.edit().remove(key).apply()
      } catch (ex: Exception) {
        Toast.makeText(context, "Could not process passwords.", Toast.LENGTH_LONG)
          .show()
        logger.log(TAG, "Failed to migrate a legacy wallet password", ex)
      }
    }
  }

  override fun getPassword(address: String): Single<String> {
    return Single.fromCallable {
      String(KS.get(context, address))
    }
      .onErrorResumeNext { throwable: Throwable? ->
        logError(throwable)
        getPasswordFallBack(address)
      }
  }

  override fun setPassword(address: String, password: String): Completable {
    return Completable.fromAction {
      KS.put(context, address, password)
    }
  }

  override fun generatePassword(): Single<String> {
    return Single.fromCallable {
      val bytes = ByteArray(256)
      val random = SecureRandom()
      random.nextBytes(bytes)
      String(bytes)
    }
  }

  override fun setBackUpPassword(masterPassword: String): Completable {
    return setPassword(DEFAULT_WALLET, masterPassword)
  }

  private fun getPasswordFallBack(walletAddress: String): Single<String> {
    return Single.fromCallable {
      try {
        return@fromCallable String(KS.get(context, DEFAULT_WALLET))
      } catch (ex: Exception) {
        logger.log(TAG, ex.message, ex)
        val exception = ServiceErrorException(
          ServiceErrorException.KEY_STORE_ERROR,
          "Failed to get the password from the store."
        )
        logError(exception)
        throw exception
      }
    }
      .flatMap { password: String ->
        setPassword(walletAddress, password).andThen(
          Single.just(password)
        )
      }
  }

  private fun logError(t: Throwable?) {
    logger.log(TAG, t?.message, t)
    try {
      val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE)
      keyStore.load(null)
      val strBuilder = StringBuilder()
      strBuilder.append("List of alias available in the keystore: ")
      val enumeration: Enumeration<String> = keyStore.aliases()
      while (enumeration.hasMoreElements()) {
        val alias: String = enumeration.nextElement()
        strBuilder.append("[$alias] ")
      }
      logger.log(TAG, strBuilder.toString())
    } catch (e: Exception) {
      when (e) {
        is KeyStoreException -> {
          logger.log(TAG, "Failed to get Android keystore or aliases from keystore", e)
        }

        is CertificateException,
        is IOException,
        is NoSuchAlgorithmException -> {
          logger.log(TAG, "Failed to load keystore", e)
        }

        else -> {
          logger.log(TAG, "Failed for unknown reason", e)
          throw e
        }
      }
    }
  }
}