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
)

/**
 * 1-Tap Sony Kamera-WLAN Binder für Android 10+ (Google Pixel 7a):
 * 1. Prüft zuerst, ob das Pixel 7a bereits im Kamera-WLAN (WLAN ohne Internet) hängt ->
 *    sofortige Prozess-Bindung via bindProcessToNetwork ohne zusätzlichen Systemdialog.
 * 2. Falls noch nicht verbunden: Nutzt WifiNetworkSpecifier mit SSID (DIRECT-3KE1:ILCE-6600)
 *    und WPA2-Passphrase, damit Android die Kamera direkt aus AlphaView heraus verbindet.
 * 3. Entfernt NET_CAPABILITY_INTERNET und bindet den gesamten App-Prozess + OkHttp-SocketFactory
 *    an das WLAN, damit 192.168.122.1 niemals über Mobilfunkdaten verloren geht.
 */
class WifiNetworkBinder(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var activeCallback: ConnectivityManager.NetworkCallback? = null
    private var boundNetwork: Network? = null

    private fun findExistingCameraWifiNetwork(): Network? {
        val networks = runCatching { connectivityManager.allNetworks }.getOrNull() ?: return null
        // Bevorzugt ein bereits verbundenes WLAN ohne Internet (typisches Sony DIRECT-xxxx Kamera-AP)
        val noInternetWifi = networks.firstOrNull { net ->
            val caps = connectivityManager.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        return noInternetWifi
    }

    suspend fun bindToCameraWifi(
        ssid: String = "DIRECT-3KE1:ILCE-6600",
        passphrase: String = "5nwSWMXQw",
        timeoutMs: Long = 22_000L,
    ): WifiBindResult {
        unbind()

        // Schnellpfad: Pixel 7a ist bereits manuell im Kamera-WLAN (kein Internet)
        findExistingCameraWifiNetwork()?.let { existing ->
            connectivityManager.bindProcessToNetwork(existing)
            boundNetwork = existing
            return WifiBindResult(network = existing, reusedExistingWifi = true)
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
        return WifiBindResult(network = network, reusedExistingWifi = false)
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
