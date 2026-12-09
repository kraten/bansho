package app.bansho.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import app.bansho.model.PageSize
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.Ruling
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every paper, drawn whole, upright and on its side, the way a page draws its
 * ruling, so that a template can be looked at as a sheet and not only as a
 * thumbnail.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class PaperSheetsTest {
    @Test
    fun everyPaperAsASheet() {
        val scale = 0.6f
        val sizes = listOf(PageSize.A4, PageSize.A4.rotated())
        val gap = 24f
        val width = PaperTemplate.entries.size * (PageSize.A4.height * scale + gap) + gap
        val height = sizes.sumOf { (it.height * scale + gap).toDouble() }.toFloat() + gap
        val sheet = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFFE9EBEF.toInt())
        var top = gap
        for (size in sizes) {
            var left = gap
            for (template in PaperTemplate.entries) {
                canvas.save()
                canvas.translate(left, top)
                canvas.scale(scale, scale)
                drawRuling(canvas, template, size, PaperTone.WHITE)
                canvas.restore()
                left += PageSize.A4.height * scale + gap
            }
            top += size.height * scale + gap
        }
        sheet.captureRoboImage("build/outputs/roborazzi/papers.png")
    }

    /** What the page painter draws for paper, with the same widths. */
    private fun drawRuling(canvas: Canvas, template: PaperTemplate, size: PageSize, tone: PaperTone) {
        val paper = Paint().apply { color = tone.argb }
        canvas.drawRect(0f, 0f, size.width, size.height, paper)
        val ruling = Ruling.of(template, size)
        val width = 0.8f
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            color = tone.rulingArgb
        }
        if (ruling.lines.isNotEmpty()) canvas.drawLines(ruling.lines, rule)
        rule.color = tone.accentRulingArgb
        rule.strokeWidth = width * 1.6f
        if (ruling.accentLines.isNotEmpty()) canvas.drawLines(ruling.accentLines, rule)
        if (ruling.dotSpacing > 0f) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tone.accentRulingArgb }
            var y = ruling.dotOriginY
            while (y <= size.height) {
                var x = ruling.dotOriginX
                while (x <= size.width) {
                    canvas.drawCircle(x, y, width * 1.25f, dot)
                    x += ruling.dotSpacing
                }
                y += ruling.dotSpacing
            }
        }
    }
}
