package com.tms.ahforever.data

import java.io.File
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** What a server sent back: the status, the body and the response headers. */
class HTTPResponse(
    val statusCode: Int,
    val body: ByteArray,
    val headers: Map<String, String> = emptyMap(),
) {
    /** A header's value, whatever capitals the server wrote its name in. */
    fun value(forHTTPHeaderField: String): String? =
        headers.entries.firstOrNull { it.key.equals(forHTTPHeaderField, ignoreCase = true) }?.value
}

interface HTTPTransport {
    suspend fun get(url: String, headers: Map<String, String>): HTTPResponse
}

/** Fetches with the platform's own HTTP client, never from its cache, giving up after 30 seconds. */
class URLConnectionTransport : HTTPTransport {
    override suspend fun get(url: String, headers: Map<String, String>): HTTPResponse = withContext(Dispatchers.IO) {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.useCaches = false
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            val responseHeaders = LinkedHashMap<String, String>()
            for ((name, values) in connection.headerFields) {
                if (name != null) responseHeaders[name] = values.joinToString(", ")
            }
            HTTPResponse(statusCode = status, body = body, headers = responseHeaders)
        } finally {
            connection.disconnect()
        }
    }
}

/** Fails every request the way a phone does with no connection. For checking the offline screens. */
class OfflineTransport : HTTPTransport {
    override suspend fun get(url: String, headers: Map<String, String>): HTTPResponse =
        throw UnknownHostException("Unable to resolve host: No address associated with hostname")
}

/**
 * Small saved values, such as settings and the watch list, kept between launches. The app's is the phone's
 * preferences; tests use one that only lives in memory.
 */
interface KeyValueStore {
    fun getString(key: String): String?

    /** Saves the value, or removes it when null. */
    fun putString(key: String, value: String?)
}

class InMemoryKeyValueStore : KeyValueStore {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()

    override fun getString(key: String): String? = values[key]

    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

sealed class DataResource {
    data object Houses : DataResource()
    data object Items : DataResource()

    /** A house's prices; null is the single-house file older servers write. */
    data class Current(val house: String?) : DataResource()
    data class HistoryShard(val house: String?, val n: Int) : DataResource()

    val path: String
        get() = when (this) {
            is Houses -> "houses.json"
            is Items -> "items.json"
            is Current -> house?.let { "$it/current.json" } ?: "current.json"
            is HistoryShard -> (house?.let { "$it/" } ?: "") + "hist/$n.json"
        }

    val cacheName: String get() = path.replace("/", "-")

    /** How long a saved copy is used without asking the server, in seconds. */
    val maxAge: Double
        get() = when (this) {
            is Houses -> 30.0 * 60
            is Current -> 5.0 * 60
            is Items -> 24.0 * 3_600
            is HistoryShard -> 15.0 * 60
        }
}

data class Loaded<Value>(
    val value: Value,
    val source: Source,
    val fetchedAt: Instant,
    /** Set when the network failed and a saved copy was used instead. */
    val refreshError: String? = null,
    /** The refresh failed because the device couldn't reach the server, not because the server failed. */
    val isOffline: Boolean = false,
) {
    enum class Source { Network, Revalidated, Cache, StaleCache }
}

/** No connection, or the server couldn't be reached at all. */
val Throwable.isConnectivityFailure: Boolean
    get() = this is UnknownHostException || this is SocketException || this is SocketTimeoutException

/** A failure in words fit to show, as the iPhone app words the same failures. */
val Throwable.localizedDescription: String
    get() = when {
        this is DataLoaderError || this is MarketAIError -> message ?: toString()
        this is SocketTimeoutException -> "The request timed out."
        isConnectivityFailure -> "The Internet connection appears to be offline."
        this is SerializationException -> "The data couldn’t be read because it isn’t in the correct format."
        else -> localizedMessage ?: toString()
    }

sealed class DataLoaderError(message: String) : Exception(message) {
    /** The server answered with a status that isn't a success. `url` is the file's path under the data folder. */
    data class Http(val code: Int, val url: String) : DataLoaderError("$url: HTTP $code")

    val errorDescription: String? get() = message
}

/**
 * Reads the public JSON, keeping the last good copy on disk.
 *
 * A copy younger than the resource's `maxAge` is used as is. Older copies are revalidated with
 * `If-None-Match` / `If-Modified-Since`, and are still served if the network fails, so the last snapshot
 * stays usable offline. A response is only saved once it has decoded, so a bad download can't replace
 * good data. Copies live in `cacheDirectory`, which should be somewhere the system doesn't clear to free
 * space and leaves out of backups, since they can always be downloaded again.
 */
class DataLoader(
    private val baseURL: String = liveBaseURL,
    private val transport: HTTPTransport = URLConnectionTransport(),
    cacheDirectory: File,
    private val now: () -> Instant = { Instant.now() },
) {
    @Serializable
    private data class CacheInfo(
        val etag: String? = null,
        val lastModified: String? = null,
        /** Milliseconds since 1970. */
        val fetchedAt: Long,
    )

    private class Remembered(val value: Any, val fetchedAt: Instant)

    private val directory: File = cacheDirectory
    private val memory = HashMap<DataResource, Remembered>()

    /** One caller at a time touches the saved copies; the network is not held up by it. */
    private val isolation = Mutex()

    init {
        directory.mkdirs()
    }

    suspend fun snapshot(house: String? = null, forceRefresh: Boolean = false): Loaded<Snapshot> =
        load(DataResource.Current(house), Snapshot.serializer(), forceRefresh = forceRefresh)

    suspend fun houses(forceRefresh: Boolean = false): Loaded<HouseList> =
        load(DataResource.Houses, HouseList.serializer(), forceRefresh = forceRefresh)

    suspend fun catalog(forceRefresh: Boolean = false): Loaded<ItemCatalog> =
        load(DataResource.Items, catalogSerializer, forceRefresh = forceRefresh)

    /** The saved snapshot, whatever its age, for showing something at once on launch. */
    suspend fun cachedSnapshot(house: String? = null): Loaded<Snapshot>? =
        isolated { cached(DataResource.Current(house), Snapshot.serializer(), source = Loaded.Source.StaleCache) }

    suspend fun cachedHouses(): Loaded<HouseList>? =
        isolated { cached(DataResource.Houses, HouseList.serializer(), source = Loaded.Source.StaleCache) }

    suspend fun cachedCatalog(): Loaded<ItemCatalog>? =
        isolated { cached(DataResource.Items, catalogSerializer, source = Loaded.Source.StaleCache) }

    /** One item's history. Missing shards and items return null, as in the web app. */
    suspend fun history(id: ItemID, house: String? = null, shardCount: Int = 64): ItemHistory? {
        val resource = DataResource.HistoryShard(house, shard(id, shardCount = shardCount))
        return quietly { load(resource, shardSerializer) }?.value?.get(id)
    }

    /**
     * Downloads the history shards for these items, so their charts work offline later.
     * Shards saved recently are left alone.
     */
    suspend fun prefetchHistory(ids: List<ItemID>, house: String? = null, shardCount: Int = 64) {
        val shards = ids.map { shard(it, shardCount = shardCount) }.toSet()
        for (n in shards.sorted()) {
            quietly { load(DataResource.HistoryShard(house, n), shardSerializer) }
        }
    }

    // region Loading

    private suspend fun <Value : Any> load(
        resource: DataResource,
        type: DeserializationStrategy<Value>,
        forceRefresh: Boolean = false,
    ): Loaded<Value> {
        val headers = LinkedHashMap<String, String>()
        val saved = isolated {
            val saved = cached(resource, type, source = Loaded.Source.Cache)
            // Only revalidate when the saved copy is usable; otherwise a 304 would leave us with nothing.
            if (saved != null) {
                readInfo(resource)?.let { info ->
                    info.etag?.let { headers["If-None-Match"] = it }
                    info.lastModified?.let { headers["If-Modified-Since"] = it }
                }
            }
            saved
        }
        if (saved != null && !forceRefresh && secondsBetween(saved.fetchedAt, now()) < resource.maxAge) {
            return saved
        }

        try {
            val url = baseURL.trimEnd('/') + "/" + resource.path
            val response = transport.get(url, headers)
            return isolated {
                when (response.statusCode) {
                    304 -> {
                        if (saved == null) throw DataLoaderError.Http(304, resource.path)
                        val date = now()
                        val info = (readInfo(resource) ?: CacheInfo(fetchedAt = 0)).copy(fetchedAt = date.toEpochMilli())
                        writeInfo(info, resource)
                        memory[resource] = Remembered(saved.value, date)
                        Loaded(value = saved.value, source = Loaded.Source.Revalidated, fetchedAt = date)
                    }
                    in 200..299 -> {
                        val value = dataJson.decodeFromString(type, response.body.toString(Charsets.UTF_8))
                        val date = now()
                        write(response.body, dataFile(resource))
                        writeInfo(
                            CacheInfo(
                                etag = response.value(forHTTPHeaderField = "ETag"),
                                lastModified = response.value(forHTTPHeaderField = "Last-Modified"),
                                fetchedAt = date.toEpochMilli(),
                            ),
                            resource,
                        )
                        memory[resource] = Remembered(value, date)
                        Loaded(value = value, source = Loaded.Source.Network, fetchedAt = date)
                    }
                    else -> throw DataLoaderError.Http(response.statusCode, resource.path)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (saved == null) throw error
            return saved.copy(
                source = Loaded.Source.StaleCache,
                refreshError = error.localizedDescription,
                isOffline = error.isConnectivityFailure,
            )
        }
    }

    private fun <Value : Any> cached(
        resource: DataResource,
        type: DeserializationStrategy<Value>,
        source: Loaded.Source,
    ): Loaded<Value>? {
        memory[resource]?.let { hit ->
            @Suppress("UNCHECKED_CAST")
            return Loaded(value = hit.value as Value, source = source, fetchedAt = hit.fetchedAt)
        }
        val info = readInfo(resource) ?: return null
        val value = try {
            dataJson.decodeFromString(type, dataFile(resource).readBytes().toString(Charsets.UTF_8))
        } catch (_: Exception) {
            return null
        }
        val fetchedAt = Instant.ofEpochMilli(info.fetchedAt)
        memory[resource] = Remembered(value, fetchedAt)
        return Loaded(value = value, source = source, fetchedAt = fetchedAt)
    }

    /** Runs off the main thread, one caller at a time. */
    private suspend fun <T> isolated(block: () -> T): T = withContext(Dispatchers.IO) { isolation.withLock { block() } }

    /** The result, or null if it fails for any reason other than the caller giving up. */
    private suspend fun <T> quietly(block: suspend () -> T): T? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

    // endregion

    // region Disk

    private fun dataFile(resource: DataResource): File = File(directory, resource.cacheName)
    private fun infoFile(resource: DataResource): File = File(directory, resource.cacheName + ".info")

    private fun readInfo(resource: DataResource): CacheInfo? =
        try {
            dataJson.decodeFromString(CacheInfo.serializer(), infoFile(resource).readText())
        } catch (_: Exception) {
            null
        }

    private fun writeInfo(info: CacheInfo, resource: DataResource) {
        write(dataJson.encodeToString(CacheInfo.serializer(), info).toByteArray(), infoFile(resource))
    }

    /** Replaces the file in one step, so a crash part-way can't leave half a file. Failing is not an error. */
    private fun write(bytes: ByteArray, file: File) {
        try {
            val temporary = File.createTempFile(file.name, ".tmp", directory)
            try {
                temporary.writeBytes(bytes)
                try {
                    Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Exception) {
                    Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                temporary.delete()
            }
        } catch (_: Exception) {
        }
    }

    // endregion

    companion object {
        const val liveBaseURL: String = "https://forever-ah-scout.web.app/data/"

        /** The recipe list behind the Professions tool. It changes with the game, not with the prices. */
        const val liveRecipesURL: String = "https://forever-ah-scout.web.app/recipes.json"

        private val catalogSerializer = MapSerializer(Int.serializer(), ItemInfo.serializer())
        private val shardSerializer = MapSerializer(Int.serializer(), ItemHistory.serializer())

        fun shard(id: ItemID, shardCount: Int): Int {
            val count = maxOf(shardCount, 1)
            return ((id % count) + count) % count
        }
    }
}
