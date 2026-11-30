package com.asfoundation.wallet.recover.use_cases

import android.net.Uri
import android.os.Build
import com.appcoins.wallet.sharedpreferences.BackupRestorePreferencesDataSource
import javax.inject.Inject

/** Folder the file picker should open in: the one the user last saved a backup to, if known. */
class GetFilePathUseCase @Inject constructor(
  private val backupRestorePreferencesDataSource: BackupRestorePreferencesDataSource,
) {
  operator fun invoke(): Uri? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      backupRestorePreferencesDataSource.getChosenUri()
        ?.let { Uri.parse(it) }
    } else {
      null
    }
  }
}
