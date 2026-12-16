package app.serenas

import android.content.Context

/** Small user settings (D76). Backed up with the data (D93): see the backup rules in res/xml. */
object Prefs {
    private const val NAME = "settings"
    private const val DEVICE = "device"
    private const val WEEKLY = "weekly_enabled"
    private const val NOTIFICATIONS_ASKED = "notifications_asked"
    private const val SKIPPED_PREFIX = "skipped_"

    private fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun weeklyEnabled(context: Context): Boolean = prefs(context).getBoolean(WEEKLY, true)
    fun setWeeklyEnabled(context: Context, value: Boolean) = prefs(context).edit().putBoolean(WEEKLY, value).apply()

    /**
     * The system notification dialog was shown on this phone. Kept apart from [NAME], which is
     * backed up: a new phone has not asked yet.
     */
    fun notificationsAsked(context: Context): Boolean = device(context).getBoolean(NOTIFICATIONS_ASKED, false)
    fun setNotificationsAsked(context: Context) = device(context).edit().putBoolean(NOTIFICATIONS_ASKED, true).apply()
    private fun device(context: Context) = context.getSharedPreferences(DEVICE, Context.MODE_PRIVATE)

    /** A first-run step the person answered with "Not now" (D93); settings still offer it. */
    fun skipped(context: Context, step: String): Boolean = prefs(context).getBoolean(SKIPPED_PREFIX + step, false)
    fun skip(context: Context, step: String) = prefs(context).edit().putBoolean(SKIPPED_PREFIX + step, true).apply()
}
