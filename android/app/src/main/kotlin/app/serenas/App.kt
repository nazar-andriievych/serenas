package app.serenas

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // D80: no periodic background job. The widget refreshes when the screen turns on and every
        // 5 min while it stays on (D58), the app refreshes when opened.
        app.serenas.data.Repository.get(this).store.firstRun()
        app.serenas.notify.WeeklyNotifier.schedule(this)
        app.serenas.widget.WakeRefresh.schedule(this)
    }
}
