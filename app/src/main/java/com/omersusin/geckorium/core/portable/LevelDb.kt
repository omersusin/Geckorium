package com.omersusin.geckorium.core.portable

import org.iq80.leveldb.CompressionType
import org.iq80.leveldb.DB
import org.iq80.leveldb.Options
import org.iq80.leveldb.impl.Iq80DBFactory
import java.io.File
import java.io.IOException

/**
 * LevelDB folders of Chromium. Works on copies.
 *
 * Only for stores with the normal key order: "Local Storage" and the settings
 * of extensions. IndexedDB folders sort their keys in a way of their own, so
 * they can only be copied as a whole.
 */
object LevelDb {

    fun open(folder: File): DB = Iq80DBFactory.factory.open(
        folder, Options().createIfMissing(true).compressionType(CompressionType.SNAPPY).verifyChecksums(false)
    )

    /**
     * Adds the storage of websites that the target does not know. A website
     * that has data in both keeps what is in the target, because half of one
     * state and half of another one is a state that the website never had.
     * Returns how many websites were added.
     */
    fun mergeLocalStorage(source: File, target: File): Int = guarded {
        open(source).use { from ->
            open(target).use { to ->
                val known = HashSet<String>()
                to.each { key, _ -> siteOf(key)?.let(known::add) }
                val added = HashSet<String>()
                to.createWriteBatch().use { batch ->
                    from.each { key, value ->
                        val site = siteOf(key) ?: return@each
                        if (site in known || !WebsiteData.isWebsiteOrigin(site)) return@each
                        batch.put(key, value)
                        added.add(site)
                    }
                    if (to.get(VERSION) == null) from.get(VERSION)?.let { batch.put(VERSION, it) }
                    to.write(batch)
                }
                added.size
            }
        }
    }

    class Merge(val added: Int, val kept: Int)

    /**
     * Adds settings of an extension. A setting that the target already has
     * stays as it is. The values are JSON.
     */
    fun mergeSettings(target: File, values: Map<String, String>): Merge = guarded {
        open(target).use { db ->
            val missing = values.filterKeys { db.get(it.toByteArray()) == null }
            db.createWriteBatch().use { batch ->
                for ((name, json) in missing) batch.put(name.toByteArray(), json.toByteArray())
                db.write(batch)
            }
            Merge(missing.size, values.size - missing.size)
        }
    }

    /**
     * The library reaches into java.nio (DirectByteBuffer.cleaner), which a
     * future Android may lock. That must cost one step and not the transfer.
     */
    private inline fun <T> guarded(work: () -> T): T = try {
        work()
    } catch (e: LinkageError) {
        throw IOException("LevelDB does not work on this phone", e)
    }

    private val VERSION = "VERSION".toByteArray()
    private val PREFIXES = listOf("METAACCESS:", "META:", "_")

    /** Keys look like "META:<site>", "METAACCESS:<site>" and "_<site>", a zero byte and the name of the item. */
    private fun siteOf(key: ByteArray): String? {
        val end = key.indexOf(0).let { if (it < 0) key.size else it }
        val text = String(key, 0, end, Charsets.UTF_8)
        return PREFIXES.firstOrNull { text.startsWith(it) }?.let { text.removePrefix(it) }
    }

    private inline fun DB.each(block: (ByteArray, ByteArray) -> Unit) = iterator().use { rows ->
        rows.seekToFirst()
        while (rows.hasNext()) rows.next().let { block(it.key, it.value) }
    }
}

/**
 * Website storage only. Extension pages and internal browser origins can use
 * the same folders and databases, but their data belongs to an extension and
 * must not travel with ordinary website data, especially not when the user
 * left that extension out of the transfer.
 */
internal object WebsiteData {

    /** Keys in Chromium's Local Storage LevelDB hold a full origin as their site. */
    fun isWebsiteOrigin(site: String): Boolean =
        site.startsWith("http://") || site.startsWith("https://")

    /** Folder names in Firefox storage/default and Chromium IndexedDB. */
    fun isWebsiteFolder(name: String): Boolean =
        name.startsWith("http+++") || name.startsWith("https+++") ||
            name.startsWith("http_") || name.startsWith("https_")
}
