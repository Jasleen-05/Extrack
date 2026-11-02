package com.extrack.app.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

object DailyBudgetCalculator {
    fun todayAllowancePaise(
        monthlyLimitPaise: Long,
        spentBeforeTodayPaise: Long,
        weekendExtraPercent: Int,
        fixedMonthlyPlansPaise: Map<String, Long>,
        fixedSpentThisMonthPaise: Map<String, Long>,
        fixedSpentTodayPaise: Map<String, Long>,
        travelDailyPlanPaise: Long,
        travelEveryDay: Boolean,
        travelSpentTodayPaise: Long
    ): Long {
        val flexiblePool = remainingFlexiblePoolPaise(
            monthlyLimitPaise,
            spentBeforeTodayPaise,
            fixedMonthlyPlansPaise,
            fixedSpentThisMonthPaise,
            fixedSpentTodayPaise,
            travelDailyPlanPaise,
            travelEveryDay,
            travelSpentTodayPaise
        ).coerceAtLeast(0L)
        if (flexiblePool == 0L) return 0L

        val extraPercent = weekendExtraPercent.coerceIn(0, 100)
        val todayStart = DateRanges.todayStart()
        val cursor = Calendar.getInstance().apply { timeInMillis = todayStart }
        val endExclusive = DateRanges.nextMonthStart()
        var totalWeight = 0L
        var todayWeight = 100L

        while (cursor.timeInMillis < endExclusive) {
            val weight = weightFor(cursor.get(Calendar.DAY_OF_WEEK), extraPercent)
            if (cursor.timeInMillis == todayStart) todayWeight = weight
            totalWeight += weight
            cursor.add(Calendar.DAY_OF_MONTH, 1)
        }

        if (totalWeight <= 0L) return 0L
        return BigDecimal.valueOf(flexiblePool)
            .multiply(BigDecimal.valueOf(todayWeight))
            .divide(BigDecimal.valueOf(totalWeight), 0, RoundingMode.DOWN)
            .longValueExact()
    }

    /** Remaining monthly room after prior spending and all fixed plans still due this month. */
    fun remainingFlexiblePoolPaise(
        monthlyLimitPaise: Long,
        spentBeforeTodayPaise: Long,
        fixedMonthlyPlansPaise: Map<String, Long>,
        fixedSpentThisMonthPaise: Map<String, Long>,
        fixedSpentTodayPaise: Map<String, Long>,
        travelDailyPlanPaise: Long,
        travelEveryDay: Boolean,
        travelSpentTodayPaise: Long
    ): Long {
        val availableBeforeToday = (monthlyLimitPaise - spentBeforeTodayPaise).coerceAtLeast(0L)
        val monthlyPlanReserve = fixedMonthlyPlansPaise.entries.fold(BigDecimal.ZERO) { total, (categoryId, amount) ->
            val spent = fixedSpentThisMonthPaise[categoryId]?.coerceAtLeast(0L) ?: 0L
            val reserve = (amount.coerceAtLeast(0L) - spent).coerceAtLeast(0L)
            total.add(BigDecimal.valueOf(reserve))
        }
        val fixedSpentToday = fixedSpentTodayPaise.values.fold(BigDecimal.ZERO) { total, amount ->
            total.add(BigDecimal.valueOf(amount.coerceAtLeast(0L)))
        }
        val travelPlan = travelDailyPlanPaise.coerceAtLeast(0L)
        val scheduledTravelToday = if (isTravelScheduledToday(travelEveryDay)) travelPlan else 0L
        val coveredTravelToday = travelSpentTodayPaise.coerceAtLeast(0L).coerceAtMost(scheduledTravelToday)
        val travelReserveToday = (scheduledTravelToday - coveredTravelToday).coerceAtLeast(0L)
        val futureTravelReserve = BigDecimal.valueOf(travelPlan)
            .multiply(BigDecimal.valueOf(scheduledTravelDaysAfterToday(travelEveryDay)))
        val plannedAndSpentFixed = fixedSpentToday
            .add(BigDecimal.valueOf(coveredTravelToday))
            .add(monthlyPlanReserve)
            .add(BigDecimal.valueOf(travelReserveToday))
            .add(futureTravelReserve)
        return BigDecimal.valueOf(availableBeforeToday)
            .subtract(plannedAndSpentFixed)
            .longValueExact()
    }

    fun travelPlanCoveredTodayPaise(
        travelDailyPlanPaise: Long,
        travelEveryDay: Boolean,
        travelSpentTodayPaise: Long
    ): Long {
        val plannedToday = if (isTravelScheduledToday(travelEveryDay)) travelDailyPlanPaise.coerceAtLeast(0L) else 0L
        return travelSpentTodayPaise.coerceAtLeast(0L).coerceAtMost(plannedToday)
    }

    fun isWeekend(): Boolean {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return day == Calendar.SATURDAY || day == Calendar.SUNDAY
    }

    private fun isTravelScheduledToday(everyDay: Boolean): Boolean {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return everyDay || (day != Calendar.SATURDAY && day != Calendar.SUNDAY)
    }

    private fun scheduledTravelDaysAfterToday(everyDay: Boolean): Long {
        val cursor = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, 1)
        }
        val endExclusive = DateRanges.nextMonthStart()
        var days = 0L
        while (cursor.timeInMillis < endExclusive) {
            val day = cursor.get(Calendar.DAY_OF_WEEK)
            if (everyDay || (day != Calendar.SATURDAY && day != Calendar.SUNDAY)) days++
            cursor.add(Calendar.DAY_OF_MONTH, 1)
        }
        return days
    }

    private fun weightFor(dayOfWeek: Int, weekendExtraPercent: Int): Long {
        val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY
        return if (isWeekend) 100L + weekendExtraPercent else 100L
    }
}
