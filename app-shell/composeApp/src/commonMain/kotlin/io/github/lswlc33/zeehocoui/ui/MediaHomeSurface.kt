package io.github.lswlc33.zeehocoui.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.platform.MediaHomeAppearance
import io.github.lswlc33.zeehocoui.theme.CouiThemePreferences
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.theme.COUITheme

public val LocalMediaRootWallpaper = staticCompositionLocalOf { false }
public val LocalMediaHomeSurface = staticCompositionLocalOf { MediaHomeAppearance() }
internal val LocalMediaWallpaperBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalCouiThemePreferences = staticCompositionLocalOf { CouiThemePreferences() }
internal val LocalCouiThemePreferencesUpdater = staticCompositionLocalOf<(CouiThemePreferences) -> Unit> { {} }

/** Records only the stationary image. Controls sample this sibling, never their own content. */
@Composable
fun MediaHomeWallpaperHost(
    appearance: MediaHomeAppearance,
    image: ImageBitmap?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val active = appearance.enabled && image != null
    val backdrop = if (active) rememberPageBackdrop() else null
    CompositionLocalProvider(
        LocalMediaRootWallpaper provides active,
        LocalMediaHomeSurface provides if (active) appearance else MediaHomeAppearance(),
        LocalMediaWallpaperBackdrop provides backdrop,
    ) {
        Box(modifier.fillMaxSize()) {
            if (active) Box(Modifier.matchParentSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .background(COUITheme.colorScheme.backgroundWithCard)) {
                Image(requireNotNull(image), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            content()
        }
    }
}

@Composable
internal fun CurrentMediaArtworkBackgroundHost(
    enabled: Boolean,
    artwork: ImageBitmap?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val parentRootWallpaper = LocalMediaRootWallpaper.current
    val parentSurface = LocalMediaHomeSurface.current
    val parentBackdrop = LocalMediaWallpaperBackdrop.current
    val target = artwork.takeIf { enabled }
    var displayedArtwork by remember { mutableStateOf<ImageBitmap?>(null) }
    var outgoingArtwork by remember { mutableStateOf<ImageBitmap?>(null) }
    val transition = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (displayedArtwork == target && outgoingArtwork == null) return@LaunchedEffect
        outgoingArtwork = displayedArtwork
        displayedArtwork = target
        transition.snapTo(0f)
        transition.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        outgoingArtwork = null
    }
    val active = displayedArtwork != null || outgoingArtwork != null
    val rootWallpaper = if (active) true else parentRootWallpaper
    val surface = if (active) MediaHomeAppearance(enabled = true, alpha = 0.82f) else parentSurface
    val backdrop = if (active) null else parentBackdrop
    CompositionLocalProvider(
        LocalMediaRootWallpaper provides rootWallpaper,
        LocalMediaHomeSurface provides surface,
        LocalMediaWallpaperBackdrop provides backdrop,
    ) {
        Box(modifier.fillMaxSize()) {
            if (active) {
                Box(Modifier.matchParentSize().background(COUITheme.colorScheme.backgroundWithCard)) {
                    outgoingArtwork?.let { image ->
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            modifier = Modifier.matchParentSize().graphicsLayer { alpha = 1f - transition.value }.blur(42.dp),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    displayedArtwork?.let { image ->
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            modifier = Modifier.matchParentSize().graphicsLayer { alpha = transition.value }.blur(42.dp),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
                }
            }
            content()
        }
    }
}

@Composable
public fun Modifier.mediaHomeSurfaceBackground(
    shape: Shape,
    defaultColor: Color = CardDefaults.defaultColors().color,
): Modifier {
    if (!LocalMediaRootWallpaper.current) return clip(shape).background(defaultColor, shape)
    val config = LocalMediaHomeSurface.current
    val backdrop = LocalMediaWallpaperBackdrop.current
    val canBlur = LocalCouiBlurEnabled.current && backdrop != null && isRuntimeShaderSupported()
    val alpha = if (config.blur && !canBlur) 1f else config.alpha.coerceIn(0f, 1f)
    val material = if (config.blur && canBlur) Modifier.couiMaterialBlur(
        backdrop = requireNotNull(backdrop),
        style = MaterialBlurDefaults.dialog(COUITheme.colorScheme.isDark).copy(
            mixColor = Color.Transparent, blendColor = Color.Transparent),
    ) else Modifier
    // Resolve translucent dark-theme tints before replacing their opacity.
    val surface = defaultColor.compositeOver(COUITheme.colorScheme.backgroundWithCard)
    return clip(shape).then(material).background(surface.copy(alpha = alpha), shape)
}

@Composable
internal fun MediaHomeSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    content: @Composable () -> Unit,
) {
    val active = LocalMediaRootWallpaper.current
    val defaults = CardDefaults.defaultColors()
    val surface = if (active) modifier.mediaHomeSurfaceBackground(RoundedCornerShape(cornerRadius)) else modifier
    Card(modifier = surface, cornerRadius = cornerRadius, insideMargin = insideMargin,
        colors = if (active) defaults.copy(color = Color.Transparent) else defaults) { content() }
}
