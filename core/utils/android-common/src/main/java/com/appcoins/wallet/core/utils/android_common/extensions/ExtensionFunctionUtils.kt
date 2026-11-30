package com.appcoins.wallet.core.utils.android_common.extensions

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Base64
import android.view.Window
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.util.WeakHashMap
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 *
 * Class file to create kotlin extension functions
 *
 */

fun BigDecimal.scaleToString(scale: Int): String {
  val format = DecimalFormat("#.##")
  return format.format(this.setScale(scale, RoundingMode.FLOOR))
}

fun Locale.getLanguageAndCountryCodes(sep: String = "-"): String {
  return this.language + sep + this.country
}

inline fun <T> Iterable<T>.sumByBigDecimal(selector: (T) -> BigDecimal): BigDecimal {
  var sum = BigDecimal.ZERO
  for (element in this) {
    sum += selector(element)
  }
  return sum
}

fun <T1 : Any, T2 : Any, R : Any> safeLet(p1: T1?, p2: T2?, block: (T1, T2) -> R?): R? {
  return if (p1 != null && p2 != null) block(p1, p2) else null
}

fun <T1 : Any, T2 : Any, T3 : Any, R : Any> safeLet(
  p1: T1?, p2: T2?, p3: T3?,
  block: (T1, T2, T3) -> R?
): R? {
  return if (p1 != null && p2 != null && p3 != null) block(p1, p2, p3) else null
}

/**
 * Verifies and assigns the nullability of every input value. If at least one of the values is null,
 * it executes the closure function.
 */
inline fun <T : Any> guardLet(vararg elements: T?, closure: () -> Nothing): List<T> {
  return if (elements.all { it != null }) {
    elements.filterNotNull()
  } else {
    closure()
  }
}

/**
 * List by default can only destructure up to 5 components, this lets it go up to 6.
 */
operator fun <T> List<T>.component6() = get(5)

fun String.convertToBase64(): String {
  return Base64.encodeToString(this.toByteArray(), Base64.NO_WRAP)
}

fun String.convertToBase64Url(): String {
  return Base64.encodeToString(
    this.toByteArray(Charsets.UTF_8),
    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
  )
}

/** Percent-encodes a value for use in a URL query string; null becomes empty. */
fun String?.urlEncoded(): String =
  java.net.URLEncoder.encode(this ?: "", "UTF-8").replace("+", "%20")

fun String?.isEmailValid(): Boolean {
  return !this.isNullOrBlank() && android.util.Patterns.EMAIL_ADDRESS.matcher(this)
    .matches()
}

fun String.convertToDate(date: String): Date? {
  val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.getDefault())
  return dateFormat.parse(date)
}

inline fun Fragment.requestPermission(
  permission: String,
  crossinline granted: (permission: String) -> Unit = {},
  crossinline denied: (permission: String) -> Unit = {},
  crossinline explained: (permission: String) -> Unit = {}
) {
  registerForActivityResult(ActivityResultContracts.RequestPermission()) { result ->
    when {
      result -> granted.invoke(permission)
      shouldShowRequestPermissionRationale(permission) -> denied.invoke(permission)
      else -> explained.invoke(permission)
    }
  }.launch(permission)
}

inline fun Context.getActivity(): Activity? {
  var context = this
  while (context is ContextWrapper) {
    if (context is Activity) return context
    context = context.baseContext
  }
  return null
}

// How many live screens asked for FLAG_SECURE on each window: two can overlap during navigation.
private val secureScreens = WeakHashMap<Window, Int>()

/**
 * Keeps this screen out of screenshots, screen recordings and the recents preview while its view
 * exists. Call from onViewCreated on screens that show or take wallet secrets.
 */
fun Fragment.preventScreenshots() {
  viewLifecycleOwner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
    val window = activity?.window ?: return@LifecycleEventObserver
    val delta = when (event) {
      Lifecycle.Event.ON_CREATE -> 1
      Lifecycle.Event.ON_DESTROY -> -1
      else -> return@LifecycleEventObserver
    }
    val count = ((secureScreens[window] ?: 0) + delta).coerceAtLeast(0)
    secureScreens[window] = count
    if (count > 0) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
  })
}
