package dev.haven.app.indexer

import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors

data class FixtureRequest(val path: String, val headers: Map<String, String>)
data class FixtureResponse(
    val status: Int,
    val body: String = "",
    val headers: Map<String, String> = emptyMap()
)

/** Minimal pure-Java HTTP/1.1 test server that works on the Android unit-test classpath. */
class LocalHttpFixture(
    private val handler: (FixtureRequest) -> FixtureResponse
) : Closeable {
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool()
    val port: Int get() = serverSocket.localPort
    val baseUrl: String get() = "http://127.0.0.1:$port"

    init {
        pool.execute {
            while (!serverSocket.isClosed) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                pool.execute {
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                        val requestLine = reader.readLine() ?: return@use
                        val path = requestLine.split(' ').getOrNull(1) ?: "/"
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                            }
                        }
                        val response = handler(FixtureRequest(path, headers))
                        val bodyBytes = response.body.toByteArray(Charsets.UTF_8)
                        val reason = when (response.status) {
                            200 -> "OK"
                            302 -> "Found"
                            404 -> "Not Found"
                            else -> "Status"
                        }
                        val out = s.getOutputStream()
                        val headerText = buildString {
                            append("HTTP/1.1 ${response.status} $reason\r\n")
                            response.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                            append("Content-Length: ${bodyBytes.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headerText.toByteArray(Charsets.UTF_8))
                        out.write(bodyBytes)
                        out.flush()
                    }
                }
            }
        }
    }

    override fun close() {
        runCatching { serverSocket.close() }
        pool.shutdownNow()
    }
}
