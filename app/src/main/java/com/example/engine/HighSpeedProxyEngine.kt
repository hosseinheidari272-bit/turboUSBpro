package com.example.engine

import com.example.model.ConnectionMode
import com.example.model.ProxyTelemetry
import com.example.model.SpeedGear
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class ProxyHealthInfo(
    val version: String = HighSpeedProxyEngine.ENGINE_VERSION,
    val mode: String = "FAIR_SHARE",
    val scenario: String = "PHONE_VPN",
    val phoneVpn: Boolean = false,
)

data class ParsedHttpRequest(
    val isConnect: Boolean,
    val isHealthCheck: Boolean,
    val method: String,
    val host: String,
    val port: Int,
    val rewrittenRequestBytes: ByteArray,
    val leftoverBodyBytes: ByteArray,
)

data class ParsedSocks5Request(
    val host: String,
    val port: Int,
)

object HttpProxyParser {
    private const val MAX_HEADER_BYTES = 65_536
    const val HEALTH_PATH = "/__turbousb_health"

    fun readAndParse(input: InputStream): ParsedHttpRequest? {
        val buffer = ByteArray(8192)
        val collected = ByteArrayOutputStream()
        var headerEndIndex = -1
        var delimiterLength = 4

        while (collected.size() < MAX_HEADER_BYTES) {
            val remaining = MAX_HEADER_BYTES - collected.size()
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            collected.write(buffer, 0, read)
            val bytes = collected.toByteArray()
            val crlfIdx = findSequence(
                bytes,
                byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte()),
            )
            if (crlfIdx >= 0) {
                headerEndIndex = crlfIdx
                delimiterLength = 4
                break
            }
            val lfIdx = findSequence(bytes, byteArrayOf('\n'.code.toByte(), '\n'.code.toByte()))
            if (lfIdx >= 0) {
                headerEndIndex = lfIdx
                delimiterLength = 2
                break
            }
        }

        if (headerEndIndex < 0) return null
        val allBytes = collected.toByteArray()
        val headerText = String(allBytes, 0, headerEndIndex, StandardCharsets.ISO_8859_1)
        val bodyStart = headerEndIndex + delimiterLength
        val leftover = if (bodyStart < allBytes.size) {
            allBytes.copyOfRange(bodyStart, allBytes.size)
        } else {
            ByteArray(0)
        }

        return parseHeaderBlock(headerText, leftover)
    }

    fun parseHeaderBlock(headerText: String, leftover: ByteArray = ByteArray(0)): ParsedHttpRequest? {
        val normalizedLines = headerText.replace("\r\n", "\n").split('\n')
        val requestLine = normalizedLines.firstOrNull()?.trim().orEmpty()
        if (requestLine.isEmpty()) return null

        val parts = requestLine.split(' ').filter { it.isNotEmpty() }
        if (parts.size < 3) return null

        val method = parts[0].uppercase()
        val target = parts[1]
        val version = parts[2]
        if (!version.startsWith("HTTP/", ignoreCase = true)) return null

        // Built-in instant local healthcheck endpoint
        if ((method == "GET" || method == "HEAD") && isHealthCheckTarget(target)) {
            return ParsedHttpRequest(
                isConnect = false,
                isHealthCheck = true,
                method = method,
                host = "turbousb.local",
                port = 80,
                rewrittenRequestBytes = ByteArray(0),
                leftoverBodyBytes = ByteArray(0),
            )
        }

        if (method == "CONNECT") {
            val (host, port) = parseHostPort(target, defaultPort = 443) ?: return null
            return ParsedHttpRequest(
                isConnect = true,
                isHealthCheck = false,
                method = method,
                host = host,
                port = port,
                rewrittenRequestBytes = ByteArray(0),
                leftoverBodyBytes = leftover,
            )
        }

        val headerLines = normalizedLines.drop(1)
        var hostHeader: String? = null
        var hasConnectionHeader = false
        var proxyConnectionValue: String? = null
        val filteredHeaders = mutableListOf<String>()

        for (line in headerLines) {
            if (line.isBlank()) continue
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                val name = line.substring(0, colonIdx).trim()
                val value = line.substring(colonIdx + 1).trim()
                if (name.equals("Host", ignoreCase = true)) {
                    hostHeader = value
                } else if (name.equals("Connection", ignoreCase = true)) {
                    hasConnectionHeader = true
                } else if (name.equals("Proxy-Connection", ignoreCase = true)) {
                    proxyConnectionValue = value
                    continue
                } else if (name.equals("Proxy-Authorization", ignoreCase = true)) {
                    continue
                }
            }
            filteredHeaders.add(line)
        }

        if (!hasConnectionHeader && !proxyConnectionValue.isNullOrBlank()) {
            filteredHeaders.add("Connection: $proxyConnectionValue")
        }

        val (host, port, relativeTarget) = resolveHttpTarget(target, hostHeader) ?: return null
        val hasHostHeader = filteredHeaders.any { it.startsWith("Host:", ignoreCase = true) }
        val rebuilt = StringBuilder()
        rebuilt.append(method).append(' ').append(relativeTarget).append(' ').append(version).append("\r\n")
        if (!hasHostHeader) {
            val formattedHost = if (port == 80) host else "$host:$port"
            rebuilt.append("Host: ").append(formattedHost).append("\r\n")
        }
        for (header in filteredHeaders) {
            rebuilt.append(header).append("\r\n")
        }
        rebuilt.append("\r\n")

        return ParsedHttpRequest(
            isConnect = false,
            isHealthCheck = false,
            method = method,
            host = host,
            port = port,
            rewrittenRequestBytes = rebuilt.toString().toByteArray(StandardCharsets.ISO_8859_1),
            leftoverBodyBytes = leftover,
        )
    }

    private fun isHealthCheckTarget(target: String): Boolean {
        val clean = target.substringBefore('?')
        if (clean == HEALTH_PATH) return true
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            val uri = runCatching { URI(clean) }.getOrNull() ?: return false
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.rawPath.orEmpty()
            return path == HEALTH_PATH &&
                (host == "turbousb.local" || host == "127.0.0.1" || host == "localhost")
        }
        return false
    }

    private fun resolveHttpTarget(target: String, hostHeader: String?): Triple<String, Int, String>? {
        return if (target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)) {
            val uri = try {
                URI(target)
            } catch (_: Exception) {
                return null
            }
            val host = uri.host ?: return null
            val defaultPort = if (target.startsWith("https://", ignoreCase = true)) 443 else 80
            val port = if (uri.port > 0) uri.port else defaultPort
            val path = buildString {
                append(if (uri.rawPath.isNullOrEmpty()) "/" else uri.rawPath)
                if (!uri.rawQuery.isNullOrEmpty()) {
                    append('?').append(uri.rawQuery)
                }
            }
            Triple(host, port, path)
        } else {
            val rawHost = hostHeader ?: return null
            val (host, port) = parseHostPort(rawHost, defaultPort = 80) ?: return null
            val path = if (target.startsWith("/")) target else "/$target"
            Triple(host, port, path)
        }
    }

    fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = authority.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("[")) {
            val closeBracket = trimmed.indexOf(']')
            if (closeBracket <= 1) return null
            val host = trimmed.substring(1, closeBracket)
            val rest = trimmed.substring(closeBracket + 1)
            val port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else {
                defaultPort
            }
            return host to port
        }
        val colonIdx = trimmed.lastIndexOf(':')
        return if (colonIdx > 0) {
            val host = trimmed.substring(0, colonIdx)
            val port = trimmed.substring(colonIdx + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            host to port
        } else {
            trimmed to defaultPort
        }
    }

    private fun findSequence(haystack: ByteArray, needle: ByteArray): Int {
        if (haystack.size < needle.size) return -1
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}

object Socks5Protocol {
    const val VERSION: Byte = 0x05
    const val METHOD_NO_AUTH: Byte = 0x00
    const val METHOD_NO_ACCEPTABLE: Byte = 0xFF.toByte()
    const val CMD_CONNECT: Byte = 0x01
    const val ATYP_IPV4: Byte = 0x01
    const val ATYP_DOMAIN: Byte = 0x03
    const val ATYP_IPV6: Byte = 0x04

    const val REP_SUCCEEDED: Byte = 0x00
    const val REP_GENERAL_FAILURE: Byte = 0x01
    const val REP_HOST_UNREACHABLE: Byte = 0x04
    const val REP_CONNECTION_REFUSED: Byte = 0x05
    const val REP_COMMAND_NOT_SUPPORTED: Byte = 0x07

    fun negotiateGreeting(input: InputStream, output: OutputStream): Boolean {
        val version = input.read()
        if (version != VERSION.toInt()) return false
        val nMethods = input.read()
        if (nMethods <= 0) return false
        val methods = readExact(input, nMethods)
        val supportsNoAuth = methods.any { it == METHOD_NO_AUTH }
        return if (supportsNoAuth) {
            output.write(byteArrayOf(VERSION, METHOD_NO_AUTH))
            output.flush()
            true
        } else {
            output.write(byteArrayOf(VERSION, METHOD_NO_ACCEPTABLE))
            output.flush()
            false
        }
    }

    fun readConnectRequest(input: InputStream): ParsedSocks5Request? {
        val header = readExact(input, 4)
        if (header[0] != VERSION || header[1] != CMD_CONNECT) {
            return null
        }
        val host = when (header[3]) {
            ATYP_IPV4 -> {
                val addrBytes = readExact(input, 4)
                InetAddress.getByAddress(addrBytes).hostAddress ?: return null
            }
            ATYP_DOMAIN -> {
                val length = input.read()
                if (length <= 0) return null
                val domainBytes = readExact(input, length)
                String(domainBytes, StandardCharsets.UTF_8)
            }
            ATYP_IPV6 -> {
                val addrBytes = readExact(input, 16)
                InetAddress.getByAddress(addrBytes).hostAddress ?: return null
            }
            else -> return null
        }
        val portBytes = readExact(input, 2)
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
        if (port !in 1..65535) return null
        return ParsedSocks5Request(host = host, port = port)
    }

    fun successReply(): ByteArray = byteArrayOf(
        VERSION,
        REP_SUCCEEDED,
        0x00,
        ATYP_IPV4,
        0, 0, 0, 0,
        0, 0,
    )

    fun failureReply(replyCode: Byte = REP_CONNECTION_REFUSED): ByteArray = byteArrayOf(
        VERSION,
        replyCode,
        0x00,
        ATYP_IPV4,
        0, 0, 0, 0,
        0, 0,
    )

    fun mapConnectErrorToReplyCode(error: Throwable): Byte = when (error) {
        is UnknownHostException, is NoRouteToHostException -> REP_HOST_UNREACHABLE
        is ConnectException -> REP_CONNECTION_REFUSED
        else -> REP_GENERAL_FAILURE
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val result = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(result, offset, count - offset)
            if (read < 0) throw EOFException("Unexpected EOF while reading SOCKS5 frame")
            offset += read
        }
        return result
    }
}

class HighSpeedProxyEngine(
    private val httpPort: Int = DEFAULT_HTTP_PORT,
    private val socksPort: Int = DEFAULT_SOCKS_PORT,
    private val udpRelayPort: Int = DEFAULT_UDP_RELAY_PORT,
    private val enableLegacyMirror: Boolean = true,
    private val logBuffer: DiagnosticLogBuffer = DiagnosticLogBuffer(),
    private val healthInfoProvider: () -> ProxyHealthInfo = { ProxyHealthInfo() },
    private val upstreamSocketFactory: (String, Int) -> Socket = { host, port ->
        Socket().apply {
            configureHighThroughputSocket(this)
            connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        }
    },
) {
    private val lifecycleLock = Any()
    private val running = AtomicBoolean(false)
    private val chainedTunnelMode = AtomicBoolean(false)
    private val currentMode = AtomicReference(ConnectionMode.FAIR_SHARE)
    private val activeConnections = AtomicInteger(0)
    private val activeUdpSessions = AtomicInteger(0)
    private val totalConnections = AtomicLong(0L)
    private val relayedBytes = AtomicLong(0L)
    private val trackedSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val streamSemaphore = Semaphore(MAX_CONCURRENT_STREAMS)

    val adaptiveGovernor: AdaptiveSpeedGovernor = AdaptiveSpeedGovernor()
    @Volatile
    var onSpeedGearChanged: ((SpeedGear) -> Unit)? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val elasticIoDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_STREAMS)

    private var scope: CoroutineScope? = null
    private var httpServerSocket: ServerSocket? = null
    private var socksServerSocket: ServerSocket? = null
    private var udpServerSocket: ServerSocket? = null
    private var legacyHttpServerSocket: ServerSocket? = null
    private var actualHttpPort: Int = httpPort
    private var actualSocksPort: Int = socksPort
    private var actualUdpRelayPort: Int = udpRelayPort
    private var actualLegacyPort: Int = 0

    private val _telemetry = MutableStateFlow(
        ProxyTelemetry(
            isRunning = false,
            httpPort = httpPort,
            socksPort = socksPort,
            udpRelayPort = udpRelayPort,
            legacyMirrorPort = 0,
            bufferBytes = SOCKET_BUFFER_BYTES,
            copyChunkBytes = RELAY_BUFFER_BYTES,
            chainedTunnelOptimized = false,
            speedGear = SpeedGear.CRUISE,
        ),
    )
    val telemetry: StateFlow<ProxyTelemetry> = _telemetry.asStateFlow()

    val currentHttpPort: Int
        get() = actualHttpPort

    val currentSocksPort: Int
        get() = actualSocksPort

    val currentUdpRelayPort: Int
        get() = actualUdpRelayPort

    val currentLegacyPort: Int
        get() = actualLegacyPort

    fun setConnectionMode(mode: ConnectionMode) {
        currentMode.set(mode)
        val prev = adaptiveGovernor.currentGear
        val next = adaptiveGovernor.applyModeFloor(mode)
        if (next != prev) {
            onSpeedGearChanged?.invoke(next)
            logBuffer.add("Adaptive Speed Gear -> ${next.name} (chunk=${next.copyChunkBytes / 1024}KB, buf=${next.socketBufferBytes / 1024}KB)")
        }
        publishTelemetry()
    }

    fun setChainedTunnelMode(enabled: Boolean) {
        val changed = chainedTunnelMode.getAndSet(enabled) != enabled
        if (changed) {
            logBuffer.add(
                if (enabled) {
                    "Chained-Tunnel Optimization ON (infinite idle timeout for Double-VPN)"
                } else {
                    "Chained-Tunnel Optimization OFF"
                },
            )
            publishTelemetry()
        }
    }

    fun isChainedTunnelMode(): Boolean = chainedTunnelMode.get()

    fun start() = synchronized(lifecycleLock) {
        if (!running.compareAndSet(false, true)) return@synchronized
        val engineScope = CoroutineScope(SupervisorJob() + elasticIoDispatcher)
        scope = engineScope

        try {
            val initialGear = adaptiveGovernor.reset(currentMode.get())
            onSpeedGearChanged?.invoke(initialGear)

            val httpServer = createServerSocket(httpPort)
            val socksServer = createServerSocket(socksPort)
            val udpServer = createServerSocket(udpRelayPort)
            httpServerSocket = httpServer
            socksServerSocket = socksServer
            udpServerSocket = udpServer
            actualHttpPort = httpServer.localPort
            actualSocksPort = socksServer.localPort
            actualUdpRelayPort = udpServer.localPort

            // Optional legacy port 8080 mirror ONLY when default ports are used and 8080 is free
            val legacyServer = if (enableLegacyMirror && httpPort == DEFAULT_HTTP_PORT && actualHttpPort != LEGACY_HTTP_PORT) {
                runCatching { createServerSocket(LEGACY_HTTP_PORT) }.getOrNull()
            } else {
                null
            }
            legacyHttpServerSocket = legacyServer
            actualLegacyPort = legacyServer?.localPort ?: 0

            val legacyNote = if (actualLegacyPort > 0) ", legacy mirror :$actualLegacyPort" else ""
            logBuffer.add(
                "Engine v$ENGINE_VERSION started (HTTP :$actualHttpPort, SOCKS5 :$actualSocksPort, UDP-Mux :$actualUdpRelayPort$legacyNote, gear=${initialGear.name})",
            )
            publishTelemetry()

            engineScope.launch { acceptLoop(httpServer, isSocks = false) }
            engineScope.launch { acceptLoop(socksServer, isSocks = true) }
            engineScope.launch { acceptUdpLoop(udpServer) }
            if (legacyServer != null) {
                engineScope.launch { acceptLoop(legacyServer, isSocks = false) }
            }
            engineScope.launch { telemetryPulseLoop() }
        } catch (ex: Exception) {
            logBuffer.add("Engine start failed: ${ex.message}")
            stopInternal()
            throw ex
        }
    }

    fun stop() = synchronized(lifecycleLock) {
        stopInternal()
    }

    private fun stopInternal() {
        val wasRunning = running.getAndSet(false)
        val hadScope = scope != null
        if (!wasRunning && !hadScope && httpServerSocket == null && socksServerSocket == null && udpServerSocket == null) return

        runCatching { httpServerSocket?.close() }
        runCatching { socksServerSocket?.close() }
        runCatching { udpServerSocket?.close() }
        runCatching { legacyHttpServerSocket?.close() }
        httpServerSocket = null
        socksServerSocket = null
        udpServerSocket = null
        legacyHttpServerSocket = null
        actualLegacyPort = 0

        trackedSockets.forEach { sock ->
            runCatching { sock.close() }
        }
        trackedSockets.clear()

        scope?.cancel()
        scope = null

        activeConnections.set(0)
        activeUdpSessions.set(0)
        adaptiveGovernor.reset(ConnectionMode.IDLE)
        publishTelemetry()
        logBuffer.add("Engine v$ENGINE_VERSION stopped and all TCP+UDP sockets released cleanly")
    }

    fun resetSessionCounters() {
        relayedBytes.set(0L)
        totalConnections.set(0L)
        adaptiveGovernor.reset(currentMode.get())
        publishTelemetry()
    }

    private fun createServerSocket(port: Int): ServerSocket {
        var lastError: java.io.IOException? = null
        repeat(4) { attempt ->
            val ss = ServerSocket()
            try {
                ss.reuseAddress = true
                ss.receiveBufferSize = adaptiveGovernor.currentGear.socketBufferBytes
                ss.bind(InetSocketAddress("0.0.0.0", port), SERVER_BACKLOG)
                return ss
            } catch (ex: java.net.BindException) {
                runCatching { ss.close() }
                lastError = ex
                if (attempt < 3) {
                    runCatching { Thread.sleep(25L * (attempt + 1)) }
                }
            } catch (ex: java.io.IOException) {
                runCatching { ss.close() }
                throw ex
            }
        }
        throw lastError ?: java.net.BindException("Failed to bind port $port")
    }

    private suspend fun telemetryPulseLoop() {
        val currentScope = scope ?: return
        while (running.get() && currentScope.isActive) {
            delay(TELEMETRY_PULSE_MS)
            val prevGear = adaptiveGovernor.currentGear
            val nextGear = adaptiveGovernor.sample(
                totalRelayedBytes = relayedBytes.get(),
                activeTcpStreams = activeConnections.get(),
                activeUdpSessions = activeUdpSessions.get(),
                mode = currentMode.get(),
                chainedTunnelMode = chainedTunnelMode.get(),
            )
            if (nextGear != prevGear) {
                onSpeedGearChanged?.invoke(nextGear)
                logBuffer.add(
                    "Adaptive Boost -> ${nextGear.name} (chunk=${nextGear.copyChunkBytes / 1024}KB, buf=${nextGear.socketBufferBytes / 1024}KB)",
                )
            }
            publishTelemetry()
        }
    }

    private suspend fun acceptLoop(serverSocket: ServerSocket, isSocks: Boolean) {
        val currentScope = scope ?: return
        while (running.get() && currentScope.isActive && !serverSocket.isClosed) {
            val client = try {
                serverSocket.accept()
            } catch (_: IOException) {
                break
            }

            val remoteAddr = client.inetAddress
            if (remoteAddr != null && !remoteAddr.isLoopbackAddress && !remoteAddr.isSiteLocalAddress) {
                runCatching { client.close() }
                continue
            }

            trackedSockets.add(client)
            currentScope.launch {
                streamSemaphore.acquire()
                try {
                    handleClient(client, isSocks)
                } finally {
                    streamSemaphore.release()
                }
            }
        }
    }

    private suspend fun acceptUdpLoop(serverSocket: ServerSocket) {
        val currentScope = scope ?: return
        val handler = UdpOverTcpClientHandler(
            runningFlag = running,
            activeUdpSessionsCounter = activeUdpSessions,
            relayedBytesCounter = relayedBytes,
            ioDispatcher = elasticIoDispatcher,
            onTelemetryChange = { publishTelemetry() },
        )
        while (running.get() && currentScope.isActive && !serverSocket.isClosed) {
            val client = try {
                serverSocket.accept()
            } catch (_: IOException) {
                break
            }
            val remoteAddr = client.inetAddress
            if (remoteAddr != null && !remoteAddr.isLoopbackAddress && !remoteAddr.isSiteLocalAddress) {
                runCatching { client.close() }
                continue
            }
            trackedSockets.add(client)
            currentScope.launch(elasticIoDispatcher) {
                try {
                    configureHighThroughputSocket(client, maxOf(adaptiveGovernor.currentGear.socketBufferBytes, 1_048_576))
                    handler.handleConnection(client, currentScope)
                } finally {
                    runCatching { client.close() }
                    trackedSockets.remove(client)
                }
            }
        }
    }

    private suspend fun handleClient(client: Socket, isSocks: Boolean) {
        activeConnections.incrementAndGet()
        totalConnections.incrementAndGet()
        publishTelemetry()

        var upstream: Socket? = null
        try {
            configureHighThroughputSocket(client, adaptiveGovernor.currentGear.socketBufferBytes)
            client.soTimeout = HANDSHAKE_TIMEOUT_MS

            upstream = if (isSocks) {
                handleSocks5Handshake(client)
            } else {
                handleHttpHandshake(client)
            }

            val target = upstream ?: return
            trackedSockets.add(target)

            // Mode 3 (Double-VPN): infinite timeout (0) so chained VPN tunnels never drop.
            // Mode 1/2: 180s idle timeout to keep downloads alive while reaping dead sockets.
            val relayTimeout = if (chainedTunnelMode.get()) 0 else STANDARD_RELAY_IDLE_TIMEOUT_MS
            runCatching { client.soTimeout = relayTimeout }
            runCatching { target.soTimeout = relayTimeout }
            runCatching { client.keepAlive = true }
            runCatching { target.keepAlive = true }
            runCatching { client.tcpNoDelay = true }
            runCatching { target.tcpNoDelay = true }

            relayBidirectionally(client, target)
        } catch (_: Exception) {
            // Normal client disconnect / timeout / reset
        } finally {
            runCatching { client.close() }
            upstream?.let { runCatching { it.close() } }
            trackedSockets.remove(client)
            upstream?.let { trackedSockets.remove(it) }
            activeConnections.decrementAndGet().coerceAtLeast(0)
            publishTelemetry()
        }
    }

    private fun handleHttpHandshake(client: Socket): Socket? {
        val input = client.getInputStream()
        val output = client.getOutputStream()
        val parsed = HttpProxyParser.readAndParse(input)
        if (parsed == null) {
            runCatching {
                output.write(BAD_REQUEST_RESPONSE)
                output.flush()
            }
            return null
        }

        if (parsed.isHealthCheck) {
            writeHealthResponse(output)
            return null
        }

        val upstream = try {
            upstreamSocketFactory(parsed.host, parsed.port)
        } catch (_: Exception) {
            runCatching {
                output.write(BAD_GATEWAY_RESPONSE)
                output.flush()
            }
            return null
        }
        configureHighThroughputSocket(upstream, adaptiveGovernor.currentGear.socketBufferBytes)

        if (parsed.isConnect) {
            output.write(CONNECT_OK_RESPONSE)
            output.flush()
            if (parsed.leftoverBodyBytes.isNotEmpty()) {
                val upOut = upstream.getOutputStream()
                upOut.write(parsed.leftoverBodyBytes)
                upOut.flush()
                relayedBytes.addAndGet(parsed.leftoverBodyBytes.size.toLong())
            }
        } else {
            val upOut = upstream.getOutputStream()
            upOut.write(parsed.rewrittenRequestBytes)
            if (parsed.leftoverBodyBytes.isNotEmpty()) {
                upOut.write(parsed.leftoverBodyBytes)
                relayedBytes.addAndGet(parsed.leftoverBodyBytes.size.toLong())
            }
            upOut.flush()
        }
        return upstream
    }

    private fun writeHealthResponse(output: OutputStream) {
        val info = runCatching { healthInfoProvider() }.getOrDefault(ProxyHealthInfo())
        val gear = adaptiveGovernor.currentGear
        val json = buildString {
            append("{\"ok\":true")
            append(",\"version\":\"").append(escapeJson(info.version)).append("\"")
            append(",\"mode\":\"").append(escapeJson(info.mode)).append("\"")
            append(",\"scenario\":\"").append(escapeJson(info.scenario)).append("\"")
            append(",\"phoneVpn\":").append(info.phoneVpn)
            append(",\"httpPort\":").append(actualHttpPort)
            append(",\"socksPort\":").append(actualSocksPort)
            append(",\"udpPort\":").append(actualUdpRelayPort)
            append(",\"activeUdpSessions\":").append(activeUdpSessions.get().coerceAtLeast(0))
            append(",\"gear\":\"").append(gear.name).append("\"")
            append(",\"gearLevel\":").append(gear.level)
            append(",\"chunkKb\":").append(gear.copyChunkBytes / 1024)
            append(",\"bufKb\":").append(gear.socketBufferBytes / 1024)
            append("}")
        }
        val bodyBytes = json.toByteArray(StandardCharsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.ISO_8859_1)

        output.write(response)
        output.write(bodyBytes)
        output.flush()
    }

    private fun escapeJson(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun handleSocks5Handshake(client: Socket): Socket? {
        val input = client.getInputStream()
        val output = client.getOutputStream()
        if (!Socks5Protocol.negotiateGreeting(input, output)) return null

        val req = Socks5Protocol.readConnectRequest(input)
        if (req == null) {
            runCatching {
                output.write(Socks5Protocol.failureReply(Socks5Protocol.REP_COMMAND_NOT_SUPPORTED))
                output.flush()
            }
            return null
        }

        val upstream = try {
            upstreamSocketFactory(req.host, req.port)
        } catch (ex: Exception) {
            val code = Socks5Protocol.mapConnectErrorToReplyCode(ex)
            runCatching {
                output.write(Socks5Protocol.failureReply(code))
                output.flush()
            }
            return null
        }
        configureHighThroughputSocket(upstream, adaptiveGovernor.currentGear.socketBufferBytes)
        output.write(Socks5Protocol.successReply())
        output.flush()
        return upstream
    }

    private suspend fun relayBidirectionally(client: Socket, upstream: Socket) = coroutineScope {
        val clientToUp: Job = async(elasticIoDispatcher) {
            pipeStream(
                input = client.getInputStream(),
                output = upstream.getOutputStream(),
                onHalfClose = { runCatching { upstream.shutdownOutput() } },
            )
        }
        val upToClient: Job = async(elasticIoDispatcher) {
            pipeStream(
                input = upstream.getInputStream(),
                output = client.getOutputStream(),
                onHalfClose = { runCatching { client.shutdownOutput() } },
            )
        }
        clientToUp.join()
        upToClient.join()
    }

    private fun pipeStream(
        input: InputStream,
        output: OutputStream,
        onHalfClose: () -> Unit,
    ) {
        var buffer = ByteArray(adaptiveGovernor.currentGear.copyChunkBytes)
        try {
            while (running.get()) {
                val targetChunk = adaptiveGovernor.currentGear.copyChunkBytes
                if (targetChunk > buffer.size) {
                    buffer = ByteArray(targetChunk)
                }
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) {
                    output.write(buffer, 0, read)
                    output.flush()
                    relayedBytes.addAndGet(read.toLong())
                }
            }
        } catch (_: SocketTimeoutException) {
            // Idle timeout expired
        } catch (_: IOException) {
            // Stream closed or reset
        } finally {
            onHalfClose()
        }
    }

    private fun publishTelemetry() {
        val gear = adaptiveGovernor.currentGear
        _telemetry.value = ProxyTelemetry(
            isRunning = running.get(),
            httpPort = actualHttpPort,
            socksPort = actualSocksPort,
            udpRelayPort = actualUdpRelayPort,
            legacyMirrorPort = actualLegacyPort,
            bufferBytes = gear.socketBufferBytes,
            copyChunkBytes = gear.copyChunkBytes,
            activeConnections = activeConnections.get().coerceAtLeast(0),
            activeUdpSessions = activeUdpSessions.get().coerceAtLeast(0),
            totalConnections = totalConnections.get(),
            relayedBytes = relayedBytes.get(),
            chainedTunnelOptimized = chainedTunnelMode.get(),
            speedGear = gear,
        )
    }

    companion object {
        const val ENGINE_VERSION = "5.7.0"
        const val DEFAULT_HTTP_PORT = 18080
        const val DEFAULT_SOCKS_PORT = 18088
        const val DEFAULT_UDP_RELAY_PORT = 18089
        const val LEGACY_HTTP_PORT = 8080
        const val SOCKET_BUFFER_BYTES = 524_288
        const val RELAY_BUFFER_BYTES = 131_072
        const val SERVER_BACKLOG = 256
        const val MAX_CONCURRENT_STREAMS = 512
        const val CONNECT_TIMEOUT_MS = 12_000
        const val HANDSHAKE_TIMEOUT_MS = 15_000
        const val STANDARD_RELAY_IDLE_TIMEOUT_MS = 180_000
        private const val TELEMETRY_PULSE_MS = 250L

        private val CONNECT_OK_RESPONSE =
            "HTTP/1.1 200 Connection Established\r\n\r\n"
                .toByteArray(StandardCharsets.ISO_8859_1)

        private val BAD_REQUEST_RESPONSE =
            "HTTP/1.1 400 Bad Request\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
                .toByteArray(StandardCharsets.ISO_8859_1)

        private val BAD_GATEWAY_RESPONSE =
            "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
                .toByteArray(StandardCharsets.ISO_8859_1)

        fun configureHighThroughputSocket(socket: Socket, bufferBytes: Int = SOCKET_BUFFER_BYTES) {
            runCatching { socket.tcpNoDelay = true }
            runCatching { socket.receiveBufferSize = bufferBytes }
            runCatching { socket.sendBufferSize = bufferBytes }
            runCatching { socket.keepAlive = true }
            runCatching { socket.trafficClass = 0x10 }
        }
    }
}
