// app/src/main/java/com/example/ui/HopViewModel.kt
package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppAccent
import com.example.data.AppLanguage
import com.example.data.AppPreferences
import com.example.data.AppThemeMode
import com.example.data.ConfigRepository
import com.example.data.HopDatabase
import com.example.data.PreferencesRepository
import com.example.data.SshConfigEntity
import com.example.vpn.HopVpnService
import com.example.vpn.LogEntry
import com.example.vpn.LogLevel
import com.example.vpn.PingState
import com.example.vpn.TunnelStatus
import com.example.vpn.TunnelTelemetry
import com.example.vpn.VpnStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

data class HopUiState(
    val configs: List<SshConfigEntity> = emptyList(),
    val preferences: AppPreferences = AppPreferences(),
    val telemetry: TunnelTelemetry = TunnelTelemetry(),
    val pingState: PingState = PingState(),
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
        VpnStateHolder.pingState,
        VpnStateHolder.logs,
    ) { configs, prefs, telemetry, pingState, logs ->
        HopUiState(
            configs = configs,
            preferences = prefs,
            telemetry = telemetry,
            pingState = pingState,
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

    fun setAccent(accent: AppAccent) {
        viewModelScope.launch {
            preferencesRepository.setAccent(accent)
        }
    }

    fun prepareVpnIntent(): Intent? {
        return VpnService.prepare(getApplication())
    }

    fun ensureStandbyServiceRunning() {
        val app = getApplication<Application>()
        val intent = Intent(app, HopVpnService::class.java).apply {
            action = HopVpnService.ACTION_START_STANDBY
        }
        startForegroundCompat(app, intent)
    }

    fun startVpn(configId: Long) {
        val app = getApplication<Application>()
        val intent = Intent(app, HopVpnService::class.java).apply {
            action = HopVpnService.ACTION_CONNECT
            putExtra(HopVpnService.EXTRA_CONFIG_ID, configId)
        }
        startForegroundCompat(app, intent)
    }

    fun stopVpn() {
        val app = getApplication<Application>()
        val intent = Intent(app, HopVpnService::class.java).apply {
            action = HopVpnService.ACTION_STOP
        }
        startForegroundCompat(app, intent)
    }

    fun exitService() {
        val app = getApplication<Application>()
        val intent = Intent(app, HopVpnService::class.java).apply {
            action = HopVpnService.ACTION_EXIT
        }
        app.startService(intent)
    }

    fun pingGoogle() {
        val isTunnelConnected = VpnStateHolder.telemetry.value.status == TunnelStatus.CONNECTED
        VpnStateHolder.setPingRunning(viaTunnel = isTunnelConnected)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (isTunnelConnected) {
                        val probed = VpnStateHolder.runTunnelPingProbe()
                        if (probed != null) {
                            probed
                        } else {
                            measureDirectTcpPingMs("www.google.com", 443)
                        }
                    } else {
                        measureDirectTcpPingMs("www.google.com", 443)
                    }
                }
            }
            result.onSuccess { latencyMs ->
                VpnStateHolder.setPingSuccess(latencyMs = latencyMs, viaTunnel = isTunnelConnected)
                val mode = if (isTunnelConnected) "SSH tunnel" else "direct"
                VpnStateHolder.log(LogLevel.INFO, "Ping www.google.com ($mode): ${latencyMs} ms")
            }.onFailure { err ->
                val msg = err.message ?: err.javaClass.simpleName
                VpnStateHolder.setPingError(message = msg, viaTunnel = isTunnelConnected)
                VpnStateHolder.log(LogLevel.WARN, "Ping www.google.com failed: $msg")
            }
        }
    }

    private fun measureDirectTcpPingMs(host: String, port: Int): Long {
        val startNs = System.nanoTime()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), PING_TIMEOUT_MS)
        }
        return ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    }

    private fun startForegroundCompat(app: Application, intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(intent)
        } else {
            app.startService(intent)
        }
    }

    fun clearLogs() {
        VpnStateHolder.clearLogs()
    }

    companion object {
        private const val PING_TIMEOUT_MS = 5_000
    }
}
