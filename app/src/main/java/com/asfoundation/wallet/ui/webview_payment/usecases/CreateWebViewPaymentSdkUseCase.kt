package com.asfoundation.wallet.ui.webview_payment.usecases

import com.appcoins.wallet.core.analytics.analytics.IndicativeAnalytics
import com.appcoins.wallet.core.analytics.analytics.partners.AddressService
import com.appcoins.wallet.core.network.base.EwtAuthenticatorService
import com.appcoins.wallet.core.utils.android_common.RxSchedulers
import com.appcoins.wallet.core.utils.android_common.extensions.convertToBase64Url
import com.appcoins.wallet.core.utils.android_common.extensions.urlEncoded
import com.appcoins.wallet.core.utils.properties.HostProperties
import com.appcoins.wallet.core.walletservices.WalletService
import com.appcoins.wallet.feature.changecurrency.data.use_cases.GetCachedCurrencyUseCase
import com.appcoins.wallet.feature.promocode.data.use_cases.GetCurrentPromoCodeUseCase
import com.appcoins.wallet.feature.walletInfo.data.wallet.usecases.GetCountryCodeUseCase
import com.asfoundation.wallet.entity.TransactionBuilder
import com.asfoundation.wallet.ui.iab.InAppPurchaseInteractor
import com.asfoundation.wallet.ui.login.usecases.GenerateWebLoginUrlUseCase
import com.asfoundation.wallet.util.tuples.Octuple
import io.reactivex.Single
import javax.inject.Inject

class CreateWebViewPaymentSdkUseCase @Inject constructor(
  val inAppPurchaseInteractor: InAppPurchaseInteractor,
  val walletService: WalletService,
  val ewtObtainer: EwtAuthenticatorService,
  val getCountryCodeUseCase: GetCountryCodeUseCase,
  val addressService: AddressService,
  val getCurrentPromoCodeUseCase: GetCurrentPromoCodeUseCase,
  val getCachedCurrencyUseCase: GetCachedCurrencyUseCase,
  val analytics: IndicativeAnalytics,
  val generateWebLoginUrlUseCase: GenerateWebLoginUrlUseCase,
  val getEncryptedPrivateKeyUseCase: GetEncryptedPrivateKeyUseCase,
  val getCloudIpUseCase: GetCloudIpUseCase,
  val getCloudCountryCodeUseCase: GetCloudCountryCodeUseCase,
  val rxSchedulers: RxSchedulers,
) {

  val baseWebViewPaymentUrl = HostProperties.WEBVIEW_PAYMENT_URL

  operator fun invoke(
    transaction: TransactionBuilder,
    appVersion: String?,
    hasCustomTab: Boolean,
  ): Single<String> {
    return Single.zip(
      walletService.getAndSignCurrentWalletAddress().subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("wallet_address"),
      ewtObtainer.getEwtAuthenticationNoBearer()
        .subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("ewt"),
      getCountryCodeUseCase().subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("country_code"),
      addressService.getAttribution(transaction.domain ?: "").subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("attribution"),
      getCurrentPromoCodeUseCase().subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("promo_code"),
      getEncryptedPrivateKeyUseCase().subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("encrypted_private_key"),
      Single.fromCallable { getCloudIpUseCase() ?: "" }.subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("cloud_ip"),
      Single.fromCallable { getCloudCountryCodeUseCase() ?: "" }.subscribeOn(rxSchedulers.io)
        .webPaymentUrlStep("cloud_country"),
    ) { walletModel, ewt, country, oemId, promoCode, encrypt, ipCloud, cloudCountry ->
      Octuple(walletModel, ewt, country, oemId, promoCode, encrypt, ipCloud, cloudCountry)
    }
      .map { args ->
        val walletModel = args.first
        val ewt = args.second
        val country = args.third
        val oemId = args.fourth.oemId
        val promoCode = args.fifth
        val encrypt = args.sixth
        val ipCloud = args.seventh
        val cloudCountry = args.eighth

        "$baseWebViewPaymentUrl?" +
            "&country=$country" +
            "&address=${walletModel.address}" +
            "&payment_channel=${generateWebLoginUrlUseCase.mapPaymentChannel()}" +
            "&token=${ewt}" +
            "&origin=BDS" +
            "&product=${transaction.skuId.urlEncoded()}" +
            "&domain=${transaction.domain.urlEncoded()}" +
            "&type=${transaction.type.urlEncoded()}" +
            "&is_cct=$hasCustomTab" +
            "&oem_id=${oemId ?: ""}" +
            "&reference=${
              (transaction.orderReference ?: "").convertToBase64Url()
            }" +
            "&promo_code=${promoCode.code.urlEncoded()}" +
            "&guest_id=${transaction.guestId.urlEncoded()}" +
            "&metadata=${
              (transaction.payload ?: "").convertToBase64Url()
            }" +
            "&period=${transaction.subscriptionPeriod.urlEncoded()}" +
            "&trial_period=${transaction.trialPeriod.urlEncoded()}" +
            "&version=${appVersion ?: ""}" +
            "&currency=".plus(if (getCachedCurrencyUseCase().equals("null")) "" else getCachedCurrencyUseCase()) +
            "&user_props=${analytics.getIndicativeSuperProperties().convertToBase64Url()}" +
            (if (ipCloud.isNotBlank()) "&ip_cloud_gaming=$ipCloud" else "") +
            (if (cloudCountry.isNotBlank()) "&country_cloud_gaming=$cloudCountry" else "") +
            (if (generateWebLoginUrlUseCase.isCloudGaming()) {
              "&user=${encrypt}"
            } else "")
      }
      .webPaymentUrlStep("assemble_url")
  }

}
