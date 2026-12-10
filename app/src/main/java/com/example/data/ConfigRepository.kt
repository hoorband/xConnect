// app/src/main/java/com/example/data/ConfigRepository.kt
package com.example.data

import kotlinx.coroutines.flow.Flow

class ConfigRepository(private val dao: SshConfigDao) {
    val configs: Flow<List<SshConfigEntity>> = dao.observeAllConfigs()

    suspend fun getById(id: Long): SshConfigEntity? = dao.getConfigById(id)

    suspend fun saveConfig(config: SshConfigEntity): Long {
        val now = System.currentTimeMillis()
        val normalizedName = config.name.trim().ifEmpty { config.finalHost.trim() }
        val sanitized = config.copy(
            name = normalizedName,
            finalHost = config.finalHost.trim(),
            username = config.username.trim(),
            relayHost = if (config.useRelay) config.relayHost.trim() else "",
            updatedAt = now,
        )
        return if (sanitized.id == 0L) {
            dao.insertConfig(sanitized.copy(createdAt = now))
        } else {
            dao.updateConfig(sanitized)
            sanitized.id
        }
    }

    suspend fun deleteById(id: Long) {
        dao.deleteConfigById(id)
    }
}
