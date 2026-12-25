package app.musicplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * While songs blend into each other, brings them all to one sample rate, in stereo. The audio output
 * works at the rate it was opened with, so going on to a song with another one would close it and
 * open it again: a moment of silence in the middle of the blend. Songs already at [RATE], as most
 * are, pass by untouched, and so does everything while the crossfade is off.
 */
@OptIn(UnstableApi::class)
class RateProcessor : BaseAudioProcessor() {
    companion object {
        const val RATE = 44_100
        private const val CHANNELS = 2
    }

    /** Whether songs are to blend. Set from any thread; followed from the next song on. */
    @Volatile var on = false

    // Null for a mono song already at the right rate. [made] is what it was made for.
    private var resampler: Resampler? = null
    private var made = AudioProcessor.AudioFormat.NOT_SET
    private var samples = ShortArray(0)
    private var out = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val f = inputAudioFormat
        val same = f.sampleRate == RATE && f.channelCount == CHANNELS
        if (!on || same || f.encoding != C.ENCODING_PCM_16BIT || f.channelCount > CHANNELS || !Resampler.possible(f.sampleRate, RATE)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return AudioProcessor.AudioFormat(RATE, CHANNELS, C.ENCODING_PCM_16BIT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val count = inputBuffer.remaining() / 2
        if (count == 0) return
        if (samples.size < count) samples = ShortArray(count)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples, 0, count)
        inputBuffer.position(inputBuffer.position() + count * 2)
        val r = resampler
        if (r == null) { pass(samples, count); return }
        room(r.room(count))
        pass(out, r.process(samples, count, out))
    }

    override fun onQueueEndOfStream() {
        val r = resampler ?: return
        room(r.room(0))
        pass(out, r.finish(out))
    }

    private fun room(count: Int) { if (out.size < count) out = ShortArray(count) }

    /** Hands on [count] samples, a mono song's to both sides. */
    private fun pass(pcm: ShortArray, count: Int) {
        if (count == 0) return
        val mono = inputAudioFormat.channelCount == 1
        val buffer = replaceOutputBuffer(if (mono) count * 4 else count * 2)
        val to = buffer.asShortBuffer()
        if (mono) for (i in 0 until count) { to.put(pcm[i]); to.put(pcm[i]) } else to.put(pcm, 0, count)
        buffer.limit(to.position() * 2)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        if (!isActive) return
        // Working the weights out takes a moment, so they're kept from song to song.
        val f = inputAudioFormat
        if (made != f) {
            made = f
            resampler = if (f.sampleRate == RATE) null else Resampler(f.sampleRate, RATE, f.channelCount)
        }
        resampler?.restart()
    }

    override fun onReset() {
        resampler = null
        made = AudioProcessor.AudioFormat.NOT_SET
        samples = ShortArray(0)
        out = ShortArray(0)
    }
}
