package com.appcoins.wallet.ui.widgets.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.appcoins.wallet.ui.common.R

/** The wallet's loading animation, centred in the space it is given. */
@Composable
fun LoadingAnimation(modifier: Modifier = Modifier.fillMaxSize()) {
  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    Animation(modifier = Modifier.size(104.dp), animationRes = R.raw.loading_wallet)
  }
}

@Composable
fun Animation(
  modifier: Modifier,
  animationRes: Int,
  iterations: Int = Int.MAX_VALUE,
  restartOnPlay: Boolean = true,
  onAnimationEnd: () -> Unit = {}
) {
  val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(animationRes))
  val animationState = animateLottieCompositionAsState(
    composition = composition,
    iterations = iterations,
    restartOnPlay = restartOnPlay
  )

  LaunchedEffect(animationState.isAtEnd && !animationState.isPlaying) {
    if (animationState.isAtEnd && !animationState.isPlaying) {
      onAnimationEnd()
    }
  }

  LottieAnimation(
    modifier = modifier,
    composition = composition,
    progress = { animationState.progress }
  )
}
