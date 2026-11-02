package com.extrack.app

import android.content.Context

/** Caches the Firebase UID whose local financial database is currently open. */
object UserSession {
    const val LEGACY_USER_ID = "legacy"
    private const val PREFS = "extrack_session"
    private const val USER_ID_KEY = "active_user_id"

    fun activeUserId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(USER_ID_KEY, null)

    fun signIn(context: Context, userId: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(USER_ID_KEY, userId)
            .apply()
    }

    fun signOut(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(USER_ID_KEY)
            .apply()
    }
}
