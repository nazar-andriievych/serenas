package app.serenas.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.app.NotificationManagerCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.serenas.Prefs
import app.serenas.R
import app.serenas.data.HealthSource
import app.serenas.data.Repository
import app.serenas.widget.LivedWidgetProvider
import app.serenas.widget.WakeRefresh
import app.serenas.notify.WeeklyNotifier
import app.serenas.data.Snapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class UiState(
    val loading: Boolean = true,
    val snapshot: Snapshot? = null,
    val usageAccess: Boolean = true,
    val healthAvailable: Boolean = false,
    val healthMissing: Boolean = false,
    /** Health Connect is a separate app here and is missing or too old (Android 13 and earlier). */
    val healthInstallable: Boolean = false,
    val hasWidget: Boolean = true,
    val canPinWidget: Boolean = false,
    /** First-run steps answered with "Not now" (D93). */
    val skipped: Set<String> = emptySet(),
    val weeklyEnabled: Boolean = true,
    val notificationsAllowed: Boolean = true,
    val screen: Screen = Screen.Home,
    /** The add-widget dialog was opened in this session. */
    val widgetRequested: Boolean = false,
)

/** First-run steps after the usage access, shown one at a time on the home screen (D93). */
object Step {
    const val HEALTH = "health"
    const val HEALTH_INSTALL = "health_install"
    const val WIDGET = "widget"
    const val NOTIFICATIONS = "notifications"
    val ALL = listOf(HEALTH, HEALTH_INSTALL, WIDGET, NOTIFICATIONS)
}

interface Actions {
    fun refresh()
    fun openUsageAccess()
    fun openAppDetails()
    fun requestHealth()
    fun openHealthPermissions()
    fun installHealth()
    fun addWidget()
    fun enableNotifications()
    fun skip(step: String)
    fun openDay(date: LocalDate)
    fun openSettings()
    fun reportProblem()
    fun setWeekly(enabled: Boolean)
    fun openNotificationSettings()
    fun back()
}

class MainActivity : ComponentActivity(), Actions {

    private val state = MutableStateFlow(UiState())
    private val repo by lazy { Repository.get(this) }

    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // A refusal in the system dialog is an answer too: the card does not come back (D93).
        if (!granted) Prefs.skip(this, Step.NOTIFICATIONS)
        refresh()
    }

    private val healthLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // D93: nothing is asked at start. Known at once, so the welcome card does not appear late.
        state.update { it.copy(usageAccess = repo.usage.hasAccess()) }
        setContent {
            AppTheme {
                val ui by state.collectAsStateWithLifecycle()
                MainScreen(ui, this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        state.update { it.copy(loading = true) }
        lifecycleScope.launch {
            val snapshot = runCatching { repo.refresh("app") }.getOrNull()
            val granted = repo.health.granted()
            state.update {
                it.copy(
                    loading = false,
                    snapshot = snapshot ?: it.snapshot,
                    usageAccess = repo.usage.hasAccess(),
                    healthAvailable = repo.health.available(),
                    healthMissing = !granted.containsAll(repo.health.permissions),
                    healthInstallable = repo.health.installable(),
                    hasWidget = it.widgetRequested || WakeRefresh.hasWidgets(this@MainActivity),
                    canPinWidget = AppWidgetManager.getInstance(this@MainActivity).isRequestPinAppWidgetSupported,
                    skipped = Step.ALL.filterTo(HashSet()) { step -> Prefs.skipped(this@MainActivity, step) },
                    weeklyEnabled = Prefs.weeklyEnabled(this@MainActivity),
                    notificationsAllowed = NotificationManagerCompat.from(this@MainActivity).areNotificationsEnabled(),
                )
            }
        }
    }

    override fun openUsageAccess() {
        // With the package the system opens this app's switch directly (Android 10+).
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", packageName, null))
        if (!tryStart(direct)) startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    /** The app's own page, where the ⋮ menu holds "Allow restricted settings" (Android 13+). */
    override fun openAppDetails() {
        tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    override fun requestHealth() {
        healthLauncher.launch(repo.health.permissions)
    }

    /**
     * What was granted in Health Connect. Its per-app screen (ACTION_MANAGE_HEALTH_PERMISSIONS)
     * needs GRANT_RUNTIME_PERMISSIONS, so only the system may open it; the app info page leads
     * there in two taps: Permissions, then the health item. The request dialog shows nothing
     * when everything is already granted.
     */
    override fun openHealthPermissions() {
        if (!tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))) requestHealth()
    }

    override fun installHealth() {
        val id = HealthSource.PROVIDER_PACKAGE
        val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id&url=healthconnect%3A%2F%2Fonboarding"))
            .setPackage("com.android.vending").putExtra("overlay", true).putExtra("callerId", packageName)
        if (!tryStart(store)) tryStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")))
    }

    /**
     * D93: offers the week widget (4×2) through the launcher's own dialog. The card hides at once:
     * the widget appears only after the dialog closes, and a refusal there is an answer too.
     */
    override fun addWidget() {
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, LivedWidgetProvider::class.java)
        if (runCatching { manager.requestPinAppWidget(provider, null, null) }.getOrDefault(false)) {
            state.update { it.copy(widgetRequested = true, hasWidget = true) }
        }
    }

    override fun enableNotifications() {
        if (!Prefs.weeklyEnabled(this)) setWeekly(true) else openNotificationSettings()
    }

    override fun skip(step: String) {
        Prefs.skip(this, step)
        state.update { it.copy(skipped = it.skipped + step) }
    }

    override fun reportProblem() {
        lifecycleScope.launch {
            val text = ProblemReport.build(this@MainActivity, repo)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.report_subject, getString(R.string.app_name)))
                .putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, getString(R.string.report_title)))
        }
    }

    private fun tryStart(intent: Intent): Boolean =
        runCatching { startActivity(intent) }.isSuccess

    override fun openDay(date: LocalDate) {
        state.update { it.copy(screen = Screen.Day(date)) }
    }

    override fun openSettings() {
        state.update { it.copy(screen = Screen.Settings) }
    }

    override fun setWeekly(enabled: Boolean) {
        Prefs.setWeeklyEnabled(this, enabled)
        WeeklyNotifier.schedule(this, replace = true)
        state.update { it.copy(weeklyEnabled = enabled) }
        if (enabled && !state.value.notificationsAllowed) openNotificationSettings()
    }

    override fun openNotificationSettings() {
        // The system dialog shows only the first time and once more after a refusal; then only settings remain.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!Prefs.notificationsAsked(this) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        ) {
            Prefs.setNotificationsAsked(this)
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    override fun back() {
        state.update { it.copy(screen = Screen.Home) }
    }
}
