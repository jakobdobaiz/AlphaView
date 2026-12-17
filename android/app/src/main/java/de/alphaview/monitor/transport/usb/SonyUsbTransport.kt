package de.alphaview.monitor.transport.usb

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.TouchAfPoint
import de.alphaview.monitor.transport.CameraTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Natives Android USB-OTG Sony PTP Engine für ILCE-6600 (Vendor ID 0x054C, Modus „PC-Fernbedienung“):
 * - OpenSession (0x1002)
 * - SDIO_CONNECT (0x9201) & SDIO_GET_EXT_DEVICE_INFO (0x9202)
 * - LiveView-Objekt-Abruf (Handle 0xFFFFC002 via GetObject 0x1009)
 * - Property-Polling (0x9209) & Property-Setzen (0x9205: Blende 0x5007, Zeit 0xD20D, ISO 0xD21E, EV 0x5010)
 * - Stufenweiser manueller Focus Pull (0xD2D1 mit -7, -3, -1, +1, +3, +7 Steps)
 */
class SonyUsbTransport(context: Context) : CameraTransport {

    companion object {
        const val SONY_VENDOR_ID = 0x054C
        private const val OP_OPEN_SESSION = 0x1002
        private const val OP_GET_OBJECT = 0x1009
        private const val OP_SDIO_CONNECT = 0x9201
        private const val OP_SDIO_GET_EXT_DEVICE_INFO = 0x9202
        private const val OP_SET_CONTROL_PROP = 0x9205
        private const val OP_GET_ALL_PROPS = 0x9209

        private const val PROP_F_NUMBER = 0x5007
        private const val PROP_EV_COMP = 0x5010
        private const val PROP_SHUTTER_SPEED = 0xD20D
        private const val PROP_ISO = 0xD21E
        private const val PROP_HALF_PRESS = 0xD2C1
        private const val PROP_CAPTURE = 0xD2C2
        private const val PROP_MOVIE_REC = 0xD2C8
        private const val PROP_FOCUS_PULL = 0xD2D1
        private const val LIVEVIEW_OBJECT_HANDLE = 0xFFFFC002.toInt()
    }

    override val kind = ActiveTransportKind.USB
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val txId = AtomicInteger(1)

    private val _state = MutableStateFlow(CameraState(activeTransport = ActiveTransportKind.USB))
    override val state: StateFlow<CameraState> = _state.asStateFlow()

    private val _frames = MutableSharedFlow<LiveViewFrame>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val liveViewFrames: Flow<LiveViewFrame> = _frames.asSharedFlow()

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var bulkIn: UsbEndpoint? = null
    private var bulkOut: UsbEndpoint? = null
    private var pollJob: Job? = null

    override suspend fun connect(
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val device: UsbDevice = usbManager.deviceList.values
            .firstOrNull { it.vendorId == SONY_VENDOR_ID }
            ?: run {
                onLog(LogTag.USB, "Keine Sony-Kamera (0x054C) per USB-OTG angeschlossen.", true)
                return@withContext false
            }

        if (!usbManager.hasPermission(device)) {
            onLog(LogTag.USB, "USB-Berechtigung für ${device.productName ?: "ILCE-6600"} ausstehend.", true)
            return@withContext false
        }

        val intf = device.getInterface(0)
        var epIn: UsbEndpoint? = null
        var epOut: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep else epOut = ep
            }
        }
        val conn = usbManager.openDevice(device)
        if (conn == null || epIn == null || epOut == null || !conn.claimInterface(intf, true)) {
            onLog(LogTag.USB, "USB Bulk-IN/OUT Endpoints konnten nicht beansprucht werden.", true)
            return@withContext false
        }

        connection = conn
        usbInterface = intf
        bulkIn = epIn
        bulkOut = epOut

        // Sony PTP Remote Handshake
        sendPtpCommand(OP_OPEN_SESSION, intArrayOf(1))
        sendPtpCommand(OP_SDIO_CONNECT, intArrayOf(1, 0, 0))
        sendPtpCommand(OP_SDIO_CONNECT, intArrayOf(2, 0, 0))
        sendPtpCommand(OP_SDIO_GET_EXT_DEVICE_INFO, intArrayOf(0x00C8))
        sendPtpCommand(OP_SDIO_CONNECT, intArrayOf(3, 0, 0))

        onLog(LogTag.USB, "Sony PTP-Sitzung aktiv (PC-Fernbedienung + Focus Pull 0xD2D1).", false)
        _state.value = _state.value.copy(
            connected = true,
            statusText = "USB-OTG (PTP) aktiv",
            supportsFocusPull = true,
        )
        startLiveViewAndPolling()
        true
    }

    override suspend fun disconnect() {
        pollJob?.cancel()
        usbInterface?.let { connection?.releaseInterface(it) }
        connection?.close()
        connection = null
        _state.value = _state.value.copy(connected = false, fps = 0)
    }

    private fun startLiveViewAndPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var seq = 0
            while (isActive) {
                val jpeg = fetchLiveViewObject()
                if (jpeg != null && jpeg.size > 128) {
                    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let { bmp ->
                        _frames.tryEmit(LiveViewFrame(bmp, seq++, System.currentTimeMillis()))
                    }
                }
                if (seq % 10 == 0) {
                    sendPtpCommand(OP_GET_ALL_PROPS, intArrayOf(0))
                }
                delay(32L)
            }
        }
    }

    private fun fetchLiveViewObject(): ByteArray? {
        sendPtpCommand(OP_GET_OBJECT, intArrayOf(LIVEVIEW_OBJECT_HANDLE))
        val data = readPtpDataBlock() ?: return null
        // Strip Sony 8-byte LiveView header before JPEG SOI (0xFF 0xD8)
        val soi = (0 until (data.size - 1).coerceAtMost(64))
            .firstOrNull { data[it] == 0xFF.toByte() && data[it + 1] == 0xD8.toByte() }
            ?: return null
        return data.copyOfRange(soi, data.size)
    }

    private fun sendPtpCommand(opCode: Int, params: IntArray) {
        val out = bulkOut ?: return
        val conn = connection ?: return
        val length = 12 + params.size * 4
        val buf = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(length)
        buf.putShort(0x0001) // PTP Command Container
        buf.putShort(opCode.toShort())
        buf.putInt(txId.getAndIncrement())
        params.forEach { buf.putInt(it) }
        conn.bulkTransfer(out, buf.array(), length, 1500)
    }

    private fun sendPtpDataSetProperty(propCode: Int, valueBytes: ByteArray) {
        val out = bulkOut ?: return
        val conn = connection ?: return
        val currentTx = txId.getAndIncrement()
        val cmdBuf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(16); putShort(0x0001); putShort(OP_SET_CONTROL_PROP.toShort())
            putInt(currentTx); putInt(propCode)
        }
        conn.bulkTransfer(out, cmdBuf.array(), 16, 1500)

        val dataLen = 12 + valueBytes.size
        val dataBuf = ByteBuffer.allocate(dataLen).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(dataLen); putShort(0x0002); putShort(OP_SET_CONTROL_PROP.toShort())
            putInt(currentTx); put(valueBytes)
        }
        conn.bulkTransfer(out, dataBuf.array(), dataLen, 1500)
        readPtpDataBlock()
    }

    private fun readPtpDataBlock(): ByteArray? {
        val inp = bulkIn ?: return null
        val conn = connection ?: return null
        val chunk = ByteArray(16384)
        val read = conn.bulkTransfer(inp, chunk, chunk.size, 1500)
        if (read <= 12) return null
        return chunk.copyOfRange(12, read)
    }

    private fun int16Bytes(v: Int): ByteArray =
        ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()

    private fun int32Bytes(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    override suspend fun setExposureMode(mode: ExposureMode) {
        _state.value = _state.value.copy(exposureMode = mode)
    }

    override suspend fun setShutterSpeed(value: String) {
        _state.value = _state.value.copy(shutterSpeed = value)
        withContext(Dispatchers.IO) { sendPtpDataSetProperty(PROP_SHUTTER_SPEED, int32Bytes(0x0001007D)) }
    }

    override suspend fun setFNumber(value: String) {
        _state.value = _state.value.copy(fNumber = value)
        val encoded = ((value.toFloatOrNull() ?: 2.8f) * 100).toInt()
        withContext(Dispatchers.IO) { sendPtpDataSetProperty(PROP_F_NUMBER, int16Bytes(encoded)) }
    }

    override suspend fun setIso(value: String) {
        _state.value = _state.value.copy(iso = value)
        val encoded = if (value == "AUTO") 0xFFFFFF else value.toIntOrNull() ?: 400
        withContext(Dispatchers.IO) { sendPtpDataSetProperty(PROP_ISO, int32Bytes(encoded)) }
    }

    override suspend fun setEv(value: String) {
        _state.value = _state.value.copy(ev = value)
        val encoded = ((value.replace("+", "").toFloatOrNull() ?: 0f) * 1000).toInt()
        withContext(Dispatchers.IO) { sendPtpDataSetProperty(PROP_EV_COMP, int16Bytes(encoded)) }
    }

    override suspend fun setFocusMode(mode: FocusMode) {
        _state.value = _state.value.copy(focusMode = mode)
    }

    override suspend fun setTouchAf(normX: Float, normY: Float) {
        _state.value = _state.value.copy(touchAf = TouchAfPoint(normX, normY))
    }

    override suspend fun setHalfPress(active: Boolean) {
        _state.value = _state.value.copy(halfPressActive = active)
        withContext(Dispatchers.IO) {
            sendPtpDataSetProperty(PROP_HALF_PRESS, int16Bytes(if (active) 2 else 1))
        }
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
        withContext(Dispatchers.IO) { sendPtpDataSetProperty(PROP_FOCUS_PULL, int16Bytes(clamped)) }
    }

    override suspend fun toggleMovieRec() {
        val next = !_state.value.isRecording
        _state.value = _state.value.copy(isRecording = next, recSeconds = 0)
        withContext(Dispatchers.IO) {
            sendPtpDataSetProperty(PROP_MOVIE_REC, int16Bytes(if (next) 2 else 1))
        }
    }

    override suspend fun actTakePicture() {
        withContext(Dispatchers.IO) {
            sendPtpDataSetProperty(PROP_CAPTURE, int16Bytes(2))
            delay(80L)
            sendPtpDataSetProperty(PROP_CAPTURE, int16Bytes(1))
        }
    }
}
