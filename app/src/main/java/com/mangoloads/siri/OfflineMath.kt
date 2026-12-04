package com.mangoloads.siri

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale

internal object OfflineMath {
    data class Answer(val expression: String, val result: String)
    private val context = MathContext(24, RoundingMode.HALF_EVEN)
    private val limit = BigDecimal("1000000000000000")
    private val small = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
    private val operators = mapOf(
        "plus" to "+", "minus" to "-", "times" to "*", "multiplied by" to "*", "divided by" to "/",
        "percent of" to "%", "percent off" to "discount"
    )
    private data class Conversion(val scale: String, val family: String)
    private val units = mapOf(
        "seconds" to Conversion("1", "time"), "minutes" to Conversion("60", "time"),
        "hours" to Conversion("3600", "time"), "days" to Conversion("86400", "time"),
        "millimeters" to Conversion("0.001", "length"), "centimeters" to Conversion("0.01", "length"),
        "meters" to Conversion("1", "length"), "kilometers" to Conversion("1000", "length"),
        "inches" to Conversion("0.0254", "length"), "feet" to Conversion("0.3048", "length"),
        "grams" to Conversion("1", "mass"), "kilograms" to Conversion("1000", "mass"),
        "pounds" to Conversion("453.59237", "mass")
    )
    private val durationExpression = Regex("(.+) ([a-z]+) (plus|minus) (.+) ([a-z]+)")
    private val conversion = Regex("(.+) ([a-z]+) (?:to|in) ([a-z]+)")
    private val spokenOperator = Regex(" (multiplied by|divided by|percent of|percent off|plus|minus|times) ")
    private val symbolicOperator = Regex("(?<=\\d)\\s*([-+*/])\\s*")
    private val numeric = Regex("-?\\d{1,12}(?:\\.\\d{1,9})?")

    fun evaluate(raw: String): Answer? {
        if (raw.length !in 1..120) return null
        val text = raw.lowercase(Locale.ROOT).trim().trimEnd('?', '.', '!').replace(Regex("\\s+"), " ")
            .removePrefix("what is ").removePrefix("calculate ").removePrefix("convert ")
        return try {
            convert(text) ?: duration(text) ?: arithmetic(text)
        } catch (_: ArithmeticException) { null }
    }

    private fun convert(text: String): Answer? {
        val match = conversion.matchEntire(text) ?: return null
        val amount = number(match.groupValues[1]) ?: return null
        val from = unit(match.groupValues[2]) ?: return null
        val to = unit(match.groupValues[3]) ?: return null
        if (from.family != to.family) return null
        val result = checked(amount.multiply(BigDecimal(from.scale), context).divide(BigDecimal(to.scale), context))
        return Answer("${format(amount)} ${match.groupValues[2]} → ${match.groupValues[3]}", "${format(result)} ${match.groupValues[3]}")
    }

    private fun unit(name: String): Conversion? =
        units[name] ?: units[if (name == "foot") "feet" else name + if (name.endsWith("ch")) "es" else "s"]

    private fun duration(text: String): Answer? {
        val match = durationExpression.matchEntire(text) ?: return null
        val leftUnit = unit(match.groupValues[2])?.takeIf { it.family == "time" } ?: return null
        val rightUnit = unit(match.groupValues[5])?.takeIf { it.family == "time" } ?: return null
        val left = number(match.groupValues[1]) ?: return null
        val right = number(match.groupValues[4]) ?: return null
        val sign = if (match.groupValues[3] == "plus") 1 else -1
        val seconds = checked(left.multiply(BigDecimal(leftUnit.scale))
            .add(right.multiply(BigDecimal(rightUnit.scale)).multiply(BigDecimal(sign))))
        val minutes = seconds.divide(BigDecimal(60), context)
        return Answer(text, "${format(minutes)} minutes")
    }

    private fun arithmetic(text: String): Answer? {
        val spoken = spokenOperator.findAll(text).toList()
        val symbolic = if (spoken.isEmpty() && text.all { it.isDigit() || it in " .-+*/" }) symbolicOperator.findAll(text).toList() else emptyList()
        val matches = if (spoken.isEmpty()) symbolic else spoken
        if (matches.size !in 1..8) return null
        val values = ArrayList<BigDecimal>()
        val ops = ArrayList<String>()
        var cursor = 0
        for (match in matches) {
            values += number(text.substring(cursor, match.range.first).trim()) ?: return null
            ops += operators[match.groupValues[1]] ?: match.groupValues[1]
            cursor = match.range.last + 1
        }
        values += number(text.substring(cursor).trim()) ?: return null
        if ("discount" in ops && ops.size != 1) return null
        var sum = BigDecimal.ZERO
        var term = values.first()
        for ((index, op) in ops.withIndex()) {
            val next = values[index + 1]
            when (op) {
                "+" -> { sum = checked(sum.add(term, context)); term = next }
                "-" -> { sum = checked(sum.add(term, context)); term = next.negate() }
                "*" -> term = checked(term.multiply(next, context))
                "/" -> term = checked(term.divide(next, context))
                "%" -> term = checked(term.movePointLeft(2).multiply(next, context))
                "discount" -> term = checked(BigDecimal.ONE.subtract(term.movePointLeft(2)).multiply(next, context))
            }
        }
        val expression = buildString {
            append(format(values.first()))
            for ((i, op) in ops.withIndex()) {
                val display = when (op) { "%" -> "% of"; "discount" -> "% off"; "*" -> "×"; "/" -> "÷"; else -> op }
                append(" $display ${format(values[i + 1])}")
            }
        }
        return Answer(expression, format(checked(sum.add(term, context))))
    }

    private fun checked(value: BigDecimal): BigDecimal {
        if (value.abs() > limit) throw ArithmeticException("Calculation bound exceeded")
        return value
    }

    private fun format(value: BigDecimal) = value.setScale(minOf(9, maxOf(0, value.scale())), RoundingMode.HALF_EVEN)
        .stripTrailingZeros().toPlainString()

    private fun number(input: String): BigDecimal? {
        if (numeric.matches(input)) return input.toBigDecimalOrNull()
        val negative = input.startsWith("negative ") || input.startsWith("minus ")
        val words = (if (negative) input.substringAfter(' ') else input).replace('-', ' ').split(" point ")
        if (words.size !in 1..2) return null
        val integer = integer(words[0]) ?: return null
        val fraction = if (words.size == 1) "" else {
            val digits = words[1].split(' ').map { small.indexOf(it).takeIf { digit -> digit in 0..9 } ?: return null }
            if (digits.size !in 1..9) return null
            "." + digits.joinToString("")
        }
        return (if (negative) "-" else "").plus(integer).plus(fraction).toBigDecimalOrNull()
    }

    private fun integer(text: String): Int? {
        val hundred = text.split(" hundred", limit = 2)
        if (hundred.size == 1) return underHundred(text)
        val leading = underHundred(hundred[0])?.takeIf { it > 0 } ?: return null
        val suffix = hundred[1].trim().removePrefix("and ")
        return leading * 100 + (if (suffix.isEmpty()) 0 else underHundred(suffix) ?: return null)
    }

    private fun underHundred(text: String): Int? {
        small.indexOf(text).takeIf { it >= 0 }?.let { return it }
        val words = text.split(' ')
        val tensIndex = tens.indexOf(words.first())
        if (tensIndex < 0 || words.size > 2) return null
        val trailing = if (words.size == 1) 0 else small.indexOf(words[1]).takeIf { it in 1..9 } ?: return null
        return (tensIndex + 2) * 10 + trailing
    }
}
