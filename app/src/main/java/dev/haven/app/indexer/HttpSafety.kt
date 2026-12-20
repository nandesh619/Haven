package dev.haven.app.indexer

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shared HTTP safety helpers used by Prowlarr, Torznab and native Cardigann clients.
 * Enforces HTTP/HTTPS schemes, origin-checked redirects (no credential leaks or HTTPS
 * downgrades) and streaming response-size limits.
 */
object HttpSafety {
    const val DEFAULT_MAX_REDIRECTS = 5

    fun requireHttpScheme(url: URL) {
        val protocol = url.protocol.lowercase()
        require(protocol == "http" || protocol == "https") {
            "Only HTTP and HTTPS URLs are allowed (got $protocol)."
        }
    }

    fun effectivePort(url: URL): Int = when {
        url.port != -1 -> url.port
        url.protocol.equals("https", ignoreCase = true) -> 443
        url.protocol.equals("http", ignoreCase = true) -> 80
        else -> -1
    }

    /** Preserve auth headers only when scheme, host and effective port all match. */
    fun shouldPreserveAuthHeader(from: URL, to: URL): Boolean =
        from.protocol.equals(to.protocol, ignoreCase = true) &&
            from.host.equals(to.host, ignoreCase = true) &&
            effectivePort(from) == effectivePort(to)

    fun readBoundedBytes(input: InputStream, maxBytes: Int, label: String = "Response"): ByteArray {
        require(maxBytes > 0) { "maxBytes must be positive." }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "$label exceeds the safety limit ($maxBytes bytes)." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    fun copyBoundedToFile(
        input: InputStream,
        destination: File,
        maxBytes: Long,
        label: String = "Download"
    ): Long {
        require(maxBytes > 0L) { "maxBytes must be positive." }
        var total = 0L
        try {
            destination.outputStream().buffered().use { output ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "$label exceeds the safety limit ($maxBytes bytes)." }
                    output.write(buffer, 0, count)
                }
            }
            return total
        } catch (error: Throwable) {
            runCatching { destination.delete() }
            throw error
        }
    }

    data class SafeConnection(val connection: HttpURLConnection, val finalUrl: URL)

    /**
     * Opens [initialUrl], manually following redirects up to [maxRedirects] while verifying
     * every hop uses HTTP/HTTPS and dropping [authHeaders] if the origin changes.
     * Caller is responsible for disconnecting [SafeConnection.connection].
     */
    fun openWithSafeRedirects(
        initialUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        headers: Map<String, String> = emptyMap(),
        authHeaders: Map<String, String> = emptyMap(),
        maxRedirects: Int = DEFAULT_MAX_REDIRECTS
    ): SafeConnection {
        var current = URL(initialUrl)
        requireHttpScheme(current)
        var sendAuth = authHeaders.isNotEmpty()
        val original = current

        for (attempt in 0..maxRedirects) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                this.connectTimeout = connectTimeoutMs
                this.readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                requestMethod = "GET"
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
                if (sendAuth) {
                    authHeaders.forEach { (key, value) -> setRequestProperty(key, value) }
                }
            }
            val code = try {
                connection.responseCode
            } catch (error: Throwable) {
                connection.disconnect()
                throw error
            }
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect (HTTP $code) did not include a Location header.")
                }
                if (attempt == maxRedirects) {
                    throw IllegalStateException("Too many redirects (limit: $maxRedirects).")
                }
                val next = URL(current, location)
                requireHttpScheme(next)
                if (!shouldPreserveAuthHeader(original, next) || !shouldPreserveAuthHeader(current, next)) {
                    sendAuth = false
                }
                current = next
                continue
            }
            return SafeConnection(connection, current)
        }
        throw IllegalStateException("Redirect handling failed.")
    }
}
