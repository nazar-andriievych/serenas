package app.serenas.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.activity.ComponentActivity
import android.graphics.Canvas
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import app.serenas.R
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.util.TimeZone

/**
 * Screenshots of the real screens with [MockData] for the download page (public/docs/img).
 * Skipped unless run with -Pscreenshots (see app/build.gradle.kts).
 * 384 dp at 450 dpi gives a 1080 px wide portrait image.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h853dp-450dpi")
class MarketingScreenshots {

    /** The compose rule starts a bare ComponentActivity, which the app manifest does not declare. */
    @get:Rule(order = 0) val registerHost = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

    private val outDir: File? = System.getProperty("screenshots.dir")?.let(::File)

    @Before
    fun setUp() {
        assumeTrue("run with -Pscreenshots", outDir != null)
        TimeZone.setDefault(TimeZone.getTimeZone(MockData.zone))
    }

    private val state = UiState(
        loading = false,
        snapshot = MockData.snapshot(),
        usageAccess = true,
        healthAvailable = true,
        healthMissing = false,
        hasWidget = true,
        weeklyEnabled = true,
        notificationsAllowed = true,
    )

    private fun show(ui: UiState, night: Boolean = false) {
        if (night) RuntimeEnvironment.setQualifiers("+night")
        compose.setContent { AppTheme { MainScreen(ui, NoActions) } }
        compose.waitForIdle()
    }

    private fun save(name: String) {
        compose.waitForIdle()
        // Drawn in software: captureToImage() waits for a hardware frame that never comes here.
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        outDir!!.mkdirs()
        File(outDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    @Test fun home() {
        show(state)
        save("home.png")
    }

    @Test fun homeDark() {
        show(state, night = true)
        save("home-dark.png")
    }

    /** A finished Saturday with every category; phone time revealed, as one tap does in the app. */
    @Test fun day() {
        show(state.copy(screen = Screen.Day(MockData.today.minusDays(1))))
        compose.onNodeWithText(string(R.string.phone_show)).performClick()
        save("day.png")
        // Items: top bar, number and hours, breakdown, timeline.
        compose.onNode(hasScrollAction()).performScrollToIndex(3)
        save("day-timeline.png")
    }

    @Test fun settings() {
        show(state.copy(screen = Screen.Settings))
        save("settings.png")
    }

    /**
     * The widget picker previews are two masks (accent and ink) that the launcher tints over the
     * widget background; here they are put together the same way, in the light colors.
     */
    @Test fun widgets() {
        val res = compose.activity.resources
        fun widget(name: String, preview: String) {
            val accent = BitmapFactory.decodeResource(res, res.getIdentifier("${preview}_accent", "drawable", compose.activity.packageName))
            val ink = BitmapFactory.decodeResource(res, res.getIdentifier("${preview}_ink", "drawable", compose.activity.packageName))
            val out = Bitmap.createBitmap(accent.width, accent.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            // Previews are drawn at 2 px per dp; 28 dp is the widget corner radius before Android 12.
            val radius = 2 * 28f
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = res.getColor(R.color.widget_surface, null) }
            canvas.drawRoundRect(RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), radius, radius, bg)
            for ((mask, color) in listOf(accent to R.color.widget_accent, ink to R.color.widget_ink)) {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(res.getColor(color, null), PorterDuff.Mode.SRC_IN)
                }
                canvas.drawBitmap(mask, 0f, 0f, paint)
            }
            outDir!!.mkdirs()
            File(outDir, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        widget("widget-week.png", "widget_preview_week_wide")
        widget("widget-pace.png", "widget_preview_pace_wide")
    }

    private object NoActions : Actions {
        override fun refresh() {}
        override fun openUsageAccess() {}
        override fun openAppDetails() {}
        override fun requestHealth() {}
        override fun openHealthPermissions() {}
        override fun installHealth() {}
        override fun addWidget() {}
        override fun enableNotifications() {}
        override fun skip(step: String) {}
        override fun openDay(date: LocalDate) {}
        override fun openSettings() {}
        override fun reportProblem() {}
        override fun setWeekly(enabled: Boolean) {}
        override fun openNotificationSettings() {}
        override fun back() {}
    }
}
