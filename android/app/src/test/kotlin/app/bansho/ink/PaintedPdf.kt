package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.IOException
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow

/**
 * Stands in for the platform's PDF reader, which does not run off a device.
 * A "PDF" here is the text [bytes] makes, naming one colour: three pages,
 * each filled with it. Any other file is refused, as a damaged one is.
 */
@Implements(PdfRenderer::class)
class PaintedPdf {
    @RealObject
    private lateinit var real: PdfRenderer
    private var colour = 0

    @Implementation
    @Suppress("TestFunctionName", "FunctionName")
    protected fun __constructor__(input: ParcelFileDescriptor) {
        val text = FileInputStream(input.fileDescriptor).readBytes().decodeToString()
        if (!text.startsWith(MARK)) throw IOException("not a PDF")
        colour = text.removePrefix(MARK).toInt()
    }

    @Implementation
    protected fun getPageCount(): Int = 3

    @Implementation
    protected fun openPage(index: Int): PdfRenderer.Page {
        val page = Shadow.newInstance(
            PdfRenderer.Page::class.java,
            arrayOf(PdfRenderer::class.java, Int::class.javaPrimitiveType!!),
            arrayOf(real, index),
        )
        Shadow.extract<Page>(page).colour = colour
        return page
    }

    @Implementation
    protected fun close() = Unit

    @Implements(PdfRenderer.Page::class)
    class Page {
        internal var colour = 0

        @Implementation
        @Suppress("TestFunctionName", "FunctionName")
        protected fun __constructor__(@Suppress("UNUSED_PARAMETER") pdf: PdfRenderer, @Suppress("UNUSED_PARAMETER") index: Int) = Unit

        @Implementation
        protected fun getWidth(): Int = 595

        @Implementation
        protected fun getHeight(): Int = 842

        @Implementation
        @Suppress("UNUSED_PARAMETER")
        protected fun render(into: Bitmap, clip: Rect?, transform: Matrix?, mode: Int) = into.eraseColor(colour)

        @Implementation
        protected fun close() = Unit
    }

    companion object {
        private const val MARK = "%PDF painted "

        fun bytes(colour: Int): ByteArray = "$MARK$colour".toByteArray()
    }
}
