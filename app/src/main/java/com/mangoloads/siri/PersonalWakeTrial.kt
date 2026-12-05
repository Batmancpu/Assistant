package com.mangoloads.siri

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.abs

/**
 * Supervised acoustic candidate. This is not neural retraining,
 * speaker authentication, or a command/wake authorization signal.
 * Fit only isolated positive practice; score held-out prompts without refitting.
 */
internal class PersonalWakeTrial : AutoCloseable {
    private val templates = ArrayList<List<FloatArray>>(15)
    private var threshold: Double? = null
    private var positive = 0
    private var negative = 0
    private var hits = 0
    private var falseHits = 0
    private var unavailable = 0

    fun observe(index: Int, frames: List<FloatArray>) {
        if (index in 15..19) return // Command suffix is not an isolated phrase.
        val usable = frames.size in 8..MAX_FRAMES && frames.all { f ->
            f.size == BINS && f.all { it.isFinite() }
        }
        if (index in 0..14) {
            if (usable) templates.add(frames.map { it.copyOf() })
            if (index == 14) fit()
        } else if (index in 20..29) {
            val positivePrompt = index < 25
            if (positivePrompt) positive++ else negative++
            val limit = threshold
            if (!usable || limit == null) { unavailable++; return }
            val hit = score(frames, templates) <= limit
            if (hit && positivePrompt) hits++
            if (hit && !positivePrompt) falseHits++
        }
    }

    private fun fit() {
        if (templates.size < 10) return
        val distances = templates.indices.map { i ->
            score(templates[i], templates.filterIndexed { j, _ -> i != j })
        }.sorted()
        // Candidate only: estimate within-speaker variation from practice.
        // The independent negative/positive trials are never part of fitting.
        threshold = (distances[distances.size * 3 / 4] * 1.35).coerceAtLeast(0.0001)
    }

    fun validatedProfile(): PersonalWakeProfile? {
        val limit = threshold ?: return null
        if (positive != 5 || negative != 5 || hits != 5 || falseHits != 0 || unavailable != 0 ||
            !limit.isFinite() || limit > PersonalWakeProfile.MAX_THRESHOLD) return null
        return PersonalWakeProfile(limit, templates.map { t -> t.map { it.copyOf() } })
    }

    fun summary(): String = "Personal acoustic candidate: ${templates.size} templates; held-out hits $hits/$positive; false hits $falseHits/$negative; unavailable $unavailable" +
        if (positive == 5 && negative == 5)
            if (hits == 5 && falseHits == 0 && unavailable == 0 && (threshold ?: Double.POSITIVE_INFINITY) <= PersonalWakeProfile.MAX_THRESHOLD) "; foreground gate passed (not enabled)" else "; foreground gate not passed"
        else ""

    override fun close() {
        templates.forEach { t -> t.forEach { it.fill(0f) } }
        templates.clear()
        threshold = null
    }

    companion object {
        const val MAX_FRAMES = 250
        internal const val BINS = 12
        private val frequencies = doubleArrayOf(150.0, 250.0, 400.0, 600.0, 850.0, 1100.0, 1500.0, 2000.0, 2600.0, 3300.0, 4200.0, 5500.0)
        private val coefficients = frequencies.map { 2 * cos(2 * PI * it / 16000) }
        private val window = DoubleArray(320) { 0.5 - 0.5 * cos(2 * PI * it / 319) }

        /** Compact, gain-normalized spectral features; no raw PCM retained. */
        fun feature(frame: FloatArray): FloatArray {
            require(frame.size == 320)
            val values = FloatArray(BINS)
            for (b in 0 until BINS) {
                var prev = 0.0
                var prev2 = 0.0
                val c = coefficients[b]
                for (i in frame.indices) {
                    val next = frame[i] * window[i] + c * prev - prev2
                    prev2 = prev
                    prev = next
                }
                values[b] = ln(1e-9 + (prev * prev + prev2 * prev2 - c * prev * prev2).coerceAtLeast(0.0)).toFloat()
            }
            val mean = values.average().toFloat()
            for (i in values.indices) values[i] -= mean
            return values
        }

        internal fun score(sample: List<FloatArray>, refs: List<List<FloatArray>>): Double =
            refs.map { distance(sample, it) }.sorted().take(3).average()

        /** Bounded dynamic time warping; lengths and dimensions checked at observation. */
        internal fun distance(a: List<FloatArray>, b: List<FloatArray>): Double {
            if (a.isEmpty() || b.isEmpty()) return Double.POSITIVE_INFINITY
            val width = maxOf(abs(a.size - b.size), maxOf(a.size, b.size) / 3)
            var previous = DoubleArray(b.size + 1) { Double.POSITIVE_INFINITY }
            var current = previous.copyOf()
            previous[0] = 0.0
            for (i in 1..a.size) {
                current.fill(Double.POSITIVE_INFINITY)
                for (j in maxOf(1, i - width)..minOf(b.size, i + width)) {
                    var cost = 0.0
                    for (k in 0 until BINS) {
                        val delta = (a[i - 1][k] - b[j - 1][k]).toDouble()
                        cost += delta * delta
                    }
                    current[j] = cost / BINS + minOf(previous[j], current[j - 1], previous[j - 1])
                }
                val swap = previous; previous = current; current = swap
            }
            return previous[b.size] / maxOf(a.size, b.size)
        }
    }
}
