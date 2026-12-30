package com.cardnudge.platform

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Longest side of cached card art: sharp at full phone width, about 1.6 MB once decoded. */
const val ART_MAX_PX = 720

/** Downloads larger than this are refused, so a bad link can't eat memory or data. */
const val ART_MAX_DOWNLOAD_BYTES = 6 * 1024 * 1024

/** The per-OS disk and network side of [CardArtImages]. Everything here blocks; call it off the main thread. */
internal expect object ArtDisk {
    /** Decodes cached art saved under [key], or null if there is none. */
    fun read(key: String): ImageBitmap?

    /** Downloads [url], shrinks it to [ART_MAX_PX] and saves it under [key]. True on success. */
    suspend fun download(url: String, key: String): Boolean

    /** Deletes every cached picture. */
    fun clear()
}

/**
 * Issuer card pictures: fetched once, shrunk and kept in the app's cache folder, so each
 * card costs one small download ever. A few decoded bitmaps stay in memory for smooth
 * scrolling; everything else is decoded on demand and freed with the composition.
 *
 * Memory bookkeeping runs on the main thread only (callers are composables), so it needs no lock.
 */
object CardArtImages {
    private const val MEMORY_SLOTS = 6
    private const val RETRY_AFTER_MS = 10 * 60 * 1000L

    // Insertion order doubles as recency: a hit is moved to the end, the oldest is evicted first.
    private val memory = LinkedHashMap<String, ImageBitmap>()
    private val failedAt = HashMap<String, Long>()
    private val downloads = Mutex()

    /** An already decoded picture, so a card that scrolls back shows it without a flicker. */
    fun peek(url: String): ImageBitmap? = memory[url]

    suspend fun load(url: String): ImageBitmap? {
        memory.remove(url)?.let { memory[url] = it; return it }
        failedAt[url]?.let { if (currentTimeMillis() - it < RETRY_AFTER_MS) return null }

        val key = keyFor(url)
        val bitmap = withContext(Dispatchers.Default) {
            ArtDisk.read(key) ?: downloads.withLock {
                // Another card may have fetched the same picture while we waited.
                ArtDisk.read(key) ?: if (ArtDisk.download(url, key)) ArtDisk.read(key) else null
            }
        }
        if (bitmap == null) {
            failedAt[url] = currentTimeMillis()
        } else {
            failedAt.remove(url)
            memory[url] = bitmap
            while (memory.size > MEMORY_SLOTS) memory.remove(memory.keys.first())
        }
        return bitmap
    }

    /** Drops decoded bitmaps, e.g. when the OS is low on memory. Cached files stay. */
    fun trimMemory() = memory.clear()

    /** File name for [url]: a 64-bit FNV-1a hash, stable across launches and OSes. */
    internal fun keyFor(url: String): String {
        var h = -0x340d631b7bdddcdbL // FNV offset basis
        for (b in url.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xFF)
            h *= 0x100000001b3L
        }
        return h.toULong().toString(16).padStart(16, '0') + ".png"
    }
}
