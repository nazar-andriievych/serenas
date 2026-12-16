package app.serenas.core

import java.time.LocalTime

/**
 * A foreground service that identifies a call or audio playback (D29).
 * [classContains] == null means any foreground service of the package.
 * Since D61 these are fallbacks for services whose declared type is unknown.
 * [verified] means the service was observed on a real phone (G5).
 */
data class ServiceRule(val pkg: String?, val classContains: String?, val verified: Boolean = false) {
    /** [pkg] == null means any package. */
    fun matches(pkg: String, cls: String): Boolean =
        (this.pkg == null || pkg == this.pkg) && (classContains == null || cls.contains(classContains, ignoreCase = true))
}

/**
 * Rules of the calculation.
 *
 * Calls and audio are recognised by what Android declares about a service (D61): an in-call
 * service, a microphone service that also declares a phone call or camera, or media playback
 * without a microphone. The lists below are a fallback for services whose type is unknown.
 */
data class Rules(
    /** Fallback: voice call services (D35). Video conferencing (Zoom, Meet, Teams) is deliberately absent. */
    val callServices: List<ServiceRule>,
    /** Fallback: apps whose window during a call counts as the call screen rather than another app (D35). */
    val callUiPackages: Set<String>,
    /** Fallback: audio playback services (D29, D42). */
    val audioServices: List<ServiceRule>,
    /** Services that declare every type they might ever need (WorkManager): never a call or audio. */
    val excludedServices: List<ServiceRule> = emptyList(),
    /** Apps whose microphone services are not calls: voice recorders, video conferencing (D35). */
    val notCallPackages: Set<String> = emptySet(),
    /** A service that never stopped (crash) stops counting after this long. */
    val serviceCapMs: Long = 4 * HOUR,
    /** Night window for estimating sleep without Health Connect (D13; C2, tentatively 20:00-12:00). */
    val nightWindowStart: LocalTime = LocalTime.of(20, 0),
    val nightWindowEnd: LocalTime = LocalTime.of(12, 0),
    /** Minimum length for a stretch to count as night sleep (C2, tentatively 3 h). */
    val minNightSleepMs: Long = 3 * HOUR,
    /** Window in which Health Connect sleep counts as the night of a date (18:00 the day before to 14:00). */
    val hcNightWindowStart: LocalTime = LocalTime.of(18, 0),
    val hcNightWindowEnd: LocalTime = LocalTime.of(14, 0),
    /** Fixed day boundary (D50, D51): 04:00, so a late evening stays in its own day. */
    val dayBoundary: LocalTime = LocalTime.of(4, 0),
) {
    fun isCallService(pkg: String, cls: String, catalog: ServiceCatalog = ServiceCatalog.NONE): Boolean {
        if (isExcluded(pkg, cls) || pkg in notCallPackages) return false
        if (catalog.isInCallService(pkg, cls)) return true
        val type = catalog.declaredType(pkg, cls) ?: return callServices.any { it.matches(pkg, cls) }
        return type has FgsType.MICROPHONE && (type has FgsType.PHONE_CALL || type has FgsType.CAMERA)
    }

    fun isAudioService(pkg: String, cls: String, catalog: ServiceCatalog = ServiceCatalog.NONE): Boolean {
        if (isExcluded(pkg, cls)) return false
        val type = catalog.declaredType(pkg, cls) ?: return audioServices.any { it.matches(pkg, cls) }
        return type has FgsType.MEDIA_PLAYBACK && !(type has FgsType.MICROPHONE)
    }

    fun isCallUi(pkg: String, catalog: ServiceCatalog = ServiceCatalog.NONE) =
        pkg in callUiPackages || pkg in catalog.callUiPackages

    private fun isExcluded(pkg: String, cls: String) = excludedServices.any { it.matches(pkg, cls) }

    private infix fun Int.has(bit: Int) = this and bit != 0

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE

        val DEFAULT = Rules(
            callServices = listOf(
                ServiceRule("com.samsung.android.incallui", "InCallService", verified = true),
                ServiceRule("com.google.android.dialer", "InCallService"),
                ServiceRule("com.android.dialer", "InCallService"),
                ServiceRule("org.telegram.messenger", "VoIPService", verified = true),
                ServiceRule("org.telegram.messenger.web", "VoIPService"),
                ServiceRule("com.whatsapp", "call"),
                ServiceRule("com.whatsapp.w4b", "call"),
                ServiceRule("com.viber.voip", "call"),
                ServiceRule("com.viber.voip", "phone"),
                ServiceRule("org.thoughtcrime.securesms", "call"),
            ),
            callUiPackages = setOf(
                "com.samsung.android.incallui",
                "com.samsung.android.dialer",
                "com.google.android.dialer",
                "com.android.dialer",
                "com.android.incallui",
                "com.android.server.telecom",
            ),
            audioServices = listOf(
                ServiceRule("com.google.android.apps.youtube.music", "BackgroundPlayerService", verified = true),
                ServiceRule("org.telegram.messenger", "MusicPlayerService", verified = true),
                ServiceRule("com.android.chrome", "PlaybackListenerService", verified = true),
                ServiceRule("com.spotify.music", null),
                ServiceRule("deezer.android.app", null),
                ServiceRule("com.apple.android.music", null),
                ServiceRule("com.soundcloud.android", null),
                ServiceRule("com.amazon.mp3", null),
                ServiceRule("au.com.shiftyjelly.pocketcasts", null),
                ServiceRule("com.google.android.apps.podcasts", null),
                ServiceRule("fm.castbox.audiobook.radio.podcast", null),
                ServiceRule("com.bambuna.podcastaddict", null),
                ServiceRule("com.audible.application", null),
                ServiceRule("com.storytel", null),
            ),
            excludedServices = listOf(
                // Viber runs calls and background sync through it, and it declares all of them.
                ServiceRule(null, "androidx.work.impl.foreground.SystemForegroundService"),
            ),
            notCallPackages = setOf(
                // Voice recorders
                "com.sec.android.app.voicenote",
                "com.google.android.apps.recorder",
                "com.android.soundrecorder",
                "com.miui.soundrecorder",
                "com.coloros.soundrecorder",
                "com.oneplus.soundrecorder",
                // Video conferencing (D35)
                "us.zoom.videomeetings",
                "com.microsoft.teams",
                "com.cisco.webex.meetings",
            ),
        )
    }
}
