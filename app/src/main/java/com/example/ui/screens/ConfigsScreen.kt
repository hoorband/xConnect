// app/src/main/java/com/example/ui/screens/ConfigsScreen.kt
package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SshConfigEntity
import com.example.ui.HopUiState
import com.example.ui.i18n.UiStrings
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun ConfigsScreen(
    uiState: HopUiState,
    strings: UiStrings,
    onSelectConfig: (Long) -> Unit,
    onSaveConfig: (
        existingId: Long,
        name: String,
        finalHost: String,
        username: String,
        password: String,
        useRelay: Boolean,
        relayHost: String,
    ) -> Unit,
    onDeleteConfig: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEditor by remember { mutableStateOf(false) }
    var editingConfig by remember { mutableStateOf<SshConfigEntity?>(null) }
    var pendingDeleteConfig by remember { mutableStateOf<SshConfigEntity?>(null) }

    val selectedId = uiState.activeConfig?.id

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
        ) {
            Column(
                modifier = Modifier.padding(top = 18.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = strings.configsTitle,
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = strings.configsSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (uiState.configs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 72.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            Text(
                                text = strings.emptyConfigsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = strings.emptyConfigsBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(uiState.configs, key = { it.id }) { config ->
                        SshConfigRow(
                            config = config,
                            selected = config.id == selectedId,
                            strings = strings,
                            onSelect = { onSelectConfig(config.id) },
                            onEdit = {
                                editingConfig = config
                                showEditor = true
                            },
                            onDelete = { pendingDeleteConfig = config },
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingConfig = null
                showEditor = true
            },
            shape = RoundedCornerShape(10.dp),
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
                focusedElevation = 0.dp,
                hoveredElevation = 0.dp,
            ),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .minimumInteractiveComponentSize()
                .testTag("add_config_fab"),
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = strings.addConfig,
            )
        }
    }

    if (showEditor) {
        ConfigEditorSheet(
            initialConfig = editingConfig,
            strings = strings,
            onDismiss = { showEditor = false },
            onSave = { id, name, finalHost, username, password, useRelay, relayHost ->
                onSaveConfig(id, name, finalHost, username, password, useRelay, relayHost)
                showEditor = false
            },
        )
    }

    pendingDeleteConfig?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteConfig = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(strings.deleteConfirmTitle) },
            text = { Text("${strings.deleteConfirmMessage}\n\n${target.name}") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteConfig(target.id)
                        pendingDeleteConfig = null
                    },
                    modifier = Modifier.testTag("confirm_delete_button"),
                ) {
                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteConfig = null }) {
                    Text(strings.cancel)
                }
            },
        )
    }
}

@Composable
private fun SshConfigRow(
    config: SshConfigEntity,
    selected: Boolean,
    strings: UiStrings,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("config_card_${config.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = config.name,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${config.username}@${config.finalHost}:22",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (config.useRelay && config.relayHost.isNotBlank()) {
                    Text(
                        text = "${strings.proxyJumpBadge}: ${config.relayHost}:22",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            IconButton(
                onClick = onEdit,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("edit_config_${config.id}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = strings.editConfig,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("delete_config_${config.id}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = strings.deleteConfig,
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
