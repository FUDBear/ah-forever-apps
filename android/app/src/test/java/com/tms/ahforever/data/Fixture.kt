package com.tms.ahforever.data

import java.io.File
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.serializer

/** Reads the JSON saved from the live site (the iPhone tests' `Fixtures/`, added as test resources). */
object Fixture {
    fun data(path: String): ByteArray =
        (Fixture::class.java.getResourceAsStream("/$path") ?: error("No fixture at $path")).use { it.readBytes() }

    fun <T> decode(type: DeserializationStrategy<T>, path: String): T =
        dataJson.decodeFromString(type, data(path).toString(Charsets.UTF_8))

    inline fun <reified T> decode(path: String): T = decode(serializer<T>(), path)

    /** The repository's farm list and drop table, read where they live. The app downloads its own. */
    fun farms(): List<Farm> = FarmCatalog.decode(File(repository, "data/farms.json").readText())

    fun farmDrops(): FarmDropFile = FarmDropFile.decode(File(repository, "data/farm-drops.json").readText())

    /** The recipe list as the website serves it, read where it lives in the repository. */
    fun recipesText(): String = File(repository, "public/recipes.json").readText()

    private val repository: File by lazy {
        generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
            .first { File(it, "data/farms.json").isFile && File(it, "ios/AHForeverTests/Fixtures").isDirectory }
    }
}
