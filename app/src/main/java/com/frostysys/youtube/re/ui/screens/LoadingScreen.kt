package com.frostysys.youtube.re.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.frostysys.youtube.re.R
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import com.frostysys.youtube.re.ui.theme.YouTubeRedSoft
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dynamic, interactive launch loading animation featuring orbital energy rings,
 * pulsing aura waves, floating light particles, and a plasma-trail progress bar.
 */
@Composable
fun LoadingScreen(
  progress: Int,
  logoAnimationEnabled: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val targetFraction = (progress.coerceIn(6, 100) / 100f)
  val animatedProgress by
    animateFloatAsState(
      targetValue = targetFraction,
      animationSpec = spring(dampingRatio = 0.78f, stiffness = 200f),
      label = "loading_progress",
    )

  var isInteracting by remember { mutableStateOf(false) }
  var touchOffsetFraction by remember { mutableFloatStateOf(-1f) }
  var logoPressed by remember { mutableStateOf(false) }

  val barThicknessScale by
    animateFloatAsState(
      targetValue = if (isInteracting) 1.75f else 1f,
      animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f),
      label = "bar_interaction_scale",
    )

  val logoInteractiveScale by
    animateFloatAsState(
      targetValue = if (logoAnimationEnabled && (logoPressed || isInteracting)) 1.12f else 1f,
      animationSpec = spring(dampingRatio = 0.45f, stiffness = 320f),
      label = "logo_interactive_scale",
    )

  val infiniteTransition = rememberInfiniteTransition(label = "loading_fx")

  val orbitAngle by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 2600, easing = LinearEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "orbit_angle",
    )

  val counterOrbitAngle by
    infiniteTransition.animateFloat(
      initialValue = 360f,
      targetValue = 0f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 3800, easing = LinearEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "counter_orbit_angle",
    )

  val pulsePhase by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "pulse_phase",
    )

  val breathScale by
    infiniteTransition.animateFloat(
      initialValue = 0.96f,
      targetValue = 1.05f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "breath_scale",
    )

  val shimmerShift by
    infiniteTransition.animateFloat(
      initialValue = -0.35f,
      targetValue = 1.35f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "shimmer_shift",
    )

  val wavePhase by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = (2f * PI).toFloat(),
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 900, easing = LinearEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "wave_phase",
    )

  val trackColor = MaterialTheme.colorScheme.surfaceVariant

  Box(
    modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier.widthIn(max = 330.dp).fillMaxWidth().padding(horizontal = 32.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      // Logo Showcase (orbital animation around logo disabled by default unless enabled in Settings)
      Box(
        contentAlignment = Alignment.Center,
        modifier =
          Modifier.size(if (logoAnimationEnabled) 164.dp else 96.dp)
            .pointerInput(logoAnimationEnabled) {
              if (logoAnimationEnabled) {
                detectTapGestures(
                  onPress = {
                    logoPressed = true
                    tryAwaitRelease()
                    logoPressed = false
                  }
                )
              }
            },
      ) {
        if (logoAnimationEnabled) {
          Canvas(modifier = Modifier.fillMaxSize().testTag("logo_orbital_animation_canvas")) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.28f

            // 1. Soft radial ambient glow behind logo
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      YouTubeRed.copy(alpha = 0.32f * breathScale),
                      YouTubeRedSoft.copy(alpha = 0.10f),
                      Color.Transparent,
                    ),
                  center = center,
                  radius = size.minDimension * 0.50f,
                ),
              radius = size.minDimension * 0.50f,
              center = center,
            )

            // 2. Two staggered expanding sonic ripple rings
            for (ringIdx in 0..1) {
              val phase = (pulsePhase + ringIdx * 0.5f) % 1f
              val rippleRadius = baseRadius + (size.minDimension * 0.22f) * phase
              val rippleAlpha = (1f - phase) * 0.38f
              drawCircle(
                color = YouTubeRed.copy(alpha = rippleAlpha),
                radius = rippleRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx() * (1f - phase * 0.5f)),
              )
            }

            // 3. Outer rotating plasma arc ring
            val outerOrbitRadius = baseRadius * 1.38f
            rotate(degrees = orbitAngle, pivot = center) {
              drawArc(
                brush =
                  Brush.sweepGradient(
                    colors =
                      listOf(
                        Color.Transparent,
                        YouTubeRed.copy(alpha = 0.25f),
                        YouTubeRed,
                        YouTubeRedSoft,
                        Color.White.copy(alpha = 0.9f),
                        Color.Transparent,
                      ),
                    center = center,
                  ),
                startAngle = 0f,
                sweepAngle = 230f,
                useCenter = false,
                topLeft = Offset(center.x - outerOrbitRadius, center.y - outerOrbitRadius),
                size = Size(outerOrbitRadius * 2f, outerOrbitRadius * 2f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
              )
            }

            // 4. Inner counter-rotating energy arc
            val innerOrbitRadius = baseRadius * 1.16f
            rotate(degrees = counterOrbitAngle, pivot = center) {
              drawArc(
                brush =
                  Brush.sweepGradient(
                    colors =
                      listOf(
                        Color.Transparent,
                        YouTubeRedSoft.copy(alpha = 0.85f),
                        Color.White.copy(alpha = 0.75f),
                        Color.Transparent,
                      ),
                    center = center,
                  ),
                startAngle = 30f,
                sweepAngle = 145f,
                useCenter = false,
                topLeft = Offset(center.x - innerOrbitRadius, center.y - innerOrbitRadius),
                size = Size(innerOrbitRadius * 2f, innerOrbitRadius * 2f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
              )
            }

            // 5. Orbiting spark particles
            val particleCount = 6
            for (i in 0 until particleCount) {
              val angleRad =
                ((orbitAngle * 1.2f + i * (360f / particleCount)) * (PI / 180.0)).toFloat()
              val radialWave =
                outerOrbitRadius + sin(wavePhase + i) * 6.dp.toPx()
              val px = center.x + cos(angleRad) * radialWave
              val py = center.y + sin(angleRad) * radialWave
              val sparkSize = if (i % 2 == 0) 3.2.dp.toPx() else 2.2.dp.toPx()
              drawCircle(
                color = if (i % 2 == 0) Color.White else YouTubeRedSoft,
                radius = sparkSize,
                center = Offset(px, py),
              )
            }
          }
        }

        Image(
          painter = painterResource(id = R.drawable.ic_youtube_logo),
          contentDescription = stringResource(R.string.app_name),
          modifier =
            Modifier.size(72.dp)
              .graphicsLayer {
                val combinedScale = if (logoAnimationEnabled) breathScale * logoInteractiveScale else 1f
                scaleX = combinedScale
                scaleY = combinedScale
              }
              .testTag("launch_logo"),
        )
      }

      Spacer(modifier = Modifier.height(18.dp))

      // Interactive Plasma Wave Progress Bar
      Canvas(
        modifier =
          Modifier.fillMaxWidth()
            .height(40.dp)
            .testTag("interactive_loading_bar")
            .pointerInput(Unit) {
              detectTapGestures(
                onPress = { offset ->
                  isInteracting = true
                  touchOffsetFraction = (offset.x / size.width).coerceIn(0f, 1f)
                  tryAwaitRelease()
                  isInteracting = false
                }
              )
            }
            .pointerInput(Unit) {
              detectHorizontalDragGestures(
                onDragStart = { offset ->
                  isInteracting = true
                  touchOffsetFraction = (offset.x / size.width).coerceIn(0f, 1f)
                },
                onDragEnd = { isInteracting = false },
                onDragCancel = { isInteracting = false },
                onHorizontalDrag = { change, _ ->
                  change.consume()
                  touchOffsetFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                },
              )
            }
      ) {
        val baseHeight = 6.dp.toPx() * barThicknessScale
        val centerY = size.height / 2f
        val topY = centerY - baseHeight / 2f
        val cornerRadius = CornerRadius(baseHeight / 2f, baseHeight / 2f)

        // Background track
        drawRoundRect(
          color = trackColor,
          topLeft = Offset(0f, topY),
          size = Size(size.width, baseHeight),
          cornerRadius = cornerRadius,
        )

        val displayFraction =
          if (isInteracting && touchOffsetFraction >= 0f) {
            maxOf(animatedProgress, touchOffsetFraction * 0.95f)
          } else {
            animatedProgress
          }
        val activeWidth = (size.width * displayFraction).coerceAtLeast(baseHeight)

        // Outer soft neon glow around active bar
        drawRoundRect(
          color = YouTubeRed.copy(alpha = 0.28f),
          topLeft = Offset(0f, topY - 3.dp.toPx()),
          size = Size(activeWidth, baseHeight + 6.dp.toPx()),
          cornerRadius = CornerRadius(baseHeight, baseHeight),
        )

        val shimmerStart = (activeWidth * shimmerShift) - activeWidth * 0.35f
        val shimmerEnd = shimmerStart + activeWidth * 0.7f
        val fillBrush =
          Brush.horizontalGradient(
            colors = listOf(YouTubeRed, YouTubeRedSoft, Color.White, YouTubeRedSoft, YouTubeRed),
            startX = shimmerStart,
            endX = shimmerEnd.coerceAtLeast(shimmerStart + 1f),
          )

        drawRoundRect(
          brush = fillBrush,
          topLeft = Offset(0f, topY),
          size = Size(activeWidth, baseHeight),
          cornerRadius = cornerRadius,
        )

        // Glowing leading comet head
        val handleRadius = if (isInteracting) 10.dp.toPx() else 6.dp.toPx()
        val handleX = activeWidth.coerceIn(handleRadius, size.width - handleRadius)

        drawCircle(
          brush =
            Brush.radialGradient(
              colors =
                listOf(
                  YouTubeRed.copy(alpha = 0.55f),
                  YouTubeRedSoft.copy(alpha = 0.2f),
                  Color.Transparent,
                ),
              center = Offset(handleX, centerY),
              radius = handleRadius * 2.4f,
            ),
          radius = handleRadius * 2.4f,
          center = Offset(handleX, centerY),
        )

        drawCircle(
          color = Color.White,
          radius = handleRadius,
          center = Offset(handleX, centerY),
        )
        drawCircle(
          color = YouTubeRed,
          radius = handleRadius * 0.62f,
          center = Offset(handleX, centerY),
        )
      }
    }
  }
}
