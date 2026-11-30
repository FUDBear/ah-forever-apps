package com.tms.ahforever.data

import java.io.File
import java.net.UnknownHostException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What the scripted server sends back: a status, a body and response headers. */
class StubReply(val status: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap())

/** Scripted server: answers from the handler and records each request. */
class StubTransport(private var handler: (url: String, headers: Map<String, String>) -> StubReply) : HTTPTransport {
    class Call(val url: String, val headers: Map<String, String>) {
        val lastPathComponent: String get() = url.substringAfterLast('/')
    }

    private val recorded = ArrayList<Call>()

    val calls: List<Call> get() = synchronized(this) { recorded.toList() }

    fun setHandler(handler: (url: String, headers: Map<String, String>) -> StubReply) {
        synchronized(this) { this.handler = handler }
    }

    override suspend fun get(url: String, headers: Map<String, String>): HTTPResponse {
        val current = synchronized(this) {
            recorded.add(Call(url, headers.toMap()))
            handler
        }
        val reply = current(url, headers)
        return HTTPResponse(statusCode = reply.status, body = reply.body, headers = reply.headers)
    }
}

private class Clock {
    private var value = Instant.ofEpochSecond(1_000_000)
    val now: Instant get() = synchronized(this) { value }
    fun advance(seconds: Double) {
        synchronized(this) { value = value.plusNanos((seconds * 1e9).toLong()) }
    }
}

private fun temporaryDirectory(): File = File(System.getProperty("java.io.tmpdir"), UUID.randomUUID().toString())

/** Loader and cache */
class DataLoaderTests {
    private val directory = temporaryDirectory()
    private val clock = Clock()

    @After fun removeSavedCopies() {
        directory.deleteRecursively()
    }

    private fun loader(transport: StubTransport): DataLoader =
        DataLoader(baseURL = "https://example.test/data/", transport = transport, cacheDirectory = directory, now = { clock.now })

    private fun serving(path: String, etag: String = "\"v1\""): StubTransport {
        val body = Fixture.data(path)
        return StubTransport { _, _ -> StubReply(200, body, mapOf("ETag" to etag)) }
    }

    @Test fun requestsTheDocumentedPaths() = runTest {
        val transport = serving("current.json")
        val result = loader(transport).snapshot()
        assertEquals(Loaded.Source.Network, result.source)
        assertEquals(110, result.value.meta.house)
        assertEquals("https://example.test/data/current.json", transport.calls.firstOrNull()?.url)

        val hist = serving("hist/8.json")
        val history = loader(hist).history(12360)
        assertEquals(2, history?.hourly?.size)
        assertEquals("https://example.test/data/hist/8.json", hist.calls.firstOrNull()?.url)
    }

    @Test fun freshCopyAvoidsTheNetwork() = runTest {
        val transport = serving("current.json")
        val loader = loader(transport)
        loader.snapshot()
        clock.advance(60.0)
        val second = loader.snapshot()
        assertEquals(Loaded.Source.Cache, second.source)
        assertEquals(1, transport.calls.size)
    }

    @Test fun cacheSurvivesANewLoader() = runTest {
        val first = serving("current.json")
        loader(first).snapshot()
        val second = serving("current.json")
        val result = loader(second).snapshot()
        assertEquals(Loaded.Source.Cache, result.source)
        assertTrue(second.calls.isEmpty())
        assertEquals(110, loader(second).cachedSnapshot()?.value?.meta?.house)
    }

    @Test fun staleCopyIsRevalidatedWithItsETag() = runTest {
        val transport = serving("current.json")
        val loader = loader(transport)
        loader.snapshot()
        clock.advance(DataResource.Current(house = null).maxAge + 1)
        transport.setHandler { _, _ -> StubReply(304) }

        val result = loader.snapshot()
        assertEquals(Loaded.Source.Revalidated, result.source)
        assertEquals(110, result.value.meta.house)
        assertEquals("\"v1\"", transport.calls.lastOrNull()?.headers?.get("If-None-Match"))

        // The 304 counts as fresh, so the next read stays off the network.
        loader.snapshot()
        assertEquals(2, transport.calls.size)
    }

    @Test fun forceRefreshSkipsTheAgeCheck() = runTest {
        val transport = serving("current.json")
        val loader = loader(transport)
        loader.snapshot()
        loader.snapshot(forceRefresh = true)
        assertEquals(2, transport.calls.size)
    }

    @Test fun networkFailureServesTheSavedCopy() = runTest {
        val transport = serving("current.json")
        val loader = loader(transport)
        loader.snapshot()
        clock.advance(3_600.0)
        transport.setHandler { _, _ -> throw UnknownHostException() }

        val result = loader.snapshot()
        assertEquals(Loaded.Source.StaleCache, result.source)
        assertEquals(110, result.value.meta.house)
        assertNotNull(result.refreshError)
        assertTrue(result.isOffline)
    }

    @Test fun serverTroubleIsNotOffline() = runTest {
        val transport = serving("current.json")
        val loader = loader(transport)
        loader.snapshot()
        clock.advance(3_600.0)
        transport.setHandler { _, _ -> StubReply(503) }
        val result = loader.snapshot()
        assertEquals(Loaded.Source.StaleCache, result.source)
        assertFalse(result.isOffline)
    }

    @Test fun savedCopyOutlivesALongTimeOffline() = runTest {
        val transport = serving("current.json")
        loader(transport).snapshot()
        clock.advance(30 * 86_400.0)
        transport.setHandler { _, _ -> throw UnknownHostException() }
        val result = loader(transport).snapshot()
        assertEquals(110, result.value.meta.house)
        assertTrue(result.isOffline)
    }

    @Test fun prefetchSavesEachShardOnce() = runTest {
        val transport = serving("hist/8.json")
        val loader = loader(transport)
        loader.prefetchHistory(listOf(8, 72, 12360, 9), shardCount = 64)
        val paths = transport.calls.map { it.lastPathComponent }.sorted()
        assertEquals("8, 72 and 12360 share shard 8", listOf("8.json", "9.json"), paths)
        transport.setHandler { _, _ -> throw UnknownHostException() }
        assertEquals(2, loader.history(12360)?.hourly?.size)
    }

    @Test fun serverErrorWithoutACopyThrows() = runTest {
        val transport = StubTransport { _, _ -> StubReply(503) }
        try {
            loader(transport).snapshot()
            fail("a 503 with nothing saved should throw")
        } catch (error: DataLoaderError) {
            assertEquals(DataLoaderError.Http(503, "current.json"), error)
            assertEquals("current.json: HTTP 503", error.errorDescription)
        }
    }

    @Test fun badResponseDoesNotReplaceGoodData() = runTest {
        val transport = serving("current.json")
        val loader = loader(transport)
        loader.snapshot()
        clock.advance(3_600.0)
        transport.setHandler { _, _ -> StubReply(200, "not json".toByteArray()) }

        val result = loader.snapshot()
        assertEquals(Loaded.Source.StaleCache, result.source)
        val fresh = loader(transport)
        assertEquals(110, fresh.cachedSnapshot()?.value?.meta?.house)
    }

    @Test fun corruptCacheIsRefetchedWithoutValidators() = runTest {
        val transport = serving("current.json")
        loader(transport).snapshot()
        File(directory, "current.json").writeBytes("broken".toByteArray())

        val result = loader(transport).snapshot()
        assertEquals(Loaded.Source.Network, result.source)
        assertEquals(true, transport.calls.lastOrNull()?.headers?.isEmpty())
    }

    @Test fun missingHistoryIsNil() = runTest {
        val notFound = StubTransport { _, _ -> StubReply(404) }
        assertNull(loader(notFound).history(12360))
        val transport = serving("hist/8.json")
        assertNull(loader(transport).history(8))
    }
}

/** Houses */
class HouseTests {
    @Test fun housePathsKeepTheOldFilesForNoHouse() {
        assertEquals("current.json", DataResource.Current(house = null).path)
        assertEquals("normal-horde/current.json", DataResource.Current(house = "normal-horde").path)
        assertEquals("rp1-alliance/hist/7.json", DataResource.HistoryShard(house = "rp1-alliance", n = 7).path)
        assertEquals("hist/7.json", DataResource.HistoryShard(house = null, n = 7).path)
        assertEquals("normal-horde-current.json", DataResource.Current(house = "normal-horde").cacheName)
        assertEquals("houses.json", DataResource.Houses.path)
    }

    @Test fun metaAcceptsANumberOrANameForTheRuleset() {
        val old = Fixture.decode<Snapshot>("current.json").meta
        assertEquals("1", old.ruleset)
        assertNull(old.key)
        val json = """{"updated":1,"built":2,"label":"Normal · Horde","region":"us","ruleset":"Normal","house":114,"listings":1,"units":1,"itemCount":1,"key":"normal-horde","faction":"Horde"}"""
        val new = dataJson.decodeFromString<Snapshot.Meta>(json)
        assertEquals("Normal", new.ruleset)
        assertEquals("normal-horde", new.key)
        assertEquals("Horde", new.faction)
    }

    @Test fun houseListGroupsByRuleset() {
        val json = """{"region":"us","legacy":"pvp-alliance","rulesets":[{"key":"pvp","name":"PvP","confirmed":false},{"key":"normal","name":"Normal","confirmed":true}],"houses":[{"key":"pvp-alliance","ruleset":"pvp","rulesetName":"PvP","faction":"Alliance","house":110,"label":"PvP · Alliance","confirmed":false,"updated":1,"listings":5},{"key":"normal-blackwater","ruleset":"normal","rulesetName":"Normal","faction":"Blackwater","house":117,"label":"Normal · Blackwater","confirmed":true}]}"""
        val list = dataJson.decodeFromString<HouseList>(json)
        assertEquals(listOf("pvp-alliance"), list.houses(list.rulesets[0]).map { it.key })
        assertNull(list.house("normal-blackwater")?.farmFaction)
        assertEquals("Alliance", list.house("pvp-alliance")?.farmFaction)
        assertTrue(list.hasUnconfirmedRulesets)
        assertNull(list.house(null))
    }

    @Test fun loaderReadsAHousesFilesFromItsFolder() = runTest {
        val body = Fixture.data("current.json")
        val transport = StubTransport { _, _ -> StubReply(200, body) }
        val directory = temporaryDirectory()
        val loader = DataLoader(baseURL = "https://example.test/data/", transport = transport, cacheDirectory = directory)
        loader.snapshot(house = "normal-horde")
        loader.history(12360, house = "normal-horde")
        val urls = transport.calls.map { it.url }
        assertEquals(listOf("https://example.test/data/normal-horde/current.json", "https://example.test/data/normal-horde/hist/8.json"), urls)
        assertNull(loader.cachedSnapshot(house = null))
        assertNotNull(loader.cachedSnapshot(house = "normal-horde"))
        directory.deleteRecursively()
    }
}
