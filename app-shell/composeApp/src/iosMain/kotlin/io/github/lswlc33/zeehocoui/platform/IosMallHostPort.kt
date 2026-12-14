@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.github.lswlc33.zeehocoui.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.github.lswlc33.zeehocoui.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSUserDefaults

/**
 * iOS mall host: 商品图解码与待确认写入日志。
 *
 * - 图片只接受 https 且来自商城响应里的 URL，上限 8MB，按 URL 做有界内存缓存。
 * - durableWrites=true 依赖 NSUserDefaults 里的待确认日志：reserve 在派发前落盘，
 *   未知结果保留记录，clear 才删除，避免重复下单。
 * - 省市数据没有随包资源时返回空列表，界面按既有「暂不可用」降级，不伪造地区。
 */
public class IosMallHostPort(
    private val repository: AppRepository,
    private val client: HttpClient,
) : MallHostPort {
    private val defaults = NSUserDefaults.standardUserDefaults
    // Keep a scroll-back window: lazy items dispose their local bitmap when they leave the viewport.
    // Touch entries on every hit so revisiting a nearby item does not evict it as FIFO.
    private val cache = LinkedHashMap<String, ImageBitmap>()
    private val cacheMutex = Mutex()
    private val maxCacheEntries = 24
    private val maxImageBytes = 8 * 1024 * 1024

    override val durableWrites: Boolean = true

    private fun key(owner: String, slot: String): String = "zeehocoui.mall.pending.v1.$owner.$slot"

    override suspend fun pending(owner: String, slot: String): String? {
        if (owner.isBlank() || slot.isBlank()) return null
        return defaults.stringForKey(key(owner, slot))?.takeIf { it.isNotBlank() }
    }

    override suspend fun reserve(owner: String, slot: String, expected: String): Boolean {
        if (owner.isBlank() || slot.isBlank() || expected.isBlank()) return false
        // 已有未完成记录时拒绝覆盖，保持「未知结果不可重放」语义。
        if (!defaults.stringForKey(key(owner, slot)).isNullOrBlank()) return false
        defaults.setObject(expected, forKey = key(owner, slot))
        defaults.synchronize()
        return defaults.stringForKey(key(owner, slot)) == expected
    }

    override suspend fun clear(owner: String, slot: String): Boolean {
        if (owner.isBlank() || slot.isBlank()) return false
        defaults.removeObjectForKey(key(owner, slot))
        defaults.synchronize()
        return defaults.stringForKey(key(owner, slot)) == null
    }

    override suspend fun image(url: String): ImageBitmap? {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) || trimmed.length > 2048) return null
        cacheMutex.withLock {
            cache.remove(trimmed)?.also { cache[trimmed] = it }
        }?.let { return it }
        val bytes = try {
            withContext(Dispatchers.Default) {
                val response = client.get(trimmed)
                if (response.status.value !in 200..299) return@withContext null
                val raw = response.readRawBytes()
                if (raw.isEmpty() || raw.size > maxImageBytes) null else raw
            }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            null
        } ?: return null
        val bitmap = withContext(Dispatchers.Default) {
            runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
        } ?: return null
        cacheMutex.withLock {
            cache.remove(trimmed)
            if (cache.size >= maxCacheEntries) cache.keys.firstOrNull()?.let(cache::remove)
            cache[trimmed] = bitmap
        }
        return bitmap
    }
}
