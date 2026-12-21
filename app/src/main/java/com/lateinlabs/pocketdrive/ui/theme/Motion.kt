package com.lateinlabs.pocketdrive.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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

    fun <T> effectsDefault(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 1200f
    )

    fun intOffsetSpring(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.8f,
        stiffness = 700f
    )
}
