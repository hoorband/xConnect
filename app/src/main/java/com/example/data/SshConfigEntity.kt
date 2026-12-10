// app/src/main/java/com/example/data/SshConfigEntity.kt
package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "ssh_configs")
data class SshConfigEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val finalHost: String,
    val username: String,
    val password: String,
    val useRelay: Boolean = false,
    val relayHost: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
