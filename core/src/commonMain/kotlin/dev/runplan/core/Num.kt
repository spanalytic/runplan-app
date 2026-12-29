package dev.runplan.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * [d] with exactly [decimals] decimals and a full stop: 5.25 -> "5.3". Rounds the number as it is
 * written, halves away from zero, like Java's "%.1f", so files and screens read the same on every phone.
 */
fun fixed(d: Double, decimals: Int): String {
    if (d.isNaN()) return "NaN"
    if (d.isInfinite()) return if (d > 0) "Infinity" else "-Infinity"
    val (digits, point) = decimalDigits(abs(d))
    // how many of the digits stay; the next one decides the rounding
    val keep = point + decimals
    var kept = if (keep <= 0) "" else digits.take(keep).padEnd(keep, '0')
    if (keep >= 0 && keep < digits.length && digits[keep] >= '5') kept = plusOne(kept)
    kept = kept.padStart(decimals + 1, '0')
    val whole = kept.dropLast(decimals)
    val body = if (decimals == 0) whole else whole + "." + kept.takeLast(decimals)
    return if (d < 0 || (d == 0.0 && 1 / d < 0)) "-$body" else body
}

/** The shortest digits that give [d] back, and where the decimal point goes: 12.5 -> ("125", 2). */
private fun decimalDigits(d: Double): Pair<String, Int> {
    val s = d.toString().lowercase()
    val exp = s.substringAfter('e', "0").toInt()
    val mantissa = s.substringBefore('e')
    val whole = mantissa.substringBefore('.')
    val fraction = mantissa.substringAfter('.', "").trimEnd('0')
    val all = whole + fraction
    val lead = all.length - all.trimStart('0').length
    if (lead == all.length) return "" to 0
    return all.drop(lead) to whole.length + exp - lead
}

private fun plusOne(digits: String): String {
    val out = digits.toCharArray()
    for (i in out.indices.reversed()) {
        if (out[i] != '9') { out[i]++; return out.concatToString() }
        out[i] = '0'
    }
    return "1" + out.concatToString()
}

/** To the nearest whole number, halves up; 0 for NaN (as Java's Math.round). */
fun roundHalfUp(x: Double): Long = if (x.isNaN()) 0L else x.roundToLong()

/** Degrees to radians. */
fun radians(degrees: Double): Double = degrees * (PI / 180)
