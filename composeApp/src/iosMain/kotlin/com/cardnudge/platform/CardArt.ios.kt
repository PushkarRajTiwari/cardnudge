@file:OptIn(ExperimentalForeignApi::class)

package com.cardnudge.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.skia.Image
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.setValue
import platform.Foundation.writeToFile
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy
import kotlin.coroutines.resume

internal actual object ArtDisk {
    private const val USER_AGENT = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"

    /** Issuer card art lives in Caches: iOS may clear it, and we just download again. */
    private fun artDir(): String {
        val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
        val dir = "$caches/card-art"
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        return dir
    }

    actual fun read(key: String): ImageBitmap? = autoreleasepool {
        val path = "${artDir()}/$key"
        val data = NSData.dataWithContentsOfFile(path) ?: return@autoreleasepool null
        val size = data.length.toInt()
        if (size == 0) return@autoreleasepool null
        val bytes = ByteArray(size)
        bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }
            .onFailure { NSFileManager.defaultManager.removeItemAtPath(path, error = null) } // Corrupt; fetch again.
            .getOrNull()
    }

    actual suspend fun download(url: String, key: String): Boolean {
        val nsUrl = NSURL.URLWithString(url) ?: return false
        val request = NSMutableURLRequest.requestWithURL(nsUrl)
        request.setValue(USER_AGENT, forHTTPHeaderField = "User-Agent")
        request.setTimeoutInterval(10.0)
        val data: NSData = suspendCancellableCoroutine<NSData?> { cont ->
            val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { body, response, error ->
                val status = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
                cont.resume(if (error == null && status in 200..299) body else null)
            }
            cont.invokeOnCancellation { task.cancel() }
            task.resume()
        } ?: return false
        if (data.length.toLong() > ART_MAX_DOWNLOAD_BYTES) return false

        return autoreleasepool {
            val image = UIImage.imageWithData(data) ?: return@autoreleasepool false
            val (w, h) = image.size.useContents { width to height }
            if (w <= 0.0 || h <= 0.0) return@autoreleasepool false
            val scale = minOf(1.0, ART_MAX_PX / maxOf(w, h))
            val tw = w * scale
            val th = h * scale
            UIGraphicsBeginImageContextWithOptions(CGSizeMake(tw, th), false, 1.0) // false keeps transparent corners.
            image.drawInRect(CGRectMake(0.0, 0.0, tw, th))
            val scaled = UIGraphicsGetImageFromCurrentImageContext()
            UIGraphicsEndImageContext()
            val png = scaled?.let { UIImagePNGRepresentation(it) } ?: return@autoreleasepool false
            png.writeToFile("${artDir()}/$key", atomically = true)
        }
    }

    actual fun clear() {
        NSFileManager.defaultManager.removeItemAtPath(artDir(), error = null)
    }
}
