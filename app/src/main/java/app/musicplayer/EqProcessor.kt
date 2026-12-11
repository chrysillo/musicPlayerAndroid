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
 */
@OptIn(UnstableApi::class)
class EqProcessor : BaseAudioProcessor() {
    /** Set from any thread; picked up by the next buffer. */
    @Volatile var state: Eq.State = Eq.State.OFF

    private var filter: Eq.Filter? = null
    private var filterState: Eq.State? = null
    private var samples = FloatArray(0)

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
        val out = replaceOutputBuffer(bytes)
        val st = state
        if (st.isFlat) {
            out.put(inputBuffer)
            out.flip()
            filter = null
            return
        }
        val fmt = inputAudioFormat
        if (filter == null || filterState != st) {
            filter = Eq.Filter(fmt.channelCount, fmt.sampleRate, st)
            filterState = st
        }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val float = fmt.encoding == C.ENCODING_PCM_FLOAT
        val n = if (float) bytes / 4 else bytes / 2
        if (samples.size < n) samples = FloatArray(n)
        for (i in 0 until n) samples[i] = if (float) input.getFloat() else input.getShort() / 32768f
        filter?.process(samples, n)
        for (i in 0 until n) {
            if (float) out.putFloat(samples[i])
            else out.putShort((samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }

    override fun onFlush() {
        // A seek or a new track: the filters start fresh, without the last song's tail.
        filter = null
    }

    override fun onReset() {
        filter = null
        samples = FloatArray(0)
    }
}
