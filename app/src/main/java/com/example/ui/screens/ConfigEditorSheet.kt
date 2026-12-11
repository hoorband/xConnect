// app/src/main/java/com/example/ui/screens/ConfigEditorSheet.kt
package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.SshConfigEntity
import com.example.ui.i18n.UiStrings
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigEditorSheet(
    initialConfig: SshConfigEntity?,
    strings: UiStrings,
    onDismiss: () -> Unit,
    onSave: (
        existingId: Long,
        name: String,
        finalHost: String,
        username: String,
        password: String,
        useRelay: Boolean,
        relayHost: String,
    ) -> Unit,
) {
    BackHandler(onBack = onDismiss)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember(initialConfig) { mutableStateOf(initialConfig?.name.orEmpty()) }
    var finalHost by remember(initialConfig) { mutableStateOf(initialConfig?.finalHost.orEmpty()) }
    var username by remember(initialConfig) { mutableStateOf(initialConfig?.username.orEmpty()) }
    var password by remember(initialConfig) { mutableStateOf(initialConfig?.password.orEmpty()) }
    var useRelay by remember(initialConfig) { mutableStateOf(initialConfig?.useRelay ?: false) }
    var relayHost by remember(initialConfig) { mutableStateOf(initialConfig?.relayHost.orEmpty()) }
    var showPassword by remember { mutableStateOf(false) }

    var finalHostError by remember { mutableStateOf<String?>(null) }
    var usernameError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var relayHostError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (initialConfig == null) strings.addConfig else strings.editConfig,
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = strings.port22Fixed,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 1. Connection Name
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(strings.fieldConfigName) },
                placeholder = { Text(strings.fieldConfigNameHint) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("config_name_input"),
            )

            Spacer(modifier = Modifier.height(6.dp))

            // 2. Account Section (Username & Password)
            ConfigSectionHeader(title = strings.sectionAccount)

            OutlinedTextField(
                value = username,
                onValueChange = {
                    username = it
                    usernameError = null
                },
                label = { Text(strings.fieldUsername) },
                isError = usernameError != null,
                supportingText = usernameError?.let { err -> { Text(err) } },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("username_input"),
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    passwordError = null
                },
                label = { Text(strings.fieldPassword) },
                trailingIcon = {
                    IconButton(
                        onClick = { showPassword = !showPassword },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = null,
                        )
                    }
                },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                isError = passwordError != null,
                supportingText = passwordError?.let { err -> { Text(err) } },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("password_input"),
            )

            Spacer(modifier = Modifier.height(6.dp))

            // 3. Servers Section (Final Server + ProxyJump Relay)
            ConfigSectionHeader(title = strings.sectionServers)

            OutlinedTextField(
                value = finalHost,
                onValueChange = {
                    finalHost = it
                    finalHostError = null
                },
                label = { Text(strings.fieldFinalHost) },
                placeholder = { Text(strings.fieldFinalHostHint) },
                trailingIcon = {
                    Text(
                        text = ":22",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
                isError = finalHostError != null,
                supportingText = finalHostError?.let { err -> { Text(err) } },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = if (useRelay) ImeAction.Next else ImeAction.Done,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("final_host_input"),
            )

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (useRelay) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                ),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = strings.fieldUseRelay,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = strings.fieldUseRelayHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = useRelay,
                            onCheckedChange = {
                                useRelay = it
                                if (!it) relayHostError = null
                            },
                            modifier = Modifier.testTag("relay_switch"),
                        )
                    }

                    AnimatedVisibility(visible = useRelay) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = relayHost,
                                onValueChange = {
                                    relayHost = it
                                    relayHostError = null
                                },
                                label = { Text(strings.fieldRelayHost) },
                                placeholder = { Text(strings.fieldRelayHostHint) },
                                trailingIcon = {
                                    Text(
                                        text = ":22",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFamily,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 12.dp),
                                    )
                                },
                                isError = relayHostError != null,
                                supportingText = relayHostError?.let { err -> { Text(err) } },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Done,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("relay_host_input"),
                            )
                            Text(
                                text = strings.sharedCredentialsNote,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("cancel_config_button"),
                ) {
                    Text(strings.cancel)
                }
                Button(
                    onClick = {
                        var valid = true
                        if (finalHost.isBlank()) {
                            finalHostError = strings.validationFinalHostRequired
                            valid = false
                        }
                        if (username.isBlank()) {
                            usernameError = strings.validationUsernameRequired
                            valid = false
                        }
                        if (password.isBlank()) {
                            passwordError = strings.validationPasswordRequired
                            valid = false
                        }
                        if (useRelay && relayHost.isBlank()) {
                            relayHostError = strings.validationRelayHostRequired
                            valid = false
                        }
                        if (valid) {
                            onSave(
                                initialConfig?.id ?: 0L,
                                name,
                                finalHost,
                                username,
                                password,
                                useRelay,
                                relayHost,
                            )
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("save_config_button"),
                ) {
                    Text(strings.save)
                }
            }
        }
    }
}

@Composable
private fun ConfigSectionHeader(title: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.weight(1f),
        )
    }
}
