@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.github.lswlc33.zeehocoui.platform

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.posix.*

internal data class IosMeterEndpoint(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val transport: String,
)

internal data class IosMeterTcpReply(
    val ok: Boolean,
    val text: String = "",
    val error: String = "",
)

/**
 * iOS local-network P2P / Wi-Fi Direct equivalent client for Zeeho instruments.
 * Because iOS does not expose Android's WifiP2pManager API, this client connects over the
 * vehicle's local Wi-Fi hotspot / LAN (default 192.168.0.1 / 192.168.49.1) using non-blocking
 * POSIX TCP sockets compatible with MeterOtaWire (TCP 10950) and instrument control endpoints.
 */
internal object IosMeterNetworkClient {
    const val DEFAULT_OTA_PORT = 10950
    const val DEFAULT_PXC_PORT = 10930
    private val CANDIDATE_HOSTS = listOf("192.168.0.1", "192.168.49.1", "192.168.1.1")

    suspend fun discoverMeters(): List<IosMeterEndpoint> = withContext(Dispatchers.IO) {
        val found = mutableListOf<IosMeterEndpoint>()
        for (host in CANDIDATE_HOSTS) {
            if (probeTcpPort(host, DEFAULT_OTA_PORT, timeoutMs = 450)) {
                found.add(
                    IosMeterEndpoint(
                        id = "$host:$DEFAULT_OTA_PORT",
                        name = "Zeeho Meter ($host)",
                        host = host,
                        port = DEFAULT_OTA_PORT,
                        transport = "wifi_lan",
                    )
                )
            } else if (probeTcpPort(host, DEFAULT_PXC_PORT, timeoutMs = 350)) {
                found.add(
                    IosMeterEndpoint(
                        id = "$host:$DEFAULT_PXC_PORT",
                        name = "Zeeho Instrument ($host)",
                        host = host,
                        port = DEFAULT_PXC_PORT,
                        transport = "wifi_lan",
                    )
                )
            }
        }
        found
    }

    suspend fun exchangeText(
        host: String,
        port: Int = DEFAULT_OTA_PORT,
        command: String,
        timeoutMs: Int = 3_000,
    ): IosMeterTcpReply = withContext(Dispatchers.IO) {
        val fd = openConnectedSocket(host, port, timeoutMs)
            ?: return@withContext IosMeterTcpReply(ok = false, error = "CONNECT_FAILED")
        try {
            val payload = (if (command.endsWith("\n")) command else "$command\n").encodeToByteArray()
            if (!writeAll(fd, payload, timeoutMs)) {
                return@withContext IosMeterTcpReply(ok = false, error = "WRITE_FAILED")
            }
            val reply = readAvailable(fd, timeoutMs, maxBytes = 8192)
            IosMeterTcpReply(ok = true, text = reply.decodeToString().trim())
        } finally {
            close(fd)
        }
    }

    suspend fun sendBinary(
        host: String,
        port: Int = DEFAULT_OTA_PORT,
        headerLine: String?,
        data: ByteArray,
        timeoutMs: Int = 15_000,
        onProgress: (Int) -> Unit = {},
    ): IosMeterTcpReply = withContext(Dispatchers.IO) {
        val fd = openConnectedSocket(host, port, timeoutMs.coerceAtMost(5_000))
            ?: return@withContext IosMeterTcpReply(ok = false, error = "CONNECT_FAILED")
        try {
            if (!headerLine.isNullOrBlank()) {
                val hdr = (if (headerLine.endsWith("\n")) headerLine else "$headerLine\n").encodeToByteArray()
                if (!writeAll(fd, hdr, 3_000)) {
                    return@withContext IosMeterTcpReply(ok = false, error = "HEADER_WRITE_FAILED")
                }
            }
            val chunkSize = 8192
            var offset = 0
            while (offset < data.size) {
                val end = (offset + chunkSize).coerceAtMost(data.size)
                val slice = data.copyOfRange(offset, end)
                if (!writeAll(fd, slice, timeoutMs)) {
                    return@withContext IosMeterTcpReply(ok = false, error = "DATA_WRITE_FAILED")
                }
                offset = end
                val pct = if (data.isEmpty()) 100 else ((offset * 100L) / data.size).toInt().coerceIn(0, 100)
                onProgress(pct)
            }
            val reply = readAvailable(fd, 3_000, maxBytes = 4096)
            IosMeterTcpReply(ok = true, text = reply.decodeToString().trim())
        } finally {
            close(fd)
        }
    }

    private fun probeTcpPort(host: String, port: Int, timeoutMs: Int): Boolean {
        val fd = openConnectedSocket(host, port, timeoutMs) ?: return false
        close(fd)
        return true
    }

    private fun openConnectedSocket(host: String, port: Int, timeoutMs: Int): Int? = memScoped {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return null
        val flags = fcntl(fd, F_GETFL, 0)
        if (flags >= 0) fcntl(fd, F_SETFL, flags or O_NONBLOCK)

        val addr = alloc<sockaddr_in>()
        memset(addr.ptr, 0, sizeOf<sockaddr_in>().convert())
        addr.sin_family = AF_INET.convert()
        addr.sin_port = htons(port.toUShort())
        val ipv4 = parseIpv4NetworkOrder(host)
        if (ipv4 == null) {
            close(fd)
            return null
        }
        addr.sin_addr.s_addr = ipv4

        val rc = connect(fd, addr.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
        if (rc == 0) return fd
        if (errno != EINPROGRESS) {
            close(fd)
            return null
        }

        val pfd = alloc<pollfd>()
        pfd.fd = fd
        pfd.events = POLLOUT.convert()
        val ready = poll(pfd.ptr, 1u, timeoutMs)
        if (ready <= 0) {
            close(fd)
            return null
        }
        val soErr = alloc<IntVar>()
        val errLen = alloc<socklen_tVar>()
        errLen.value = sizeOf<IntVar>().convert()
        if (getsockopt(fd, SOL_SOCKET, SO_ERROR, soErr.ptr, errLen.ptr) != 0 || soErr.value != 0) {
            close(fd)
            return null
        }
        fd
    }

    private fun writeAll(fd: Int, bytes: ByteArray, timeoutMs: Int): Boolean = memScoped {
        var sent = 0
        bytes.usePinned { pinned ->
            while (sent < bytes.size) {
                val pfd = alloc<pollfd>()
                pfd.fd = fd
                pfd.events = POLLOUT.convert()
                if (poll(pfd.ptr, 1u, timeoutMs) <= 0) return false
                val n = send(fd, pinned.addressOf(sent), (bytes.size - sent).convert(), 0)
                if (n <= 0) return false
                sent += n.toInt()
            }
        }
        true
    }

    private fun readAvailable(fd: Int, timeoutMs: Int, maxBytes: Int): ByteArray = memScoped {
        val pfd = alloc<pollfd>()
        pfd.fd = fd
        pfd.events = POLLIN.convert()
        if (poll(pfd.ptr, 1u, timeoutMs) <= 0) return ByteArray(0)
        val buf = ByteArray(maxBytes)
        val n = buf.usePinned { pinned ->
            recv(fd, pinned.addressOf(0), maxBytes.convert(), 0)
        }
        if (n <= 0) ByteArray(0) else buf.copyOf(n.toInt())
    }

    private fun parseIpv4NetworkOrder(host: String): UInt? {
        val parts = host.trim().split('.')
        if (parts.size != 4) return null
        val octets = parts.map { it.toIntOrNull()?.takeIf { v -> v in 0..255 } ?: return null }
        return (octets[0] or (octets[1] shl 8) or (octets[2] shl 16) or (octets[3] shl 24)).toUInt()
    }

    private fun htons(v: UShort): UShort {
        val x = v.toInt()
        return (((x and 0xFF) shl 8) or ((x ushr 8) and 0xFF)).toUShort()
    }
}
