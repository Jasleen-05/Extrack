package com.extrack.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.extrack.app.data.ExtrackDatabase

object RecurringExpenseScheduler {
    const val ACTION_RECURRING_EXPENSE_DUE = "com.extrack.app.action.RECURRING_EXPENSE_DUE"
    const val EXTRA_USER_ID = "com.extrack.app.extra.USER_ID"

    fun scheduleAll(context: Context, userId: String? = UserSession.activeUserId(context)) {
        if (userId.isNullOrBlank()) return
        val database = ExtrackDatabase(context, userId)
        database.materializeDueRecurringExpenses()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = System.currentTimeMillis()
        database.getRecurringExpenseSchedules().forEach { schedule ->
            val pendingIntent = pendingIntent(context, schedule.id, userId)
            if (schedule.active) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    schedule.nextOccurrenceAt.coerceAtLeast(now + 1_000L),
                    pendingIntent
                )
            } else {
                alarmManager.cancel(pendingIntent)
            }
        }
    }

    fun cancelAll(context: Context, userId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        ExtrackDatabase(context, userId).getRecurringExpenseSchedules().forEach { schedule ->
            alarmManager.cancel(pendingIntent(context, schedule.id, userId))
        }
    }

    private fun pendingIntent(context: Context, templateId: Long, userId: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            10_000 + 31 * userId.hashCode() + templateId.hashCode(),
            Intent(context, RecurringExpenseReceiver::class.java)
                .setAction(ACTION_RECURRING_EXPENSE_DUE)
                .setData(Uri.parse("extrack://recurring-expense/$userId/$templateId"))
                .putExtra(EXTRA_USER_ID, userId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
