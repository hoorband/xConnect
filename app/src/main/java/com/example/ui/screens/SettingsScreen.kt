// app/src/main/java/com/example/ui/screens/SettingsScreen.kt
package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.AppAccent
import com.example.data.AppLanguage
import com.example.data.AppThemeMode
import com.example.ui.HopUiState
import com.example.ui.i18n.UiStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.accentSwatchColor
import com.example.vpn.LogLevel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: HopUiState,
    strings: UiStrings,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetAccent: (AppAccent) -> Unit = {},
    onSetLanguage: (AppLanguage) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = uiState.preferences
    val isDark = prefs.themeMode == AppThemeMode.DARK

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.titleLarge,
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings.themeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("theme_selector"),
                        ) {
                            SegmentedButton(
                                selected = prefs.themeMode == AppThemeMode.DARK,
                                onClick = { onSetThemeMode(AppThemeMode.DARK) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = 0,
                                    count = 2,
                                    baseShape = RoundedCornerShape(8.dp),
                                ),
                                border = SegmentedButtonDefaults.borderStroke(MaterialTheme.colorScheme.outline, 1.dp),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                    inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                icon = {},
                                modifier = Modifier.testTag("theme_dark_button"),
                            ) {
                                Text(strings.themeDark)
                            }
                            SegmentedButton(
                                selected = prefs.themeMode == AppThemeMode.LIGHT,
                                onClick = { onSetThemeMode(AppThemeMode.LIGHT) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = 1,
                                    count = 2,
                                    baseShape = RoundedCornerShape(8.dp),
                                ),
                                border = SegmentedButtonDefaults.borderStroke(MaterialTheme.colorScheme.outline, 1.dp),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                    inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                icon = {},
                                modifier = Modifier.testTag("theme_light_button"),
                            ) {
                                Text(strings.themeLight)
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings.accentLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            AppAccent.entries.forEach { accentOption ->
                                val selected = prefs.accent == accentOption
                                val swatchColor = accentSwatchColor(darkTheme = isDark, accent = accentOption)
                                val label = when (accentOption) {
                                    AppAccent.SAGE -> strings.accentSage
                                    AppAccent.NEUTRAL -> strings.accentNeutral
                                    AppAccent.SLATE -> strings.accentSlate
                                    AppAccent.AMBER -> strings.accentAmber
                                    AppAccent.CORAL -> strings.accentCoral
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (selected) swatchColor else MaterialTheme.colorScheme.outline,
                                    ),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onSetAccent(accentOption) }
                                        .testTag("accent_option_${accentOption.name.lowercase()}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor)
                                                .border(
                                                    width = 1.dp,
                                                    color = MaterialTheme.colorScheme.outline,
                                                    shape = CircleShape,
                                                ),
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings.languageLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("language_selector"),
                        ) {
                            SegmentedButton(
                                selected = prefs.language == AppLanguage.EN,
                                onClick = { onSetLanguage(AppLanguage.EN) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = 0,
                                    count = 2,
                                    baseShape = RoundedCornerShape(8.dp),
                                ),
                                border = SegmentedButtonDefaults.borderStroke(MaterialTheme.colorScheme.outline, 1.dp),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                    inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                icon = {},
                                modifier = Modifier.testTag("lang_en_button"),
                            ) {
                                Text(strings.languageEnglish)
                            }
                            SegmentedButton(
                                selected = prefs.language == AppLanguage.FA,
                                onClick = { onSetLanguage(AppLanguage.FA) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = 1,
                                    count = 2,
                                    baseShape = RoundedCornerShape(8.dp),
                                ),
                                border = SegmentedButtonDefaults.borderStroke(MaterialTheme.colorScheme.outline, 1.dp),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                    inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                icon = {},
                                modifier = Modifier.testTag("lang_fa_button"),
                            ) {
                                Text(strings.languagePersian)
                            }
                        }
                    }
                }
            }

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
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.logsSectionTitle,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (uiState.logs.isNotEmpty()) {
                            TextButton(
                                onClick = onClearLogs,
                                modifier = Modifier.testTag("clear_logs_button"),
                            ) {
                                Text(strings.clearLogs)
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)

                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (uiState.logs.isEmpty()) {
                            Text(
                                text = strings.noLogsYet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            uiState.logs.takeLast(25).reversed().forEach { log ->
                                val color = when (log.level) {
                                    LogLevel.SUCCESS -> MaterialTheme.colorScheme.primary
                                    LogLevel.WARN -> MaterialTheme.colorScheme.tertiary
                                    LogLevel.ERROR -> MaterialTheme.colorScheme.error
                                    LogLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Text(
                                    text = log.message,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                    ),
                                    color = color,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
