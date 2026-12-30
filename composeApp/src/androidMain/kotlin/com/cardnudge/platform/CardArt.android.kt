package com.cardnudge.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

internal actual object ArtDisk {
    // Some issuer CDNs turn away clients that don't look like a browser.
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"

    actual fun read(key: String): ImageBitmap? {
        val file = File(AndroidFiles.artDir(), key)
        if (!file.exists()) return null
        val bitmap = BitmapFactory.decodeFile(file.path)
        if (bitmap == null) file.delete() // Corrupt; fetch it again next time.
        return bitmap?.asImageBitmap()
    }

    actual suspend fun download(url: String, key: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "image/png,image/webp,image/jpeg,image/*")
            }
            if (conn.responseCode !in 200..299) return false
            val bytes = conn.inputStream.use { readCapped(it, ART_MAX_DOWNLOAD_BYTES) } ?: return false
            val bitmap = decodeShrunk(bytes) ?: return false
            val dir = AndroidFiles.artDir()
            val tmp = File(dir, "$key.tmp")
            try {
                tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
            tmp.renameTo(File(dir, key))
        } catch (e: Exception) {
            Log.w("CardNudge", "Couldn't fetch card art", e)
            false
        } finally {
            conn?.disconnect()
        }
    }

    actual fun clear() {
        AndroidFiles.artDir().listFiles()?.forEach { it.delete() }
    }

    /** Decodes with a power-of-two sample first, then scales exactly to [ART_MAX_PX], keeping transparency. */
    private fun decodeShrunk(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), ART_MAX_PX)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= ART_MAX_PX) return decoded
        val scale = ART_MAX_PX.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true,
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun readCapped(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
