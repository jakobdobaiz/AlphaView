package de.alphaview.monitor.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.alphaview.monitor.model.AlphaViewThemeMode
import de.alphaview.monitor.model.OverlaySettings
import de.alphaview.monitor.model.PeakingColor
import de.alphaview.monitor.model.PeakingSensitivity
import de.alphaview.monitor.model.PostviewTransferQuality
import de.alphaview.monitor.model.RailSide
import de.alphaview.monitor.model.ShootModeOverride
import de.alphaview.monitor.model.TransportMode
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.model.VideoProxyQuality
import de.alphaview.monitor.model.ZebraLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.alphaViewDataStore by preferencesDataStore(name = "alphaview_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val RAIL_SIDE = stringPreferencesKey("rail_side")
        val TRANSPORT_MODE = stringPreferencesKey("transport_mode")
        val SHOOT_MODE_OVERRIDE = stringPreferencesKey("shoot_mode_override")
        val CAMERA_DEVICE_NAME = stringPreferencesKey("camera_device_name")
        val WIFI_SSID = stringPreferencesKey("wifi_ssid")
        val WIFI_PASSWORD = stringPreferencesKey("wifi_password")
        val CAMERA_IP = stringPreferencesKey("camera_ip")
        val PEAKING_ENABLED = booleanPreferencesKey("peaking_enabled")
        val PEAKING_COLOR = stringPreferencesKey("peaking_color")
        val PEAKING_SENS = stringPreferencesKey("peaking_sens")
        val ZEBRA_ENABLED = booleanPreferencesKey("zebra_enabled")
        val ZEBRA_LEVEL = intPreferencesKey("zebra_level")
        val ZEBRA_SHADOWS = booleanPreferencesKey("zebra_shadows")
        val HISTOGRAM_ENABLED = booleanPreferencesKey("histogram_enabled")
        val MIRROR = booleanPreferencesKey("mirror")
        val LOUPE = booleanPreferencesKey("loupe")
        val LOUPE_ZOOM = floatPreferencesKey("loupe_zoom")
        val SHOW_AF_FRAMES = booleanPreferencesKey("show_af_frames")
        val RECORD_PROXY_VIDEO = booleanPreferencesKey("record_proxy_video")
        val VIDEO_PROXY_QUALITY = stringPreferencesKey("video_proxy_quality")
        val RELEASE_PRIORITY_FALLBACK = booleanPreferencesKey("release_priority_fallback")
        val POSTVIEW_QUALITY = stringPreferencesKey("postview_quality")
        val OV_REELS = booleanPreferencesKey("ov_reels")
        val OV_PHI = booleanPreferencesKey("ov_phi")
        val OV_SPIRAL = booleanPreferencesKey("ov_spiral")
        val OV_THIRDS = booleanPreferencesKey("ov_thirds")
        val OV_SAFE = booleanPreferencesKey("ov_safe")
        val OV_CINEMA = booleanPreferencesKey("ov_cinema")
        val OV_FLIP_H = booleanPreferencesKey("ov_flip_h")
        val OV_FLIP_V = booleanPreferencesKey("ov_flip_v")
        val OV_ROT = intPreferencesKey("ov_rot")
        val OV_OFF_X = floatPreferencesKey("ov_off_x")
        val OV_OFF_Y = floatPreferencesKey("ov_off_y")
    }

    private fun decodeSettings(p: androidx.datastore.preferences.core.Preferences): UserSettings =
        UserSettings(
            theme = p[Keys.THEME]?.let { runCatching { AlphaViewThemeMode.valueOf(it) }.getOrNull() }
                ?: AlphaViewThemeMode.PURE_WHITE,
            railSide = p[Keys.RAIL_SIDE]?.let { runCatching { RailSide.valueOf(it) }.getOrNull() }
                ?: RailSide.RIGHT,
            transportMode = p[Keys.TRANSPORT_MODE]?.let { runCatching { TransportMode.valueOf(it) }.getOrNull() }
                ?: TransportMode.AUTO,
            shootModeOverride = p[Keys.SHOOT_MODE_OVERRIDE]?.let { runCatching { ShootModeOverride.valueOf(it) }.getOrNull() }
                ?: ShootModeOverride.AUTO,
            cameraDeviceName = p[Keys.CAMERA_DEVICE_NAME] ?: "ILCE-6600",
            wifiSsid = p[Keys.WIFI_SSID]?.let { if (it == "DIRECT-3KE1:ILCE-6600") "DIRECT-kxE1:ILCE-6600" else it }
                ?: "DIRECT-kxE1:ILCE-6600",
            wifiPassword = p[Keys.WIFI_PASSWORD]?.let { if (it == "5nwSWMXQw") "wzJYgaYy" else it }
                ?: "wzJYgaYy",
            cameraIp = p[Keys.CAMERA_IP] ?: "192.168.122.1",
            peakingEnabled = p[Keys.PEAKING_ENABLED] ?: false,
            peakingColor = p[Keys.PEAKING_COLOR]?.let { runCatching { PeakingColor.valueOf(it) }.getOrNull() }
                ?: PeakingColor.RED,
            peakingSensitivity = p[Keys.PEAKING_SENS]?.let { runCatching { PeakingSensitivity.valueOf(it) }.getOrNull() }
                ?: PeakingSensitivity.MEDIUM,
            zebraEnabled = p[Keys.ZEBRA_ENABLED] ?: false,
            zebraLevel = ZebraLevel.entries.firstOrNull { it.percent == p[Keys.ZEBRA_LEVEL] }
                ?: ZebraLevel.Z90,
            zebraShadowsEnabled = p[Keys.ZEBRA_SHADOWS] ?: true,
            histogramEnabled = p[Keys.HISTOGRAM_ENABLED] ?: false,
            mirrorEnabled = p[Keys.MIRROR] ?: false,
            loupeEnabled = p[Keys.LOUPE] ?: false,
            loupeZoom = (p[Keys.LOUPE_ZOOM] ?: 2.0f).coerceIn(1.0f, 4.0f),
            showCameraFocusFrames = p[Keys.SHOW_AF_FRAMES] ?: true,
            recordProxyVideo = p[Keys.RECORD_PROXY_VIDEO] ?: true,
            videoProxyQuality = p[Keys.VIDEO_PROXY_QUALITY]?.let { runCatching { VideoProxyQuality.valueOf(it) }.getOrNull() }
                ?: VideoProxyQuality.FHD_1080P,
            releasePriorityFallback = p[Keys.RELEASE_PRIORITY_FALLBACK] ?: true,
            postviewQuality = p[Keys.POSTVIEW_QUALITY]?.let { runCatching { PostviewTransferQuality.valueOf(it) }.getOrNull() }
                ?: PostviewTransferQuality.FAST_2M,
            overlays = OverlaySettings(
                reels916 = p[Keys.OV_REELS] ?: false,
                goldenRatio = p[Keys.OV_PHI] ?: false,
                goldenSpiral = p[Keys.OV_SPIRAL] ?: false,
                ruleOfThirds = p[Keys.OV_THIRDS] ?: true,
                centerSafe90 = p[Keys.OV_SAFE] ?: false,
                cinema239 = p[Keys.OV_CINEMA] ?: false,
                flipH = p[Keys.OV_FLIP_H] ?: false,
                flipV = p[Keys.OV_FLIP_V] ?: false,
                rotationDeg = ((p[Keys.OV_ROT] ?: 0) % 360 + 360) % 360,
                offsetX = (p[Keys.OV_OFF_X] ?: 0f).coerceIn(-0.25f, 0.25f),
                offsetY = (p[Keys.OV_OFF_Y] ?: 0f).coerceIn(-0.25f, 0.25f),
            ),
        )

    val settingsFlow: Flow<UserSettings> = context.alphaViewDataStore.data.map(::decodeSettings)

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.alphaViewDataStore.edit { p ->
            val next = transform(decodeSettings(p))
            p[Keys.THEME] = next.theme.name
            p[Keys.RAIL_SIDE] = next.railSide.name
            p[Keys.TRANSPORT_MODE] = next.transportMode.name
            p[Keys.SHOOT_MODE_OVERRIDE] = next.shootModeOverride.name
            p[Keys.CAMERA_DEVICE_NAME] = next.cameraDeviceName
            p[Keys.WIFI_SSID] = next.wifiSsid
            p[Keys.WIFI_PASSWORD] = next.wifiPassword
            p[Keys.CAMERA_IP] = next.cameraIp
            p[Keys.PEAKING_ENABLED] = next.peakingEnabled
            p[Keys.PEAKING_COLOR] = next.peakingColor.name
            p[Keys.PEAKING_SENS] = next.peakingSensitivity.name
            p[Keys.ZEBRA_ENABLED] = next.zebraEnabled
            p[Keys.ZEBRA_LEVEL] = next.zebraLevel.percent
            p[Keys.ZEBRA_SHADOWS] = next.zebraShadowsEnabled
            p[Keys.HISTOGRAM_ENABLED] = next.histogramEnabled
            p[Keys.MIRROR] = next.mirrorEnabled
            p[Keys.LOUPE] = next.loupeEnabled
            p[Keys.LOUPE_ZOOM] = next.loupeZoom.coerceIn(1.0f, 4.0f)
            p[Keys.SHOW_AF_FRAMES] = next.showCameraFocusFrames
            p[Keys.RECORD_PROXY_VIDEO] = next.recordProxyVideo
            p[Keys.VIDEO_PROXY_QUALITY] = next.videoProxyQuality.name
            p[Keys.RELEASE_PRIORITY_FALLBACK] = next.releasePriorityFallback
            p[Keys.POSTVIEW_QUALITY] = next.postviewQuality.name
            p[Keys.OV_REELS] = next.overlays.reels916
            p[Keys.OV_PHI] = next.overlays.goldenRatio
            p[Keys.OV_SPIRAL] = next.overlays.goldenSpiral
            p[Keys.OV_THIRDS] = next.overlays.ruleOfThirds
            p[Keys.OV_SAFE] = next.overlays.centerSafe90
            p[Keys.OV_CINEMA] = next.overlays.cinema239
            p[Keys.OV_FLIP_H] = next.overlays.flipH
            p[Keys.OV_FLIP_V] = next.overlays.flipV
            p[Keys.OV_ROT] = ((next.overlays.rotationDeg % 360) + 360) % 360
            p[Keys.OV_OFF_X] = next.overlays.offsetX.coerceIn(-0.25f, 0.25f)
            p[Keys.OV_OFF_Y] = next.overlays.offsetY.coerceIn(-0.25f, 0.25f)
        }
    }
}
