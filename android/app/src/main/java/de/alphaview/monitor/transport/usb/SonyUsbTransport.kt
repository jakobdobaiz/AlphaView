package de.alphaview.monitor.transport.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import de.alphaview.monitor.data.PhotoCacheRepository
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusLockStatus
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.MeteringMode
import de.alphaview.monitor.model.RecordingState
import de.alphaview.monitor.model.ShootMode
import de.alphaview.monitor.model.TouchAfPoint
import de.alphaview.monitor.transport.CameraTransport
import de.alphaview.monitor.transport.wifi.CaptureEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Natives Android USB-OTG Sony PTP Engine für die ILCE-6600 (Vendor ID 0x054C, Modus „PC-Fernbedienung“):
 * - Android 14–17 (SDK 34–37) konforme USB-Berechtigungsanfrage (expliziter Mutable PendingIntent +
 *   RECEIVER_EXPORTED + Polling-Fallback, wartet auf Benutzerbestätigung statt sofort abzubrechen).
 * - Vollständige ISO-15740 PTP-über-USB Transaktionsschicht (Command / Multi-Packet Data / Response)
 *   mit Mutex-Serialisierung für störungsfreies LiveView + Property-Sync + Steuerung.
 * - Sony SDIO PC-Remote Handshake: OpenSession (0x1002, inkl. SessionAlreadyOpen-Recovery),
 *   SDIOConnect 1/2/3 (0x9201), SDIOGetExtDeviceInfo (0x9202, v2.0 0x00C8 / Fallback 0x012C).
 * - LiveView-Objekt (0xFFFFC002 via GetObjectInfo + GetObject), Echtzeit-FPS & Latenzmessung.
 * - Vollständiges Property-Parsing (0x9209): Zeit, Blende, ISO, EV, Modus, Fokus, Akku, REC-Status,
 *   sowie automatischer Foto-Abruf (0xFFFFC001) bei ObjectInMemory (0xD215).
 * - Korrekte Trennung zwischen SDIOSetExtDevicePropValue (0x9205) und SDIOControlDevice (0x9207)
 *   für Auslöser, Half-Press AF, Video-REC und stufenweisen Focus Pull (0xD2D1).
 */
class SonyUsbTransport(
    context: Context,
    private val photoCache: PhotoCacheRepository,
) : CameraTransport {

    companion object {
        const val SONY_VENDOR_ID = 0x054C
        const val ACTION_USB_PERMISSION = "de.alphaview.monitor.USB_PERMISSION"

        private const val CONTAINER_COMMAND: Short = 0x0001
        private const val CONTAINER_DATA: Short = 0x0002
        private const val CONTAINER_RESPONSE: Short = 0x0003

        // Standard PTP Operationen
        private const val OP_OPEN_SESSION = 0x1002
        private const val OP_CLOSE_SESSION = 0x1003
        private const val OP_GET_OBJECT_INFO = 0x1008
        private const val OP_GET_OBJECT = 0x1009

        // Sony SDIO PC-Remote Operationen
        private const val OP_SDIO_CONNECT = 0x9201
        private const val OP_SDIO_GET_EXT_DEVICE_INFO = 0x9202
        private const val OP_SDIO_SET_EXT_PROP = 0x9205
        private const val OP_SDIO_CONTROL_DEVICE = 0x9207
        private const val OP_SDIO_GET_ALL_EXT_PROPS = 0x9209

        // PTP Response Codes
        private const val RESP_OK = 0x2001
        private const val RESP_GENERAL_ERROR = 0x2002
        private const val RESP_OPERATION_NOT_SUPPORTED = 0x2005
        private const val RESP_INVALID_OBJECT_HANDLE = 0x2009
        private const val RESP_ACCESS_DENIED = 0x200F
        private const val RESP_DEVICE_BUSY = 0x2019
        private const val RESP_INVALID_PARAMETER = 0x201D
        private const val RESP_SESSION_ALREADY_OPEN = 0x201E

        // Sony / PTP Device Properties
        private const val PROP_BATTERY = 0x5001
        private const val PROP_WHITE_BALANCE = 0x5005
        private const val PROP_F_NUMBER = 0x5007
        private const val PROP_FOCUS_MODE = 0x500A
        private const val PROP_METERING_MODE = 0x500B
        private const val PROP_EXPOSURE_MODE = 0x500E
        private const val PROP_EV_COMP = 0x5010
        private const val PROP_STILL_CAPTURE_MODE = 0x5013
        private const val PROP_SHUTTER_SPEED = 0xD20D
        private const val PROP_FOCUS_STATUS = 0xD213
        private const val PROP_OBJECT_IN_MEMORY = 0xD215
        private const val PROP_MOVIE_REC_STATUS = 0xD21D
        private const val PROP_ISO = 0xD21E
        private const val PROP_LIVEVIEW_STATUS = 0xD221

        // Sony Control Device Codes (OP_SDIO_CONTROL_DEVICE = 0x9207)
        private const val CTRL_HALF_PRESS = 0xD2C1
        private const val CTRL_SHUTTER_CAPTURE = 0xD2C2
        private const val CTRL_MOVIE_REC = 0xD2C8
        private const val CTRL_FOCUS_PULL = 0xD2D1

        // Sony Virtuelle Objekt-Handles
        private const val OBJECT_HANDLE_CAPTURED_PHOTO = 0xFFFFC001.toInt()
        private const val OBJECT_HANDLE_LIVEVIEW = 0xFFFFC002.toInt()

        private const val BULK_CHUNK_SIZE = 16384
        private const val MAX_LIVEVIEW_BYTES = 2 * 1024 * 1024
        private const val MAX_PHOTO_BYTES = 36 * 1024 * 1024
    }

    private data class PtpResult(
        val responseCode: Int,
        val data: ByteArray? = null,
        val params: IntArray = IntArray(0),
    )

    private sealed class LiveViewFetchResult {
        data class Frame(val jpeg: ByteArray) : LiveViewFetchResult()
        data class NotReady(val detail: String) : LiveViewFetchResult()
        data class IoError(val detail: String) : LiveViewFetchResult()
    }

    private data class InterfaceSelection(
        val usbInterface: UsbInterface,
        val bulkIn: UsbEndpoint,
        val bulkOut: UsbEndpoint,
        val isPtpClass: Boolean,
    )

    override val kind = ActiveTransportKind.USB
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private val ptpMutex = Mutex()
    private val txId = AtomicInteger(1)
    private val lastFrameAtMs = AtomicLong(0L)

    private val _state = MutableStateFlow(CameraState(activeTransport = ActiveTransportKind.USB))
    override val state: StateFlow<CameraState> = _state.asStateFlow()

    private val _frames = MutableSharedFlow<LiveViewFrame>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val liveViewFrames: Flow<LiveViewFrame> = _frames.asSharedFlow()

    private val _captureEvents = MutableSharedFlow<CaptureEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val captureEvents: Flow<CaptureEvent> = _captureEvents.asSharedFlow()

    private val _mtpGalleryDetected = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val mtpGalleryDetected: Flow<String> = _mtpGalleryDetected.asSharedFlow()

    var onBeforeOpenUsb: (suspend () -> Unit)? = null

    @Volatile
    private var activeDevice: UsbDevice? = null
    @Volatile
    private var connection: UsbDeviceConnection? = null
    @Volatile
    private var usbInterface: UsbInterface? = null
    @Volatile
    private var bulkIn: UsbEndpoint? = null
    @Volatile
    private var bulkOut: UsbEndpoint? = null
    @Volatile
    private var logSink: ((LogTag, String, Boolean) -> Unit)? = null

    private var pollJob: Job? = null
    private var recTimerJob: Job? = null
    private val bulkReadBuf = ByteArray(BULK_CHUNK_SIZE)
    @Volatile
    private var lastObjectInMemory = 0
    @Volatile
    private var lastIoErrorReason: String = "unbekannt"
    @Volatile
    private var liveViewStatusValue: Int = -1
    @Volatile
    private var propsUseZeroParams: Boolean = true
    @Volatile
    private var propsSummaryLogged: Boolean = false
    @Volatile
    private var skipGetObjectInfoForLv: Boolean = false
    @Volatile
    private var preferControlDeviceForExposure: Boolean = false

    private val propDataTypes = ConcurrentHashMap<Int, Int>()
    private val propRawEnums = ConcurrentHashMap<Int, List<Long>>()
    private val propCurrentRaw = ConcurrentHashMap<Int, Long>()
    private val paramLockUntilMs = ConcurrentHashMap<String, Long>()
    private val pendingParamJobs = ConcurrentHashMap<String, Job>()

    fun findSonyUsbDevice(): UsbDevice? {
        val devices = runCatching { usbManager.deviceList.values }.getOrNull() ?: return null
        val sonyDevices = devices.filter { it.vendorId == SONY_VENDOR_ID }
        if (sonyDevices.isEmpty()) return null
        return sonyDevices.firstOrNull { dev ->
            (0 until dev.interfaceCount).any { idx ->
                dev.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE
            }
        } ?: sonyDevices.first()
    }

    fun hasSonyUsbDeviceAttached(): Boolean = findSonyUsbDevice() != null

    fun describeAttachedUsbDevice(): String? {
        val dev = findSonyUsbDevice() ?: return null
        val name = dev.productName?.takeIf { it.isNotBlank() } ?: "Sony Kamera"
        val pidHex = String.format(Locale.US, "0x%04X", dev.productId)
        val hasPtp = (0 until dev.interfaceCount).any {
            dev.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE
        }
        val perm = if (usbManager.hasPermission(dev)) "Berechtigung OK" else "Berechtigung nötig"
        val modeHint = if (hasPtp) "PTP" else "USB"
        return "$name ($pidHex · $modeHint · $perm)"
    }

    override suspend fun connect(
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = connectMutex.withLock {
        withContext(Dispatchers.IO) {
            logSink = onLog
            disconnectInternal()
            onBeforeOpenUsb?.invoke()

            val device = findSonyUsbDevice()
        if (device == null) {
            _state.value = _state.value.copy(
                connected = false,
                fps = 0,
                latencyMs = null,
                statusText = "Kein Sony USB-Gerät angeschlossen",
            )
            onLog(LogTag.USB, "Keine Sony-Kamera (VID 0x054C) per USB-OTG erkannt.", false)
            return@withContext false
        }

        val productLabel = device.productName?.takeIf { it.isNotBlank() } ?: "ILCE-6600"
        val pidHex = String.format(Locale.US, "0x%04X", device.productId)
        val ifaceSummary = buildInterfaceSummary(device)
        onLog(LogTag.USB, "USB-Gerät gefunden: $productLabel (VID=0x054C, PID=$pidHex, $ifaceSummary)", false)

        val selection = selectPtpInterface(device)
        if (selection == null) {
            val isMassStorage = (0 until device.interfaceCount).any {
                device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
            }
            val msg = if (isMassStorage) {
                "Kamera ist im USB-Massenspeicher-Modus ($pidHex). Bitte im Kamera-Menü → USB-Verbindung → „PC-Fernbedienung“ wählen."
            } else {
                "Keine USB Bulk-IN/OUT-Endpunkte für PTP an $productLabel ($pidHex) gefunden."
            }
            _state.value = _state.value.copy(connected = false, statusText = "USB-Modus prüfen")
            onLog(LogTag.USB, msg, true)
            return@withContext false
        }

        // Android 14–17 (SDK 34–37) konforme USB-Berechtigung aktiv anfordern & abwarten!
        if (!usbManager.hasPermission(device)) {
            _state.value = _state.value.copy(
                modelName = productLabel,
                connected = false,
                statusText = "USB-Berechtigung bestätigen…",
            )
            onLog(
                LogTag.USB,
                "Fordere Android USB-Berechtigung für $productLabel ($pidHex) an – bitte im System-Dialog „OK“ tippen…",
                false,
            )
            val granted = requestUsbPermissionAndAwait(device, timeoutMs = 25_000L)
            if (!granted) {
                _state.value = _state.value.copy(
                    connected = false,
                    statusText = "USB-Berechtigung abgelehnt",
                )
                onLog(
                    LogTag.USB,
                    "USB-Berechtigung für $productLabel wurde nicht erteilt oder abgelaufen. Kabel kurz ab-/anstecken oder erneut auf USB tippen.",
                    true,
                )
                return@withContext false
            }
            onLog(LogTag.USB, "USB-Berechtigung für $productLabel erteilt.", false)
        }

        _state.value = _state.value.copy(
            modelName = productLabel,
            connected = false,
            statusText = "USB-PTP Handshake…",
        )

        val conn = runCatching { usbManager.openDevice(device) }.getOrNull()
        if (conn == null) {
            _state.value = _state.value.copy(connected = false, statusText = "USB-Gerät nicht zu öffnen")
            onLog(LogTag.USB, "UsbManager.openDevice() für $productLabel fehlgeschlagen (evtl. von anderer App belegt).", true)
            return@withContext false
        }

        if (!conn.claimInterface(selection.usbInterface, true)) {
            conn.close()
            _state.value = _state.value.copy(connected = false, statusText = "USB-Schnittstelle belegt")
            onLog(
                LogTag.USB,
                "USB-Schnittstelle von $productLabel konnte nicht beansprucht werden (prüfen, ob Monitor+ noch im Hintergrund läuft).",
                true,
            )
            return@withContext false
        }

        activeDevice = device
        connection = conn
        usbInterface = selection.usbInterface
        bulkIn = selection.bulkIn
        bulkOut = selection.bulkOut
        txId.set(1)
        lastObjectInMemory = 0
        liveViewStatusValue = -1
        propsUseZeroParams = true
        propsSummaryLogged = false
        skipGetObjectInfoForLv = false
        preferControlDeviceForExposure = false
        propDataTypes.clear()
        propRawEnums.clear()
        propCurrentRaw.clear()
        paramLockUntilMs.clear()
        pendingParamJobs.values.forEach { it.cancel() }
        pendingParamJobs.clear()

        val handshakeResult = performSonyPtpHandshake(productLabel, onLog)
        if (handshakeResult != 1) {
            releaseUsbResources(closeSession = false)
            _state.value = _state.value.copy(connected = false, fps = 0, latencyMs = null)
            if (handshakeResult == 2) {
                // Kurze Pause, damit Android das USB-Interface vollständig freigibt, bevor MtpDevice.open() übernimmt
                delay(180L)
                _mtpGalleryDetected.tryEmit(productLabel)
            }
            return@withContext false
        }

        onLog(LogTag.USB, "Sony USB-OTG (PC-Fernbedienung) verbunden · LiveView & Steuerung aktiv.", false)
        _state.value = _state.value.copy(
            modelName = productLabel,
            activeTransport = ActiveTransportKind.USB,
            connected = true,
            statusText = "USB-OTG verbunden",
            wifiSignalBars = 4,
            wifiRssiDbm = null,
            supportsFocusPull = true,
            wifiCapabilitiesKnown = false,
            canSetFocusMode = true,
            canSetWhiteBalance = true,
            canSetDriveMode = true,
            canSetSelfTimer = false,
            canHalfPress = true,
            canTouchAf = false,
            canSetShutter = true,
            canSetAperture = true,
            canSetIso = true,
            canSetEv = true,
        )

        // Erste Kamerawerte direkt abrufen
        pollCameraPropertiesInternal()
        startLiveViewAndPolling()
        true
        }
    }

    override suspend fun disconnect() {
        connectMutex.withLock {
            disconnectInternal()
        }
    }

    private suspend fun disconnectInternal() {
        val jobToCancel = pollJob
        pollJob = null
        recTimerJob?.cancel()
        recTimerJob = null
        pendingParamJobs.values.forEach { it.cancel() }
        pendingParamJobs.clear()
        paramLockUntilMs.clear()
        withContext(NonCancellable + Dispatchers.IO) {
            releaseUsbResources(closeSession = true)
        }
        jobToCancel?.cancel()
        _state.value = _state.value.copy(
            connected = false,
            fps = 0,
            latencyMs = null,
            isRecording = false,
            recordingState = RecordingState.IDLE,
            recSeconds = 0,
            shutterBusy = false,
            statusText = "USB getrennt",
        )
    }

    override suspend fun ensureStreamAlive() {
        if (connection == null) return
        val dev = activeDevice
        val stillAttached = dev != null && usbManager.deviceList.values.any { it.deviceId == dev.deviceId }
        if (!stillAttached) {
            disconnect()
            return
        }
        if (pollJob?.isActive != true && _state.value.connected) {
            startLiveViewAndPolling()
        }
    }

    private suspend fun requestUsbPermissionAndAwait(device: UsbDevice, timeoutMs: Long): Boolean {
        if (usbManager.hasPermission(device)) return true

        val deferred = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_USB_PERMISSION) return
                val extraDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                if (extraDevice != null && extraDevice.deviceId != device.deviceId) return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                    usbManager.hasPermission(device)
                deferred.complete(granted)
            }
        }

        // Auf Android 14–17 (SDK 34–37) MUSS der BroadcastReceiver für SystemUI-Callbacks
        // mit RECEIVER_EXPORTED registriert und der PendingIntent explizit (setPackage) + FLAG_MUTABLE sein!
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)

        try {
            val permissionIntent = Intent(ACTION_USB_PERMISSION).apply {
                setPackage(appContext.packageName)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(appContext, device.deviceId, permissionIntent, flags)
            usbManager.requestPermission(device, pendingIntent)

            // Polling-Fallback parallel zum BroadcastReceiver (falls SystemUI den Broadcast verzögert/schluckt)
            val pollFallback = scope.launch {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (isActive && !deferred.isCompleted && System.currentTimeMillis() < deadline) {
                    delay(300L)
                    if (usbManager.hasPermission(device)) {
                        deferred.complete(true)
                        break
                    }
                    // Abbrechen, falls Kabel während des Dialogs abgezogen wurde
                    val stillPresent = runCatching {
                        usbManager.deviceList.values.any { it.deviceId == device.deviceId }
                    }.getOrDefault(false)
                    if (!stillPresent) {
                        deferred.complete(false)
                        break
                    }
                }
            }

            val result = withTimeoutOrNull(timeoutMs) { deferred.await() } ?: usbManager.hasPermission(device)
            pollFallback.cancel()
            return result
        } catch (e: Exception) {
            logSink?.invoke(LogTag.USB, "Fehler bei USB-Berechtigungsanfrage: ${e.message}", true)
            return usbManager.hasPermission(device)
        } finally {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }

    private fun buildInterfaceSummary(device: UsbDevice): String {
        val parts = mutableListOf<String>()
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            parts += "IF$i(cls=${intf.interfaceClass}/${intf.interfaceSubclass}/${intf.interfaceProtocol},ep=${intf.endpointCount})"
        }
        return parts.joinToString(",")
    }

    private fun selectPtpInterface(device: UsbDevice): InterfaceSelection? {
        var bestFallback: InterfaceSelection? = null
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            var epIn: UsbEndpoint? = null
            var epOut: UsbEndpoint? = null
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN && epIn == null) epIn = ep
                    if (ep.direction == UsbConstants.USB_DIR_OUT && epOut == null) epOut = ep
                }
            }
            if (epIn != null && epOut != null) {
                val isPtp = intf.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE
                val sel = InterfaceSelection(intf, epIn, epOut, isPtp)
                if (isPtp && intf.interfaceSubclass == 1 && intf.interfaceProtocol == 1) {
                    return sel
                }
                if (isPtp) {
                    bestFallback = sel
                } else if (bestFallback == null) {
                    bestFallback = sel
                }
            }
        }
        return bestFallback
    }

    /**
     * @return 1 = Sony PC-Remote Handshake erfolgreich, 2 = USB-MTP Galerie-Modus erkannt (0x2005), 0 = Fehler
     */
    private suspend fun performSonyPtpHandshake(
        productLabel: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Int {
        // 1. OpenSession (0x1002) – inkl. USB-STALL/Class-Reset & SessionAlreadyOpen-Recovery (0x201E)
        var openRes = executePtpLocked(OP_OPEN_SESSION, intArrayOf(1), timeoutMs = 2500)
        if (openRes == null) {
            // Endpunkt-Halt (STALL) + Still-Image Class Reset ausführen, Restdaten leeren und sauber neu öffnen
            ptpMutex.withLock { resetPtpInterfaceUnsafe() }
            delay(180L)
            openRes = executePtpLocked(OP_OPEN_SESSION, intArrayOf(1), timeoutMs = 2500)
        }
        if (openRes == null) {
            onLog(
                LogTag.USB,
                "PTP OpenSession keine Antwort von $productLabel ($lastIoErrorReason · Kabel/OTG-Modus prüfen).",
                true,
            )
            return 0
        }
        if (openRes.responseCode == RESP_SESSION_ALREADY_OPEN) {
            onLog(LogTag.USB, "Bestehende PTP-Sitzung erkannt (0x201E) – schließe und öffne sauber neu…", false)
            executePtpLocked(OP_CLOSE_SESSION, IntArray(0), timeoutMs = 1500)
            delay(120L)
            openRes = executePtpLocked(OP_OPEN_SESSION, intArrayOf(1), timeoutMs = 2500)
        }
        if (openRes == null || (openRes.responseCode != RESP_OK && openRes.responseCode != RESP_SESSION_ALREADY_OPEN)) {
            onLog(
                LogTag.USB,
                "PTP OpenSession fehlgeschlagen (${formatHex(openRes?.responseCode)}).",
                true,
            )
            return 0
        }

        // 2. Sony SDIOConnect Phase 1 (0x9201, [1, 0, 0])
        val c1 = executePtpWithBusyRetry(OP_SDIO_CONNECT, intArrayOf(1, 0, 0))
        if (c1 == null || c1.responseCode != RESP_OK) {
            if (c1?.responseCode == RESP_OPERATION_NOT_SUPPORTED) {
                // PTP-Sitzung sauber schließen, damit Androids MtpDevice sofort übernehmen kann
                executePtpLocked(OP_CLOSE_SESSION, IntArray(0), timeoutMs = 1000)
                onLog(
                    LogTag.USB,
                    "Kamera ist im USB-MTP-Galerie-Modus (0x2005) – komplette SD-Karte über USB-MTP abrufbar! (Für Live-Monitor: USB-Verbindung → „PC-Fernbedienung“.)",
                    false,
                )
                _state.value = _state.value.copy(
                    statusText = "USB-MTP (SD-Galerie bereit)",
                )
                return 2
            } else {
                onLog(LogTag.USB, "Sony SDIOConnect(1) fehlgeschlagen (${formatHex(c1?.responseCode)}).", true)
            }
            return 0
        }

        // 3. Sony SDIOConnect Phase 2 (0x9201, [2, 0, 0])
        val c2 = executePtpWithBusyRetry(OP_SDIO_CONNECT, intArrayOf(2, 0, 0))
        if (c2 == null || c2.responseCode != RESP_OK) {
            onLog(LogTag.USB, "Sony SDIOConnect(2) fehlgeschlagen (${formatHex(c2?.responseCode)}).", true)
            return 0
        }

        // 4. Sony SDIOGetExtDeviceInfo (0x9202) – v2.00 (0x00C8) Standard für ILCE-6600, Fallback 0x012C
        var extInfo = executePtpWithBusyRetry(OP_SDIO_GET_EXT_DEVICE_INFO, intArrayOf(0x00C8), expectDataIn = true)
        if (extInfo == null || extInfo.responseCode != RESP_OK) {
            extInfo = executePtpWithBusyRetry(OP_SDIO_GET_EXT_DEVICE_INFO, intArrayOf(0x012C), expectDataIn = true)
        }
        if (extInfo == null || extInfo.responseCode != RESP_OK) {
            onLog(LogTag.USB, "Sony SDIOGetExtDeviceInfo fehlgeschlagen (${formatHex(extInfo?.responseCode)}).", true)
            return 0
        }

        // 5. Sony SDIOConnect Phase 3 (0x9201, [3, 0, 0]) – Remote-Modus aktivieren
        val c3 = executePtpWithBusyRetry(OP_SDIO_CONNECT, intArrayOf(3, 0, 0))
        if (c3 == null || c3.responseCode != RESP_OK) {
            onLog(LogTag.USB, "Sony SDIOConnect(3) fehlgeschlagen (${formatHex(c3?.responseCode)}).", true)
            return 0
        }

        // Kurze Initialisierungspause, damit die ILCE-6600 den LiveView-Puffer 0xFFFFC002 füllt
        delay(220L)
        return 1
    }

    private suspend fun executePtpWithBusyRetry(
        opCode: Int,
        params: IntArray,
        expectDataIn: Boolean = false,
        retries: Int = 4,
    ): PtpResult? {
        var last: PtpResult? = null
        repeat(retries) { attempt ->
            last = executePtpLocked(opCode, params, expectDataIn = expectDataIn, timeoutMs = 2500)
            if (last?.responseCode == RESP_OK) return last
            if (last?.responseCode != RESP_DEVICE_BUSY && attempt > 0) return last
            delay(140L)
        }
        return last
    }

    private suspend fun releaseUsbResources(closeSession: Boolean) {
        ptpMutex.withLock {
            if (closeSession && connection != null) {
                runCatching { executePtpUnsafe(OP_CLOSE_SESSION, IntArray(0), timeoutMs = 600) }
            }
            val intf = usbInterface
            val conn = connection
            usbInterface = null
            bulkIn = null
            bulkOut = null
            connection = null
            activeDevice = null
            if (intf != null && conn != null) {
                runCatching { conn.releaseInterface(intf) }
            }
            if (conn != null) {
                runCatching { conn.close() }
            }
        }
    }

    private fun clearEndpointHaltsUnsafe() {
        val conn = connection ?: return
        val inEp = bulkIn
        val outEp = bulkOut
        // Standard USB CLEAR_FEATURE(ENDPOINT_HALT): bmRequestType=0x02, bRequest=0x01, wValue=0, wIndex=epAddr
        if (inEp != null) {
            runCatching { conn.controlTransfer(0x02, 0x01, 0, inEp.address, null, 0, 400) }
        }
        if (outEp != null) {
            runCatching { conn.controlTransfer(0x02, 0x01, 0, outEp.address, null, 0, 400) }
        }
    }

    private fun resetPtpInterfaceUnsafe() {
        val conn = connection ?: return
        val intf = usbInterface
        clearEndpointHaltsUnsafe()
        if (intf != null) {
            // USB Still Image Class Device Reset: bmRequestType=0x21, bRequest=0x66, wValue=0, wIndex=interfaceId
            runCatching { conn.controlTransfer(0x21, 0x66, 0, intf.id, null, 0, 500) }
        }
        clearEndpointHaltsUnsafe()
        drainBulkInQuietly()
    }

    private fun drainBulkInQuietly() {
        val inp = bulkIn ?: return
        val conn = connection ?: return
        val tmp = ByteArray(BULK_CHUNK_SIZE)
        repeat(4) {
            val n = runCatching { conn.bulkTransfer(inp, tmp, tmp.size, 80) }.getOrDefault(-1)
            if (n <= 0) return
        }
    }

    private fun parseEmbeddedResponse(
        buf: ByteArray,
        offset: Int,
        availableBytes: Int,
        payloadBytes: ByteArray?,
    ): PtpResult? {
        if (availableBytes < 12 || offset < 0 || offset + 12 > buf.size) return null
        val hdr = ByteBuffer.wrap(buf, offset, 12).order(ByteOrder.LITTLE_ENDIAN)
        val respLen = hdr.int.toLong() and 0xFFFFFFFFL
        val respType = hdr.short
        val respCode = hdr.short.toInt() and 0xFFFF
        if (respType != CONTAINER_RESPONSE || respLen < 12L || respLen > availableBytes.toLong()) {
            return null
        }
        val paramCount = (((respLen.toInt() - 12) / 4).coerceAtLeast(0))
            .coerceAtMost((availableBytes - 12) / 4)
        val respParams = IntArray(paramCount)
        if (paramCount > 0) {
            val pb = ByteBuffer.wrap(buf, offset + 12, paramCount * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until paramCount) respParams[i] = pb.int
        }
        return PtpResult(responseCode = respCode, data = payloadBytes, params = respParams)
    }

    private suspend fun executePtpLocked(
        opCode: Int,
        params: IntArray,
        dataOut: ByteArray? = null,
        expectDataIn: Boolean = false,
        maxDataBytes: Int = MAX_LIVEVIEW_BYTES,
        timeoutMs: Int = 2000,
    ): PtpResult? = ptpMutex.withLock {
        executePtpUnsafe(opCode, params, dataOut, expectDataIn, maxDataBytes, timeoutMs)
    }

    private fun executePtpUnsafe(
        opCode: Int,
        params: IntArray,
        dataOut: ByteArray? = null,
        expectDataIn: Boolean = false,
        maxDataBytes: Int = MAX_LIVEVIEW_BYTES,
        timeoutMs: Int = 2000,
    ): PtpResult? {
        val outEp = bulkOut ?: run {
            lastIoErrorReason = "kein Bulk-OUT"
            return null
        }
        val inEp = bulkIn ?: run {
            lastIoErrorReason = "kein Bulk-IN"
            return null
        }
        val conn = connection ?: run {
            lastIoErrorReason = "Verbindung geschlossen"
            return null
        }
        val currentTx = txId.getAndIncrement()

        // Phase 1: Command Container (Host -> Kamera)
        val cmdLen = 12 + params.size * 4
        val cmdBuf = ByteBuffer.allocate(cmdLen).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(cmdLen)
            putShort(CONTAINER_COMMAND)
            putShort(opCode.toShort())
            putInt(currentTx)
            params.forEach { putInt(it) }
        }.array()

        val cmdSent = conn.bulkTransfer(outEp, cmdBuf, cmdLen, timeoutMs)
        if (cmdSent != cmdLen) {
            lastIoErrorReason = "Bulk-OUT cmd(${formatHex(opCode)})=$cmdSent/$cmdLen"
            return null
        }

        // Phase 2 (optional): Data-Out Container (Host -> Kamera)
        if (dataOut != null) {
            val dataLen = 12 + dataOut.size
            val dataBuf = ByteBuffer.allocate(dataLen).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(dataLen)
                putShort(CONTAINER_DATA)
                putShort(opCode.toShort())
                putInt(currentTx)
                put(dataOut)
            }.array()
            val dataSent = conn.bulkTransfer(outEp, dataBuf, dataLen, timeoutMs)
            if (dataSent != dataLen) {
                lastIoErrorReason = "Bulk-OUT data(${formatHex(opCode)})=$dataSent/$dataLen"
                return null
            }
        }

        // Phase 2/3 (Kamera -> Host): Data-In Container (optional) + Response Container (zwingend!)
        var payloadBytes: ByteArray? = null
        val maxPacket = inEp.maxPacketSize.coerceAtLeast(64)

        var packetsRead = 0
        while (packetsRead < 6) {
            packetsRead++
            val firstRead = conn.bulkTransfer(inEp, bulkReadBuf, bulkReadBuf.size, timeoutMs)
            if (firstRead < 0) {
                lastIoErrorReason = "Bulk-IN hdr(${formatHex(opCode)})=$firstRead"
                return null
            }
            if (firstRead == 0) {
                // Zero-Length Packet (ZLP) überspringen und nächsten Container lesen
                continue
            }
            if (firstRead < 12) {
                lastIoErrorReason = "Bulk-IN short(${formatHex(opCode)})=$firstRead B"
                return null
            }

            val header = ByteBuffer.wrap(bulkReadBuf, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
            val totalLen = header.int.toLong() and 0xFFFFFFFFL
            val type = header.short
            val code = header.short.toInt() and 0xFFFF
            // header.int == txId

            when (type) {
                CONTAINER_RESPONSE -> {
                    val paramCount = ((firstRead - 12) / 4).coerceAtLeast(0)
                    val respParams = IntArray(paramCount)
                    if (paramCount > 0) {
                        val pb = ByteBuffer.wrap(bulkReadBuf, 12, paramCount * 4).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until paramCount) respParams[i] = pb.int
                    }
                    return PtpResult(responseCode = code, data = payloadBytes, params = respParams)
                }

                CONTAINER_DATA -> {
                    val unknownLen = totalLen == 0xFFFFFFFFL
                    val expectedPayload = if (unknownLen) maxDataBytes else (totalLen - 12L).coerceIn(0L, maxDataBytes.toLong()).toInt()
                    val baos = ByteArrayOutputStream(expectedPayload.coerceIn(1024, 256 * 1024))
                    val firstPayloadBytes = (firstRead - 12).coerceAtLeast(0)
                    if (firstPayloadBytes > 0) {
                        val toWrite = if (!unknownLen) firstPayloadBytes.coerceAtMost(expectedPayload) else firstPayloadBytes
                        baos.write(bulkReadBuf, 12, toWrite)
                    }

                    var totalReceived = firstRead.toLong()
                    var lastChunkSize = firstRead
                    var inlineResponse: PtpResult? = null

                    if (!unknownLen && firstRead.toLong() >= totalLen + 12L && totalLen <= bulkReadBuf.size.toLong()) {
                        // Manche Sony-Kameras hängen bei 512*N-Containern den 12-Byte Response direkt ohne ZLP an!
                        val dataBytes = if (expectDataIn || baos.size() > 0) baos.toByteArray() else null
                        inlineResponse = parseEmbeddedResponse(
                            buf = bulkReadBuf,
                            offset = totalLen.toInt(),
                            availableBytes = firstRead - totalLen.toInt(),
                            payloadBytes = dataBytes,
                        )
                    }

                    if (inlineResponse != null) {
                        return inlineResponse
                    }

                    if (unknownLen) {
                        // Bei unbekannter Länge lesen, bis ein Short-Packet (< maxPacketSize) oder ZLP eintrifft
                        while (lastChunkSize > 0 && lastChunkSize % maxPacket == 0 && baos.size() < maxDataBytes) {
                            val n = conn.bulkTransfer(inEp, bulkReadBuf, bulkReadBuf.size, timeoutMs)
                            if (n < 0) {
                                lastIoErrorReason = "Bulk-IN dataU(${formatHex(opCode)})=$n"
                                return null
                            }
                            lastChunkSize = n
                            if (n > 0) {
                                val room = (maxDataBytes - baos.size()).coerceAtLeast(0)
                                if (room > 0) baos.write(bulkReadBuf, 0, n.coerceAtMost(room))
                            }
                        }
                    } else {
                        while (totalReceived < totalLen) {
                            val remaining = (totalLen - totalReceived).coerceAtMost(bulkReadBuf.size.toLong()).toInt()
                            val aligned = (((remaining + maxPacket - 1) / maxPacket) * maxPacket)
                                .coerceIn(maxPacket, bulkReadBuf.size)
                            val n = conn.bulkTransfer(inEp, bulkReadBuf, aligned, timeoutMs)
                            if (n < 0) {
                                lastIoErrorReason = "Bulk-IN data(${formatHex(opCode)})=$n @ $totalReceived/$totalLen"
                                return null
                            }
                            if (n == 0) break
                            val bytesNeededForData = (totalLen - totalReceived).coerceAtMost(n.toLong()).toInt()
                            val room = (expectedPayload - baos.size()).coerceAtLeast(0)
                            if (room > 0 && bytesNeededForData > 0) {
                                baos.write(bulkReadBuf, 0, bytesNeededForData.coerceAtMost(room))
                            }
                            totalReceived += n.toLong()
                            val overflow = n - bytesNeededForData
                            if (overflow >= 12) {
                                val dataBytes = if (expectDataIn || baos.size() > 0) baos.toByteArray() else null
                                inlineResponse = parseEmbeddedResponse(
                                    buf = bulkReadBuf,
                                    offset = bytesNeededForData,
                                    availableBytes = overflow,
                                    payloadBytes = dataBytes,
                                )
                                if (inlineResponse != null) return inlineResponse
                            }
                        }
                    }

                    payloadBytes = if (expectDataIn || baos.size() > 0) baos.toByteArray() else null
                    // Nach dem Data-Container folgt jetzt zwingend der Response-Container (0x0003)
                    continue
                }

                else -> {
                    lastIoErrorReason = "Unerwarteter PTP-Container ${formatHex(type.toInt())} bei ${formatHex(opCode)}"
                    return null
                }
            }
        }
        lastIoErrorReason = "Kein PTP-Response bei ${formatHex(opCode)}"
        return null
    }

    private fun startLiveViewAndPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var seq = 0
            var framesInWindow = 0
            var windowStartMs = System.currentTimeMillis()
            var lastPropPollMs = 0L
            var consecutiveIoErrors = 0
            var firstFrameLogged = false
            var lastLoggedLvDiag: String? = null

            while (isActive && connection != null) {
                // Kamera-Telemetrie & LiveViewStatus (0xD221) regelmäßig alle ~320 ms abfragen
                val nowBeforeLv = System.currentTimeMillis()
                if (nowBeforeLv - lastPropPollMs >= 320L) {
                    lastPropPollMs = nowBeforeLv
                    val propsOk = pollCameraPropertiesInternal()
                    if (propsOk) {
                        consecutiveIoErrors = 0
                    }
                }

                val t0 = System.currentTimeMillis()
                val lvResult = fetchLiveViewJpeg()
                val elapsed = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)

                when (lvResult) {
                    is LiveViewFetchResult.Frame -> {
                        consecutiveIoErrors = 0
                        lastLoggedLvDiag = null
                        lastFrameAtMs.set(System.currentTimeMillis())
                        if (!firstFrameLogged) {
                            firstFrameLogged = true
                            logSink?.invoke(
                                LogTag.USB,
                                "USB-LiveView aktiv (erstes Bild ${lvResult.jpeg.size / 1024} KB · ${elapsed} ms).",
                                false,
                            )
                        }
                        val bmp = runCatching {
                            BitmapFactory.decodeByteArray(lvResult.jpeg, 0, lvResult.jpeg.size)
                        }.getOrNull()
                        if (bmp != null) {
                            _frames.tryEmit(LiveViewFrame(bmp, seq++, System.currentTimeMillis()))
                            framesInWindow++
                            val now = System.currentTimeMillis()
                            if (now - windowStartMs >= 1000L) {
                                val measuredFps = ((framesInWindow * 1000f) / (now - windowStartMs).coerceAtLeast(1L))
                                    .roundToInt()
                                    .coerceIn(1, 60)
                                framesInWindow = 0
                                windowStartMs = now
                                _state.value = _state.value.copy(
                                    connected = true,
                                    fps = measuredFps,
                                    latencyMs = elapsed,
                                    statusText = "USB-OTG verbunden",
                                )
                            } else if (_state.value.latencyMs == null) {
                                _state.value = _state.value.copy(latencyMs = elapsed)
                            }
                        }
                        // Maximale USB-LiveView-Framerate ohne CPU zu blockieren (~28–35 fps auf ILCE-6600)
                        delay(12L)
                    }

                    is LiveViewFetchResult.NotReady -> {
                        // Gültige PTP-Antwort der Kamera (z. B. 0x2009 / 0x2019 / 0x200F / size=0 beim Hochfahren)
                        // -> USB-Verbindung lebt! Niemals trennen, sondern ruhig weiterpollen!
                        consecutiveIoErrors = 0
                        val diagMsg = "USB-LiveView wartet (${lvResult.detail}, D221=$liveViewStatusValue)"
                        if (lastLoggedLvDiag != diagMsg) {
                            lastLoggedLvDiag = diagMsg
                            logSink?.invoke(LogTag.USB, diagMsg, false)
                        }
                        val dev = activeDevice
                        val stillPresent = dev != null && runCatching {
                            usbManager.deviceList.values.any { it.deviceId == dev.deviceId }
                        }.getOrDefault(false)
                        if (!stillPresent) {
                            logSink?.invoke(LogTag.USB, "USB-Kabel wurde getrennt.", true)
                            scope.launch { disconnect() }
                            break
                        }
                        delay(if (liveViewStatusValue == 0) 140L else 80L)
                    }

                    is LiveViewFetchResult.IoError -> {
                        consecutiveIoErrors++
                        if (lastLoggedLvDiag != lvResult.detail) {
                            lastLoggedLvDiag = lvResult.detail
                            logSink?.invoke(LogTag.USB, "USB-Transfer Störung: ${lvResult.detail}", false)
                        }
                        // Bei 3. und 8. I/O-Fehler aktiv Endpunkt-Halt (STALL) & Restdaten bereinigen
                        if (consecutiveIoErrors == 3 || consecutiveIoErrors == 8) {
                            ptpMutex.withLock {
                                clearEndpointHaltsUnsafe()
                                drainBulkInQuietly()
                            }
                        }
                        val dev = activeDevice
                        val stillPresent = dev != null && runCatching {
                            usbManager.deviceList.values.any { it.deviceId == dev.deviceId }
                        }.getOrDefault(false)
                        if (!stillPresent || consecutiveIoErrors >= 20) {
                            logSink?.invoke(
                                LogTag.USB,
                                if (!stillPresent) {
                                    "USB-Kabel wurde getrennt."
                                } else {
                                    "USB-Verbindung zur Kamera unterbrochen (${lvResult.detail})."
                                },
                                true,
                            )
                            scope.launch { disconnect() }
                            break
                        }
                        delay(65L)
                    }
                }
            }
        }
    }

    private suspend fun fetchLiveViewJpeg(): LiveViewFetchResult {
        return ptpMutex.withLock {
            // Sony ILCE-6600 aktualisiert den 0xFFFFC002 LiveView-Puffer sauber über GetObjectInfo -> GetObject
            if (!skipGetObjectInfoForLv) {
                val infoRes = executePtpUnsafe(
                    opCode = OP_GET_OBJECT_INFO,
                    params = intArrayOf(OBJECT_HANDLE_LIVEVIEW),
                    expectDataIn = true,
                    maxDataBytes = 4096,
                    timeoutMs = 1200,
                ) ?: return@withLock LiveViewFetchResult.IoError("GetObjectInfo: $lastIoErrorReason")

                when (infoRes.responseCode) {
                    RESP_OK -> {
                        val infoBytes = infoRes.data
                        if (infoBytes != null && infoBytes.size >= 12) {
                            val objSize = ByteBuffer.wrap(infoBytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            if (objSize == 0L) {
                                return@withLock LiveViewFetchResult.NotReady("ObjectInfo size=0")
                            }
                        }
                    }
                    RESP_OPERATION_NOT_SUPPORTED -> {
                        skipGetObjectInfoForLv = true
                    }
                    RESP_DEVICE_BUSY, RESP_INVALID_OBJECT_HANDLE, RESP_ACCESS_DENIED, RESP_GENERAL_ERROR -> {
                        return@withLock LiveViewFetchResult.NotReady("GetObjectInfo=${formatHex(infoRes.responseCode)}")
                    }
                    else -> {
                        return@withLock LiveViewFetchResult.NotReady("GetObjectInfo=${formatHex(infoRes.responseCode)}")
                    }
                }
            }

            val objRes = executePtpUnsafe(
                opCode = OP_GET_OBJECT,
                params = intArrayOf(OBJECT_HANDLE_LIVEVIEW),
                expectDataIn = true,
                maxDataBytes = MAX_LIVEVIEW_BYTES,
                timeoutMs = 1800,
            ) ?: return@withLock LiveViewFetchResult.IoError("GetObject: $lastIoErrorReason")

            if (objRes.responseCode != RESP_OK) {
                return@withLock LiveViewFetchResult.NotReady("GetObject=${formatHex(objRes.responseCode)}")
            }
            val raw = objRes.data ?: return@withLock LiveViewFetchResult.NotReady("GetObject leer")
            val jpeg = extractJpegFromPayload(raw)
                ?: return@withLock LiveViewFetchResult.NotReady(
                    "GetObject ${raw.size} B ohne JPEG (${formatFirstBytesHex(raw, 12)})",
                )
            if (jpeg.size <= 256) {
                return@withLock LiveViewFetchResult.NotReady("JPEG zu klein (${jpeg.size} B)")
            }
            LiveViewFetchResult.Frame(jpeg)
        }
    }

    private fun extractJpegFromPayload(raw: ByteArray): ByteArray? {
        if (raw.size < 128) return null
        // Sony LiveView-Container können einen größeren Metadaten-/Focus-Header vor dem JPEG enthalten -> bis 64 KB scannen!
        val scanLimit = (raw.size - 2).coerceAtMost(65536)
        var soi = -1
        for (i in 0 until scanLimit) {
            if (raw[i] == 0xFF.toByte() && raw[i + 1] == 0xD8.toByte() && raw[i + 2] == 0xFF.toByte()) {
                soi = i
                break
            }
        }
        if (soi < 0) {
            val fallbackLimit = (raw.size - 1).coerceAtMost(65536)
            for (i in 0 until fallbackLimit) {
                if (raw[i] == 0xFF.toByte() && raw[i + 1] == 0xD8.toByte()) {
                    soi = i
                    break
                }
            }
        }
        if (soi < 0) return null
        return if (soi == 0) raw else raw.copyOfRange(soi, raw.size)
    }

    private fun formatFirstBytesHex(data: ByteArray, maxLen: Int): String {
        val count = data.size.coerceAtMost(maxLen)
        return (0 until count).joinToString(" ") { idx ->
            String.format(Locale.US, "%02X", data[idx].toInt() and 0xFF)
        }
    }

    private suspend fun pollCameraPropertiesInternal(): Boolean {
        val primaryParams = if (propsUseZeroParams) IntArray(0) else intArrayOf(0)
        var res = executePtpLocked(
            opCode = OP_SDIO_GET_ALL_EXT_PROPS,
            params = primaryParams,
            expectDataIn = true,
            maxDataBytes = 512 * 1024,
            timeoutMs = 1500,
        )

        // Falls die Kamera 0-Param vs. 1-Param anders erwartet (z. B. 0x201D InvalidParameter), automatisch umschalten
        if (res != null && res.responseCode != RESP_OK && res.responseCode != RESP_DEVICE_BUSY) {
            val altParams = if (propsUseZeroParams) intArrayOf(0) else IntArray(0)
            val retry = executePtpLocked(
                opCode = OP_SDIO_GET_ALL_EXT_PROPS,
                params = altParams,
                expectDataIn = true,
                maxDataBytes = 512 * 1024,
                timeoutMs = 1500,
            )
            if (retry != null && (retry.responseCode == RESP_OK || retry.responseCode == RESP_DEVICE_BUSY)) {
                propsUseZeroParams = !propsUseZeroParams
                res = retry
            }
        }

        val finalRes = res ?: return false
        if (finalRes.responseCode == RESP_DEVICE_BUSY) return true
        if (finalRes.responseCode != RESP_OK) return false

        val payload = finalRes.data ?: return true
        val objectInMemoryCount = parseSonyAllExtProps(payload)

        if (objectInMemoryCount > 0 && objectInMemoryCount != lastObjectInMemory) {
            lastObjectInMemory = objectInMemoryCount
            fetchCapturedPhotoFromCameraRam()
        } else if (objectInMemoryCount == 0) {
            lastObjectInMemory = 0
        }
        return true
    }

    private suspend fun fetchCapturedPhotoFromCameraRam() {
        val objRes = executePtpLocked(
            opCode = OP_GET_OBJECT,
            params = intArrayOf(OBJECT_HANDLE_CAPTURED_PHOTO),
            expectDataIn = true,
            maxDataBytes = MAX_PHOTO_BYTES,
            timeoutMs = 12_000,
        ) ?: return
        if (objRes.responseCode != RESP_OK) return
        val raw = objRes.data ?: return
        val jpeg = extractJpegFromPayload(raw) ?: return
        val st = _state.value
        val cached = runCatching {
            photoCache.ingestOriginalHqJpeg(
                originalBytes = jpeg,
                shutter = st.shutterSpeed,
                fNumber = st.fNumber,
                iso = st.iso,
                ev = st.ev,
            )
        }.getOrNull() ?: return
        logSink?.invoke(LogTag.USB, "Original-Foto über USB empfangen (${jpeg.size / 1024} KB).", false)
        _captureEvents.tryEmit(CaptureEvent.PhotoReady(cached))
    }

    private fun ptpFixedElementSize(dataType: Int): Int = when (dataType) {
        0x0001, 0x0002 -> 1
        0x0003, 0x0004 -> 2
        0x0005, 0x0006 -> 4
        0x0007, 0x0008 -> 8
        else -> -1
    }

    private fun isPlausibleSonyPropHeader(buf: ByteBuffer, pos: Int): Boolean {
        if (pos < 0 || pos + 6 > buf.limit()) return false
        val propCode = ((buf.get(pos).toInt() and 0xFF) or ((buf.get(pos + 1).toInt() and 0xFF) shl 8))
        val dataType = ((buf.get(pos + 2).toInt() and 0xFF) or ((buf.get(pos + 3).toInt() and 0xFF) shl 8))
        val getSet = buf.get(pos + 4).toInt() and 0xFF
        val isEnable = buf.get(pos + 5).toInt() and 0xFF
        val validProp = (propCode in 0x5000..0x50FF) || (propCode in 0xD000..0xDFFF)
        val validType = (dataType in 0x0001..0x0008) || (dataType in 0x4001..0x4008) || dataType == 0xFFFF
        return validProp && validType && getSet <= 2 && isEnable <= 2
    }

    /**
     * Dekodiert Sonys 0x9209 (SDIOGetAllExtDevicePropInfo) Binärformat (SDI v1/v2/v3 kompatibel):
     * uint64 count + [uint16 propCode, uint16 dataType, uint8 getSet, uint8 isEnable,
     *                 defaultVal, currentVal, uint8 formFlag, (range / 1 oder 2 enum-Listen)]*
     */
    private fun parseSonyAllExtProps(data: ByteArray): Int {
        if (data.size < 12) return 0
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val count = (buf.long and 0xFFFFFFFFL).toInt().coerceIn(0, 512)
        if (count == 0) return 0

        var cur = _state.value
        var objectInMemory = 0
        val wasRecording = cur.isRecording
        var nextRecording = cur.isRecording
        var parsedProps = 0

        for (i in 0 until count) {
            if (buf.remaining() < 6) break
            val propCode = buf.short.toInt() and 0xFFFF
            val dataType = buf.short.toInt() and 0xFFFF
            val getSet = buf.get().toInt() and 0xFF
            val isEnable = buf.get().toInt() and 0xFF

            if (readPtpValue(buf, dataType) == null) break // factoryDefaultValue
            val currentVal = readPtpValue(buf, dataType) ?: break
            if (buf.remaining() < 1) break
            val formFlag = buf.get().toInt() and 0xFF

            val enumValues = mutableListOf<Long>()
            when (formFlag) {
                0x00 -> Unit
                0x01 -> {
                    // Range: min, max, step
                    if (readPtpValue(buf, dataType) == null) break
                    if (readPtpValue(buf, dataType) == null) break
                    if (readPtpValue(buf, dataType) == null) break
                }
                0x02 -> {
                    if (buf.remaining() < 2) break
                    val num1 = buf.short.toInt() and 0xFFFF
                    if (num1 > 1024) break
                    var ok = true
                    for (e in 0 until num1) {
                        val v = readPtpValue(buf, dataType)
                        if (v == null) {
                            ok = false
                            break
                        }
                        enumValues += v
                    }
                    if (!ok) break

                    // Sony SDI v2/v3 (ILCE-6600) sendet bei FormFlag=0x02 häufig ZWEI Enum-Listen hintereinander
                    // (1. alle unterstützten Werte, 2. aktuell wählbare Werte). Per Lookahead sicher erkennen!
                    val elemSize = ptpFixedElementSize(dataType)
                    if (elemSize > 0 && buf.remaining() >= 2 && i < count - 1) {
                        val pos1 = buf.position()
                        val headerAtPos1 = isPlausibleSonyPropHeader(buf, pos1)
                        val num2 = ((buf.get(pos1).toInt() and 0xFF) or ((buf.get(pos1 + 1).toInt() and 0xFF) shl 8))
                        val skip2 = 2L + num2.toLong() * elemSize.toLong()
                        val pos2Long = pos1.toLong() + skip2
                        val fits2 = num2 <= 1024 && pos2Long <= buf.limit().toLong()
                        val pos2 = if (fits2) pos2Long.toInt() else -1
                        val headerAtPos2 = fits2 && (pos2 == buf.limit() || isPlausibleSonyPropHeader(buf, pos2))
                        val hasSecondaryList = headerAtPos2 && (!headerAtPos1 || (num2 <= num1 && num2 <= 256))
                        if (hasSecondaryList) {
                            buf.short // num2 verbrauchen
                            val activeEnum = mutableListOf<Long>()
                            var ok2 = true
                            for (e in 0 until num2) {
                                val v = readPtpValue(buf, dataType)
                                if (v == null) {
                                    ok2 = false
                                    break
                                }
                                activeEnum += v
                            }
                            if (!ok2) break
                            if (activeEnum.isNotEmpty()) {
                                enumValues.clear()
                                enumValues.addAll(activeEnum)
                            }
                        }
                    } else if (elemSize > 0 && buf.remaining() >= 2 && i == count - 1) {
                        // Beim letzten Property prüfen, ob exakt eine zweite Enum-Liste bis Puffer-Ende folgt
                        val pos1 = buf.position()
                        val num2 = ((buf.get(pos1).toInt() and 0xFF) or ((buf.get(pos1 + 1).toInt() and 0xFF) shl 8))
                        if (num2 <= 1024 && pos1 + 2 + num2 * elemSize == buf.limit()) {
                            buf.short
                            val activeEnum = mutableListOf<Long>()
                            for (e in 0 until num2) {
                                readPtpValue(buf, dataType)?.let { activeEnum += it }
                            }
                            if (activeEnum.isNotEmpty()) {
                                enumValues.clear()
                                enumValues.addAll(activeEnum)
                            }
                        }
                    }
                }
                else -> break
            }

            parsedProps++
            // Metadaten & Rohwerte der Kamera für byte-genaue Steuerung (0x9205 & 0x9207) merken
            propDataTypes[propCode] = dataType
            propCurrentRaw[propCode] = currentVal
            if (enumValues.isNotEmpty()) {
                propRawEnums[propCode] = enumValues.toList()
            }

            // Wert interpretieren
            val writable = getSet != 0 && isEnable != 0
            when (propCode) {
                PROP_BATTERY -> {
                    val pct = currentVal.toInt().coerceIn(0, 100)
                    cur = cur.copy(batteryPercent = pct)
                }
                PROP_F_NUMBER -> {
                    val fStr = decodeFNumber(currentVal.toInt())
                    val cands = enumValues.mapNotNull { decodeFNumber(it.toInt()).takeIf(String::isNotBlank) }.distinct()
                    cur = cur.copy(
                        fNumber = if (isUsbParamLocked("aperture")) cur.fNumber else fStr.ifBlank { cur.fNumber },
                        apertureCandidates = if (cands.size >= 3) cands else cur.apertureCandidates,
                        canSetAperture = writable || cur.canSetAperture,
                    )
                }
                PROP_SHUTTER_SPEED -> {
                    val sStr = decodeShutterSpeed(currentVal, allowBulb = isEnable != 0)
                    val cands = enumValues.mapNotNull { decodeShutterSpeed(it, allowBulb = true).takeIf(String::isNotBlank) }.distinct()
                    cur = cur.copy(
                        shutterSpeed = if (isUsbParamLocked("shutter")) cur.shutterSpeed else sStr.ifBlank { cur.shutterSpeed },
                        shutterCandidates = if (cands.size >= 3) cands else cur.shutterCandidates,
                        canSetShutter = writable || cur.canSetShutter,
                    )
                }
                PROP_ISO -> {
                    val isoStr = decodeIso(currentVal)
                    val cands = enumValues.mapNotNull { decodeIso(it).takeIf(String::isNotBlank) }.distinct()
                    cur = cur.copy(
                        iso = if (isUsbParamLocked("iso")) cur.iso else isoStr.ifBlank { cur.iso },
                        isoCandidates = if (cands.size >= 3) cands else cur.isoCandidates,
                        canSetIso = writable || cur.canSetIso,
                    )
                }
                PROP_EV_COMP -> {
                    val evStr = decodeEv(currentVal.toInt())
                    val cands = enumValues.mapNotNull { decodeEv(it.toInt()).takeIf(String::isNotBlank) }.distinct()
                    cur = cur.copy(
                        ev = if (isUsbParamLocked("ev")) cur.ev else evStr.ifBlank { cur.ev },
                        evCandidates = if (cands.size >= 3) cands else cur.evCandidates,
                        canSetEv = writable || cur.canSetEv,
                    )
                }
                PROP_EXPOSURE_MODE -> {
                    val (expMode, modeLabel, shootMode) = decodeExposureMode(currentVal.toInt())
                    cur = cur.copy(
                        exposureMode = expMode,
                        cameraModeLabel = modeLabel,
                        shootMode = shootMode,
                    )
                }
                PROP_FOCUS_MODE -> {
                    val fm = decodeFocusMode(currentVal.toInt())
                    if (fm != null && !isUsbParamLocked("focus")) cur = cur.copy(focusMode = fm)
                }
                PROP_FOCUS_STATUS -> {
                    val fs = when (currentVal.toInt()) {
                        2 -> FocusLockStatus.FOCUSING
                        6 -> FocusLockStatus.FOCUSED
                        3 -> FocusLockStatus.FAILED
                        else -> FocusLockStatus.IDLE
                    }
                    cur = cur.copy(focusStatus = fs)
                }
                PROP_MOVIE_REC_STATUS -> {
                    nextRecording = currentVal.toInt() == 1
                }
                PROP_OBJECT_IN_MEMORY -> {
                    objectInMemory = currentVal.toInt() and 0xFFFF
                }
                PROP_LIVEVIEW_STATUS -> {
                    liveViewStatusValue = currentVal.toInt()
                }
            }
        }

        if (!propsSummaryLogged) {
            propsSummaryLogged = true
            logSink?.invoke(
                LogTag.USB,
                "Kamera-Daten synchronisiert ($parsedProps/$count Props, D221=$liveViewStatusValue · ${cur.cameraModeLabel} ${cur.shutterSpeed} F${cur.fNumber} ISO ${cur.iso}).",
                false,
            )
        }

        if (nextRecording != wasRecording) {
            if (nextRecording) {
                startRecTimer()
                cur = cur.copy(isRecording = true, recordingState = RecordingState.RECORDING, recSeconds = 0)
            } else {
                recTimerJob?.cancel()
                recTimerJob = null
                cur = cur.copy(isRecording = false, recordingState = RecordingState.IDLE, recSeconds = 0)
            }
        }

        _state.value = cur
        return objectInMemory
    }

    private fun readPtpValue(buf: ByteBuffer, dataType: Int): Long? {
        return when (dataType) {
            0x0001 -> if (buf.remaining() >= 1) buf.get().toLong() else null // INT8
            0x0002 -> if (buf.remaining() >= 1) (buf.get().toInt() and 0xFF).toLong() else null // UINT8
            0x0003 -> if (buf.remaining() >= 2) buf.short.toLong() else null // INT16
            0x0004 -> if (buf.remaining() >= 2) (buf.short.toInt() and 0xFFFF).toLong() else null // UINT16
            0x0005 -> if (buf.remaining() >= 4) buf.int.toLong() else null // INT32
            0x0006 -> if (buf.remaining() >= 4) (buf.int.toLong() and 0xFFFFFFFFL) else null // UINT32
            0x0007, 0x0008 -> if (buf.remaining() >= 8) buf.long else null // INT64 / UINT64
            0xFFFF -> {
                // PTP String: uint8 numChars + numChars * uint16
                if (buf.remaining() < 1) return null
                val len = buf.get().toInt() and 0xFF
                val byteLen = len * 2
                if (buf.remaining() < byteLen) return null
                buf.position(buf.position() + byteLen)
                0L
            }
            else -> {
                // PTP Arrays (0x4001..0x4008): uint32 count + elements
                if ((dataType and 0x4000) != 0) {
                    if (buf.remaining() < 4) return null
                    val arrCount = buf.int
                    if (arrCount < 0 || arrCount > 2048) return null
                    val elemSize = when (dataType and 0x00FF) {
                        1, 2 -> 1
                        3, 4 -> 2
                        5, 6 -> 4
                        7, 8 -> 8
                        else -> return null
                    }
                    val total = arrCount * elemSize
                    if (buf.remaining() < total) return null
                    buf.position(buf.position() + total)
                    0L
                } else {
                    null
                }
            }
        }
    }

    private fun startRecTimer() {
        recTimerJob?.cancel()
        recTimerJob = scope.launch {
            var sec = 0
            while (isActive && _state.value.isRecording) {
                delay(1000L)
                sec++
                _state.value = _state.value.copy(recSeconds = sec)
            }
        }
    }

    private fun decodeFNumber(raw: Int): String {
        if (raw <= 0 || raw == 0xFFFF) return ""
        val f = raw / 100.0
        return if (f >= 10.0 && (raw % 100 == 0)) {
            String.format(Locale.US, "%.0f", f)
        } else {
            String.format(Locale.US, "%.1f", f)
        }
    }

    private fun decodeShutterSpeed(raw: Long, allowBulb: Boolean = true): String {
        val v = raw and 0xFFFFFFFFL
        if (v == 0xFFFFFFFFL) return ""
        if (v == 0L) return if (allowBulb) "BULB" else ""
        val num = ((v ushr 16) and 0xFFFFL).toInt()
        val den = (v and 0xFFFFL).toInt()
        if (den == 0) return if (allowBulb && num == 0) "BULB" else ""
        return when {
            num == 1 && den > 1 -> "1/$den"
            den == 10 && num >= 4 -> {
                if (num % 10 == 0) "${num / 10}\"" else String.format(Locale.US, "%.1f\"", num / 10.0)
            }
            num >= den -> {
                val sec = num.toDouble() / den.toDouble()
                if (num % den == 0) "${num / den}\"" else String.format(Locale.US, "%.1f\"", sec)
            }
            else -> "$num/$den"
        }
    }

    private fun encodeShutterSpeed(value: String): Int {
        val clean = value.trim().uppercase(Locale.US)
        if (clean == "BULB") return 0
        if (clean.contains('/')) {
            val parts = clean.split('/')
            val num = parts.getOrNull(0)?.toIntOrNull() ?: 1
            val den = parts.getOrNull(1)?.toIntOrNull() ?: 125
            return ((num and 0xFFFF) shl 16) or (den and 0xFFFF)
        }
        val sec = clean.replace("\"", "").replace("S", "").toFloatOrNull()
        if (sec != null && sec > 0f) {
            val tenths = (sec * 10f).roundToInt().coerceAtLeast(1)
            return ((tenths and 0xFFFF) shl 16) or 10
        }
        return (1 shl 16) or 125
    }

    private fun decodeIso(raw: Long): String {
        val low24 = (raw and 0x00FFFFFFL).toInt()
        return when {
            low24 == 0x00FFFFFF -> "AUTO"
            low24 <= 0 -> ""
            else -> low24.toString()
        }
    }

    private fun decodeEv(raw: Int): String {
        val ev = raw / 1000.0
        return when {
            ev > 0.05 -> String.format(Locale.US, "+%.1f", ev)
            ev < -0.05 -> String.format(Locale.US, "%.1f", ev)
            else -> "0.0"
        }
    }

    private fun decodeExposureMode(raw: Int): Triple<ExposureMode, String, ShootMode> {
        return when (raw and 0xFFFF) {
            0x0001 -> Triple(ExposureMode.M, "M", ShootMode.STILL)
            0x0002 -> Triple(ExposureMode.P, "P", ShootMode.STILL)
            0x0003 -> Triple(ExposureMode.A, "A", ShootMode.STILL)
            0x0004 -> Triple(ExposureMode.S, "S", ShootMode.STILL)
            0x8000, 0x8001 -> Triple(ExposureMode.P, "AUTO", ShootMode.STILL)
            0x8050 -> Triple(ExposureMode.P, "Video", ShootMode.MOVIE)
            0x8051 -> Triple(ExposureMode.A, "Video A", ShootMode.MOVIE)
            0x8052 -> Triple(ExposureMode.S, "Video S", ShootMode.MOVIE)
            0x8053 -> Triple(ExposureMode.M, "Video M", ShootMode.MOVIE)
            0x8059 -> Triple(ExposureMode.M, "S&Q", ShootMode.MOVIE)
            else -> Triple(_state.value.exposureMode, _state.value.cameraModeLabel, _state.value.shootMode)
        }
    }

    private fun decodeFocusMode(raw: Int): FocusMode? = when (raw and 0xFFFF) {
        0x0001 -> FocusMode.MF
        0x0002 -> FocusMode.AF_S
        0x8004 -> FocusMode.AF_C
        0x8005 -> FocusMode.DMF
        else -> null
    }

    private fun isUsbParamLocked(key: String): Boolean {
        val until = paramLockUntilMs[key] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun lockUsbParam(key: String, durationMs: Long = 1600L) {
        paramLockUntilMs[key] = System.currentTimeMillis() + durationMs
    }

    private fun encodePtpValueBytes(raw: Long, dataType: Int): ByteArray = when (dataType) {
        0x0001, 0x0002 -> byteArrayOf((raw and 0xFFL).toByte())
        0x0003, 0x0004 -> int16Bytes((raw and 0xFFFFL).toInt())
        0x0007, 0x0008 -> ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(raw).array()
        else -> int32Bytes((raw and 0xFFFFFFFFL).toInt())
    }

    private suspend fun setSonyExtPropertyResult(propCode: Int, valueBytes: ByteArray): PtpResult? {
        return executePtpLocked(
            opCode = OP_SDIO_SET_EXT_PROP,
            params = intArrayOf(propCode),
            dataOut = valueBytes,
            timeoutMs = 1500,
        )
    }

    private suspend fun setSonyExtProperty(propCode: Int, valueBytes: ByteArray): Boolean {
        return setSonyExtPropertyResult(propCode, valueBytes)?.responseCode == RESP_OK
    }

    private suspend fun sendSonyControlDeviceResult(ctrlCode: Int, valueBytes: ByteArray): PtpResult? {
        return executePtpLocked(
            opCode = OP_SDIO_CONTROL_DEVICE,
            params = intArrayOf(ctrlCode),
            dataOut = valueBytes,
            timeoutMs = 1500,
        )
    }

    private suspend fun sendSonyControlDevice(ctrlCode: Int, valueBytes: ByteArray): Boolean {
        return sendSonyControlDeviceResult(ctrlCode, valueBytes)?.responseCode == RESP_OK
    }

    private fun int16Bytes(v: Int): ByteArray =
        ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()

    private fun int32Bytes(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun formatHex(code: Int?): String =
        if (code == null) "Timeout/IO" else String.format(Locale.US, "0x%04X", code and 0xFFFF)

    /**
     * Universelle Sony ILCE-6600 USB-Belichtungssteuerung:
     * 1. Nutzt exakt den Rohwert & Datentyp, den die Kamera selbst per 0x9209 gemeldet hat (kein Format-Mismatch).
     * 2. Prüft nach 0x9205 (SetExtProp), ob die Kamera den Wert tatsächlich übernommen hat; falls 0x9205
     *    abgelehnt oder ignoriert wird, schaltet es automatisch auf 0x9207 (SDIOControlDevice +/- Schritte) um!
     */
    private fun scheduleUsbExposureChange(
        lockKey: String,
        label: String,
        propCode: Int,
        targetValue: String,
        fallbackRaw: Long,
        defaultDataType: Int,
        previousLabel: String,
        uiCandidates: List<String>,
        decodeFn: (Long) -> String,
    ) {
        lockUsbParam(lockKey, 1800L)
        pendingParamJobs[lockKey]?.cancel()
        pendingParamJobs[lockKey] = scope.launch {
            delay(75L)
            if (connection == null) return@launch

            val rawEnums = propRawEnums[propCode].orEmpty()
            val dataType = propDataTypes[propCode] ?: defaultDataType
            val beforeRaw = propCurrentRaw[propCode]

            // Exakten Kamera-Rohwert aus 0x9209-Enum suchen (z. B. +333 für +0.3 EV oder exakte Shutter-Fraktion)
            val matchedRaw = rawEnums.firstOrNull { decodeFn(it).equals(targetValue, ignoreCase = true) }
            val rawTarget = matchedRaw ?: fallbackRaw

            // Schritt-Delta für 0x9207 (SDIOControlDevice) berechnen
            val deltaSteps = run {
                if (rawEnums.isNotEmpty() && beforeRaw != null) {
                    val curIdx = rawEnums.indexOf(beforeRaw)
                    val tgtIdx = rawEnums.indexOfFirst { decodeFn(it).equals(targetValue, ignoreCase = true) }
                    if (curIdx >= 0 && tgtIdx >= 0) return@run tgtIdx - curIdx
                }
                val curUi = uiCandidates.indexOfFirst { it.equals(previousLabel, ignoreCase = true) }
                val tgtUi = uiCandidates.indexOfFirst { it.equals(targetValue, ignoreCase = true) }
                if (curUi >= 0 && tgtUi >= 0) tgtUi - curUi else 0
            }

            var setResCode: Int? = null
            var ctrlResCode: Int? = null
            var succeeded = false

            if (!preferControlDeviceForExposure) {
                val resA = setSonyExtPropertyResult(propCode, encodePtpValueBytes(rawTarget, dataType))
                setResCode = resA?.responseCode
                if (setResCode == RESP_OK) {
                    delay(110L)
                    pollCameraPropertiesInternal()
                    val afterRaw = propCurrentRaw[propCode]
                    // Prüfen, ob sich der Wert an der Kamera wirklich bewegt hat (oder bereits am Ziel ist)
                    if (beforeRaw == null || afterRaw == null || afterRaw != beforeRaw || afterRaw == rawTarget || deltaSteps == 0) {
                        succeeded = true
                    } else {
                        // 0x9205 gab OK zurück, bewegte den Wert aber nicht -> direkt 0x9207 testen!
                        preferControlDeviceForExposure = true
                    }
                }
            }

            if (!succeeded && deltaSteps != 0) {
                val clampedDelta = deltaSteps.coerceIn(-12, 12)
                val resB = sendSonyControlDeviceResult(propCode, int16Bytes(clampedDelta))
                ctrlResCode = resB?.responseCode
                if (ctrlResCode == RESP_OK) {
                    succeeded = true
                    preferControlDeviceForExposure = true
                } else if (abs(clampedDelta) > 1) {
                    // Einzelne ±1-Klicks senden, falls die Kamera Multi-Step nicht akzeptiert
                    val step = if (clampedDelta > 0) 1 else -1
                    var anyStepOk = false
                    repeat(abs(clampedDelta).coerceAtMost(8)) {
                        val r = sendSonyControlDeviceResult(propCode, int16Bytes(step))
                        ctrlResCode = r?.responseCode
                        if (ctrlResCode == RESP_OK) {
                            anyStepOk = true
                        } else {
                            return@repeat
                        }
                        delay(45L)
                    }
                    if (anyStepOk) {
                        succeeded = true
                        preferControlDeviceForExposure = true
                    }
                }
                if (succeeded) {
                    delay(110L)
                    pollCameraPropertiesInternal()
                }
            }

            // Falls wir im 0x9207-Modus waren und 0x9207 fehlschlug, noch einmal 0x9205 als Fallback probieren
            if (!succeeded && preferControlDeviceForExposure && setResCode == null) {
                val resA = setSonyExtPropertyResult(propCode, encodePtpValueBytes(rawTarget, dataType))
                setResCode = resA?.responseCode
                if (setResCode == RESP_OK) {
                    succeeded = true
                    delay(110L)
                    pollCameraPropertiesInternal()
                }
            }

            if (!succeeded) {
                paramLockUntilMs.remove(lockKey)
                logSink?.invoke(
                    LogTag.USB,
                    "USB $label ($targetValue) nicht übernommen (0x9205=${formatHex(setResCode)}, 0x9207=${formatHex(ctrlResCode)}, Δ=$deltaSteps).",
                    false,
                )
                pollCameraPropertiesInternal()
            } else {
                lockUsbParam(lockKey, 900L)
            }
        }
    }

    override suspend fun setExposureMode(mode: ExposureMode) {
        _state.value = _state.value.copy(exposureMode = mode, cameraModeLabel = mode.code)
        val sonyVal = when (mode) {
            ExposureMode.M -> 0x0001L
            ExposureMode.P -> 0x0002L
            ExposureMode.A -> 0x0003L
            ExposureMode.S -> 0x0004L
        }
        val dt = propDataTypes[PROP_EXPOSURE_MODE] ?: 0x0004
        withContext(Dispatchers.IO) { setSonyExtProperty(PROP_EXPOSURE_MODE, encodePtpValueBytes(sonyVal, dt)) }
    }

    override suspend fun setShutterSpeed(value: String) {
        val prev = _state.value.shutterSpeed
        _state.value = _state.value.copy(shutterSpeed = value)
        scheduleUsbExposureChange(
            lockKey = "shutter",
            label = "Zeit",
            propCode = PROP_SHUTTER_SPEED,
            targetValue = value,
            fallbackRaw = encodeShutterSpeed(value).toLong() and 0xFFFFFFFFL,
            defaultDataType = 0x0006,
            previousLabel = prev,
            uiCandidates = _state.value.shutterCandidates,
            decodeFn = { decodeShutterSpeed(it, allowBulb = true) },
        )
    }

    override suspend fun setFNumber(value: String) {
        val prev = _state.value.fNumber
        _state.value = _state.value.copy(fNumber = value)
        val encoded = ((value.toFloatOrNull() ?: 2.8f) * 100f).roundToInt().toLong()
        scheduleUsbExposureChange(
            lockKey = "aperture",
            label = "Blende",
            propCode = PROP_F_NUMBER,
            targetValue = value,
            fallbackRaw = encoded,
            defaultDataType = 0x0004,
            previousLabel = prev,
            uiCandidates = _state.value.apertureCandidates,
            decodeFn = { decodeFNumber(it.toInt()) },
        )
    }

    override suspend fun setIso(value: String) {
        val prev = _state.value.iso
        _state.value = _state.value.copy(iso = value)
        val encoded = if (value.equals("AUTO", ignoreCase = true)) 0x00FFFFFFL else (value.toLongOrNull() ?: 400L)
        scheduleUsbExposureChange(
            lockKey = "iso",
            label = "ISO",
            propCode = PROP_ISO,
            targetValue = value,
            fallbackRaw = encoded,
            defaultDataType = 0x0006,
            previousLabel = prev,
            uiCandidates = _state.value.isoCandidates,
            decodeFn = { decodeIso(it) },
        )
    }

    override suspend fun setEv(value: String) {
        val prev = _state.value.ev
        _state.value = _state.value.copy(ev = value)
        val evFloat = value.replace("+", "").toFloatOrNull() ?: 0f
        // Sony 1/3-EV Raster: ±333, ±667, ±1000 (nicht ±300 / ±700!)
        val thirds = (evFloat * 3f).roundToInt()
        val encoded = ((thirds * 1000) / 3).toLong()
        scheduleUsbExposureChange(
            lockKey = "ev",
            label = "EV",
            propCode = PROP_EV_COMP,
            targetValue = value,
            fallbackRaw = encoded,
            defaultDataType = 0x0003,
            previousLabel = prev,
            uiCandidates = _state.value.evCandidates,
            decodeFn = { decodeEv(it.toInt()) },
        )
    }

    override suspend fun setFocusMode(mode: FocusMode) {
        lockUsbParam("focus", 1400L)
        _state.value = _state.value.copy(focusMode = mode)
        val sonyVal = when (mode) {
            FocusMode.MF -> 0x0001L
            FocusMode.AF_S -> 0x0002L
            FocusMode.AF_C -> 0x8004L
            FocusMode.DMF -> 0x8005L
        }
        val dt = propDataTypes[PROP_FOCUS_MODE] ?: 0x0004
        withContext(Dispatchers.IO) { setSonyExtProperty(PROP_FOCUS_MODE, encodePtpValueBytes(sonyVal, dt)) }
    }

    override suspend fun setWhiteBalance(mode: String) {
        lockUsbParam("wb", 1400L)
        _state.value = _state.value.copy(whiteBalance = mode)
        val sonyVal = when {
            mode.contains("Auto", true) -> 0x0002L
            mode.contains("Daylight", true) -> 0x0004L
            mode.contains("Shade", true) -> 0x8011L
            mode.contains("Cloudy", true) -> 0x8010L
            mode.contains("Incandescent", true) -> 0x0006L
            mode.contains("Fluorescent", true) -> 0x8001L
            else -> 0x0002L
        }
        val dt = propDataTypes[PROP_WHITE_BALANCE] ?: 0x0004
        withContext(Dispatchers.IO) { setSonyExtProperty(PROP_WHITE_BALANCE, encodePtpValueBytes(sonyVal, dt)) }
    }

    override suspend fun setMeteringMode(mode: MeteringMode): Boolean {
        _state.value = _state.value.copy(meteringMode = mode)
        val sonyVal = when (mode) {
            MeteringMode.MULTI -> 0x8001L
            MeteringMode.CENTER -> 0x8002L
            MeteringMode.SPOT -> 0x8003L
        }
        val dt = propDataTypes[PROP_METERING_MODE] ?: 0x0004
        return withContext(Dispatchers.IO) { setSonyExtProperty(PROP_METERING_MODE, encodePtpValueBytes(sonyVal, dt)) }
    }

    override suspend fun setDriveMode(mode: String) {
        lockUsbParam("drive", 1400L)
        _state.value = _state.value.copy(driveMode = mode)
        val sonyVal = when {
            mode.contains("Spd", true) -> 0x8015L
            mode.contains("Cont", true) -> 0x0002L
            else -> 0x0001L
        }
        val dt = propDataTypes[PROP_STILL_CAPTURE_MODE] ?: 0x0004
        withContext(Dispatchers.IO) { setSonyExtProperty(PROP_STILL_CAPTURE_MODE, encodePtpValueBytes(sonyVal, dt)) }
    }

    override suspend fun setTouchAf(normX: Float, normY: Float) {
        _state.value = _state.value.copy(touchAf = TouchAfPoint(normX, normY))
        triggerRefocus()
    }

    override suspend fun setHalfPress(active: Boolean) {
        _state.value = _state.value.copy(halfPressActive = active)
        withContext(Dispatchers.IO) {
            sendSonyControlDevice(CTRL_HALF_PRESS, int16Bytes(if (active) 2 else 1))
        }
    }

    override suspend fun triggerRefocus(): Boolean = withContext(Dispatchers.IO) {
        if (connection == null) return@withContext false
        _state.value = _state.value.copy(halfPressActive = true, focusStatus = FocusLockStatus.FOCUSING)
        sendSonyControlDevice(CTRL_HALF_PRESS, int16Bytes(2))
        var locked = false
        for (attempt in 0 until 8) {
            delay(130L)
            pollCameraPropertiesInternal()
            val fs = _state.value.focusStatus
            if (fs == FocusLockStatus.FOCUSED) {
                locked = true
                break
            }
            if (fs == FocusLockStatus.FAILED) break
        }
        sendSonyControlDevice(CTRL_HALF_PRESS, int16Bytes(1))
        _state.value = _state.value.copy(halfPressActive = false)
        locked
    }

    override suspend fun zoomStep(directionIn: Boolean) {
        val next = (_state.value.zoomRatio + if (directionIn) 0.25f else -0.25f).coerceIn(1f, 4f)
        _state.value = _state.value.copy(zoomRatio = next)
    }

    override suspend fun pullFocus(step: Int) {
        val clamped = step.coerceIn(-7, 7)
        val delta = clamped * 0.02f
        _state.value = _state.value.copy(
            focusMode = FocusMode.MF,
            focusPlane = (_state.value.focusPlane + delta).coerceIn(0f, 1f),
        )
        withContext(Dispatchers.IO) { sendSonyControlDevice(CTRL_FOCUS_PULL, int16Bytes(clamped)) }
    }

    override suspend fun toggleMovieRec() {
        withContext(Dispatchers.IO) {
            if (connection == null) return@withContext
            val next = !_state.value.isRecording
            _state.value = _state.value.copy(
                recordingState = if (next) RecordingState.STARTING else RecordingState.STOPPING,
            )
            // Sony 0xD2C8 ist ein Taster: Drücken (2) -> kurz halten -> Loslassen (1)
            val pressed = sendSonyControlDevice(CTRL_MOVIE_REC, int16Bytes(2))
            delay(120L)
            sendSonyControlDevice(CTRL_MOVIE_REC, int16Bytes(1))
            if (pressed) {
                if (next) {
                    startRecTimer()
                    _state.value = _state.value.copy(
                        isRecording = true,
                        recordingState = RecordingState.RECORDING,
                        recSeconds = 0,
                    )
                } else {
                    recTimerJob?.cancel()
                    recTimerJob = null
                    _state.value = _state.value.copy(
                        isRecording = false,
                        recordingState = RecordingState.IDLE,
                        recSeconds = 0,
                    )
                }
                delay(220L)
                pollCameraPropertiesInternal()
            } else {
                _state.value = _state.value.copy(
                    recordingState = if (_state.value.isRecording) RecordingState.RECORDING else RecordingState.IDLE,
                )
            }
        }
    }

    override suspend fun actTakePicture() {
        withContext(Dispatchers.IO) {
            if (connection == null) return@withContext
            if (_state.value.shutterBusy) return@withContext
            _state.value = _state.value.copy(shutterBusy = true)
            try {
                // Saubere Sony USB-Auslösesequenz: Half-Press -> Full-Press -> Loslassen
                sendSonyControlDevice(CTRL_HALF_PRESS, int16Bytes(2))
                delay(110L)
                val ok = sendSonyControlDevice(CTRL_SHUTTER_CAPTURE, int16Bytes(2))
                delay(140L)
                sendSonyControlDevice(CTRL_SHUTTER_CAPTURE, int16Bytes(1))
                sendSonyControlDevice(CTRL_HALF_PRESS, int16Bytes(1))
                if (!ok) {
                    _captureEvents.tryEmit(CaptureEvent.CaptureError("USB-Auslöser von Kamera abgelehnt."))
                    return@withContext
                }
                // Kurz prüfen, ob ein Bild im Kamera-RAM (0xD215 -> 0xFFFFC001) bereitliegt
                delay(250L)
                pollCameraPropertiesInternal()
            } finally {
                _state.value = _state.value.copy(shutterBusy = false, halfPressActive = false)
            }
        }
    }
}
