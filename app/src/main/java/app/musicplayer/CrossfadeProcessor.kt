package app.musicplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Crossfades songs inside the one player, so nothing is read from the SD card twice or by two
 * players at once. Near the end of a song it takes in audio at twice the speed it passes it on,
 * holding the rest back, until it holds the length of the crossfade. When the next song starts,
 * what was held is blended into its beginning.
 *
 * The player works out its position from the audio actually played, so it moves on to the next song
 * as the blend begins. [Sink] tells this which kind of ending or flush it is seeing.
 */
@OptIn(UnstableApi::class)
class CrossfadeProcessor(
    private val durationUs: (AudioProcessor.StreamMetadata) -> Long = ::periodDuration
) : BaseAudioProcessor() {
    companion object {
        // Starts holding a little early, as a file's stated length can be slightly off.
        private const val MARGIN_US = 1_000_000L

        private fun periodDuration(stream: AudioProcessor.StreamMetadata): Long {
            val uid = stream.periodUid ?: return C.TIME_UNSET
            if (stream.timeline.isEmpty) return C.TIME_UNSET
            return stream.timeline.getPeriodByUid(uid, Timeline.Period()).durationUs
        }
    }

    /** How long to blend the song playing into the next; 0 for not at all. Set from any thread. */
    @Volatile var wantedMs = 0

    // The song coming in: its length, where its audio has got to, and whether any has arrived since the last flush.
    private var songUs = C.TIME_UNSET
    private var startUs = 0L
    private var framesIn = 0L
    private var started = false

    // Samples held back, from heldFrom up to heldTo.
    private var held = ShortArray(0)
    private var heldFrom = 0
    private var heldTo = 0
    private var heldFormat = AudioProcessor.AudioFormat.NOT_SET
    // Set when a song ended with audio held, until the next one starts.
    private var tail: ShortArray? = null
    private var mix: Crossfade.Mix? = null
    private var samples = ShortArray(0)

    // Told by the sink.
    private var songChanging = false
    private var queueEnding = false

    /** 16-bit audio only, which is all the player's audio path carries here. */
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val count = inputBuffer.remaining() / 2
        if (count == 0) return
        val format = inputAudioFormat
        val channels = format.channelCount
        if (!started) begin()

        val hold = holdSamples()
        if (hold == 0 && heldTo == heldFrom && mix == null) {
            framesIn += count / channels
            replaceOutputBuffer(count * 2).put(inputBuffer).flip()
            return
        }

        if (samples.size < count) samples = ShortArray(count)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples, 0, count)
        inputBuffer.position(inputBuffer.position() + count * 2)
        mix?.let { it.apply(samples, count); if (it.done) mix = null }
        framesIn += count / channels

        append(samples, count)
        val have = heldTo - heldFrom
        // Half goes on while filling up, so the output never waits for the decoder to get through it all.
        val half = (count / channels + 1) / 2 * channels
        emit(if (hold == 0) have else maxOf(half, have - hold).coerceAtMost(have))
    }

    /** How many samples to hold back at this point of the song: none until near its end. */
    private fun holdSamples(): Int {
        val wanted = wantedMs
        if (wanted == 0 || songUs == C.TIME_UNSET || songUs <= 0) return 0
        val format = inputAudioFormat
        val length = Crossfade.lengthUs(wanted, songUs)
        val nowUs = startUs + framesIn * C.MICROS_PER_SECOND / format.sampleRate
        if (songUs - nowUs > 2 * length + MARGIN_US) return 0
        return (length * format.sampleRate / C.MICROS_PER_SECOND).toInt() * format.channelCount
    }

    /** The first audio of a song, or of a new position in it. */
    private fun begin() {
        started = true
        val old = tail ?: return
        tail = null
        val format = inputAudioFormat
        val pcm = Crossfade.convert(old, heldFormat.sampleRate, heldFormat.channelCount, format.sampleRate, format.channelCount)
        var frames = pcm.size / format.channelCount
        // The song before is gone by the middle of a very short one.
        if (songUs > 0) frames = minOf(frames.toLong(), songUs / 2 * format.sampleRate / C.MICROS_PER_SECOND).toInt()
        if (frames > 0) mix = Crossfade.Mix(pcm, format.channelCount, frames, format.sampleRate)
    }

    private fun append(pcm: ShortArray, count: Int) {
        if (heldTo + count > held.size) {
            val have = heldTo - heldFrom
            val into = if (have + count > held.size / 2) ShortArray((have + count) * 2) else held
            held.copyInto(into, 0, heldFrom, heldTo)
            held = into
            heldFrom = 0
            heldTo = have
        }
        pcm.copyInto(held, heldTo, 0, count)
        heldTo += count
    }

    private fun emit(count: Int) {
        if (count == 0) return
        val out = replaceOutputBuffer(count * 2)
        out.asShortBuffer().put(held, heldFrom, count)
        out.limit(count * 2)
        heldFrom += count
        if (heldFrom == heldTo) dropHeld()
    }

    private fun dropHeld() {
        heldFrom = 0
        heldTo = 0
        if (held.size > 0 && holdSamples() == 0) held = ShortArray(0)
    }

    override fun onQueueEndOfStream() {
        if (queueEnding) {
            // Nothing follows, so whatever is held plays out as it is.
            tail?.let { append(it, it.size) }
            tail = null
            emit(heldTo - heldFrom)
        } else if (started && heldTo > heldFrom) {
            if (songChanging && wantedMs > 0) {
                tail = held.copyOfRange(heldFrom, heldTo)
                heldFormat = inputAudioFormat
                dropHeld()
            } else {
                emit(heldTo - heldFrom)
            }
        }
    }

    /**
     * The player flushes several times between two songs, with no audio in between, so what is
     * waiting to be blended stays; [forget] is what clears it.
     */
    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        songUs = durationUs(streamMetadata)
        startUs = streamMetadata.positionOffsetUs
        framesIn = 0
        if (started) mix = null
        started = false
        songChanging = false
        queueEnding = false
        dropHeld()
    }

    override fun onReset() = forget()

    /** After a seek or a skip: nothing from before may be heard. */
    private fun forget() {
        tail = null
        mix = null
        started = false
        songChanging = false
        queueEnding = false
        heldFrom = 0
        heldTo = 0
        held = ShortArray(0)
        samples = ShortArray(0)
    }

    /** Wraps the player's audio output to tell the processor a new song from a seek and from the end of the queue. */
    inner class Sink(sink: AudioSink) : ForwardingAudioSink(sink) {
        override fun handleDiscontinuity() {
            onSongChanging()
            super.handleDiscontinuity()
        }

        override fun playToEndOfStream() {
            onQueueEnding()
            super.playToEndOfStream()
        }

        override fun flush() {
            onSeek()
            super.flush()
        }
    }

    internal fun onSongChanging() { songChanging = true }
    internal fun onQueueEnding() { queueEnding = true }
    internal fun onSeek() = forget()
}
