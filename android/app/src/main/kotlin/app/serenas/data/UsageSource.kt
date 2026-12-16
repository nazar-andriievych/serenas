package app.serenas.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import app.serenas.core.EventType
import app.serenas.core.RawEvent

/** Reads screen, lock, activity and foreground-service events from Android. */
class UsageSource(private val context: Context) {

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun read(from: Long, until: Long): List<RawEvent> {
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(from, until) ?: return emptyList()
        val e = UsageEvents.Event()
        val out = ArrayList<RawEvent>(32_768)
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType in USED_TYPES) {
                out += RawEvent(e.timeStamp, e.eventType, e.packageName.orEmpty(), e.className.orEmpty())
            }
        }
        return out
    }

    companion object {
        /** Android keeps detailed events for 9-10 days (G5); ask for a bit more. */
        const val HISTORY_DAYS = 12L

        private val USED_TYPES = setOf(
            EventType.ACTIVITY_RESUMED, EventType.ACTIVITY_PAUSED, EventType.ACTIVITY_STOPPED,
            EventType.SCREEN_ON, EventType.SCREEN_OFF, EventType.KEYGUARD_SHOWN, EventType.KEYGUARD_HIDDEN,
            EventType.FGS_START, EventType.FGS_STOP, EventType.DEVICE_SHUTDOWN, EventType.DEVICE_STARTUP,
        )
    }
}
