package com.shadow.ascend.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import com.shadow.ascend.ui.theme.AscendColors
import kotlin.random.Random

/**
 * design.md 4.7: a 128 x 128 seeded luminance noise tile at 1.5% opacity, so large flat slate
 * does not band or look cheap on OLED. Generated once per process, no asset.
 */
object SurfaceNoise {
    val tile: ImageBitmap by lazy {
        val size = 128
        val random = Random(20261206)
        val pixels = IntArray(size * size) {
            val v = random.nextInt(256)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    val brush: ShaderBrush by lazy { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
}

fun Modifier.slateNoise(): Modifier = this
    .background(AscendColors.surface0)
    .drawBehind { drawRect(SurfaceNoise.brush, alpha = 0.015f) }

/** Tab screen background: surface0 plus the noise tile. */
@Composable
fun SlateBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier = modifier.fillMaxSize().slateNoise(), content = content)
}
