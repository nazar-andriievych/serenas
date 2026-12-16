package app.serenas.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.util.Log
import app.serenas.core.ServiceCatalog

/**
 * Reads what other apps declare about their services (D61): `foregroundServiceType` from the
 * manifest and which services implement `InCallService`. Built once per refresh; nothing is stored.
 *
 * Package visibility (Android 11+) comes from the `<queries>` intents in the manifest; an app
 * that is not visible gets null and the calculation falls back to the built-in lists.
 */
class AndroidServiceCatalog(context: Context) : ServiceCatalog {

    private val pm = context.packageManager

    /** pkg -> (service class -> declared type), null if the package is not visible. */
    private val types = HashMap<String, Map<String, Int>?>()

    private val inCall: Set<String>
    override val callUiPackages: Set<String>

    init {
        val found = try {
            pm.queryIntentServices(Intent(IN_CALL_SERVICE), PackageManager.GET_META_DATA)
        } catch (t: Throwable) {
            Log.w(TAG, "InCallService query failed", t)
            emptyList()
        }
        inCall = found.mapNotNull { it.serviceInfo }.map { it.packageName + "/" + it.name }.toSet()
        val ui = found.mapNotNull { it.serviceInfo }
            .filter { it.metaData?.getBoolean(IN_CALL_SERVICE_UI, false) == true }
            .map { it.packageName }
        val dialer = try {
            (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage
        } catch (t: Throwable) {
            null
        }
        callUiPackages = (ui + listOfNotNull(dialer)).toSet()
    }

    override fun isInCallService(pkg: String, cls: String) = "$pkg/$cls" in inCall

    override fun declaredType(pkg: String, cls: String): Int? {
        val services = types.getOrPut(pkg) { load(pkg) } ?: return null
        return services[cls]
    }

    /** Packages looked up so far, and how many of them were visible. For diagnostics only. */
    fun visibility(): Pair<Int, Int> = types.size to types.values.count { it != null }

    private fun load(pkg: String): Map<String, Int>? = try {
        val flags = PackageManager.GET_SERVICES or PackageManager.MATCH_DISABLED_COMPONENTS
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION") pm.getPackageInfo(pkg, flags)
        }
        info.services.orEmpty().associate { it.name to it.foregroundServiceType }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        private const val TAG = "ServiceCatalog"
        private const val IN_CALL_SERVICE = "android.telecom.InCallService"
        private const val IN_CALL_SERVICE_UI = "android.telecom.IN_CALL_SERVICE_UI"
    }
}
