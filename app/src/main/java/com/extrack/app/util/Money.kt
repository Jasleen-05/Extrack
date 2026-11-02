package com.extrack.app.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

object Money {
    private val currencyFormat = NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 2
    }

    fun format(paise: Long): String = currencyFormat.format(paise / 100.0)

    fun parsePaise(value: String): Long? {
        val normalized = value.trim().replace(",", "")
        if (normalized.isEmpty()) return 0L
        return try {
            BigDecimal(normalized)
                .multiply(BigDecimal(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
                .takeIf { it >= 0L }
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun inputValue(paise: Long): String {
        if (paise <= 0L) return ""
        val rupees = paise / 100
        val cents = paise % 100
        return if (cents == 0L) rupees.toString() else "%d.%02d".format(Locale.US, rupees, cents)
    }
}
