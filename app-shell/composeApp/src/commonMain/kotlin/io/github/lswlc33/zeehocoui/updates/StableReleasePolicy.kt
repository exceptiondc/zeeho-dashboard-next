package io.github.lswlc33.zeehocoui.updates

import io.ktor.http.Url
import io.ktor.http.URLProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One published 正式版 record read from the artifact repository's app/version-ios.json. */
public data class StableReleaseRecord(
    val versionCode: Long,
    val versionName: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val notes: String,
) {
    override fun toString(): String = "StableReleaseRecord(versionCode=$versionCode,bytes=$sizeBytes,redacted)"
}

/**
 * 正式通道的更新源是产物仓库 zeeho-3d-models 的 app/version-ios.json，而不是 GitHub Releases：
 * GitHub 只承载测试通道，正式版必须能在产物仓库离线核对（清单 + IPA + SHA-256 + 大小）。
 * 清单无效就是“检查失败”，不会被当成“已是最新”。
 */
public object StableReleasePolicy {
    public const val PACKAGE_NAME: String = "io.github.lswlc33.zeehocoui.ios"
    public const val SCHEMA: Int = 1
    public val MANIFESTS: List<String> = listOf(
        "https://raw.githubusercontent.com/lswlc33/zeeho-3d-models/main/app/version-ios.json",
        "https://lswlc33.github.io/zeeho-3d-models/app/version-ios.json",
        "https://cdn.jsdelivr.net/gh/lswlc33/zeeho-3d-models@main/app/version-ios.json",
    )

    private const val MAX_BODY_CHARS = 64 * 1024
    private const val MAX_NOTES_CHARS = 16 * 1024
    private const val MAX_URL_CHARS = 1024
    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val MAX_VERSION_CODE = 2_100_000_000L
    private val versionNamePattern = Regex("^[0-9][A-Za-z0-9._+-]{0,39}$")
    private val digestPattern = Regex("^[a-fA-F0-9]{64}$")
    private val hosts = setOf("lswlc33.github.io", "raw.githubusercontent.com", "cdn.jsdelivr.net")

    public fun parse(body: String): StableReleaseRecord? {
        require(body.length <= MAX_BODY_CHARS) { "STABLE_MANIFEST_LIMIT" }
        val record = try { Json.parseToJsonElement(body) as? JsonObject } catch (_: Exception) { null } ?: return null
        if (record.long("schema") != SCHEMA.toLong()) return null
        if (record.string("platform") != "ios" || record.string("channel") != "release") return null
        if (record.string("packageName") != PACKAGE_NAME) return null
        val code = record.long("versionCode")?.takeIf { it in 1..MAX_VERSION_CODE } ?: return null
        val name = record.string("versionName")?.takeIf { versionNamePattern.matches(it) } ?: return null
        val url = record.string("url")?.let(::httpsIpaUrl) ?: return null
        val sha256 = record.string("sha256")?.takeIf { digestPattern.matches(it) }?.lowercase() ?: return null
        val size = record.long("size")?.takeIf { it in 1..MAX_BYTES } ?: return null
        val notes = record.string("notes")?.takeIf { it.length <= MAX_NOTES_CHARS } ?: return null
        return StableReleaseRecord(code, name, url, sha256, size, notes)
    }

    /** A stable install only moves forward; an equal build is "already latest". */
    public fun isNewer(record: StableReleaseRecord, currentVersionCode: Long): Boolean =
        currentVersionCode in 1..MAX_VERSION_CODE && record.versionCode > currentVersionCode

    private fun httpsIpaUrl(raw: String): String? {
        if (raw.length > MAX_URL_CHARS) return null
        val target = runCatching { Url(raw) }.getOrNull() ?: return null
        if (target.protocol != URLProtocol.HTTPS) return null
        if (target.port != 443 || target.host !in hosts) return null
        if (!target.user.isNullOrEmpty() || !target.password.isNullOrEmpty()) return null
        if (target.fragment.isNotEmpty() || target.parameters.names().isNotEmpty()) return null
        if (!target.encodedPath.endsWith(".ipa")) return null
        return raw
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull()
}
