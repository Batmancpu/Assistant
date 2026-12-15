package com.mangoloads.siri

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Bounded complete-frame assembly. A failed read never emits a partial frame. */
internal class PcmReadPolicy(private val frameSize: Int = 320, private val maxEmptyReads: Int = 125) {
    init { require(frameSize > 0 && maxEmptyReads > 0) }
    enum class Result { MORE, WAIT, FRAME, STALLED, DEAD, ERROR }
    var filled = 0
        private set
    var partialReads = 0L
        private set
    var emptyReads = 0L
        private set
    private var consecutiveEmpty = 0
    fun accept(count: Int): Result {
        if (count == -6) return Result.DEAD // AudioRecord.ERROR_DEAD_OBJECT
        if (count < 0 || count > frameSize - filled) return Result.ERROR
        if (count == 0) {
            emptyReads++
            return if (++consecutiveEmpty >= maxEmptyReads) Result.STALLED else Result.WAIT
        }
        consecutiveEmpty = 0
        filled += count
        if (filled == frameSize) {
            filled = 0
            return Result.FRAME
        }
        partialReads++
        return Result.MORE
    }
}

/** Bounded, content-only handoff from the recorder thread to one decoder owner. */
internal data class AudioPcmFrame(val firstSample: Long, val capturedAtNanos: Long, val samples: ShortArray)

/** One PCM16 mono normalization path shared by capture, replay and diagnostics. */
internal object Pcm16FrameConverter {
    fun convert(source: ShortArray, destination: FloatArray) {
        convert(source, 0, destination)
    }
    fun convert(source: ShortArray, offset: Int, destination: FloatArray) {
        require(offset >= 0 && offset + destination.size <= source.size)
        for (i in destination.indices) destination[i] = source[offset + i] / 32768f
    }
}

internal class CaptureFrameQueue(private val capacity: Int = 40) {
    init { require(capacity > 0) }
    private val queue = ArrayBlockingQueue<AudioPcmFrame>(capacity)
    fun offer(firstSample: Long, capturedAtNanos: Long, source: ShortArray): Boolean {
        require(firstSample >= 0 && capturedAtNanos >= 0 && source.isNotEmpty())
        val copy = source.copyOf()
        if (queue.offer(AudioPcmFrame(firstSample, capturedAtNanos, copy))) return true
        copy.fill(0)
        return false
    }
    fun poll(timeoutMs: Long): AudioPcmFrame? = queue.poll(timeoutMs, TimeUnit.MILLISECONDS)
    fun size() = queue.size
    fun isEmpty() = queue.isEmpty()
    fun clear() {
        while (true) {
            val frame = queue.poll() ?: break
            frame.samples.fill(0)
        }
    }
}
