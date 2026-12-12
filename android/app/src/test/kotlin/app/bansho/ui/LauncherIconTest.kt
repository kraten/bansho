package app.bansho.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.AnimatedVectorDrawable
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import app.bansho.R
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * The launcher icon as launchers show it: under the masks they cut it with,
 * at the sizes a tablet and a phone draw it, on a light and a dark wallpaper,
 * and painted in one colour as a themed icon.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "xhdpi")
class LauncherIconTest {
    private val resources = ApplicationProvider.getApplicationContext<Application>().resources

    @Test
    fun theIconOnHomeScreens() {
        val sizes = listOf(192, 128, 88)
        val masks = listOf<(Float) -> Path>(::squircle, ::circle, ::roundedSquare)
        val walls = listOf(0xFFF1EFEA.toInt(), 0xFF20242C.toInt())
        val gap = 28
        val cell = sizes.first() + gap
        val sheet = Bitmap.createBitmap(cell * masks.size * sizes.size + gap, cell * walls.size + gap + cell, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFFFFFFFF.toInt())
        walls.forEachIndexed { row, wall ->
            val top = gap + row * cell
            canvas.drawRect(0f, (top - gap / 2).toFloat(), sheet.width.toFloat(), (top + cell - gap / 2).toFloat(), Paint().apply { color = wall })
            var left = gap
            for (mask in masks) {
                for (size in sizes) {
                    drawIcon(canvas, left.toFloat(), (top + (sizes.first() - size) / 2).toFloat(), size.toFloat(), mask, themed = false)
                    left += cell
                }
            }
        }
        // Themed: the one-colour mark on the tint a launcher gives it.
        val top = gap + walls.size * cell
        var left = gap
        for (mask in masks) {
            drawIcon(canvas, left.toFloat(), top.toFloat(), sizes.first().toFloat(), mask, themed = true)
            left += cell
        }
        sheet.captureRoboImage("build/outputs/roborazzi/launcher-icon.png")
    }

    @Test
    fun theIconUpClose() {
        val size = 432
        val sheet = Bitmap.createBitmap(size + 64, size + 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFFF1EFEA.toInt())
        drawIcon(canvas, 32f, 32f, size.toFloat(), ::squircle, themed = false)
        sheet.captureRoboImage("build/outputs/roborazzi/launcher-icon-large.png")
    }

    /**
     * The same icon for the iPhone and iPad app: the middle 72 units, square and
     * uncut, 1024 across, since iOS cuts its own corners. Copied, without its
     * alpha channel, to ios/Bansho/Assets.xcassets/AppIcon.appiconset/AppIcon.png.
     */
    @Test
    fun theAppleIconIsTheSameMarkUncut() {
        val size = 1024
        val sheet = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawIcon(Canvas(sheet), 0f, 0f, size.toFloat(), { side -> Path().apply { addRect(0f, 0f, side, side, Path.Direction.CW) } }, themed = false)
        // iOS wants it opaque: every pixel is covered.
        assertThat(Color.alpha(sheet.getPixel(0, 0))).isEqualTo(255)
        assertThat(Color.alpha(sheet.getPixel(size - 1, size - 1))).isEqualTo(255)
        sheet.captureRoboImage("build/outputs/roborazzi/apple-icon-1024.png")
    }

    @Test
    fun theSplashTileStaysWhollyInsideTheCircleTheSystemKeeps() {
        // Android 12 and later draw the splash icon 288 dp across and keep only its middle circle of 192 dp.
        val density = resources.displayMetrics.density
        val side = (288 * density).toInt()
        val mark = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        ResourcesCompat.getDrawable(resources, R.drawable.splash_mark, null)!!.apply {
            setBounds(0, 0, side, side)
            draw(Canvas(mark))
        }
        val middle = side / 2f
        val kept = 96 * density
        var outside = 0
        var inside = 0
        for (y in 0 until side) {
            for (x in 0 until side) {
                val alpha = Color.alpha(mark.getPixel(x, y))
                if (alpha == 0) continue
                if (Math.hypot((x + 0.5 - middle), (y + 0.5 - middle)) > kept - 1) outside++ else inside++
            }
        }
        assertThat(inside).isGreaterThan(side * side / 5)
        assertThat(outside).isEqualTo(0)

        // And the whole screen, as a tablet held upright shows it while the app starts.
        val width = (823 * density).toInt()
        val height = (1317 * density).toInt()
        val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        ResourcesCompat.getDrawable(resources, R.drawable.splash_window, null)!!.apply {
            setBounds(0, 0, width, height)
            draw(Canvas(screen))
        }
        screen.captureRoboImage("build/outputs/roborazzi/splash.png")
    }

    @Test
    fun theSplashPencilWritesItsLineAndEndsOnTheStillTile() {
        val density = resources.displayMetrics.density
        val side = (288 * density).toInt()
        val still = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        ResourcesCompat.getDrawable(resources, R.drawable.splash_mark, null)!!.apply {
            setBounds(0, 0, side, side)
            draw(Canvas(still))
        }
        val writing = ResourcesCompat.getDrawable(resources, R.drawable.splash_mark_animated, null)
        assertThat(writing).isInstanceOf(AnimatedVectorDrawable::class.java)
        writing as AnimatedVectorDrawable
        writing.setBounds(0, 0, side, side)
        // Before it starts: the last line not yet written, the pencil at its start.
        val first = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        writing.draw(Canvas(first))
        assertThat(first.sameAs(still)).isFalse()
        val frames = listOf(first) + listOf(300L, 520L, 1000L).map { at ->
            if (!writing.isRunning) writing.start()
            ShadowLooper.idleMainLooper(at - (frameTimes.lastOrNull() ?: 0L), TimeUnit.MILLISECONDS)
            frameTimes += at
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { writing.draw(Canvas(it)) }
        }
        // At the end it is the still tile, exactly.
        assertThat(differingPixels(frames.last(), still)).isLessThan(side * side / 2000)
        val strip = Bitmap.createBitmap(side * frames.size, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        canvas.drawColor(0xFFFFFFFF.toInt())
        frames.forEachIndexed { index, frame -> canvas.drawBitmap(frame, (index * side).toFloat(), 0f, null) }
        strip.captureRoboImage("build/outputs/roborazzi/splash-frames.png")
    }

    private val frameTimes = ArrayList<Long>()

    private fun differingPixels(a: Bitmap, b: Bitmap): Int {
        var count = 0
        for (y in 0 until a.height) for (x in 0 until a.width) if (a.getPixel(x, y) != b.getPixel(x, y)) count++
        return count
    }

    /** One icon: the middle 72 of its 108 units, filling [size], cut by [mask]. */
    private fun drawIcon(canvas: Canvas, left: Float, top: Float, size: Float, mask: (Float) -> Path, themed: Boolean) {
        canvas.save()
        canvas.translate(left, top)
        canvas.clipPath(mask(size))
        val scale = size / 72f
        val layer = { id: Int, tint: Int? ->
            val drawable = ResourcesCompat.getDrawable(resources, id, null)!!.mutate()
            val inset = (-18f * scale).toInt()
            drawable.setBounds(inset, inset, (90f * scale).toInt(), (90f * scale).toInt())
            if (tint != null) drawable.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
            drawable.draw(canvas)
        }
        if (themed) {
            canvas.drawColor(0xFFDCE4F5.toInt())
            layer(R.drawable.ic_launcher_monochrome, 0xFF1E3A78.toInt())
        } else {
            layer(R.drawable.ic_launcher_background, null)
            layer(R.drawable.ic_launcher_foreground, null)
        }
        canvas.restore()
    }

    private fun circle(size: Float) = Path().apply { addOval(RectF(0f, 0f, size, size), Path.Direction.CW) }

    private fun roundedSquare(size: Float) =
        Path().apply { addRoundRect(RectF(0f, 0f, size, size), size * 0.22f, size * 0.22f, Path.Direction.CW) }

    /** The squircle One UI and many launchers cut icons with. */
    private fun squircle(size: Float): Path {
        val path = Path()
        val half = size / 2f
        val steps = 96
        for (i in 0..steps) {
            val t = 2.0 * Math.PI * i / steps
            val c = Math.cos(t)
            val s = Math.sin(t)
            val x = half + half * Math.signum(c) * Math.pow(Math.abs(c), 0.4)
            val y = half + half * Math.signum(s) * Math.pow(Math.abs(s), 0.4)
            if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
        }
        path.close()
        return path
    }
}
