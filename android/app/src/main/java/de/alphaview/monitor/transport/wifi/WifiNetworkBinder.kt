package de.alphaview.monitor.transport.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class WifiBindResult(
    val network: Network?,
    val reusedExistingWifi: Boolean,
    val diagnostics: String,
)

/**
 * 1-Tap Sony Kamera-WLAN Binder für Android 10–17 (Google Pixel 7a):
 * 1. Erkennt bereits verbundene Sony-WLANs (!NET_CAPABILITY_VALIDATED oder !NET_CAPABILITY_INTERNET)
 *    und bindet den Prozess sofort per bindProcessToNetwork ohne zusätzlichen Dialog.
 * 2. Hält bei aktivem Specifier-Callback das gebundene Netzwerk auch bei kurzem App-Wechsel stabil.
 * 3. Stellt getrennte OkHttpClients für LiveView-Stream, schnelle RPC-Steuerung und HQ-Downloads bereit.
 */
class WifiNetworkBinder(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var activeCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var boundNetwork: Network? = null

    fun currentNetwork(): Network? = boundNetwork

    fun hasExistingCameraWifi(): Boolean = boundNetwork != null || findExistingCameraWifiNetwork() != null

    fun detectGatewayIp(network: Network? = boundNetwork ?: findExistingCameraWifiNetwork() ?: findAnyWifiNetwork()): String? {
        val net = network ?: return null
        val linkProps = runCatching { connectivityManager.getLinkProperties(net) }.getOrNull() ?: return null
        val gateway = linkProps.routes
            .mapNotNull { it.gateway }
            .firstOrNull { addr -> addr is java.net.Inet4Address && !addr.isAnyLocalAddress && !addr.isLoopbackAddress }
        if (gateway != null) return gateway.hostAddress
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val dhcp = linkProps.dhcpServerAddress
            if (dhcp is java.net.Inet4Address && !dhcp.isAnyLocalAddress) return dhcp.hostAddress
        }
        return null
    }

    /**
     * Liest die reale WLAN-Signalstärke (dBm & 0..4 Balken) des gebundenen Kamera-WLANs
     * direkt über NetworkCapabilities.signalStrength (funktioniert auf Android 10–17 ohne Standort-Popup).
     */
    fun readWifiSignal(): Pair<Int, Int?> {
        val net = boundNetwork ?: findExistingCameraWifiNetwork() ?: findAnyWifiNetwork() ?: return 0 to null
        val caps = runCatching { connectivityManager.getNetworkCapabilities(net) }.getOrNull() ?: return 0 to null
        val rssi = caps.signalStrength
        if (rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED || rssi < -120 || rssi > 0) {
            return 3 to null
        }
        val bars = when {
            rssi >= -55 -> 4
            rssi >= -67 -> 3
            rssi >= -78 -> 2
            rssi >= -88 -> 1
            else -> 1
        }
        return bars to rssi
    }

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

    fun ensureProcessBound(): Network? {
        val current = boundNetwork
        if (current != null) {
            val caps = runCatching { connectivityManager.getNetworkCapabilities(current) }.getOrNull()
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                connectivityManager.bindProcessToNetwork(current)
                return current
            }
        }
        val existing = findExistingCameraWifiNetwork() ?: findAnyWifiNetwork()
        if (existing != null) {
            connectivityManager.bindProcessToNetwork(existing)
            boundNetwork = existing
        }
        return existing
    }

    private fun findExistingCameraWifiNetwork(): Network? {
        val networks = runCatching { connectivityManager.allNetworks }.getOrNull() ?: return null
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
        ssid: String = "DIRECT-kxE1:ILCE-6600",
        passphrase: String = "wzJYgaYy",
        timeoutMs: Long = 22_000L,
    ): WifiBindResult {
        val netSummary = describeActiveNetworks()

        // Falls bereits sauber an ein gültiges Kamera-WLAN gebunden: beibehalten!
        boundNetwork?.let { activeNet ->
            val caps = runCatching { connectivityManager.getNetworkCapabilities(activeNet) }.getOrNull()
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                connectivityManager.bindProcessToNetwork(activeNet)
                return WifiBindResult(
                    network = activeNet,
                    reusedExistingWifi = true,
                    diagnostics = "Aktive Kamera-WLAN-Bindung beibehalten [$netSummary]",
                )
            }
        }

        unbind()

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

    fun createBoundOkHttpClient(
        network: Network?,
        connectTimeoutSec: Long = 3L,
        readTimeoutSec: Long = 10L,
        writeTimeoutSec: Long = 5L,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(4, 45, TimeUnit.SECONDS))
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
