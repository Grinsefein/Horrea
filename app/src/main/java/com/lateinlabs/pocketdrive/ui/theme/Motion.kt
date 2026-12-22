package com.lateinlabs.pocketdrive.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Material 3 Expressive motion physics tokens, directional transitions,
 * and tactile interaction modifiers.
 */
object DriveMotion {
    // M3 Emphasized & standard easing curves
    val EmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val StandardDecelerate = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

    // Core spatial & effects springs (preserved for backward compatibility)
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

    // M3 Expressive spatial & effects tokens (underdamped tactile motion)
    fun <T> expressiveSpatialFast(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.66f,
        stiffness = 1150f
    )

    fun <T> expressiveSpatialDefault(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = 620f
    )

    fun <T> expressiveSpatialSlow(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.78f,
        stiffness = 360f
    )

    fun <T> expressiveEffectsFast(): FiniteAnimationSpec<T> = tween(
        durationMillis = 150,
        easing = EmphasizedDecelerate
    )

    fun <T> expressiveEffectsDefault(): FiniteAnimationSpec<T> = tween(
        durationMillis = 220,
        easing = EmphasizedEasing
    )

    fun dpSpringFast(): FiniteAnimationSpec<Dp> = spring(
        dampingRatio = 0.74f,
        stiffness = 880f
    )

    fun intOffsetSpring(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.8f,
        stiffness = 700f
    )

    fun expressiveIntOffset(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.74f,
        stiffness = 640f
    )

    fun intSizeSpring(): FiniteAnimationSpec<IntSize> = spring(
        dampingRatio = 0.8f,
        stiffness = 700f
    )

    fun expressiveIntSize(): FiniteAnimationSpec<IntSize> = spring(
        dampingRatio = 0.76f,
        stiffness = 620f
    )

    fun bouncyIntOffset(): FiniteAnimationSpec<IntOffset> = spring(
        dampingRatio = 0.68f,
        stiffness = 560f
    )

    fun pulseSpec(durationMs: Int = 950): InfiniteRepeatableSpec<Float> = infiniteRepeatable(
        animation = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse
    )

    /**
     * M3 Shared Axis X transition for hierarchical navigation (folder drill-down,
     * horizontal sub-tabs, pushing/popping detail screens).
     */
    fun sharedAxisX(
        forward: Boolean,
        distanceFraction: Float = 0.22f
    ): ContentTransform {
        val enterOffset: (Int) -> Int = { fullWidth ->
            val d = (fullWidth * distanceFraction).roundToInt()
            if (forward) d else -d
        }
        val exitOffset: (Int) -> Int = { fullWidth ->
            val d = (fullWidth * distanceFraction * 0.65f).roundToInt()
            if (forward) -d else d
        }
        val enter = slideInHorizontally(
            animationSpec = expressiveIntOffset(),
            initialOffsetX = enterOffset
        ) + fadeIn(
            animationSpec = tween(durationMillis = 210, easing = EmphasizedDecelerate)
        )
        val exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = 170, easing = EmphasizedAccelerate),
            targetOffsetX = exitOffset
        ) + fadeOut(
            animationSpec = tween(durationMillis = 130, easing = EmphasizedAccelerate)
        )
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = null
        )
    }

    /**
     * M3 Shared Axis Y transition for vertical content switches.
     */
    fun sharedAxisY(
        forward: Boolean,
        distanceFraction: Float = 0.14f
    ): ContentTransform {
        val enterOffset: (Int) -> Int = { fullHeight ->
            val d = (fullHeight * distanceFraction).roundToInt()
            if (forward) d else -d
        }
        val exitOffset: (Int) -> Int = { fullHeight ->
            val d = (fullHeight * distanceFraction * 0.6f).roundToInt()
            if (forward) -d else d
        }
        val enter = slideInVertically(
            animationSpec = expressiveIntOffset(),
            initialOffsetY = enterOffset
        ) + fadeIn(
            animationSpec = tween(durationMillis = 200, easing = EmphasizedDecelerate)
        )
        val exit = slideOutVertically(
            animationSpec = tween(durationMillis = 160, easing = EmphasizedAccelerate),
            targetOffsetY = exitOffset
        ) + fadeOut(
            animationSpec = tween(durationMillis = 120, easing = EmphasizedAccelerate)
        )
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = null
        )
    }

    /**
     * M3 Fade Through transition for peer destination switches (drawer items,
     * list ↔ grid layout morph, detail pane content swap).
     */
    fun fadeThrough(): ContentTransform {
        val enter = fadeIn(
            animationSpec = tween(durationMillis = 210, delayMillis = 45, easing = EmphasizedDecelerate)
        ) + scaleIn(
            initialScale = 0.94f,
            animationSpec = expressiveSpatialDefault()
        )
        val exit = fadeOut(
            animationSpec = tween(durationMillis = 110, easing = EmphasizedAccelerate)
        ) + scaleOut(
            targetScale = 0.97f,
            animationSpec = tween(durationMillis = 120, easing = EmphasizedAccelerate)
        )
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = null
        )
    }

    /**
     * Crisp container reveal for entering full-screen overlays (File Preview,
     * Document Scanner, QR Scanner).
     */
    fun containerReveal(): ContentTransform {
        val enter = fadeIn(
            animationSpec = tween(durationMillis = 210, easing = EmphasizedDecelerate)
        ) + scaleIn(
            initialScale = 0.92f,
            animationSpec = expressiveSpatialDefault()
        ) + slideInVertically(
            animationSpec = expressiveIntOffset(),
            initialOffsetY = { (it * 0.06f).roundToInt() }
        )
        val exit = fadeOut(
            animationSpec = tween(durationMillis = 150, easing = EmphasizedAccelerate)
        ) + scaleOut(
            targetScale = 0.96f,
            animationSpec = tween(durationMillis = 160, easing = EmphasizedAccelerate)
        )
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = null
        )
    }

    /**
     * Crisp container dismiss when returning from a full-screen overlay back to the drive browser.
     */
    fun containerDismiss(): ContentTransform {
        val enter = fadeIn(
            animationSpec = tween(durationMillis = 190, easing = EmphasizedDecelerate)
        ) + scaleIn(
            initialScale = 0.96f,
            animationSpec = expressiveSpatialDefault()
        )
        val exit = fadeOut(
            animationSpec = tween(durationMillis = 160, easing = EmphasizedAccelerate)
        ) + scaleOut(
            targetScale = 0.91f,
            animationSpec = tween(durationMillis = 170, easing = EmphasizedAccelerate)
        ) + slideOutVertically(
            animationSpec = tween(durationMillis = 180, easing = EmphasizedAccelerate),
            targetOffsetY = { (it * 0.06f).roundToInt() }
        )
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = null
        )
    }
}

/**
 * Tactile spring press scale tied to a component's [InteractionSource].
 */
fun Modifier.m3PressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = DriveMotion.expressiveSpatialFast(),
        label = "m3_press_scale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Fast, finite staggered entrance glide for cards and section groups.
 * Stays within ~280ms so UI transitions remain responsive and test-friendly.
 */
fun Modifier.m3StaggeredEntrance(
    index: Int,
    maxStaggerItems: Int = 6,
    translationYDp: Dp = 14.dp
): Modifier = composed {
    val clampedIndex = index.coerceIn(0, maxStaggerItems)
    val density = LocalDensity.current
    val initialOffsetPx = remember(density, translationYDp) {
        with(density) { translationYDp.toPx() }
    }
    val alpha = remember { Animatable(0f) }
    val offsetY = remember { Animatable(initialOffsetPx) }

    LaunchedEffect(Unit) {
        if (clampedIndex > 0) {
            delay(clampedIndex * 28L)
        }
        launch {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180, easing = DriveMotion.EmphasizedDecelerate)
            )
        }
        launch {
            offsetY.animateTo(
                targetValue = 0f,
                animationSpec = DriveMotion.expressiveSpatialDefault()
            )
        }
    }

    graphicsLayer {
        this.alpha = alpha.value
        this.translationY = offsetY.value
    }
}

/**
 * Subtle pop-in entrance for hero cards and empty-state graphics.
 */
fun Modifier.m3PopEntrance(
    scaleFrom: Float = 0.92f
): Modifier = composed {
    val scale = remember { Animatable(scaleFrom) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180, easing = DriveMotion.EmphasizedDecelerate)
            )
        }
        launch {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = DriveMotion.bouncySpring()
            )
        }
    }

    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        this.alpha = alpha.value
    }
}
