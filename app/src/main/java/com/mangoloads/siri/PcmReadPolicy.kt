package com.mangoloads.siri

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
