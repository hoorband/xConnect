// app/src/main/java/com/example/data/HopDatabase.kt
package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SshConfigEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class HopDatabase : RoomDatabase() {
    abstract fun sshConfigDao(): SshConfigDao

    companion object {
        @Volatile
        private var instance: HopDatabase? = null

        fun getInstance(context: Context): HopDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HopDatabase::class.java,
                    "hoptunnel_configs.db",
                ).build().also { instance = it }
            }
        }
    }
}
