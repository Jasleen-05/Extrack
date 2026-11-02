package com.extrack.app

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.extrack.app.data.ExtrackDatabase
import com.extrack.app.model.ExpenseCategories
import com.extrack.app.util.DailyBudgetCalculator
import com.extrack.app.util.DateRanges
import com.extrack.app.util.Money
import java.util.Calendar

object DailyReminderScheduler {
    private const val PREFS = "extrack_reminders_"
    private const val ENABLED_KEY = "daily_limit_reminder_enabled"
    const val CHANNEL_ID = "daily_budget"
    const val EXTRA_USER_ID = "com.extrack.app.extra.USER_ID"

    fun isEnabled(
        context: Context,
        userId: String? = UserSession.activeUserId(context)
    ): Boolean = userId != null && preferences(context, userId).getBoolean(ENABLED_KEY, false)

    fun enable(context: Context, userId: String? = UserSession.activeUserId(context)) {
        if (userId.isNullOrBlank()) return
        preferences(context, userId)
            .edit()
            .putBoolean(ENABLED_KEY, true)
            .apply()
        createChannel(context)
        schedule(context, userId)
    }

    fun disable(context: Context, userId: String? = UserSession.activeUserId(context)) {
        if (userId.isNullOrBlank()) return
        preferences(context, userId)
            .edit()
            .putBoolean(ENABLED_KEY, false)
            .apply()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(reminderPendingIntent(context, userId))
    }

    fun rescheduleIfEnabled(context: Context, userId: String? = UserSession.activeUserId(context)) {
        if (userId.isNullOrBlank() || !isEnabled(context, userId)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        createChannel(context)
        schedule(context, userId)
    }

    fun cancelForAccount(context: Context, userId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(reminderPendingIntent(context, userId))
    }

    private fun preferences(context: Context, userId: String) =
        context.getSharedPreferences("$PREFS$userId", Context.MODE_PRIVATE)

    private fun schedule(context: Context, userId: String) {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            calendar.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            reminderPendingIntent(context, userId)
        )
    }

    private fun reminderPendingIntent(context: Context, userId: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        4210 + userId.hashCode(),
        Intent(context, DailyReminderReceiver::class.java)
            .setData(android.net.Uri.parse("extrack://daily-reminder/$userId"))
            .putExtra(EXTRA_USER_ID, userId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Daily budget reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A daily reminder with your suggested spending amount"
            }
        )
    }
}

class DailyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val userId = intent?.getStringExtra(DailyReminderScheduler.EXTRA_USER_ID)
            ?: UserSession.activeUserId(context)
            ?: return
        RecurringExpenseScheduler.scheduleAll(context.applicationContext, userId)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val database = ExtrackDatabase(context, userId)
        val settings = database.getBudgetSettings()
        val todayStart = DateRanges.todayStart()
        val todaySpent = database.sumExpenses(todayStart, DateRanges.tomorrowStart())
        val monthStart = DateRanges.monthStart()
        val nextMonth = DateRanges.nextMonthStart()
        val monthSpent = database.sumExpenses(monthStart, nextMonth)
        val spentBeforeToday = (monthSpent - todaySpent).coerceAtLeast(0L)
        val monthByCategory = database.sumByCategory(monthStart, nextMonth)
        val todayByCategory = database.sumByCategory(todayStart, DateRanges.tomorrowStart())
        val categoryBudgets = database.getCategoryBudgets()
        val categories = database.getExpenseCategories()
        val allCategories = database.getExpenseCategories(includeHidden = true)
        val recurringPlanIds = ExpenseCategories.recurringMonthlyPlanIds(categories)
            .intersect(database.getRecurringCategoryIds())
        val recurringMonthlyPlan = recurringPlanIds
            .associateWith { categoryBudgets[it] ?: 0L }
        val fixedSpentThisMonth = recurringPlanIds
            .associateWith { monthByCategory[it] ?: 0L }
        val fixedSpentToday = recurringPlanIds
            .associateWith { todayByCategory[it] ?: 0L }
        val travelIds = listOf(ExpenseCategories.TRAVEL_ID) +
            ExpenseCategories.descendants(ExpenseCategories.TRAVEL_ID, allCategories).map { it.id }
        val travelSpentToday = travelIds.sumOf { todayByCategory[it] ?: 0L }
        val dailyPlan = DailyBudgetCalculator.todayAllowancePaise(
            monthlyLimitPaise = settings.monthlyLimitPaise,
            spentBeforeTodayPaise = spentBeforeToday,
            weekendExtraPercent = settings.weekendExtraPercent,
            fixedMonthlyPlansPaise = recurringMonthlyPlan,
            fixedSpentThisMonthPaise = fixedSpentThisMonth,
            fixedSpentTodayPaise = fixedSpentToday,
            travelDailyPlanPaise = settings.travelDailyPaise,
            travelEveryDay = settings.travelEveryDay,
            travelSpentTodayPaise = travelSpentToday
        )
        val plannedFixedSpentToday = fixedSpentToday.values.sum() + DailyBudgetCalculator.travelPlanCoveredTodayPaise(
            settings.travelDailyPaise,
            settings.travelEveryDay,
            travelSpentToday
        )
        val flexibleSpentToday = (todaySpent - plannedFixedSpentToday).coerceAtLeast(0L)
        val remaining = (dailyPlan - flexibleSpentToday).coerceAtLeast(0L)

        val openApp = PendingIntent.getActivity(
            context,
            4211 + userId.hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, DailyReminderScheduler.CHANNEL_ID)
        } else {
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Your Extrack limit for today")
            .setContentText("You can spend ${Money.format(remaining)} flexibly today")
            .setStyle(Notification.BigTextStyle().bigText("You can spend ${Money.format(remaining)} flexibly today after your saved monthly and travel plans. Based on the expenses you've entered so far."))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(4212 + userId.hashCode(), notification)
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            DailyReminderScheduler.rescheduleIfEnabled(context)
            RecurringExpenseScheduler.scheduleAll(context.applicationContext)
        }
    }
}
