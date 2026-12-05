package com.mangoloads.siri

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt

/** Validated derived features only, never raw audio. One owner; close erases arrays. */
internal class PersonalWakeProfile(val threshold: Double, private val templates: List<List<FloatArray>>) : AutoCloseable {
    init {
        require(threshold.isFinite() && threshold in 0.0001..MAX_THRESHOLD)
        require(templates.size in 10..15)
        require(templates.all { t -> t.size in 8..PersonalWakeTrial.MAX_FRAMES &&
            t.all { f -> f.size == PersonalWakeTrial.BINS && f.all { it.isFinite() && abs(it) <= 80f } } })
    }

    fun matches(frames: List<FloatArray>): Boolean =
        frames.size in 8..PersonalWakeTrial.MAX_FRAMES &&
            frames.all { it.size == PersonalWakeTrial.BINS && it.all(Float::isFinite) } &&
            PersonalWakeTrial.score(frames, templates) <= threshold

    fun encode(): ByteArray {
        val out = ByteBuffer.allocate(16 + templates.sumOf { 4 + it.size * PersonalWakeTrial.BINS * 4 })
        out.putInt(VERSION).putDouble(threshold).putInt(templates.size)
        templates.forEach { t -> out.putInt(t.size); t.forEach { f -> f.forEach { out.putFloat(it) } } }
        return out.array()
    }

    override fun close() { templates.forEach { t -> t.forEach { it.fill(0f) } } }

    companion object {
        private const val VERSION = 1
        const val MAX_THRESHOLD = 64.0
        const val MAX_BYTES = 16 + 15 * (4 + 250 * 12 * 4)
        fun decode(bytes: ByteArray): PersonalWakeProfile {
            require(bytes.size in 16..MAX_BYTES)
            val input = ByteBuffer.wrap(bytes)
            require(input.int == VERSION)
            val limit = input.double
            val count = input.int
            require(count in 10..15)
            val templates = ArrayList<List<FloatArray>>(count)
            try {
                repeat(count) {
                    val n = input.int
                    require(n in 8..PersonalWakeTrial.MAX_FRAMES && input.remaining() >= n * PersonalWakeTrial.BINS * 4)
                    templates.add(List(n) { FloatArray(PersonalWakeTrial.BINS) { input.float } })
                }
                require(!input.hasRemaining())
                return PersonalWakeProfile(limit, templates)
            } catch (e: Exception) {
                templates.forEach { t -> t.forEach { it.fill(0f) } }
                throw e
            }
        }
    }
}

/** Mirrors foreground segmentation. Isolated wake phrase followed by silence only;
 * normal KWS remains responsible for no-pause wake-to-command. */
internal class PersonalWakeDetector(private val profile: PersonalWakeProfile) : AutoCloseable {
    private val frames = ArrayList<FloatArray>()
    private var noise = 0.003
    private var quiet = 0
    private var voiced = 0
    private var clipped = 0
    private var blocked = false

    fun accept(frame: FloatArray): Boolean {
        require(frame.size == 320)
        var squares = 0.0
        var peak = 0f
        var clips = 0
        for (v in frame) {
            squares += v * v
            peak = maxOf(peak, abs(v))
            if (abs(v) >= 32760f / 32768f) clips++
        }
        val rms = sqrt(squares / frame.size)
        val speaking = rms >= maxOf(0.0035, noise * 3.0) && peak >= 0.012f
        if (frames.isEmpty() && !speaking) noise = (noise * 0.97 + rms * 0.03).coerceIn(0.001, 0.03)
        if (blocked) {
            quiet = if (speaking) 0 else quiet + 1
            if (quiet >= 25) { blocked = false; quiet = 0 }
            return false
        }
        if (frames.isEmpty() && !speaking) return false
        if (speaking) { voiced++; quiet = 0 } else quiet++
        clipped += clips
        frames.add(PersonalWakeTrial.feature(frame))
        if (frames.size >= PersonalWakeTrial.MAX_FRAMES) { reset(); blocked = true; return false }
        if (quiet < 25) return false
        val hit = voiced >= 8 && clipped <= maxOf(1, frames.size * 320 / 100) &&
            profile.matches(frames.subList(0, frames.size - quiet))
        reset()
        return hit
    }

    fun reset() {
        frames.forEach { it.fill(0f) }; frames.clear()
        quiet = 0; voiced = 0; clipped = 0; blocked = false
    }
    override fun close() { reset(); profile.close() }
}
