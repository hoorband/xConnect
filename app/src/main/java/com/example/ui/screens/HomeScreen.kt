// app/src/main/java/com/example/ui/screens/HomeScreen.kt
package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SshConfigEntity
import com.example.ui.HopUiState
import com.example.ui.HopViewModel
import com.example.ui.i18n.UiStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.vpn.PingStatus
import com.example.vpn.TunnelStatus
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeScreen(
    uiState: HopUiState,
    strings: UiStrings,
    onToggleConnection: (SshConfigEntity) -> Unit,
    onSelectConfig: (Long) -> Unit,
    onNavigateToConfigs: () -> Unit,
    onPingGoogle: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val telemetry = uiState.telemetry
    val pingState = uiState.pingState
    val activeConfig = uiState.activeConfig
    val isBusy = telemetry.status == TunnelStatus.CONNECTED || telemetry.status == TunnelStatus.CONNECTING

    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(telemetry.status, telemetry.connectedSinceMs) {
        if (telemetry.status == TunnelStatus.CONNECTED && telemetry.connectedSinceMs != null) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - telemetry.connectedSinceMs) / 1000L)
                    .coerceAtLeast(0L)
                delay(1_000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val statusColor = when (telemetry.status) {
        TunnelStatus.CONNECTED -> MaterialTheme.colorScheme.primary
        TunnelStatus.CONNECTING -> MaterialTheme.colorScheme.tertiary
        TunnelStatus.ERROR -> MaterialTheme.colorScheme.error
        TunnelStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusText = when (telemetry.status) {
        TunnelStatus.CONNECTED -> strings.statusConnected
        TunnelStatus.CONNECTING -> strings.statusConnecting
        TunnelStatus.ERROR -> strings.statusError
        TunnelStatus.DISCONNECTED -> strings.statusDisconnected
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Minimal Status & Primary Connect Container
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (telemetry.status == TunnelStatus.CONNECTED) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusColor),
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.titleMedium,
                                color = statusColor,
                            )
                        }

                        if (telemetry.status == TunnelStatus.CONNECTED) {
                            Text(
                                text = formatDuration(elapsedSeconds),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (activeConfig != null) {
                                onToggleConnection(activeConfig)
                            } else {
                                onNavigateToConfigs()
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                            focusedElevation = 0.dp,
                            hoveredElevation = 0.dp,
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when (telemetry.status) {
                                TunnelStatus.CONNECTED, TunnelStatus.CONNECTING -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            },
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("connect_toggle_button"),
                    ) {
                        Icon(
                            imageVector = if (activeConfig == null) Icons.Filled.Add else Icons.Filled.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                activeConfig == null -> strings.goToConfigs
                                telemetry.status == TunnelStatus.CONNECTED -> strings.actionDisconnect
                                telemetry.status == TunnelStatus.CONNECTING -> strings.actionConnecting
                                else -> strings.actionConnect
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    if (telemetry.status == TunnelStatus.ERROR && !telemetry.errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = telemetry.errorMessage,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }

            // Minimal Traffic & DNS Strip
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactStatCell(
                        label = strings.telemetryDownload,
                        value = formatBytes(telemetry.bytesIn),
                        modifier = Modifier.weight(1f),
                    )
                    VerticalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxHeight(),
                    )
                    CompactStatCell(
                        label = strings.telemetryUpload,
                        value = formatBytes(telemetry.bytesOut),
                        modifier = Modifier.weight(1f),
                    )
                    VerticalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxHeight(),
                    )
                    CompactStatCell(
                        label = strings.telemetryDnsQueries,
                        value = telemetry.dnsQueriesCount.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Minimal Latency / Ping Row (google.com)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = strings.pingLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val resultText = when (pingState.status) {
                            PingStatus.IDLE -> "--"
                            PingStatus.PINGING -> strings.pingTesting
                            PingStatus.SUCCESS -> {
                                val sourceLabel = pingState.testedConfigName?.takeIf { it.isNotBlank() }
                                    ?: if (pingState.viaTunnel) strings.pingViaTunnel else strings.pingDirect
                                "${pingState.latencyMs ?: 0} ${strings.pingMsUnit} · $sourceLabel"
                            }
                            PingStatus.ERROR -> {
                                if (pingState.errorMessage == HopViewModel.NO_CONFIG_ERROR) {
                                    strings.pingNoConfig
                                } else {
                                    val cfgName = pingState.testedConfigName?.takeIf { it.isNotBlank() }
                                    if (cfgName != null) "${strings.pingFailed} · $cfgName" else strings.pingFailed
                                }
                            }
                        }
                        val resultColor = when (pingState.status) {
                            PingStatus.SUCCESS -> MaterialTheme.colorScheme.primary
                            PingStatus.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text(
                            text = resultText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = if (pingState.status == PingStatus.SUCCESS) {
                                    JetBrainsMonoFamily
                                } else {
                                    MaterialTheme.typography.bodyMedium.fontFamily
                                },
                                fontWeight = FontWeight.Medium,
                            ),
                            color = resultColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("ping_result_text"),
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    OutlinedButton(
                        onClick = onPingGoogle,
                        enabled = pingState.status != PingStatus.PINGING,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ping_button"),
                    ) {
                        Text(
                            text = if (pingState.status == PingStatus.PINGING) {
                                strings.pingTesting
                            } else {
                                strings.pingButton
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            // Minimal Server Selector List
            if (uiState.configs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = strings.noConfigSelectedTitle,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = strings.noConfigSelectedBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onNavigateToConfigs,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("empty_go_to_configs_button"),
                        ) {
                            Text(strings.goToConfigs)
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings.selectServerPrompt,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = strings.port22Fixed,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        uiState.configs.forEachIndexed { index, cfg ->
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                            val selected = cfg.id == activeConfig?.id
                            val routeSummary = if (cfg.useRelay && cfg.relayHost.isNotBlank()) {
                                "${cfg.relayHost} → ${cfg.finalHost}"
                            } else {
                                cfg.finalHost
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isBusy) { onSelectConfig(cfg.id) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                                    .minimumInteractiveComponentSize()
                                    .testTag("quick_config_chip_${cfg.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = cfg.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = routeSummary,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val cfgPing = pingState.perConfigResults[cfg.id]
                                    if (cfgPing != null) {
                                        val badgeText = when (cfgPing.status) {
                                            PingStatus.PINGING -> "..."
                                            PingStatus.SUCCESS -> "${cfgPing.latencyMs ?: 0} ms"
                                            PingStatus.ERROR -> strings.pingUnavailable
                                            PingStatus.IDLE -> null
                                        }
                                        val badgeColor = when (cfgPing.status) {
                                            PingStatus.SUCCESS -> MaterialTheme.colorScheme.primary
                                            PingStatus.ERROR -> MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        if (badgeText != null) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = JetBrainsMonoFamily,
                                                        fontWeight = FontWeight.Medium,
                                                    ),
                                                    color = badgeColor,
                                                    modifier = Modifier
                                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                                        .testTag("config_ping_badge_${cfg.id}"),
                                                )
                                            }
                                        }
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}
