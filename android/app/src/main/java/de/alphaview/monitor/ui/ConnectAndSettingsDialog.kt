package de.alphaview.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.model.AlphaViewThemeMode
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.DiagnosticLog
import de.alphaview.monitor.model.RailSide
import de.alphaview.monitor.model.TransportMode
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle

@Composable
fun ConnectAndSettingsDialog(
    cameraState: CameraState,
    settings: UserSettings,
    logs: List<DiagnosticLog>,
    onQuickConnectWifi: (ssid: String, password: String, ip: String) -> Unit,
    onSelectTransport: (TransportMode) -> Unit,
    onSelectTheme: (AlphaViewThemeMode) -> Unit,
    onSelectRailSide: (RailSide) -> Unit,
    onExportPdf: () -> Unit,
    onClearLogs: () -> Unit,
    onClose: () -> Unit,
) {
    var ssid by remember(settings.wifiSsid) { mutableStateOf(settings.wifiSsid) }
    var password by remember(settings.wifiPassword) { mutableStateOf(settings.wifiPassword) }
    var ip by remember(settings.cameraIp) { mutableStateOf(settings.cameraIp) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("AlphaView Nativ (APK) · ILCE-6600", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        text = "${cameraState.statusText} · ${cameraState.activeTransport.name}",
                        style = TelemetryTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Schließen")
                }
            }

            // 1-Tap Direktverbindung für DIRECT-3KE1:ILCE-6600
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1-Tap Direktverbindung (Sony WLAN)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = "An der ILCE-6600 „Smartphone-Steuerung“ öffnen. AlphaView bindet das WLAN automatisch per bindProcessToNetwork ohne Mobilfunk-Abbruch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Button(
                        onClick = { onQuickConnectWifi(ssid.trim(), password, ip.trim()) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(
                            text = "Jetzt mit ${ssid.ifBlank { "DIRECT-3KE1:ILCE-6600" }} verbinden",
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TransportMode.entries.forEach { mode ->
                            val active = settings.transportMode == mode
                            OutlinedButton(
                                onClick = { onSelectTransport(mode) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
                                    contentColor = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                ),
                                contentPadding = PaddingValues(4.dp),
                            ) {
                                Text(mode.label, fontSize = 12.sp)
                            }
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
            }

            // Material-3-Themes & Ergonomie
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Material-3-Design & Steuerung", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AlphaViewThemeMode.entries.take(2).forEach { theme ->
                            ThemeChoiceButton(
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
                            ThemeChoiceButton(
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
                        ThemeChoiceButton(
                            label = "Steuerleiste rechts",
                            selected = settings.railSide == RailSide.RIGHT,
                            onClick = { onSelectRailSide(RailSide.RIGHT) },
                            modifier = Modifier.weight(1f),
                        )
                        ThemeChoiceButton(
                            label = "Steuerleiste links",
                            selected = settings.railSide == RailSide.LEFT,
                            onClick = { onSelectRailSide(RailSide.LEFT) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Live Verbindungsprotokoll
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Verbindungsprotokoll (${logs.size})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        OutlinedButton(onClick = onClearLogs, modifier = Modifier.heightIn(min = 40.dp)) {
                            Text("Leeren", fontSize = 12.sp)
                        }
                    }
                    Button(
                        onClick = onExportPdf,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Protokoll als PDF speichern & teilen", fontWeight = FontWeight.SemiBold)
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
}

@Composable
private fun ThemeChoiceButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
            contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Text(label, fontSize = 12.sp, maxLines = 1)
    }
}
