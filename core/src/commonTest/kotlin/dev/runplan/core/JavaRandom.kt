package dev.runplan.core

import kotlin.math.ln
import kotlin.math.sqrt

/** The same numbers as java.util.Random for a seed, so tests with made-up GPS noise behave the same on every platform. */
class JavaRandom(seed: Long) {
    private var state = (seed xor 0x5DEECE66DL) and MASK
    private var spare = Double.NaN

    private fun next(bits: Int): Int {
        state = (state * 0x5DEECE66DL + 0xBL) and MASK
        return (state ushr (48 - bits)).toInt()
    }

    fun nextDouble(): Double = ((next(26).toLong() shl 27) + next(27)) * (1.0 / (1L shl 53))

    fun nextGaussian(): Double {
        if (!spare.isNaN()) return spare.also { spare = Double.NaN }
        while (true) {
            val a = 2 * nextDouble() - 1
            val b = 2 * nextDouble() - 1
            val s = a * a + b * b
            if (s >= 1 || s == 0.0) continue
            val k = sqrt(-2 * ln(s) / s)
            spare = b * k
            return a * k
        }
    }

    private companion object { const val MASK = (1L shl 48) - 1 }
}
