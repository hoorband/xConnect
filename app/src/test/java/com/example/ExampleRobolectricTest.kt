// app/src/test/java/com/example/ExampleRobolectricTest.kt
package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ConfigRepository
import com.example.data.HopDatabase
import com.example.data.SshConfigEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var db: HopDatabase
    private lateinit var repository: ConfigRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, HopDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ConfigRepository(db.sshConfigDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("xConnect", appName)
    }

    @Test
    fun `save and delete ssh config with proxy jump relay`() = runTest {
        val id = repository.saveConfig(
            SshConfigEntity(
                name = "",
                finalHost = "final.example.com",
                username = "tunneluser",
                password = "secret",
                useRelay = true,
                relayHost = "relay.example.com",
            ),
        )

        val loaded = repository.getById(id)
        assertEquals("final.example.com", loaded?.name)
        assertEquals("final.example.com", loaded?.finalHost)
        assertEquals("relay.example.com", loaded?.relayHost)
        assertEquals(true, loaded?.useRelay)

        val list = repository.configs.first()
        assertEquals(1, list.size)

        repository.deleteById(id)
        assertNull(repository.getById(id))
    }
}
