package app.bansho.model

import com.google.common.truth.Truth.assertWithMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * The stroke vectors in `docs/spec/fixtures/strokes.json`, which the iPhone and
 * iPad app checks too. This is the reference implementation, so a case that
 * fails here is wrong in the file, not in the codec.
 */
class SharedStrokeVectorsTest {

    private val doc = Json.parseToJsonElement(SharedFixtures.read("strokes.json")).jsonObject
    private val valid = doc.getValue("valid").jsonArray.map { it.jsonObject }
    private val invalid = doc.getValue("invalid").jsonArray.map { it.jsonObject }

    @Test
    fun `every valid case reads back to its samples`() {
        for (case in valid) {
            val name = case.text("name")
            val read = StrokeCodec.decode(hex(case.text("hex")))
            val samples = case.getValue("samples").jsonArray.map { it.jsonObject }
            assertWithMessage(name).that(read.size).isEqualTo(samples.size)
            assertWithMessage(name).that(read.tool).isEqualTo(tool(case.text("tool")))
            samples.forEachIndexed { i, sample ->
                val at = "$name, sample $i"
                assertWithMessage("$at x").that(steps(read.x[i], POSITION)).isEqualTo(steps(sample.number("x"), POSITION))
                assertWithMessage("$at y").that(steps(read.y[i], POSITION)).isEqualTo(steps(sample.number("y"), POSITION))
                assertWithMessage("$at t").that(read.t[i]).isEqualTo(sample.getValue("t").jsonPrimitive.int)
                if ("pressure" in sample) {
                    val pressure = sample.number("pressure").coerceIn(0f, 1f)
                    assertWithMessage("$at pressure").that(steps(read.pressure!![i], PRESSURE)).isEqualTo(steps(pressure, PRESSURE))
                }
                if ("tilt" in sample) {
                    assertWithMessage("$at tilt").that(steps(read.tilt!![i], ANGLE)).isEqualTo(steps(sample.number("tilt"), ANGLE))
                }
                if ("orientation" in sample) {
                    assertWithMessage("$at orientation")
                        .that(steps(read.orientation!![i], ANGLE))
                        .isEqualTo(steps(sample.number("orientation"), ANGLE))
                }
            }
        }
    }

    @Test
    fun `every valid case writes its samples to exactly its bytes`() {
        for (case in valid) {
            val samples = case.getValue("samples").jsonArray.map { it.jsonObject }
            fun channel(key: String): FloatArray? =
                if (samples.isNotEmpty() && samples.all { key in it }) FloatArray(samples.size) { samples[it].number(key) } else null
            val points = StrokePoints(
                x = FloatArray(samples.size) { samples[it].number("x") },
                y = FloatArray(samples.size) { samples[it].number("y") },
                t = IntArray(samples.size) { samples[it].getValue("t").jsonPrimitive.int },
                pressure = channel("pressure"),
                tilt = channel("tilt"),
                orientation = channel("orientation"),
                tool = tool(case.text("tool")),
            )
            assertWithMessage(case.text("name")).that(hexOf(StrokeCodec.encode(points))).isEqualTo(case.text("hex"))
        }
    }

    @Test
    fun `every invalid case is refused`() {
        for (case in invalid) {
            val error = runCatching { StrokeCodec.decode(hex(case.text("hex"))) }.exceptionOrNull()
            assertWithMessage(case.text("name")).that(error).isInstanceOf(MalformedStrokeException::class.java)
        }
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.number(key: String): Float = getValue(key).jsonPrimitive.float

    private fun steps(value: Float, steps: Float): Int = (value * steps).roundToInt()

    private fun tool(name: String): InputTool = InputTool.valueOf(name.uppercase())

    private fun hex(text: String): ByteArray =
        text.split(' ').filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    private fun hexOf(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

    private companion object {
        const val POSITION = StrokeCodec.POSITION_STEPS
        const val PRESSURE = StrokeCodec.PRESSURE_STEPS
        const val ANGLE = StrokeCodec.ANGLE_STEPS
    }
}

/** The shared vectors in `docs/spec/fixtures`, found by walking up from wherever the tests run. */
internal object SharedFixtures {
    fun read(name: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val file = File(dir, "docs/spec/fixtures/$name")
            if (file.isFile) return file.readText()
            dir = dir.parentFile
        }
        error("docs/spec/fixtures/$name was not found above ${System.getProperty("user.dir")}")
    }
}
