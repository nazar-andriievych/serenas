package app.serenas.core

import app.serenas.core.EventType.ACTIVITY_PAUSED
import app.serenas.core.EventType.ACTIVITY_RESUMED
import app.serenas.core.EventType.DEVICE_SHUTDOWN
import app.serenas.core.EventType.DEVICE_STARTUP
import app.serenas.core.EventType.FGS_START
import app.serenas.core.EventType.FGS_STOP
import app.serenas.core.EventType.KEYGUARD_HIDDEN
import app.serenas.core.EventType.KEYGUARD_SHOWN
import app.serenas.core.EventType.SCREEN_OFF
import app.serenas.core.EventType.SCREEN_ON
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Synthetic scenarios, one per rule from DECISIONS.md. */
class CalculatorTest {

    private val zone = ZoneId.of("Europe/Kyiv")
    private val calc = Calculator(zone)

    private fun t(day: Int, h: Int, m: Int = 0) =
        LocalDateTime.of(2026, 11, day, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun ev(time: Long, type: Int, pkg: String = "android", cls: String = "") = RawEvent(time, type, pkg, cls)

    private fun unlock(at: Long) = listOf(ev(at, SCREEN_ON), ev(at, KEYGUARD_HIDDEN))
    private fun lock(at: Long) = listOf(ev(at, SCREEN_OFF), ev(at, KEYGUARD_SHOWN))

    /** Total of [kind] inside [from, to). */
    private fun Result.total(kind: Kind, from: Long, to: Long) =
        segments.filter { it.kind == kind }.sumOf { maxOf(0L, minOf(it.end, to) - maxOf(it.start, from)) }

    private val min = Rules.MINUTE

    @Test
    fun `unlocked time is phone, locked time is lived (D2, D12)`() {
        val events = listOf(ev(t(10, 9), SCREEN_OFF)) + unlock(t(10, 10)) + lock(t(10, 10, 30))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 12))
        assertEquals(30 * min, r.total(Kind.PHONE, t(10, 9), t(10, 12)))
        assertEquals(150 * min, r.total(Kind.JUST_LIVED, t(10, 9), t(10, 12)))
    }

    @Test
    fun `glance without unlock does not break lived time (D12)`() {
        val events = listOf(
            ev(t(10, 9), SCREEN_OFF), ev(t(10, 9), KEYGUARD_SHOWN),
            ev(t(10, 10), SCREEN_ON), ev(t(10, 10, 5), SCREEN_OFF),
        )
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 11))
        assertEquals(0L, r.total(Kind.PHONE, t(10, 9), t(10, 11)))
    }

    @Test
    fun `device without lock screen counts screen on as phone`() {
        val events = listOf(ev(t(10, 9), SCREEN_ON), ev(t(10, 9, 20), SCREEN_OFF))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 10))
        assertEquals(20 * min, r.total(Kind.PHONE, t(10, 9), t(10, 10)))
    }

    @Test
    fun `call at the ear counts as lived even though the screen is on (D29, D35)`() {
        val inc = "com.samsung.android.incallui"
        val events = listOf(ev(t(10, 9), SCREEN_OFF)) + unlock(t(10, 10)) + listOf(
            ev(t(10, 10, 1), ACTIVITY_RESUMED, "com.samsung.android.dialer", "DialtactsActivity"),
            ev(t(10, 10, 2), FGS_START, inc, "com.android.incallui.InCallServiceImpl"),
            ev(t(10, 10, 2), ACTIVITY_PAUSED, "com.samsung.android.dialer", "DialtactsActivity"),
            ev(t(10, 10, 2), ACTIVITY_RESUMED, inc, "com.android.incallui.call.InCallActivity"),
            ev(t(10, 10, 12), FGS_STOP, inc, "com.android.incallui.InCallServiceImpl"),
        ) + lock(t(10, 10, 13))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 11))
        assertEquals(10 * min, r.total(Kind.CALL, t(10, 9), t(10, 11)))
        assertEquals(3 * min, r.total(Kind.PHONE, t(10, 9), t(10, 11)))  // dialing + after the call
    }

    @Test
    fun `other app on screen during a call is phone time (D35)`() {
        val tg = "org.telegram.messenger"
        val events = listOf(ev(t(10, 9), SCREEN_OFF)) + unlock(t(10, 10)) + listOf(
            ev(t(10, 10), ACTIVITY_RESUMED, tg, "org.telegram.ui.LaunchActivity"),
            ev(t(10, 10), FGS_START, tg, "org.telegram.messenger.voip.VoIPService"),
            ev(t(10, 10, 5), ACTIVITY_PAUSED, tg, "org.telegram.ui.LaunchActivity"),
            ev(t(10, 10, 5), ACTIVITY_RESUMED, "com.instagram.android", "MainActivity"),
            ev(t(10, 10, 15), ACTIVITY_PAUSED, "com.instagram.android", "MainActivity"),
            ev(t(10, 10, 15), ACTIVITY_RESUMED, tg, "org.telegram.ui.LaunchActivity"),
            ev(t(10, 10, 20), FGS_STOP, tg, "org.telegram.messenger.voip.VoIPService"),
        ) + lock(t(10, 10, 20))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 11))
        assertEquals(10 * min, r.total(Kind.CALL, t(10, 10), t(10, 10, 20)))
        assertEquals(10 * min, r.total(Kind.PHONE, t(10, 10), t(10, 10, 20)))
    }

    @Test
    fun `video conferencing is not a call (D35)`() {
        val zoom = "us.zoom.videomeetings"
        val events = listOf(ev(t(10, 9), SCREEN_OFF)) + unlock(t(10, 10)) + listOf(
            ev(t(10, 10), ACTIVITY_RESUMED, zoom, "ZmConfActivity"),
            ev(t(10, 10), FGS_START, zoom, "com.zipow.videobox.ConfService"),
            ev(t(10, 11), FGS_STOP, zoom, "com.zipow.videobox.ConfService"),
        ) + lock(t(10, 11))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 12))
        assertEquals(0L, r.total(Kind.CALL, t(10, 9), t(10, 12)))
        assertEquals(60 * min, r.total(Kind.PHONE, t(10, 9), t(10, 12)))
    }

    @Test
    fun `audio with the screen off is its own category, with the screen unlocked it is phone (D29, D42)`() {
        val yt = "com.google.android.apps.youtube.music"
        val svc = "com.google.android.libraries.youtube.player.background.service.BackgroundPlayerService"
        val events = listOf(ev(t(10, 9), SCREEN_OFF)) + unlock(t(10, 10)) + listOf(
            ev(t(10, 10), FGS_START, yt, svc),
        ) + lock(t(10, 10, 10)) + listOf(ev(t(10, 10, 40), FGS_STOP, yt, svc))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 11))
        assertEquals(10 * min, r.total(Kind.PHONE, t(10, 10), t(10, 11)))
        assertEquals(30 * min, r.total(Kind.AUDIO, t(10, 10), t(10, 11)))
    }

    /** Declared service types as seen in the manifests on the author's phone (D61). */
    private val catalog = object : ServiceCatalog {
        val types = mapOf(
            "org.telegram.messenger/org.telegram.messenger.voip.VoIPService" to 0xe2,
            "org.telegram.messenger/org.telegram.messenger.MusicPlayerService" to 0x02,
            "com.whatsapp/com.whatsapp.calling.service.VoiceFGService" to 0xe4,
            "com.viber.voip/androidx.work.impl.foreground.SystemForegroundService" to 0xc5,
            "com.sec.android.app.voicenote/com.sec.android.app.voicenote.service.VoiceNoteService" to 0x80,
            "com.newmusic/com.newmusic.PlayerService" to 0x02,
            "com.newmessenger/com.newmessenger.CallService" to 0x84,
            "com.maps/com.maps.NavigationService" to 0x08,
            "com.spotify.music/com.spotify.SyncService" to 0x01,
        )
        override fun declaredType(pkg: String, cls: String) = types["$pkg/$cls"]
        override fun isInCallService(pkg: String, cls: String) = cls == "com.othervendor.InCallServiceImpl"
        override val callUiPackages = setOf("com.othervendor.dialer")
    }

    /** Kind of the middle of a 10-minute [pkg]/[cls] service, phone locked or unlocked with [screen] on top. */
    private fun kindOfService(pkg: String, cls: String, unlocked: Boolean, screen: String = pkg): Kind {
        val c = Calculator(zone, services = catalog)
        val events = listOf(ev(t(10, 9), SCREEN_OFF), ev(t(10, 9), KEYGUARD_SHOWN)) +
            (if (unlocked) unlock(t(10, 10)) + ev(t(10, 10), ACTIVITY_RESUMED, screen, "Main") else emptyList()) +
            listOf(ev(t(10, 10, 1), FGS_START, pkg, cls), ev(t(10, 10, 11), FGS_STOP, pkg, cls)) +
            lock(t(10, 10, 12))
        val r = c.compute(events, emptyList(), emptyList(), until = t(10, 11))
        return r.segments.first { t(10, 10, 6) in it.start until it.end }.kind
    }

    @Test
    fun `calls and audio are recognised by the declared service type, without a list (D61)`() {
        // Not in any built-in list.
        assertEquals(Kind.CALL, kindOfService("com.newmessenger", "com.newmessenger.CallService", unlocked = true))
        assertEquals(Kind.AUDIO, kindOfService("com.newmusic", "com.newmusic.PlayerService", unlocked = false))
        assertEquals(Kind.CALL, kindOfService("com.othervendor", "com.othervendor.InCallServiceImpl", unlocked = true, screen = "com.othervendor.dialer"))
        // Telegram call declares media playback too, but the microphone makes it a call.
        assertEquals(Kind.CALL, kindOfService("org.telegram.messenger", "org.telegram.messenger.voip.VoIPService", unlocked = true))
        assertEquals(Kind.CALL, kindOfService("com.whatsapp", "com.whatsapp.calling.service.VoiceFGService", unlocked = true))
        assertEquals(Kind.AUDIO, kindOfService("org.telegram.messenger", "org.telegram.messenger.MusicPlayerService", unlocked = false))
    }

    @Test
    fun `recorders, WorkManager and other service types are not calls (D61)`() {
        assertEquals(Kind.PHONE, kindOfService("com.sec.android.app.voicenote", "com.sec.android.app.voicenote.service.VoiceNoteService", unlocked = true))
        assertEquals(Kind.PHONE, kindOfService("com.viber.voip", "androidx.work.impl.foreground.SystemForegroundService", unlocked = true))
        assertEquals(Kind.JUST_LIVED, kindOfService("com.maps", "com.maps.NavigationService", unlocked = false))
        // A known type wins over the fallback list: Spotify's "any service" rule no longer applies.
        assertEquals(Kind.JUST_LIVED, kindOfService("com.spotify.music", "com.spotify.SyncService", unlocked = false))
        // Unknown type: the fallback list still works.
        assertEquals(Kind.AUDIO, kindOfService("com.spotify.music", "com.spotify.Unknown", unlocked = false))
    }

    @Test
    fun `workout only labels screen-off time, unlocks stay phone (D31)`() {
        val events = listOf(ev(t(10, 9), SCREEN_OFF)) + unlock(t(10, 10, 20)) + lock(t(10, 10, 25))
        val w = listOf(Workout(t(10, 10), t(10, 11)))
        val r = calc.compute(events, emptyList(), w, until = t(10, 12))
        assertEquals(55 * min, r.total(Kind.WORKOUT, t(10, 9), t(10, 12)))
        assertEquals(5 * min, r.total(Kind.PHONE, t(10, 9), t(10, 12)))
    }

    @Test
    fun `switched off phone counts as lived only with explicit shutdown and startup (D41)`() {
        // Afternoon, so that no stretch falls into the night window used for sleep estimates.
        val events = listOf(
            ev(t(10, 13), SCREEN_OFF), ev(t(10, 13), KEYGUARD_SHOWN),
            ev(t(10, 14), DEVICE_SHUTDOWN), ev(t(10, 16), DEVICE_STARTUP),
            ev(t(10, 16, 30), SCREEN_OFF),
            // A crash: startup with no shutdown before it.
            ev(t(10, 18), DEVICE_STARTUP),
        )
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 19))
        assertEquals(120 * min, r.total(Kind.DEVICE_OFF, t(10, 13), t(10, 19)))
        assertEquals(90 * min, r.total(Kind.UNKNOWN, t(10, 13), t(10, 19)))
    }

    @Test
    fun `unlock logged in the same millisecond as startup is kept`() {
        val events = listOf(
            ev(t(10, 13), SCREEN_OFF), ev(t(10, 13), KEYGUARD_SHOWN),
            ev(t(10, 14), DEVICE_SHUTDOWN),
            ev(t(10, 15), SCREEN_ON), ev(t(10, 15), KEYGUARD_SHOWN), ev(t(10, 15), KEYGUARD_HIDDEN), ev(t(10, 15), DEVICE_STARTUP),
        ) + lock(t(10, 16))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 17))
        assertEquals(60 * min, r.total(Kind.PHONE, t(10, 13), t(10, 17)))
    }

    @Test
    fun `days run 04_00 to 04_00 and sleep is subtracted (D50, D51)`() {
        val events = listOf(ev(t(9, 12), SCREEN_OFF)) + unlock(t(10, 9)) + lock(t(10, 9, 30)) +
            unlock(t(11, 3)) + lock(t(11, 3, 30))
        // Night 1: 23:00 -> 08:00. Night 2 starts after 04:00: 04:10 -> 11:00.
        val sleep = listOf(Interval(t(9, 23), t(10, 8)), Interval(t(11, 4, 10), t(11, 11)))
        val r = calc.compute(events, sleep, emptyList(), until = t(11, 12))
        val day10 = r.days.single { it.date.dayOfMonth == 10 }
        assertEquals(t(10, 4), day10.start)
        assertEquals(t(11, 4), day10.end)
        assertTrue(day10.complete)
        // 04:00-08:00 of night 1 plus nothing of night 2 (it starts after 04:00 on the 11th).
        assertEquals(4 * 60 * min, day10.sleep)
        // 09:00-09:30 and 03:00-03:30.
        assertEquals(60 * min, day10.phone)
        assertEquals(19 * 60 * min, day10.lived)
        assertEquals(day10.end - day10.start, day10.byKind.values.sum())
    }

    @Test
    fun `without health connect the longest finished night stretch is sleep (D13)`() {
        val events = listOf(ev(t(9, 20), SCREEN_OFF)) + unlock(t(9, 23)) + lock(t(9, 23, 30)) +
            unlock(t(10, 7, 30)) + lock(t(10, 8))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 9))
        val est = r.sleep.single()
        assertTrue(est.estimated)
        assertEquals(t(9, 23, 30), est.start)
        assertEquals(t(10, 7, 30), est.end)
    }

    @Test
    fun `an ongoing evening without the phone is not mistaken for sleep (D13)`() {
        val events = listOf(ev(t(9, 12), SCREEN_OFF)) + unlock(t(9, 19)) + lock(t(9, 19, 10))
        // 23:59 the same evening: locked since 19:10 (4.8 h), but not finished.
        val r = calc.compute(events, emptyList(), emptyList(), until = t(9, 23, 59))
        assertTrue(r.sleep.isEmpty())
    }

    @Test
    fun `longest lived stretch spans categories but not phone time (D21)`() {
        val yt = "com.google.android.apps.youtube.music"
        val events = listOf(ev(t(10, 9), SCREEN_OFF), ev(t(10, 9, 30), FGS_START, yt, "BackgroundPlayerService"),
            ev(t(10, 10), FGS_STOP, yt, "BackgroundPlayerService")) + unlock(t(10, 11)) + lock(t(10, 11, 10))
        val r = calc.compute(events, emptyList(), emptyList(), until = t(10, 12))
        val day = r.days.last()
        assertEquals(120 * min, day.longestLived)  // 09:00 -> 11:00 across lived + audio
    }

    @Test
    fun `sleep is not lived and breaks the longest stretch (D21, D51)`() {
        val events = listOf(ev(t(9, 20), SCREEN_OFF)) + unlock(t(10, 9)) + lock(t(10, 9, 10))
        val sleep = listOf(Interval(t(9, 23), t(10, 7)))
        val r = calc.compute(events, sleep, emptyList(), until = t(10, 10))
        val day = r.days.single { it.date.dayOfMonth == 10 }
        assertEquals(3 * 60 * min, day.sleep)          // 04:00 -> 07:00
        assertEquals(120 * min, day.longestLived)       // 07:00 -> 09:00, the night is not part of it
        assertEquals(day.end - day.start - 10 * min - 3 * 60 * min, day.lived)
    }
}
