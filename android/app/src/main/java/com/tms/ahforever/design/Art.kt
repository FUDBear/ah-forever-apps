package com.tms.ahforever.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Every piece of the art kit, named as in `design/codex-asset-prompts.md`.
 *
 * `design/assets` is copied into the app on each build. Drop a file with one of these names in there and the
 * matching part switches from its code-drawn stand-in to the image, with no code change.
 */
enum class Art(val file: String) {
    Corner("corner"), Divider("divider"), Ribbon("ribbon"),
    RibbonHorde("ribbon-horde"), RibbonAlliance("ribbon-alliance"), RibbonNeutral("ribbon-neutral"),
    Button("button"), ButtonPressed("button-pressed"),
    CoinGold("coin-gold"), CoinSilver("coin-silver"), CoinCopper("coin-copper"),
    BadgeGold("badge-gold"), BadgeSilver("badge-silver"), BadgeBronze("badge-bronze"),
    Parchment("parchment"), Leather("leather"), Stone("stone"),
    BackgroundHome("bg-home"), BackgroundFarm("bg-farm"), BackgroundItem("bg-item"),

    /** What the three best farms hunt, shown on those farms' pages. */
    MobScorpion("mob-scorpion"), MobBat("mob-bat"), MobRaptor("mob-raptor"),
}

/** Loads each kit image once and keeps it. */
object ArtLibrary {
    private val loaded = HashMap<String, ImageBitmap?>()
    private val dyed = HashMap<RibbonDye, ImageBitmap?>()

    fun image(context: Context, art: Art): ImageBitmap? = image(context, art.file)

    /**
     * A kit image by its file name, for a set too long to list in [Art]: the farms' row pictures
     * (`farm-row-…`, one for each kind of creature farmed).
     */
    @Synchronized
    fun image(context: Context, file: String): ImageBitmap? {
        if (loaded.containsKey(file)) return loaded[file]
        val image = listOf("png", "webp", "jpg", "jpeg").firstNotNullOfOrNull { extension ->
            runCatching {
                context.assets.open("art/$file.$extension").use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }?.asImageBitmap()
        loaded[file] = image
        return image
    }

    @Synchronized
    fun ribbon(context: Context, dye: RibbonDye): ImageBitmap? {
        image(context, dye.art)?.let { return it }
        val plain = image(context, Art.Ribbon)
        val shift = dye.shift ?: return plain
        if (dyed.containsKey(dye)) return dyed[dye]
        val made = plain?.let { recolor(it, shift) }
        dyed[dye] = made
        return made
    }

    /** Turns only the red cloth to a new hue, so the gold trim stays gold. */
    private fun recolor(source: ImageBitmap, shift: Triple<Float, Float, Float>): ImageBitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.readPixels(pixels, 0, 0, width, height)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = pixel ushr 24
            if (alpha == 0) continue
            val r = (pixel shr 16 and 0xFF) / 255f
            val g = (pixel shr 8 and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            android.graphics.Color.colorToHSV(pixel, hsv)
            // How red the pixel is: all of the cloth, none of the gold (about 40 degrees), blended in between.
            val distance = if (hsv[0] > 180f) 360f - hsv[0] else hsv[0]
            val redness = ((26f - distance) / 12f).coerceIn(0f, 1f) * ((hsv[1] - 0.25f) / 0.2f).coerceIn(0f, 1f)
            if (redness <= 0f) continue
            val target = android.graphics.Color.HSVToColor(
                floatArrayOf(shift.first * 360f, min(hsv[1] * shift.second, 1f), min(hsv[2] * shift.third, 1f)))
            fun mix(from: Float, to: Int) = ((from + (to / 255f - from) * redness) * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (alpha shl 24) or (mix(r, target shr 16 and 0xFF) shl 16) or
                (mix(g, target shr 8 and 0xFF) shl 8) or mix(b, target and 0xFF)
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

@Composable
fun artImage(art: Art): ImageBitmap? {
    val context = LocalContext.current
    return remember(art) { ArtLibrary.image(context, art) }
}

/** A kit image by its file name, or nothing if the name is missing or the kit doesn't have the file yet. */
@Composable
fun artImage(file: String?): ImageBitmap? {
    val context = LocalContext.current
    return remember(file) { file?.let { ArtLibrary.image(context, it) } }
}

/**
 * A faction's ribbon. Its own art (`ribbon-alliance.png` and so on in the kit) is used when it's there;
 * otherwise the red `ribbon.png` is dyed.
 */
enum class RibbonDye(val art: Art, /** Target hue (0–1), and how much to scale the cloth's saturation and brightness. */
                     val shift: Triple<Float, Float, Float>?) {
    Horde(Art.RibbonHorde, null),
    Alliance(Art.RibbonAlliance, Triple(0.605f, 0.95f, 1.3f)),
    Neutral(Art.RibbonNeutral, Triple(0.12f, 1.0f, 1.8f)),
}

@Composable
fun ribbonImage(dye: RibbonDye): ImageBitmap? {
    val context = LocalContext.current
    return remember(dye) { ArtLibrary.ribbon(context, dye) }
}

/** A wide kit image drawn at a fixed height with its ends kept and its plain middle stretched. */
fun DrawScope.drawStretched(image: ImageBitmap, capFraction: Float = 0.2f) {
    val scale = size.height / image.height
    val capSource = (image.width * capFraction).roundToInt()
    val cap = max(1, min((capSource * scale).roundToInt(), (size.width / 2).toInt()))
    val height = size.height.roundToInt()
    val width = size.width.roundToInt()
    fun piece(sourceX: Int, sourceWidth: Int, x: Int, w: Int) {
        if (w <= 0) return
        drawImage(image, IntOffset(sourceX, 0), IntSize(sourceWidth, image.height), IntOffset(x, 0), IntSize(w, height),
            filterQuality = FilterQuality.High)
    }
    piece(0, capSource, 0, cap)
    // One pixel of overlap hides the seams between the three pieces.
    piece(capSource, image.width - 2 * capSource, cap - 1, width - 2 * cap + 2)
    piece(image.width - capSource, capSource, width - cap, cap)
}

/** A seamless kit texture repeated across the space. Nothing is drawn if the file is missing. */
@Composable
fun TextureLayer(art: Art, modifier: Modifier = Modifier, density: Float = 3f, blendMode: BlendMode = BlendMode.SrcOver, alpha: Float = 1f) {
    val image = artImage(art) ?: return
    val brush = remember(image) { ShaderBrush(ImageShader(image, TileMode.Repeated, TileMode.Repeated)) }
    Canvas(modifier) {
        // The image's pixels are `density` to a dp, so it is drawn smaller on sharper screens.
        val zoom = this.density / density
        scale(zoom, zoom, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawRect(brush, size = size / zoom, alpha = alpha, blendMode = blendMode)
        }
    }
}

/** The outlines from the Row E mockups, written as SVG path data. */
object SvgPath {
    private val parsed = HashMap<String, Path>()

    @Synchronized
    fun path(d: String): Path = parsed.getOrPut(d) { PathParser().parsePathString(d).toPath() }
}

/** A ribbon drawn at `height`, stretching only its plain middle. */
@Composable
fun StretchedArt(image: ImageBitmap?, height: Dp, modifier: Modifier = Modifier, capFraction: Float = 0.2f,
                 standIn: DrawScope.() -> Unit = {}) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (image != null) drawStretched(image, capFraction) else standIn()
    }
}
