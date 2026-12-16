package app.serenas.core

/** Bits of `ServiceInfo.foregroundServiceType` that the calculation looks at. */
object FgsType {
    const val MEDIA_PLAYBACK = 0x02
    const val PHONE_CALL = 0x04
    const val CAMERA = 0x40
    const val MICROPHONE = 0x80
}

/**
 * What Android declares about other apps' services (D61). Looked up by the app layer; the core
 * stays free of Android. Package names are used only during the calculation (D39).
 */
interface ServiceCatalog {
    /** Declared `foregroundServiceType` of the service, or null if unknown (package not visible or gone). */
    fun declaredType(pkg: String, cls: String): Int?

    /** The service implements `android.telecom.InCallService`: Telecom runs it only during a call. */
    fun isInCallService(pkg: String, cls: String): Boolean

    /** Apps that show the call screen: the default dialer and in-call UI apps. */
    val callUiPackages: Set<String>

    companion object {
        /** Nothing known: the calculation falls back to the built-in lists in [Rules]. */
        val NONE = object : ServiceCatalog {
            override fun declaredType(pkg: String, cls: String): Int? = null
            override fun isInCallService(pkg: String, cls: String) = false
            override val callUiPackages: Set<String> = emptySet()
        }
    }
}
