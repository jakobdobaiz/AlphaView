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
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import de.alphaview.monitor.model.AlphaViewThemeMode
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.DiagnosticLog
import de.alphaview.monitor.model.PeakingColor
import de.alphaview.monitor.model.PeakingSensitivity
import de.alphaview.monitor.model.RailSide
import de.alphaview.monitor.model.TransportMode
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.model.ZebraLevel
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle

@Composable
fun ConnectAndSettingsDialog(
    cameraState: CameraState,
    settings: UserSettings,
    logs: List<DiagnosticLog>,
    exportingPdf: Boolean,
    onQuickConnectWifi: (ssid: String, password: String, ip: String) -> Unit,
    onSelectTransport: (TransportMode) -> Unit,
    onSelectTheme: (AlphaViewThemeMode) -> Unit,
    onSelectRailSide: (RailSide) -> Unit,
    onSelectPeakingColor: (PeakingColor) -> Unit,
    onSelectPeakingSensitivity: (PeakingSensitivity) -> Unit,
    onSelectZebraLevel: (ZebraLevel) -> Unit,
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
            // Sauber ausgerichtete Kopfzeile (weight(1f) verhindert gequetschten Schließen-Button!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AlphaView Nativ · ILCE-6600",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${cameraState.statusText} · ${cameraState.activeTransport.name}",
                        style = TelemetryTextStyle,
                        fontSize = 12.sp,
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

            // 1-Tap Direktverbindung für DIRECT-3KE1:ILCE-6600
            SettingsCard(title = "1-Tap Direktverbindung (Sony WLAN)") {
                Text(
                    text = "An der ILCE-6600 „Smartphone-Steuerung“ öffnen. AlphaView hält die Verbindung auch bei kurzem Fensterwechsel stabil.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = { onQuickConnectWifi(ssid.trim(), password, ip.trim()) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Mit ${ssid.ifBlank { "DIRECT-3KE1:ILCE-6600" }} verbinden",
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

            // Schärfe-Markierung (Peaking) & Zebra-Erklärung
            SettingsCard(title = "Schärfe-Markierung (Peaking) & Zebra") {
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
                    text = "Was ist Zebra? Zebra schraffiert NUR überbelichtete (zu helle) Bildstellen ab dem gewählten Schwellwert – dunkle Stellen werden nicht markiert.",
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
            }

            // Material-3-Themes & Ergonomie
            SettingsCard(title = "Material-3-Design & Steuerung") {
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
