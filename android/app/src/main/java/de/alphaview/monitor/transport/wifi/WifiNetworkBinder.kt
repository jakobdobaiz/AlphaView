package de.alphaview.monitor.transport.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class WifiBindResult(
    val network: Network?,
    val reusedExistingWifi: Boolean,
    val diagnostics: String,
)

/**
 * 1-Tap Sony Kamera-WLAN Binder für Android 10–15 (Google Pixel 7a):
 * 1. Prüft zuerst bereits verbundene WLAN-Netze OHNE validiertes Internet
 *    (!NET_CAPABILITY_VALIDATED oder !NET_CAPABILITY_INTERNET -> typisches Sony DIRECT-xxxx AP)
 *    und bindet den Prozess sofort per bindProcessToNetwork ohne zusätzlichen Systemdialog.
 * 2. Falls nicht im Kamera-WLAN: Nutzt WifiNetworkSpecifier mit SSID (DIRECT-3KE1:ILCE-6600)
 *    und WPA2-Passphrase für 1-Tap-Verbindung direkt aus AlphaView heraus.
 * 3. Fällt als Sicherheitsnetz auf ein beliebiges aktives WLAN zurück, falls der Nutzer manuell
 *    verbunden ist, damit 192.168.122.1 niemals über Mobilfunk verloren geht.
 */
class WifiNetworkBinder(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var activeCallback: ConnectivityManager.NetworkCallback? = null
    private var boundNetwork: Network? = null

    fun describeActiveNetworks(): String {
        val networks = runCatching { connectivityManager.allNetworks }.getOrNull() ?: return "keine Netze"
        if (networks.isEmpty()) return "keine Netze"
        return networks.joinToString("; ") { net ->
            val caps = connectivityManager.getNetworkCapabilities(net)
            val kind = when {
                caps == null -> "?"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELL"
                else -> "OTHER"
            }
            val inet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val valid = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            "$kind(inet=$inet,val=$valid)"
        }
    }

    private fun findExistingCameraWifiNetwork(): Network? {
        val networks = runCatching { connectivityManager.allNetworks }.getOrNull() ?: return null
        // Auf Pixel 7a (Android 13-15) hat ein frisch verbundenes Sony-AP oft noch NET_CAPABILITY_INTERNET,
        // aber KEIN NET_CAPABILITY_VALIDATED.
        return networks.firstOrNull { net ->
            val caps = connectivityManager.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        }
    }

    private fun findAnyWifiNetwork(): Network? {
        val networks = runCatching { connectivityManager.allNetworks }.getOrNull() ?: return null
        return networks.firstOrNull { net ->
            connectivityManager.getNetworkCapabilities(net)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    suspend fun bindToCameraWifi(
        ssid: String = "DIRECT-3KE1:ILCE-6600",
        passphrase: String = "5nwSWMXQw",
        timeoutMs: Long = 22_000L,
    ): WifiBindResult {
        unbind()
        val netSummary = describeActiveNetworks()

        // Schnellpfad: Pixel 7a hängt bereits im Kamera-WLAN (WLAN ohne validiertes Internet)
        findExistingCameraWifiNetwork()?.let { existing ->
            connectivityManager.bindProcessToNetwork(existing)
            boundNetwork = existing
            return WifiBindResult(
                network = existing,
                reusedExistingWifi = true,
                diagnostics = "Bestehendes Kamera-WLAN sofort gebunden [$netSummary]",
            )
        }

        val requestBuilder = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

        if (ssid.isNotBlank()) {
            val specifierBuilder = WifiNetworkSpecifier.Builder()
                .setSsid(ssid.trim())
            if (passphrase.isNotBlank()) {
                specifierBuilder.setWpa2Passphrase(passphrase)
            }
            requestBuilder.setNetworkSpecifier(specifierBuilder.build())
        }

        val request = requestBuilder.build()

        val network = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Network?> { cont ->
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        connectivityManager.bindProcessToNetwork(network)
                        boundNetwork = network
                        if (cont.isActive) cont.resume(network)
                    }

                    override fun onUnavailable() {
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onLost(network: Network) {
                        if (boundNetwork == network) {
                            boundNetwork = null
                            connectivityManager.bindProcessToNetwork(null)
                        }
                    }
                }
                activeCallback = callback
                runCatching {
                    connectivityManager.requestNetwork(request, callback)
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
                cont.invokeOnCancellation {
                    runCatching { connectivityManager.unregisterNetworkCallback(callback) }
                }
            }
        }

        if (network != null) {
            return WifiBindResult(
                network = network,
                reusedExistingWifi = false,
                diagnostics = "WifiNetworkSpecifier verbunden mit $ssid [$netSummary]",
            )
        }

        // Sicherheitsnetz: Falls ein anderes WLAN aktiv ist, trotzdem an dieses WLAN binden
        val fallbackWifi = findAnyWifiNetwork()
        if (fallbackWifi != null) {
            connectivityManager.bindProcessToNetwork(fallbackWifi)
            boundNetwork = fallbackWifi
        }
        return WifiBindResult(
            network = fallbackWifi,
            reusedExistingWifi = fallbackWifi != null,
            diagnostics = "Specifier-Timeout/Abbruch, Fallback-WLAN=${fallbackWifi != null} [$netSummary]",
        )
    }

    fun createBoundOkHttpClient(network: Network?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        if (network != null) {
            builder.socketFactory(network.socketFactory)
        }
        return builder.build()
    }

    fun unbind() {
        activeCallback?.let { cb ->
            runCatching { connectivityManager.unregisterNetworkCallback(cb) }
        }
        activeCallback = null
        boundNetwork = null
        connectivityManager.bindProcessToNetwork(null)
    }
}
