// app/src/main/java/com/example/data/SshConfigDao.kt
package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SshConfigDao {
    @Query("SELECT * FROM ssh_configs ORDER BY updatedAt DESC")
    fun observeAllConfigs(): Flow<List<SshConfigEntity>>

    @Query("SELECT * FROM ssh_configs WHERE id = :id LIMIT 1")
    suspend fun getConfigById(id: Long): SshConfigEntity?

    @Query("SELECT * FROM ssh_configs ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestConfig(): SshConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConfig(config: SshConfigEntity): Long

    @Update
    suspend fun updateConfig(config: SshConfigEntity)

    @Query("DELETE FROM ssh_configs WHERE id = :id")
    suspend fun deleteConfigById(id: Long)
}
