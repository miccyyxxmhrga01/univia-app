package com.example.kayara.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.auth.SupabaseAuth
import com.google.android.gms.tasks.Tasks
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Isolated local fixtures: never signs in, calls the server, or changes remote records. */
@RunWith(AndroidJUnit4::class)
class CachedReadTest {
    @Test fun localReadsBypassBusyNetworkWorkersAndOfflineRefreshRetainsContent() {
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        assumeNotNull(uid)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "cache-test-${System.nanoTime()}")
        val cache = SnapshotCache(directory)
        val codec = SnapshotCodec("local-cache-test", { value: String -> value }, { it to it })
        cache.write(uid!!, codec.key, "saved content", cache.revision())
        val database = SupabaseDatabase::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        SupabaseDatabase::class.java.getDeclaredField("snapshotCache").apply { isAccessible = true }.set(database, cache)
        fun executor(name: String) = SupabaseDatabase::class.java.getDeclaredField(name).apply { isAccessible = true }
            .get(database) as ExecutorService
        val release = CountDownLatch(1)
        val occupied = CountDownLatch(6)
        repeat(6) { executor("io").execute { occupied.countDown(); release.await(5, TimeUnit.SECONDS) } }
        val callbacks = AtomicInteger()
        val delivered = CountDownLatch(1)
        val refreshed = CountDownLatch(1)
        var registration: ListenerRegistration? = null
        try {
            assertTrue(occupied.await(2, TimeUnit.SECONDS))
            registration = database.listen(
                load = { refreshed.countDown(); throw DatabaseException("Offline", DatabaseException.Code.UNAVAILABLE) },
                callback = { value, error ->
                    assertNull(error); assertEquals("saved content", value)
                    callbacks.incrementAndGet(); delivered.countDown()
                }, codec = codec
            )
            assertTrue("Cached listener must not wait for an HTTP worker", delivered.await(2, TimeUnit.SECONDS))
            val task = database.read(codec, useCache = true) { "fresh content" }
            assertEquals("saved content", Tasks.await(task, 2, TimeUnit.SECONDS))
            release.countDown()
            assertTrue(refreshed.await(2, TimeUnit.SECONDS))
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertEquals("Offline refresh must not replace cached content", 1, callbacks.get())
        } finally {
            release.countDown(); registration?.remove()
            listOf("io", "cacheIo", "scheduler").forEach { executor(it).shutdownNow() }
            directory.deleteRecursively()
        }
    }
}
