package com.asfoundation.wallet.recover.entry

import com.appcoins.wallet.core.utils.android_common.extensions.preventScreenshots
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import by.kirich1409.viewbindingdelegate.viewBinding
import com.appcoins.wallet.core.arch.SingleStateFragment
import com.appcoins.wallet.core.arch.data.Async
import com.asf.wallet.R
import com.asf.wallet.databinding.RecoverEntryFragmentBinding
import com.asfoundation.wallet.recover.RecoverActivity.Companion.ONBOARDING_LAYOUT
import com.asfoundation.wallet.recover.RecoverActivity.Companion.OPEN_FILE_PICKER
import com.asfoundation.wallet.recover.result.FailedEntryRecover
import com.asfoundation.wallet.recover.result.RecoverEntryResult
import com.asfoundation.wallet.recover.result.SuccessfulEntryRecover
import com.wallet.appcoins.core.legacy_base.BasePageViewFragment
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import androidx.core.net.toUri


@AndroidEntryPoint
class RecoverEntryFragment : BasePageViewFragment(),
  SingleStateFragment<RecoverEntryState, RecoverEntrySideEffect> {

  @Inject
  lateinit var navigator: RecoverEntryNavigator

  private val viewModel: RecoverEntryViewModel by viewModels()
  private val views by viewBinding(RecoverEntryFragmentBinding::bind)

  private lateinit var requestPermissionsLauncher: ActivityResultLauncher<String>
  private lateinit var storageIntentLauncher: ActivityResultLauncher<Intent>
  private var isFromOnboarding = false

  override fun onCreateView(
    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?
  ): View = RecoverEntryFragmentBinding.inflate(inflater).root

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    createLaunchers()
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    preventScreenshots()
    isFromOnboarding = requireArguments().getBoolean(ONBOARDING_LAYOUT, false)
    // The activity content is already padded by the system bar + keyboard insets (EdgeToEdgeInsets);
    // SplashTheme's fitsSystemWindows would make this view pad itself by them again, leaving almost
    // no room for the code field while the keyboard is open.
    ViewCompat.setOnApplyWindowInsetsListener(view) { _, _ -> WindowInsetsCompat.CONSUMED }
    views.recoverWalletOptions.recoverFromFileButton.setOnClickListener { openFilePicker() }
    // Coming from onboarding's "Load from backup" -> "Recover from file": go straight to the picker.
    if (savedInstanceState == null && requireArguments().getBoolean(OPEN_FILE_PICKER, false)) {
      openFilePicker()
    }
    views.recoverWalletButton.setOnClickListener {
      viewModel.handleRecoverClick(
        views.recoverWalletOptions.recoverKeystoreInput.getText().trim()
      )
    }
    views.recoverWalletOptions.recoverKeystoreInput.setHintText(getString(R.string.import_code_here_field))
    views.recoverWalletOptions.recoverKeystoreInput.setRootBackground(
      ContextCompat.getDrawable(
        requireContext(),
        R.drawable.background_card_blue
      )
    )

    views.recoverWalletButton.isEnabled = false
    views.recoverWalletOptions.recoverKeystoreInput.addTextWatcher(object : TextWatcher {
      override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
      override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
      override fun afterTextChanged(s: Editable) {
        views.recoverWalletButton.isEnabled = true
      }
    })
    viewModel.collectStateAndEvents(lifecycle, viewLifecycleOwner.lifecycleScope)
  }

  private fun openFilePicker() {
    // For Android 33 and beyond, the READ_EXTERNAL_STORAGE permission does not work. Though it's
    // still needed for backward compatibility.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      requestPermissionsLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    } else {
      navigator.launchFileIntent(storageIntentLauncher, viewModel.filePath())
    }
  }

  private fun createLaunchers() {
    requestPermissionsLauncher =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
          navigator.launchFileIntent(storageIntentLauncher, viewModel.filePath())
        }
      }
    storageIntentLauncher =
      registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
          result.data?.let {
            viewModel.handleFileChosen(uri = it.data ?: "".toUri())
          }
        }
      }
  }

  override fun onStateChanged(state: RecoverEntryState) {
    handleRecoverEntryState(state.recoverResultAsync)
  }

  override fun onSideEffect(sideEffect: RecoverEntrySideEffect) = Unit

  private fun handleRecoverEntryState(asyncRecoverResult: Async<RecoverEntryResult>) {
    when (asyncRecoverResult) {
      is Async.Uninitialized,
      is Async.Loading -> {
        showLoading()
      }

      is Async.Fail -> {
        handleErrorState(FailedEntryRecover.GenericError(asyncRecoverResult.error.throwable))
      }

      is Async.Success -> {
        handleSuccessState(asyncRecoverResult())
      }
    }
  }

  fun showLoading() {
  }

  private fun handleSuccessState(recoverResult: RecoverEntryResult) {
    when (recoverResult) {
      is SuccessfulEntryRecover -> {
        navigator.navigateToSuccess(isFromOnboarding)
      }

      else -> handleErrorState(recoverResult)
    }
  }

  private fun handleErrorState(recoverResult: RecoverEntryResult) {
    when (recoverResult) {
      is FailedEntryRecover.AlreadyAdded -> {
        views.recoverWalletOptions.recoverKeystoreInput.setError(getString(R.string.error_already_added))
      }

      is FailedEntryRecover.InvalidKeystore -> {
        views.recoverWalletOptions.recoverKeystoreInput.setError(getString(R.string.error_import))
      }

      is FailedEntryRecover.InvalidPassword -> {
        navigator.navigateToRecoverPasswordFragment(
          keystore = recoverResult.keyStore,
          walletBalance = recoverResult.symbol + recoverResult.amount,
          walletAddress = recoverResult.address,
          walletName = recoverResult.name,
          isFromOnboarding
        )
      }

      is FailedEntryRecover.InvalidPrivateKey -> {
        views.recoverWalletOptions.recoverKeystoreInput.setError(getString(R.string.error_import))
      }

      is FailedEntryRecover.GenericError -> {
        views.recoverWalletOptions.recoverKeystoreInput.setError(getString(R.string.error_general))
      }

      else -> return
    }
  }
}