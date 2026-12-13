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
import com.example.vpn.ConfigPingResult
import com.example.vpn.HopVpnService
import com.example.vpn.LogEntry
import com.example.vpn.LogLevel
import com.example.vpn.PingState
import com.example.vpn.PingStatus
import com.example.vpn.SshTunnelManager
import com.example.vpn.TunnelStatus
import com.example.vpn.TunnelTelemetry
import com.example.vpn.VpnStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetAddress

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
        val snapshot = uiState.value
        val telemetry = snapshot.telemetry
        if (telemetry.status == TunnelStatus.CONNECTED) {
            val activeId = telemetry.activeConfigId
            val activeName = telemetry.activeConfigName
            VpnStateHolder.setPingRunning(
                viaTunnel = true,
                configIds = if (activeId != null) listOf(activeId) else emptyList(),
            )
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        VpnStateHolder.runTunnelPingProbe()
                            ?: throw IllegalStateException("Active tunnel probe unavailable")
                    }
                }
                result.onSuccess { latencyMs ->
                    if (activeId != null) {
                        VpnStateHolder.updateConfigPingResult(
                            activeId,
                            ConfigPingResult(status = PingStatus.SUCCESS, latencyMs = latencyMs),
                        )
                    }
                    VpnStateHolder.setPingSuccess(
                        latencyMs = latencyMs,
                        viaTunnel = true,
                        configName = activeName,
                    )
                    VpnStateHolder.log(
                        LogLevel.INFO,
                        "Ping www.google.com (${activeName ?: "SSH tunnel"}): ${latencyMs} ms",
                    )
                }.onFailure { err ->
                    val msg = err.message ?: err.javaClass.simpleName
                    if (activeId != null) {
                        VpnStateHolder.updateConfigPingResult(
                            activeId,
                            ConfigPingResult(status = PingStatus.ERROR, errorMessage = msg),
                        )
                    }
                    VpnStateHolder.setPingError(
                        message = msg,
                        viaTunnel = true,
                        configName = activeName,
                    )
                    VpnStateHolder.log(LogLevel.WARN, "Ping www.google.com failed: $msg")
                }
            }
            return
        }

        val configs = snapshot.configs
        if (configs.isEmpty()) {
            VpnStateHolder.setPingError(
                message = NO_CONFIG_ERROR,
                viaTunnel = false,
            )
            return
        }

        VpnStateHolder.setPingRunning(
            viaTunnel = true,
            configIds = configs.map { it.id },
        )
        viewModelScope.launch {
            val semaphore = Semaphore(3)
            val outcomes = withContext(Dispatchers.IO) {
                configs.map { cfg ->
                    async {
                        semaphore.withPermit {
                            val probeResult = runCatching { measureConfigPingMs(cfg) }
                            probeResult.fold(
                                onSuccess = { ms ->
                                    VpnStateHolder.updateConfigPingResult(
                                        cfg.id,
                                        ConfigPingResult(status = PingStatus.SUCCESS, latencyMs = ms),
                                    )
                                    VpnStateHolder.log(
                                        LogLevel.INFO,
                                        "Ping www.google.com (${cfg.name}): ${ms} ms",
                                    )
                                    cfg to Result.success(ms)
                                },
                                onFailure = { err ->
                                    val msg = err.message ?: err.javaClass.simpleName
                                    VpnStateHolder.updateConfigPingResult(
                                        cfg.id,
                                        ConfigPingResult(status = PingStatus.ERROR, errorMessage = msg),
                                    )
                                    VpnStateHolder.log(
                                        LogLevel.WARN,
                                        "Ping www.google.com (${cfg.name}) failed: $msg",
                                    )
                                    cfg to Result.failure<Long>(err)
                                },
                            )
                        }
                    }
                }.awaitAll()
            }

            val selectedId = snapshot.activeConfig?.id
            val preferredSuccess = outcomes.firstOrNull { (cfg, res) ->
                cfg.id == selectedId && res.isSuccess
            }
            val fastestSuccess = outcomes
                .filter { it.second.isSuccess }
                .minByOrNull { it.second.getOrThrow() }

            val winner = preferredSuccess ?: fastestSuccess
            if (winner != null) {
                val (cfg, res) = winner
                VpnStateHolder.setPingSuccess(
                    latencyMs = res.getOrThrow(),
                    viaTunnel = true,
                    configName = cfg.name,
                )
            } else {
                val firstErr = outcomes.firstOrNull()?.second?.exceptionOrNull()?.message ?: "Unreachable"
                VpnStateHolder.setPingError(
                    message = firstErr,
                    viaTunnel = true,
                    configName = snapshot.activeConfig?.name,
                )
            }
        }
    }

    private fun measureConfigPingMs(config: SshConfigEntity): Long {
        val manager = SshTunnelManager(vpnService = null)
        try {
            val entryHost = if (config.useRelay && config.relayHost.isNotBlank()) {
                config.relayHost.trim()
            } else {
                config.finalHost.trim()
            }
            val resolvedEntryIp = InetAddress.getByName(entryHost).hostAddress ?: entryHost
            manager.connect(
                config = config,
                resolvedEntryHost = resolvedEntryIp,
                connectTimeoutMs = PING_SSH_TIMEOUT_MS,
                logEvents = false,
            )
            val startNs = System.nanoTime()
            val channel = manager.openDirectTcpChannel(
                destHost = "www.google.com",
                destPort = 443,
                timeoutMs = PING_CHANNEL_TIMEOUT_MS,
            )
            runCatching { channel.disconnect() }
            return ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        } finally {
            manager.disconnect()
        }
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
        private const val PING_SSH_TIMEOUT_MS = 8_000
        private const val PING_CHANNEL_TIMEOUT_MS = 6_000
        const val NO_CONFIG_ERROR = "NO_CONFIG"
    }
}
