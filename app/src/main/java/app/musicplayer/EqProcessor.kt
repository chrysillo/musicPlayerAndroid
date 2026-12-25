package app.musicplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs the equaliser inside the player, on 16-bit or float PCM. Always active, so switching it on
 * or changing it takes effect straight away without the player reconfiguring; flat passes through.
 * It comes last, after the crossfade, so it only ever works on what is about to be heard.
 */
@OptIn(UnstableApi::class)
class EqProcessor : BaseAudioProcessor() {
    companion object {
        // The most samples taken at a time: the crossfade can let go of many seconds at once, and working
        // through them all would keep the audio output waiting.
        private const val PIECE = 8192
    }

    /** Set from any thread; picked up by the next buffer. */
    @Volatile var state: Eq.State = Eq.State.OFF

    private var filter: Eq.Filter? = null
    private var filterState: Eq.State? = null
    private var samples = FloatArray(0)
    private var shorts = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val st = state
        if (st.isFlat) {
            replaceOutputBuffer(bytes).put(inputBuffer).flip()
            filter = null
            return
        }
        val fmt = inputAudioFormat
        val f = filter?.takeIf { filterState == st && it.fits(fmt.channelCount, fmt.sampleRate) }
            ?: Eq.Filter(fmt.channelCount, fmt.sampleRate, st).also { filter = it; filterState = st }
        val float = fmt.encoding == C.ENCODING_PCM_FLOAT
        val size = if (float) 4 else 2
        // The rest stays in the buffer, and is offered again once this has been taken.
        val n = minOf(bytes / size, PIECE / fmt.channelCount * fmt.channelCount)
        if (samples.size < n) samples = FloatArray(n)
        val out = replaceOutputBuffer(n * size)
        inputBuffer.order(ByteOrder.nativeOrder())
        if (float) {
            inputBuffer.asFloatBuffer().get(samples, 0, n)
            f.process(samples, n)
            out.asFloatBuffer().put(samples, 0, n)
        } else {
            if (shorts.size < n) shorts = ShortArray(n)
            inputBuffer.asShortBuffer().get(shorts, 0, n)
            for (i in 0 until n) samples[i] = shorts[i] / 32768f
            f.process(samples, n)
            for (i in 0 until n) shorts[i] = (samples[i] * 32767f).toInt().toShort()
            out.asShortBuffer().put(shorts, 0, n)
        }
        inputBuffer.position(inputBuffer.position() + n * size)
        out.limit(n * size)
    }

    /**
     * After a seek or a skip: the filters start fresh, without the last song's tail. From one song to
     * the next they carry on, as the two run into each other.
     */
    fun restart() { filter = null }

    override fun onReset() {
        filter = null
        samples = FloatArray(0)
        shorts = ShortArray(0)
    }
}
