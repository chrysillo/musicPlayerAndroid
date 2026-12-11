package app.musicplayer

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class EqProcessorTest {
    private fun run(state: Eq.State, encoding: Int, input: ByteBuffer): ByteBuffer {
        val p = EqProcessor()
        p.state = state
        p.configure(AudioProcessor.AudioFormat(44100, 1, encoding))
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        p.queueInput(input)
        return p.output
    }

    private fun shorts(values: ShortArray) = ByteBuffer.allocateDirect(values.size * 2).order(ByteOrder.nativeOrder())
        .also { b -> values.forEach { b.putShort(it) }; b.flip() }

    @Test fun flatPassesThroughUnchanged() {
        val pcm = ShortArray(256) { (it * 97 % 65536 - 32768).toShort() }
        val out = run(Eq.State.OFF, C.ENCODING_PCM_16BIT, shorts(pcm)).order(ByteOrder.nativeOrder()).asShortBuffer()
        val got = ShortArray(out.remaining()).also { out.get(it) }
        assertArrayEquals(pcm, got)
    }

    @Test fun fullBoostOnFullScaleFloatNeverClips() {
        val n = 4410
        val input = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until n) input.putFloat(sin(2 * PI * 62 * i / 44100).toFloat())
        input.flip()
        val boost = Eq.State(true, "Custom", FloatArray(Eq.BANDS.size) { Eq.MAX_DB }, Eq.MAX_DB)
        val out = run(boost, C.ENCODING_PCM_FLOAT, input).order(ByteOrder.nativeOrder()).asFloatBuffer()
        while (out.hasRemaining()) { val s = out.get(); assertTrue("sample $s", s in -1f..1f) }
    }
}
