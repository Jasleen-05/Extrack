package com.extrack.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class RecurringExpenseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != RecurringExpenseScheduler.ACTION_RECURRING_EXPENSE_DUE) return
        val userId = intent.getStringExtra(RecurringExpenseScheduler.EXTRA_USER_ID)
            ?: UserSession.activeUserId(context)
            ?: return
        val pendingResult = goAsync()
        Thread {
            try {
                RecurringExpenseScheduler.scheduleAll(context.applicationContext, userId)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }
}
