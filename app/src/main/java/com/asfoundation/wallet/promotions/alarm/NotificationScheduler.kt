package com.asfoundation.wallet.promotions.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.reactivex.Completable
import java.util.Date
import javax.inject.Inject

class NotificationScheduler @Inject constructor(
  @ApplicationContext private val context: Context,
  private val alarmManager: AlarmManager,
  private val stringToIntConverter: StringToIntConverter,
) {

  fun scheduleNotification(
    walletAddress: String,
    date: Date?,
    vipReferralCode: String,
  ) = Completable.create { emitter ->
    val scheduleDate = date.takeIf { it != null } ?: return@create emitter.onComplete()

    val pendingIntent = PendingIntent.getBroadcast(
      context,
      stringToIntConverter.getStringId(walletAddress),
      PromotionBroadcastReceiver.createPendingIntent(context, vipReferralCode),
      // Immutable: the extras are set here and nothing needs to fill the intent in later.
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    alarmManager.setAndAllowWhileIdle(
      AlarmManager.RTC_WAKEUP,
      scheduleDate.time,
      pendingIntent
    )

    emitter.onComplete()
  }
}
