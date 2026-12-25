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
 * players at once. Near the end of a song it takes in audio at [SPEED] times the speed it passes it
 * on, holding the rest back, until it holds the length of the crossfade and some more. When the song
 * ends, any silence it ended with is dropped, and the last of what can be heard is blended into the
 * beginning of the next.
 *
 * The player works out its position from the audio actually played, so left alone it would move on to
 * the next song as the blend begins, and the old one would seem cut short. [Sink] keeps it on the old
 * song until halfway through, and tells this which kind of ending or flush it is seeing.
 */
@OptIn(UnstableApi::class)
class CrossfadeProcessor(
    private val durationUs: (AudioProcessor.StreamMetadata) -> Long = ::periodDuration
) : BaseAudioProcessor() {
    companion object {
        // Starts holding a little early, as a file's stated length can be slightly off.
        private const val MARGIN_US = 1_000_000L
        // How much faster than it plays the audio is taken in while filling up; decoding is far quicker.
        private const val SPEED = 4
        // The player only starts reading the next song when its position is within 10 s of the end of
        // this one. With more than that held back it would never get there; this is comfortably inside.
        private const val REACH_US = 7_000_000L
        // The player has read all of the song: this little is left to come out of the decoder, or, as
        // a stated length can be off, nothing has been offered for a while near the end.
        private const val READ_REMAINING_US = 500_000L
        private const val STALLED_MS = 50L
        private const val STALL_REMAINING_US = 5_000_000L

        private fun periodDuration(stream: AudioProcessor.StreamMetadata): Long {
            val uid = stream.periodUid ?: return C.TIME_UNSET
            if (stream.timeline.isEmpty) return C.TIME_UNSET
            return stream.timeline.getPeriodByUid(uid, Timeline.Period()).durationUs
        }
    }

    /** How long to blend the song playing into the next; 0 for not at all. Set from any thread. */
    @Volatile var wantedMs = 0

    /** Told of a seek or a skip, on the player's thread, before any audio from the new place. */
    var onSkip: () -> Unit = {}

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
    // How much of the song that ended was not played before its blend.
    private var unplayedUs = 0L
    // Set as a blend begins, until the sink has taken it.
    private var blend: Blend? = null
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
        // Some goes on while filling up, so the output never waits for the decoder to get through it all.
        val some = (count / channels + SPEED - 1) / SPEED * channels
        emit(if (hold == 0) have else maxOf(some, have - hold).coerceAtMost(have))
    }

    /** How many samples to hold back at this point of the song: none until near its end. */
    private fun holdSamples(): Int {
        val wanted = wantedMs
        if (wanted == 0 || songUs == C.TIME_UNSET || songUs <= 0) return 0
        val format = inputAudioFormat
        val length = Crossfade.lengthUs(wanted, songUs) + Crossfade.quietUs(songUs)
        val nowUs = startUs + framesIn * C.MICROS_PER_SECOND / format.sampleRate
        if (songUs - nowUs > length * SPEED / (SPEED - 1) + MARGIN_US) return 0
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
        if (frames > 0) {
            mix = Crossfade.Mix(pcm, format.channelCount, frames, format.sampleRate)
            blend = Blend(unplayedUs, frames * C.MICROS_PER_SECOND / format.sampleRate)
        }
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
                keepTail()
            } else {
                emit(heldTo - heldFrom)
            }
        }
    }

    /** The song is over: keeps the last of it that can be heard for the blend, and passes on what comes before that. */
    private fun keepTail() {
        val format = inputAudioFormat
        val end = Crossfade.audibleEnd(held, heldFrom, heldTo, format.sampleRate, format.channelCount)
        val length = (Crossfade.lengthUs(wantedMs, songUs) * format.sampleRate / C.MICROS_PER_SECOND).toInt() * format.channelCount
        val from = maxOf(heldFrom, end - length)
        if (end > from) tail = held.copyOfRange(from, end)
        val nowUs = startUs + framesIn * C.MICROS_PER_SECOND / format.sampleRate
        val waitingUs = (heldTo - from) / format.channelCount * C.MICROS_PER_SECOND / format.sampleRate
        unplayedUs = songUs - (nowUs - waitingUs)
        heldFormat = format
        emit(from - heldFrom)
        dropHeld()
    }

    /**
     * How far ahead of its real position the player must believe it is to go on to the next song; 0
     * when it needn't. Only for the moment between its last audio of this song and the first of the next;
     * [idleMs] is how long ago it last offered any.
     */
    internal fun leadUs(idleMs: Long): Long {
        if (!started || heldTo == heldFrom || songUs <= 0 || wantedMs == 0) return 0
        val format = inputAudioFormat
        val nowUs = startUs + framesIn * C.MICROS_PER_SECOND / format.sampleRate
        if (songUs - nowUs > (if (idleMs < STALLED_MS) READ_REMAINING_US else STALL_REMAINING_US)) return 0
        val heldUs = (heldTo - heldFrom) / format.channelCount * C.MICROS_PER_SECOND / format.sampleRate
        return (songUs - REACH_US - (nowUs - heldUs)).coerceAtLeast(0)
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
        blend = null
        started = false
        songChanging = false
        queueEnding = false
        heldFrom = 0
        heldTo = 0
        held = ShortArray(0)
        samples = ShortArray(0)
    }

    /** A blend [lengthUs] long, begun with [unplayedUs] of the old song left. */
    internal class Blend(private val unplayedUs: Long, private val lengthUs: Long) {
        /** When the next song starts, on the player's clock. */
        var startUs = 0L

        /** Whether [positionUs] is past the point where the next song takes over. */
        fun over(positionUs: Long) = positionUs >= startUs + lengthUs / 2

        /**
         * The old song's own position for the first half of the blend, instead of the next song's. The next
         * song can be placed a moment before [startUs], as the padding an MP3 begins with is dropped. Let
         * through, that would move the player on at once, and its position would then wait for the blend.
         */
        fun shown(positionUs: Long): Long {
            val old = positionUs < startUs - unplayedUs / 2
            return if (old || over(positionUs) || unplayedUs < lengthUs / 2) positionUs else positionUs - unplayedUs
        }
    }

    internal fun takeBlend(): Blend? = blend.also { blend = null }

    /** Wraps the player's audio output to tell the processor a new song from a seek and from the end of the queue. */
    inner class Sink(sink: AudioSink) : ForwardingAudioSink(sink) {
        private var listener: AudioSink.Listener? = null
        private var playing = false
        private var leading = false
        private var offeredAt = 0L
        private var blending: Blend? = null

        override fun setListener(listener: AudioSink.Listener) {
            this.listener = listener
            super.setListener(listener)
        }

        override fun play() {
            playing = true
            offeredAt = System.nanoTime()
            super.play()
        }

        override fun pause() {
            playing = false
            super.pause()
        }

        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            offeredAt = System.nanoTime()
            val taken = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            takeBlend()?.let { it.startUs = presentationTimeUs; blending = it }
            return taken
        }

        override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
            val position = super.getCurrentPositionUs(sourceEnded)
            if (position == AudioSink.CURRENT_POSITION_NOT_SET) return position
            val lead = if (playing && !sourceEnded) leadUs((System.nanoTime() - offeredAt) / 1_000_000) else 0
            if (lead > 0) leading = true
            else if (leading) {
                leading = false
                // Lets the player's position go back to the real one.
                listener?.onPositionDiscontinuity()
            }
            blending?.let {
                if (!it.over(position)) return it.shown(position)
                blending = null
            }
            return position + lead
        }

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
            blending = null
            super.flush()
        }
    }

    internal fun onSongChanging() { songChanging = true }
    internal fun onQueueEnding() { queueEnding = true }
    internal fun onSeek() {
        forget()
        onSkip()
    }
}
