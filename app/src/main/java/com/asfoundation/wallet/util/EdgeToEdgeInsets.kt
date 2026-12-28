package com.asfoundation.wallet.util

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.updatePadding
import com.asf.wallet.R

/**
 * Draws every screen edge-to-edge on every Android version, as Android 15+ does for apps
 * targeting SDK 35+ (Android 16 ignores `windowOptOutEdgeToEdgeEnforcement`), and keeps the old
 * look on top: content padded inside the system bars, and the bars filled with the app's dark
 * bar color instead of the (white) window background.
 *
 * Applied centrally from [com.asfoundation.wallet.App] to every Activity and every
 * bottom-sheet dialog, so individual screens don't each need to handle insets.
 */
object EdgeToEdgeInsets {

  /**
   * Turns on edge-to-edge (the call Play asks for instead of the deprecated bar-color APIs) and
   * pads the Activity's content view by the system-bar, display-cutout and IME insets. The
   * cutout matters in landscape: edge-to-edge lets the window reach under the notch, which the
   * non-edge-to-edge window kept clear of on Android 9-15. The insets are consumed: views below
   * would otherwise pad by them again (Compose `statusBarsPadding()`, the `fitsSystemWindows` that
   * MainActivity's theme inherits from `SplashTheme`).
   */
  fun apply(activity: Activity) {
    val window = activity.window ?: return
    // Transparent / translucent overlay activities (webCheckout, IAB, gamification, custom-tab
    // login, ...) are intentionally drawn edge-to-edge and manage their own layout/insets.
    // Padding or recoloring their window breaks the transparent modal — leave them alone.
    if (activity.hasTransparentWindow()) return
    // Transparent bars with light icons, over the dark bar color (old statusBarColor) below.
    (activity as? ComponentActivity)?.enableEdgeToEdge(
      SystemBarStyle.dark(Color.TRANSPARENT),
      SystemBarStyle.dark(Color.TRANSPARENT)
    )
    window.decorView.setBackgroundColor(
      ContextCompat.getColor(activity, R.color.styleguide_dark)
    )
    val content = activity.findViewById<View>(android.R.id.content) ?: return
    ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
      val bars = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
          WindowInsetsCompat.Type.ime()
      )
      view.updatePadding(
        left = bars.left,
        top = bars.top,
        right = bars.right,
        bottom = bars.bottom
      )
      WindowInsetsCompat.CONSUMED
    }
    // Keyboard animations still reach children with the full, unconsumed insets; Compose then
    // keeps the status-bar inset after the keyboard opens (Top Up's top bar dropped). Stop them here.
    ViewCompat.setWindowInsetsAnimationCallback(
      content,
      object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_STOP) {
        override fun onProgress(
          insets: WindowInsetsCompat,
          runningAnimations: List<WindowInsetsAnimationCompat>
        ) = insets
      }
    )
    content.requestApplyInsets()
  }

  /**
   * Stops a bottom-sheet dialog's content from padding itself by the system-bar insets. The sheet
   * is a separate window, so it is not covered by [apply] on the host Activity.
   *
   * The sheet itself is already kept clear of the navigation bar and the keyboard by Material's
   * BottomSheetDialog (`paddingBottomSystemWindowInsets`), so adding the inset here as well
   * doubled it on Android 16+: a gap under the CTA, and with the keyboard open the sheet grew
   * past the top of the screen. What is still needed is to consume the insets: MainActivity's
   * theme inherits `android:fitsSystemWindows=true` from `SplashTheme`, so every child view
   * would otherwise pad itself by the full system-bar insets again (stretching the sheet and
   * collapsing fixed-height views like buttons).
   */
  fun applyToBottomSheet(view: View) {
    ViewCompat.setOnApplyWindowInsetsListener(view) { _, _ -> WindowInsetsCompat.CONSUMED }
    view.requestApplyInsets()
  }

  /**
   * True when the Activity's theme uses a translucent window or a transparent [windowBackground]
   * (e.g. the `Theme.AppCompat.Transparent.*` overlay themes). Such windows are intentionally
   * edge-to-edge and must not be padded or recolored.
   */
  private fun Activity.hasTransparentWindow(): Boolean {
    val attrs = intArrayOf(
      android.R.attr.windowIsTranslucent,
      android.R.attr.windowBackground
    )
    val typed = theme.obtainStyledAttributes(attrs)
    return try {
      val translucent = typed.getBoolean(0, false)
      val background = typed.getDrawable(1)
      translucent || (background is ColorDrawable && background.color == Color.TRANSPARENT)
    } finally {
      typed.recycle()
    }
  }
}