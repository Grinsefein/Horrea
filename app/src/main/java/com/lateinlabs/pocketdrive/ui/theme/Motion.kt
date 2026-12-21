package com.lateinlabs.pocketdrive.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/**
 * Material 3 Expressive spring physics tokens for spatial & effects animations.
 */
object DriveMotion {
    fun <T> spatialFast(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.8f,
        stiffness = 1400f
    )

    fun <T> spatialDefault(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.78f,
        stiffness = 700f
    )

    fun <T> spatialSlow(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = 380f
    )

    fun <T> bouncySpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.62f,
        stiffness = 520f
    )

    fun <T> effectsDefault(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 1200f
    )

    fun intOffsetSpring(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.8f,
        stiffness = 700f
    )

    fun bouncyIntOffset(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.68f,
        stiffness = 560f
    )

    fun pulseSpec(durationMs: Int = 950): InfiniteRepeatableSpec<Float> = infiniteRepeatable(
        animation = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse
    )
}

