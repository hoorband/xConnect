// app/src/main/java/com/example/ui/HopViewModel.kt
package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppLanguage
import com.example.data.AppPreferences
import com.example.data.AppThemeMode
import com.example.data.ConfigRepository
import com.example.data.HopDatabase
import com.example.data.PreferencesRepository
import com.example.data.SshConfigEntity
import com.example.vpn.HopVpnService
import com.example.vpn.LogEntry
import com.example.vpn.TunnelTelemetry
import com.example.vpn.VpnStateHolder
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HopUiState(
    val configs: List<SshConfigEntity> = emptyList(),
    val preferences: AppPreferences = AppPreferences(),
    val telemetry: TunnelTelemetry = TunnelTelemetry(),
    val logs: List<LogEntry> = emptyList(),
) {
    val activeConfig: SshConfigEntity?
        get() = configs.firstOrNull { it.id == preferences.selectedConfigId } ?: configs.firstOrNull()
}

class HopViewModel(application: Application) : AndroidViewModel(application) {
    private val db = HopDatabase.getInstance(application)
    private val configRepository = ConfigRepository(db.sshConfigDao())
    private val preferencesRepository = PreferencesRepository(application)

    val uiState: StateFlow<HopUiState> = combine(
        configRepository.configs,
        preferencesRepository.preferences,
        VpnStateHolder.telemetry,
        VpnStateHolder.logs,
    ) { configs, prefs, telemetry, logs ->
        HopUiState(
            configs = configs,
            preferences = prefs,
            telemetry = telemetry,
            logs = logs,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HopUiState(),
    )

    fun selectConfig(configId: Long) {
        viewModelScope.launch {
            preferencesRepository.setSelectedConfigId(configId)
        }
    }

    fun saveConfig(
        existingId: Long,
        name: String,
        finalHost: String,
        username: String,
        password: String,
        useRelay: Boolean,
        relayHost: String,
    ) {
        viewModelScope.launch {
            val savedId = configRepository.saveConfig(
                SshConfigEntity(
                    id = existingId,
                    name = name,
                    finalHost = finalHost,
                    username = username,
                    password = password,
                    useRelay = useRelay,
                    relayHost = relayHost,
                ),
            )
            preferencesRepository.setSelectedConfigId(savedId)
        }
    }

    fun deleteConfig(configId: Long) {
        viewModelScope.launch {
            configRepository.deleteById(configId)
            if (uiState.value.preferences.selectedConfigId == configId) {
                val fallback = uiState.value.configs.firstOrNull { it.id != configId }?.id
                preferencesRepository.setSelectedConfigId(fallback)
            }
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(language)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun prepareVpnIntent(): Intent? {
        return VpnService.prepare(getApplication())
    }

    fun startVpn(configId: Long) {
        val app = getApplication<Application>()
        val intent = Intent(app, HopVpnService::class.java).apply {
            action = HopVpnService.ACTION_CONNECT
            putExtra(HopVpnService.EXTRA_CONFIG_ID, configId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(intent)
        } else {
            app.startService(intent)
        }
    }

    fun stopVpn() {
        val app = getApplication<Application>()
        val intent = Intent(app, HopVpnService::class.java).apply {
            action = HopVpnService.ACTION_DISCONNECT
        }
        app.startService(intent)
    }

    fun clearLogs() {
        VpnStateHolder.clearLogs()
    }
}
