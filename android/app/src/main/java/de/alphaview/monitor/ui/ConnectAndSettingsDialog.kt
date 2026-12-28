package de.alphaview.monitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.data.AppUpdateInfo
import de.alphaview.monitor.model.AlphaViewThemeMode
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.DiagnosticLog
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
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle

@Composable
fun ConnectAndSettingsDialog(
    cameraState: CameraState,
    settings: UserSettings,
    logs: List<DiagnosticLog>,
    exportingPdf: Boolean,
    detectedMediumSummary: String,
    usbDeviceDescription: String?,
    onQuickConnectUsb: () -> Unit,
    onQuickConnectWifi: (ssid: String, password: String, ip: String) -> Unit,
    onSelectTransport: (TransportMode) -> Unit,
    onSelectShootModeOverride: (ShootModeOverride) -> Unit,
    onSelectTheme: (AlphaViewThemeMode) -> Unit,
    onSelectRailSide: (RailSide) -> Unit,
    onSelectPeakingColor: (PeakingColor) -> Unit,
    onSelectPeakingSensitivity: (PeakingSensitivity) -> Unit,
    onSelectZebraLevel: (ZebraLevel) -> Unit,
    onToggleZebraShadows: (Boolean) -> Unit,
    onToggleHistogram: (Boolean) -> Unit,
    onToggleFocusFrames: (Boolean) -> Unit,
    onToggleProxyVideo: (Boolean) -> Unit,
    onSelectVideoProxyQuality: (VideoProxyQuality) -> Unit,
    onToggleReleasePriorityFallback: (Boolean) -> Unit,
    onUpdateOverlays: (OverlaySettings) -> Unit,
    onSelectPostviewQuality: (PostviewTransferQuality) -> Unit,
    currentAppVersion: String,
    updateChecking: Boolean,
    availableUpdate: AppUpdateInfo?,
    updateStatusText: String?,
    updateDownloadProgress: Int?,
    onCheckAppUpdate: () -> Unit,
    onInstallAppUpdate: (AppUpdateInfo) -> Unit,
    onExportPdf: () -> Unit,
    onClearLogs: () -> Unit,
    onClose: () -> Unit,
) {
    var ssid by remember(settings.wifiSsid) { mutableStateOf(settings.wifiSsid) }
    var password by remember(settings.wifiPassword) { mutableStateOf(settings.wifiPassword) }
    var ip by remember(settings.cameraIp) { mutableStateOf(settings.cameraIp) }

    BackHandler(enabled = true) { onClose() }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .displayCutoutPadding(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AlphaView · ${cameraState.modelName}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val latencyStr = cameraState.latencyMs?.let { " · ${it}ms" } ?: ""
                    Text(
                        text = "${cameraState.statusText} · ${cameraState.activeTransport.name}$latencyStr",
                        style = TelemetryTextStyle,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onClose,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Fertig", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            // 1-Tap Direktverbindung (USB-OTG & WLAN) + automatische Medium-Erkennung
            SettingsCard(title = "Verbindung & Medium-Erkennung") {
                Text(
                    text = "Erkanntes Medium: $detectedMediumSummary",
                    style = TelemetryTextStyle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Im Modus Auto bevorzugt AlphaView USB-OTG („PC-Fernbedienung“) und wechselt sonst automatisch auf Sony WLAN („Smartphone-Steuerung“).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (usbDeviceDescription != null) {
                    Button(
                        onClick = onQuickConnectUsb,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    ) {
                        Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Per USB-OTG verbinden ($usbDeviceDescription)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onQuickConnectUsb,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    ) {
                        Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "USB-OTG prüfen & Berechtigung anfordern",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Button(
                    onClick = { onQuickConnectWifi(ssid.trim(), password, ip.trim()) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Mit ${ssid.ifBlank { "Kamera-WLAN" }} verbinden",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TransportMode.entries.forEach { mode ->
                        ChoiceChipButton(
                            label = mode.label,
                            selected = settings.transportMode == mode,
                            onClick = { onSelectTransport(mode) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.size(2.dp))
                Text(
                    text = "Aufnahmemodus · Erkannt: ${cameraState.shootMode.label} (${cameraState.cameraModeLabel})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ShootModeOverride.entries.forEach { override ->
                        ChoiceChipButton(
                            label = override.label,
                            selected = settings.shootModeOverride == override,
                            onClick = { onSelectShootModeOverride(override) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.size(2.dp))
                Text(
                    text = "Foto-Vorschau nach Auslösen (Original liegt immer auf der SD-Karte):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PostviewTransferQuality.entries.forEach { quality ->
                        ChoiceChipButton(
                            label = quality.label,
                            selected = settings.postviewQuality == quality,
                            onClick = { onSelectPostviewQuality(quality) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.size(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sofort-Auslöser (AF-Sperre überbrücken)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Verhindert Foto-Hänger bei Sony Fokus-Priorität (AF-S/AF-C): löst bei Sperre kurz über MF aus und stellt AF sofort wieder her.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.releasePriorityFallback,
                        onCheckedChange = onToggleReleasePriorityFallback,
                    )
                }

                OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text("Kamera-WLAN (SSID)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("WLAN-Passwort") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("Kamera-IP (ScalarWebAPI)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Raster, Überlagerungen & Histogramm
            SettingsCard(title = "Raster, Überlagerungen & Histogramm") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Live-Histogramm & Belichtung", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Zeigt RGB-Verteilung sowie Über-/Unterbelichtung direkt aus dem Livebild.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.histogramEnabled,
                        onCheckedChange = onToggleHistogram,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Kamera-Fokusrahmen spiegeln", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Zeigt aktive AF-Felder und Gesichtserkennung der ILCE-6600 live im Bild.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.showCameraFocusFrames,
                        onCheckedChange = onToggleFocusFrames,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Galerie Video-Clips (${settings.videoProxyQuality.shortLabel} · ${settings.videoProxyQuality.fps} fps)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Live-Mitschnitt (${settings.videoProxyQuality.mbPerMinHint}). Für echte Sensor-60fps & 4K (2160p) direkt von der Kamera nutze Galerie → HQ-Transfer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.recordProxyVideo,
                        onCheckedChange = onToggleProxyVideo,
                    )
                }

                if (settings.recordProxyVideo) {
                    val qualityList = VideoProxyQuality.entries
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        qualityList.take(2).forEach { q ->
                            ChoiceChipButton(
                                label = q.label,
                                selected = settings.videoProxyQuality == q,
                                onClick = { onSelectVideoProxyQuality(q) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        qualityList.drop(2).forEach { q ->
                            ChoiceChipButton(
                                label = q.label,
                                selected = settings.videoProxyQuality == q,
                                onClick = { onSelectVideoProxyQuality(q) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Spacer(Modifier.size(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Kompositions-Überlagerungen", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (settings.overlays.anyEnabled()) {
                        OutlinedButton(
                            onClick = { onUpdateOverlays(settings.overlays.clearOverlays()) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 34.dp),
                        ) {
                            Text("Alle aus", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                Text(
                    text = "Tipp: Halte das Raster-Symbol im Monitor lange gedrückt für Schnellauswahl, Spiegeln, Drehen & direktes Verschieben im Bild.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val ov = settings.overlays
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChipButton("Drittel-Regel", ov.ruleOfThirds, { onUpdateOverlays(ov.copy(ruleOfThirds = !ov.ruleOfThirds)) }, Modifier.weight(1f))
                    ChoiceChipButton("Gold. Schnitt", ov.goldenRatio, { onUpdateOverlays(ov.copy(goldenRatio = !ov.goldenRatio)) }, Modifier.weight(1f))
                    ChoiceChipButton("Gold. Spirale", ov.goldenSpiral, { onUpdateOverlays(ov.copy(goldenSpiral = !ov.goldenSpiral)) }, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChipButton("9:16 Reels", ov.reels916, { onUpdateOverlays(ov.copy(reels916 = !ov.reels916)) }, Modifier.weight(1f))
                    ChoiceChipButton("90% Safe", ov.centerSafe90, { onUpdateOverlays(ov.copy(centerSafe90 = !ov.centerSafe90)) }, Modifier.weight(1f))
                    ChoiceChipButton("2.39:1", ov.cinema239, { onUpdateOverlays(ov.copy(cinema239 = !ov.cinema239)) }, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChipButton("Spiegeln H", ov.flipH, { onUpdateOverlays(ov.copy(flipH = !ov.flipH)) }, Modifier.weight(1f))
                    ChoiceChipButton("Spiegeln V", ov.flipV, { onUpdateOverlays(ov.copy(flipV = !ov.flipV)) }, Modifier.weight(1f))
                    ChoiceChipButton(
                        label = "Drehen ${ov.rotationDeg}°",
                        selected = ov.rotationDeg != 0,
                        onClick = { onUpdateOverlays(ov.copy(rotationDeg = (ov.rotationDeg + 90) % 360)) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (ov.hasTransform()) {
                    OutlinedButton(
                        onClick = { onUpdateOverlays(ov.resetTransform()) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                    ) {
                        Text("Raster-Ausrichtung zurücksetzen", fontSize = 12.sp)
                    }
                }
            }

            // Schärfe-Markierung (Peaking) & Dual-Zebra
            SettingsCard(title = "Schärfe-Peaking & Dual-Zebra") {
                Text(
                    text = "Schärfe-Peaking markiert exakt die scharf gestellten Kanten im Bild farbig (Standard: Rot).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PeakingColor.entries.forEach { color ->
                        ChoiceChipButton(
                            label = color.label,
                            selected = settings.peakingColor == color,
                            onClick = { onSelectPeakingColor(color) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PeakingSensitivity.entries.forEach { sens ->
                        ChoiceChipButton(
                            label = sens.label,
                            selected = settings.peakingSensitivity == sens,
                            onClick = { onSelectPeakingSensitivity(sens) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.size(4.dp))
                Text(
                    text = "Dual-Zebra: Weiß/Schwarz schraffiert = überbelichtet (zu hell). Blau schraffiert = abgesoffene Schatten (zu dunkel).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ZebraLevel.entries.forEach { level ->
                        ChoiceChipButton(
                            label = "${level.percent} %",
                            selected = settings.zebraLevel == level,
                            onClick = { onSelectZebraLevel(level) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Dunkle Stellen blau markieren (Schatten)", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.zebraShadowsEnabled,
                        onCheckedChange = onToggleZebraShadows,
                    )
                }
            }

            // Material-3-Themes & Ergonomie
            SettingsCard(title = "Design & Ergonomie") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AlphaViewThemeMode.entries.take(2).forEach { theme ->
                        ChoiceChipButton(
                            label = theme.label,
                            selected = settings.theme == theme,
                            onClick = { onSelectTheme(theme) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AlphaViewThemeMode.entries.drop(2).forEach { theme ->
                        ChoiceChipButton(
                            label = theme.label,
                            selected = settings.theme == theme,
                            onClick = { onSelectTheme(theme) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChoiceChipButton(
                        label = "Leiste rechts",
                        selected = settings.railSide == RailSide.RIGHT,
                        onClick = { onSelectRailSide(RailSide.RIGHT) },
                        modifier = Modifier.weight(1f),
                    )
                    ChoiceChipButton(
                        label = "Leiste links",
                        selected = settings.railSide == RailSide.LEFT,
                        onClick = { onSelectRailSide(RailSide.LEFT) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 1-Tap GitHub In-App-Updater
            SettingsCard(title = "App-Update (Direkt von GitHub)") {
                Text(
                    text = "Installierte Version: v$currentAppVersion",
                    style = TelemetryTextStyle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!updateStatusText.isNullOrBlank()) {
                    Text(
                        text = updateStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (availableUpdate != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (updateDownloadProgress != null) {
                    LinearProgressIndicator(
                        progress = { (updateDownloadProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Lade neue AlphaView-APK… $updateDownloadProgress %",
                        style = TelemetryTextStyle,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (availableUpdate != null && updateDownloadProgress == null) {
                    val mbHint = if (availableUpdate.sizeBytes > 0L) {
                        " · ${"%.1f".format(availableUpdate.sizeBytes / (1024f * 1024f))} MB"
                    } else {
                        ""
                    }
                    Button(
                        onClick = { onInstallAppUpdate(availableUpdate) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Update installieren (${availableUpdate.versionName}$mbHint)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onCheckAppUpdate,
                    enabled = !updateChecking && updateDownloadProgress == null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                ) {
                    if (updateChecking) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Suche nach neuer Version…", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Nach Update suchen", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                }
            }

            // Live Verbindungsprotokoll + Sofort-PDF-Download
            SettingsCard(title = "Verbindungsprotokoll (${logs.size})") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onExportPdf,
                        enabled = !exportingPdf,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        if (exportingPdf) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("PDF wird erstellt…", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        } else {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("PDF speichern & teilen", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }
                    OutlinedButton(
                        onClick = onClearLogs,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("Leeren", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }

                if (logs.isEmpty()) {
                    Text(
                        text = "Noch keine Protokolleinträge.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        logs.take(40).forEach { entry ->
                            Text(
                                text = "${entry.time} [${entry.tag.name}] ${entry.message}",
                                style = TelemetryTextStyle,
                                fontSize = 11.sp,
                                color = if (entry.isError) SignalRecRed else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            content()
        }
    }
}

@Composable
private fun ChoiceChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        modifier = modifier.heightIn(min = 44.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
            contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
