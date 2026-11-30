package com.tms.ahforever.app

import com.tms.ahforever.data.InMemoryKeyValueStore
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answer about cloud answers. */
@OptIn(ExperimentalCoroutinesApi::class)
class CloudPermissionTests {
    @Test
    fun theFirstRequestWaitsForAnAnswerAndLaterOnesDoNotAsk() = runTest {
        val store = InMemoryKeyValueStore()
        val permission = CloudPermission(store)
        assertNull(permission.isAllowed)
        val first = async { permission.request() }
        runCurrent()
        assertTrue(permission.isAsking)
        assertFalse(first.isCompleted)
        permission.answer(true)
        assertTrue(first.await())
        assertFalse(permission.isAsking)
        assertTrue(permission.request())
        assertFalse(permission.isAsking)
        // The answer is kept for the next launch.
        assertEquals(true, CloudPermission(store).isAllowed)
    }

    @Test
    fun aNoIsKeptAndTheSwitchCanChangeIt() = runTest {
        val store = InMemoryKeyValueStore()
        val permission = CloudPermission(store)
        val first = async { permission.request() }
        runCurrent()
        permission.answer(false)
        assertFalse(first.await())
        assertFalse(CloudPermission(store).request())
        permission.answer(true)
        assertTrue(CloudPermission(store).request())
    }
}
