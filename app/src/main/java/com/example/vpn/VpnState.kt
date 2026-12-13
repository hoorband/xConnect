// app/src/main/java/com/example/vpn/VpnState.kt
package com.example.vpn

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class TunnelStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

enum class LogLevel {
    INFO,
    SUCCESS,
    WARN,
    ERROR,
}

enum class PingStatus {
    IDLE,
    PINGING,
    SUCCESS,
    ERROR,
}

data class ConfigPingResult(
    val status: PingStatus,
    val latencyMs: Long? = null,
    val errorMessage: String? = null,
)

data class PingState(
    val status: PingStatus = PingStatus.IDLE,
    val target: String = "www.google.com",
    val latencyMs: Long? = null,
    val viaTunnel: Boolean = false,
    val testedConfigName: String? = null,
    val errorMessage: String? = null,
    val perConfigResults: Map<Long, ConfigPingResult> = emptyMap(),
)

data class LogEntry(
    val id: Long,
    val timestampMs: Long,
    val level: LogLevel,
    val message: String,
)

data class TunnelTelemetry(
    val status: TunnelStatus = TunnelStatus.DISCONNECTED,
    val activeConfigId: Long? = null,
    val activeConfigName: String? = null,
    val routeLabel: String? = null,
    val connectedSinceMs: Long? = null,
    val bytesIn: Long = 0L,
    val bytesOut: Long = 0L,
    val dnsQueriesCount: Long = 0L,
    val lastDnsHost: String? = null,
    val lastDnsLatencyMs: Long? = null,
    val errorMessage: String? = null,
)

object VpnStateHolder {
    private val _telemetry = MutableStateFlow(TunnelTelemetry())
    val telemetry: StateFlow<TunnelTelemetry> = _telemetry.asStateFlow()

    private val _pingState = MutableStateFlow(PingState())
    val pingState: StateFlow<PingState> = _pingState.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private val _exitEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitEvents: SharedFlow<Unit> = _exitEvents.asSharedFlow()

    @Volatile
    private var tunnelPingProbe: (() -> Long)? = null

    private val logIdCounter = AtomicLong(1L)

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }

    fun registerTunnelPingProbe(probe: (() -> Long)?) {
        tunnelPingProbe = probe
    }

    fun runTunnelPingProbe(): Long? = tunnelPingProbe?.invoke()

    fun notifyAppExit() {
        _exitEvents.tryEmit(Unit)
    }

    fun setPingRunning(viaTunnel: Boolean, configIds: List<Long> = emptyList()) {
        val pendingMap = configIds.associateWith { ConfigPingResult(status = PingStatus.PINGING) }
        _pingState.update { current ->
            PingState(
                status = PingStatus.PINGING,
                target = "www.google.com",
                latencyMs = null,
                viaTunnel = viaTunnel,
                testedConfigName = null,
                errorMessage = null,
                perConfigResults = if (pendingMap.isNotEmpty()) pendingMap else current.perConfigResults,
            )
        }
    }

    fun updateConfigPingResult(configId: Long, result: ConfigPingResult) {
        _pingState.update { current ->
            current.copy(
                perConfigResults = current.perConfigResults + (configId to result),
            )
        }
    }

    fun setPingSuccess(latencyMs: Long, viaTunnel: Boolean, configName: String? = null) {
        _pingState.update { current ->
            current.copy(
                status = PingStatus.SUCCESS,
                target = "www.google.com",
                latencyMs = latencyMs,
                viaTunnel = viaTunnel,
                testedConfigName = configName,
                errorMessage = null,
            )
        }
    }

    fun setPingError(message: String, viaTunnel: Boolean, configName: String? = null) {
        _pingState.update { current ->
            current.copy(
                status = PingStatus.ERROR,
                target = "www.google.com",
                latencyMs = null,
                viaTunnel = viaTunnel,
                testedConfigName = configName,
                errorMessage = message,
            )
        }
    }

    fun setConnecting(
        configId: Long,
        configName: String,
        routeLabel: String,
    ) {
        _telemetry.update {
            TunnelTelemetry(
                status = TunnelStatus.CONNECTING,
                activeConfigId = configId,
                activeConfigName = configName,
                routeLabel = routeLabel,
                connectedSinceMs = null,
                bytesIn = 0L,
                bytesOut = 0L,
                dnsQueriesCount = 0L,
                lastDnsHost = null,
                lastDnsLatencyMs = null,
                errorMessage = null,
            )
        }
    }

    fun setConnected() {
        _telemetry.update {
            it.copy(
                status = TunnelStatus.CONNECTED,
                connectedSinceMs = System.currentTimeMillis(),
                errorMessage = null,
            )
        }
    }

    fun setDisconnected() {
        _telemetry.value = TunnelTelemetry(status = TunnelStatus.DISCONNECTED)
    }

    fun setError(message: String) {
        _telemetry.update {
            it.copy(
                status = TunnelStatus.ERROR,
                connectedSinceMs = null,
                errorMessage = message,
            )
        }
    }

    fun addTrafficBytes(inDelta: Long, outDelta: Long) {
        if (inDelta == 0L && outDelta == 0L) return
        _telemetry.update {
            it.copy(
                bytesIn = it.bytesIn + inDelta,
                bytesOut = it.bytesOut + outDelta,
            )
        }
    }

    fun recordDnsQuery(host: String, latencyMs: Long) {
        _telemetry.update {
            it.copy(
                dnsQueriesCount = it.dnsQueriesCount + 1,
                lastDnsHost = host,
                lastDnsLatencyMs = latencyMs,
            )
        }
    }

    fun log(level: LogLevel, message: String) {
        val entry = LogEntry(
            id = logIdCounter.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            level = level,
            message = message,
        )
        _logs.update { current ->
            (current + entry).takeLast(150)
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
