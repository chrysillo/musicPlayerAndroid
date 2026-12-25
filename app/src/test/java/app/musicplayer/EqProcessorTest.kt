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

    @Test fun aLongPieceIsTakenInTurnsAndComesOutTheSame() {
        val pcm = ShortArray(60_000) { (8000 * sin(2 * PI * 440 * (it / 2) / 44100)).toInt().toShort() }
        fun play(piece: Int): List<Short> {
            val p = EqProcessor()
            p.state = Eq.State(true, "Metal", Eq.PRESETS[3].gains, -4f)
            p.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
            p.flush(AudioProcessor.StreamMetadata.DEFAULT)
            val out = ArrayList<Short>()
            pcm.toList().chunked(piece).forEach { part ->
                val b = shorts(part.toShortArray())
                while (b.hasRemaining()) {
                    p.queueInput(b)
                    val s = p.output.order(ByteOrder.nativeOrder()).asShortBuffer()
                    assertTrue("at most a tenth of a second at once", s.remaining() <= 8820)
                    while (s.hasRemaining()) out.add(s.get())
                }
            }
            return out
        }
        assertArrayEquals(play(600).toShortArray(), play(pcm.size).toShortArray())
    }
}
