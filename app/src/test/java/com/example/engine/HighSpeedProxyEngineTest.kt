package com.example.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HighSpeedProxyEngineTest {

    private var engine: HighSpeedProxyEngine? = null

    @After
    fun tearDown() {
        engine?.stop()
        engine = null
    }

    @Test
    fun `v5 engine defaults to collision-free ports 18080 and 18088 with 512KB buffers 128KB chunks and 512 streams`() {
        assertEquals("5.6.0", HighSpeedProxyEngine.ENGINE_VERSION)
        assertEquals(18080, HighSpeedProxyEngine.DEFAULT_HTTP_PORT)
        assertEquals(18088, HighSpeedProxyEngine.DEFAULT_SOCKS_PORT)
        assertEquals(18089, HighSpeedProxyEngine.DEFAULT_UDP_RELAY_PORT)
        assertEquals(524_288, HighSpeedProxyEngine.SOCKET_BUFFER_BYTES)
        assertEquals(131_072, HighSpeedProxyEngine.RELAY_BUFFER_BYTES)
        assertEquals(512, HighSpeedProxyEngine.MAX_CONCURRENT_STREAMS)

        ServerSocket(0).use { server ->
            val client = Socket("127.0.0.1", server.localPort)
            client.use { sock ->
                HighSpeedProxyEngine.configureHighThroughputSocket(sock)
                assertTrue(sock.tcpNoDelay)
                assertTrue(sock.keepAlive)
                assertTrue(sock.receiveBufferSize > 0)
                assertTrue(sock.sendBufferSize > 0)
            }
        }

        val freshEngine = HighSpeedProxyEngine(httpPort = 0, socksPort = 0, udpRelayPort = 0, enableLegacyMirror = false)
        assertEquals(524_288, freshEngine.telemetry.value.bufferBytes)
        assertEquals(131_072, freshEngine.telemetry.value.copyChunkBytes)
        assertFalse(freshEngine.telemetry.value.chainedTunnelOptimized)
        freshEngine.setChainedTunnelMode(true)
        assertTrue(freshEngine.isChainedTunnelMode())
        assertTrue(freshEngine.telemetry.value.chainedTunnelOptimized)
    }

    @Test
    fun `HttpProxyParser parses CONNECT plain HTTP healthcheck and strips Proxy-Authorization cleanly`() {
        val healthDirect = "GET /__turbousb_health HTTP/1.1\r\nHost: 127.0.0.1:18080\r\n\r\n"
        val parsedHealth = HttpProxyParser.readAndParse(
            ByteArrayInputStream(healthDirect.toByteArray(StandardCharsets.ISO_8859_1)),
        )
        assertNotNull(parsedHealth)
        assertTrue(parsedHealth!!.isHealthCheck)

        val healthFullUrl = "GET http://turbousb.local/__turbousb_health HTTP/1.1\r\nHost: turbousb.local\r\n\r\n"
        val parsedHealthUrl = HttpProxyParser.readAndParse(
            ByteArrayInputStream(healthFullUrl.toByteArray(StandardCharsets.ISO_8859_1)),
        )
        assertNotNull(parsedHealthUrl)
        assertTrue(parsedHealthUrl!!.isHealthCheck)

        val healthHead = "HEAD /__turbousb_health HTTP/1.1\r\nHost: 127.0.0.1:18080\r\n\r\n"
        val parsedHealthHead = HttpProxyParser.readAndParse(
            ByteArrayInputStream(healthHead.toByteArray(StandardCharsets.ISO_8859_1)),
        )
        assertNotNull(parsedHealthHead)
        assertTrue(parsedHealthHead!!.isHealthCheck)

        val connectRaw = "CONNECT api.github.com:443 HTTP/1.1\r\nHost: api.github.com:443\r\n\r\n"
        val parsedConnect = HttpProxyParser.readAndParse(
            ByteArrayInputStream(connectRaw.toByteArray(StandardCharsets.ISO_8859_1)),
        )
        assertNotNull(parsedConnect)
        assertTrue(parsedConnect!!.isConnect)
        assertEquals("api.github.com", parsedConnect.host)
        assertEquals(443, parsedConnect.port)

        val ipv6Connect = "CONNECT [2001:db8::1]:8443 HTTP/1.0\r\n\r\n"
        val parsedIpv6 = HttpProxyParser.readAndParse(
            ByteArrayInputStream(ipv6Connect.toByteArray(StandardCharsets.ISO_8859_1)),
        )
        assertNotNull(parsedIpv6)
        assertEquals("2001:db8::1", parsedIpv6!!.host)
        assertEquals(8443, parsedIpv6.port)

        val getRaw = "GET http://example.org:8080/download/file.zip?v=4 HTTP/1.1\r\n" +
            "Host: example.org:8080\r\n" +
            "Proxy-Authorization: Basic secret\r\n" +
            "Proxy-Connection: keep-alive\r\n\r\n"
        val parsedGet = HttpProxyParser.readAndParse(
            ByteArrayInputStream(getRaw.toByteArray(StandardCharsets.ISO_8859_1)),
        )
        assertNotNull(parsedGet)
        assertFalse(parsedGet!!.isConnect)
        assertEquals("example.org", parsedGet.host)
        assertEquals(8080, parsedGet.port)

        val rewritten = String(parsedGet.rewrittenRequestBytes, StandardCharsets.ISO_8859_1)
        assertTrue(rewritten.startsWith("GET /download/file.zip?v=4 HTTP/1.1\r\n"))
        assertTrue(rewritten.contains("Connection: keep-alive\r\n"))
        assertFalse(rewritten.contains("Proxy-Connection:"))
        assertFalse(rewritten.contains("Proxy-Authorization:"))
    }

    @Test
    fun `Socks5Protocol negotiates NO_AUTH and parses IPv4 Domain and IPv6 CONNECT frames`() {
        val greetingIn = ByteArrayInputStream(byteArrayOf(0x05, 0x02, 0x02, 0x00))
        val greetingOut = ByteArrayOutputStream()
        assertTrue(Socks5Protocol.negotiateGreeting(greetingIn, greetingOut))
        assertEquals(listOf<Byte>(0x05, 0x00), greetingOut.toByteArray().toList())

        val domainBytes = "example.com".toByteArray(StandardCharsets.UTF_8)
        val domainFrame = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x05, 0x01, 0x00, 0x03, domainBytes.size.toByte()))
            write(domainBytes)
            write(byteArrayOf(0x01, 0xBB.toByte()))
        }.toByteArray()
        val domainReq = Socks5Protocol.readConnectRequest(ByteArrayInputStream(domainFrame))
        assertNotNull(domainReq)
        assertEquals("example.com", domainReq!!.host)
        assertEquals(443, domainReq.port)

        val ipv4Frame = byteArrayOf(
            0x05, 0x01, 0x00, 0x01,
            192.toByte(), 168.toByte(), 1, 50,
            0x1F, 0x90.toByte(),
        )
        val ipv4Req = Socks5Protocol.readConnectRequest(ByteArrayInputStream(ipv4Frame))
        assertNotNull(ipv4Req)
        assertEquals("192.168.1.50", ipv4Req!!.host)
        assertEquals(8080, ipv4Req.port)

        val ipv6Addr = InetAddress.getByName("::1").address
        val ipv6Frame = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x05, 0x01, 0x00, 0x04))
            write(ipv6Addr)
            write(byteArrayOf(0x23, 0x28))
        }.toByteArray()
        val ipv6Req = Socks5Protocol.readConnectRequest(ByteArrayInputStream(ipv6Frame))
        assertNotNull(ipv6Req)
        assertEquals(9000, ipv6Req!!.port)
    }

    @Test
    fun `live loopback healthcheck HTTP CONNECT half-close SOCKS5 32 concurrent streams and clean rebind`() {
        val echoPool = Executors.newCachedThreadPool()
        val echoServer = ServerSocket(0)
        val acceptThread = Thread {
            while (!echoServer.isClosed) {
                try {
                    val conn = echoServer.accept()
                    echoPool.submit {
                        conn.use { sock ->
                            // Read until client half-closes output, then write full echoed payload back
                            val all = sock.getInputStream().readBytes()
                            sock.getOutputStream().write(all)
                            sock.getOutputStream().flush()
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val proxy = HighSpeedProxyEngine(
                httpPort = 0,
                socksPort = 0,
                udpRelayPort = 0,
                enableLegacyMirror = false,
                healthInfoProvider = {
                    ProxyHealthInfo(
                        version = "4.2.0",
                        mode = "FULL_LAPTOP",
                        scenario = "DOUBLE_VPN",
                        phoneVpn = true,
                    )
                },
            ).also {
                engine = it
                it.start()
            }

            val savedHttpPort = proxy.currentHttpPort
            val savedSocksPort = proxy.currentSocksPort
            val savedUdpPort = proxy.currentUdpRelayPort

            // 1. Instant /__turbousb_health returns 200 OK JSON with udpPort
            Socket("127.0.0.1", savedHttpPort).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write(
                    "GET /__turbousb_health HTTP/1.1\r\nHost: turbousb.local\r\nConnection: close\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1),
                )
                client.getOutputStream().flush()
                val raw = String(client.getInputStream().readBytes(), StandardCharsets.UTF_8)
                assertTrue("Expected 200 OK healthcheck, got: $raw", raw.startsWith("HTTP/1.1 200 OK"))
                assertTrue(raw.contains("\"ok\":true"))
                assertTrue(raw.contains("\"version\":\"4.2.0\""))
                assertTrue(raw.contains("\"phoneVpn\":true"))
                assertTrue(raw.contains("\"udpPort\":$savedUdpPort"))
                assertTrue(raw.contains("\"gear\":\""))
                assertTrue(raw.contains("\"chunkKb\":"))
                assertTrue(raw.contains("\"bufKb\":"))
            }

            // 2. Malformed HTTP returns 400 Bad Request cleanly
            Socket("127.0.0.1", savedHttpPort).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write("BROKEN_LINE\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                client.getOutputStream().flush()
                val raw = String(client.getInputStream().readBytes(), StandardCharsets.ISO_8859_1)
                assertTrue("Expected 400 Bad Request, got: $raw", raw.startsWith("HTTP/1.1 400 Bad Request"))
            }

            // 3. HTTP CONNECT with TCP half-close (client calls shutdownOutput, server finishes reply!)
            Socket("127.0.0.1", savedHttpPort).use { client ->
                client.soTimeout = 4000
                val out = client.getOutputStream()
                val inp = client.getInputStream()
                out.write(
                    "CONNECT 127.0.0.1:${echoServer.localPort} HTTP/1.1\r\nHost: 127.0.0.1:${echoServer.localPort}\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1),
                )
                out.flush()

                val headerBuf = ByteArray(128)
                val headerRead = inp.read(headerBuf)
                val response = String(headerBuf, 0, headerRead, StandardCharsets.ISO_8859_1)
                assertTrue(response.startsWith("HTTP/1.1 200 Connection Established"))

                val payload = "TURBO_V4_HALF_CLOSE_PAYLOAD".toByteArray(StandardCharsets.UTF_8)
                out.write(payload)
                out.flush()
                client.shutdownOutput() // Critical half-close check!

                val echoed = String(inp.readBytes(), StandardCharsets.UTF_8)
                assertEquals("TURBO_V4_HALF_CLOSE_PAYLOAD", echoed)
            }

            // 4. SOCKS5 NO_AUTH + CONNECT relay with half-close
            Socket("127.0.0.1", savedSocksPort).use { client ->
                client.soTimeout = 4000
                val out = client.getOutputStream()
                val inp = client.getInputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val authReply = ByteArray(2)
                assertEquals(2, inp.read(authReply))
                assertEquals(0x00.toByte(), authReply[1])

                val port = echoServer.localPort
                out.write(
                    byteArrayOf(
                        0x05, 0x01, 0x00, 0x01,
                        127, 0, 0, 1,
                        ((port shr 8) and 0xFF).toByte(),
                        (port and 0xFF).toByte(),
                    ),
                )
                out.flush()
                val connReply = ByteArray(10)
                assertEquals(10, inp.read(connReply))
                assertEquals(0x00.toByte(), connReply[1])

                val payload = "TURBO_V4_SOCKS5_OK".toByteArray(StandardCharsets.UTF_8)
                out.write(payload)
                out.flush()
                client.shutdownOutput()

                val echoed = String(inp.readBytes(), StandardCharsets.UTF_8)
                assertEquals("TURBO_V4_SOCKS5_OK", echoed)
            }

            // 5. 32 concurrent parallel streams stress test
            val clientPool = Executors.newFixedThreadPool(16)
            try {
                val tasks = (1..32).map { idx ->
                    Callable {
                        Socket("127.0.0.1", savedHttpPort).use { client ->
                            client.soTimeout = 5000
                            val out = client.getOutputStream()
                            val inp = client.getInputStream()
                            out.write(
                                "CONNECT 127.0.0.1:${echoServer.localPort} HTTP/1.1\r\nHost: 127.0.0.1:${echoServer.localPort}\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1),
                            )
                            out.flush()
                            val hdr = ByteArray(128)
                            val n = inp.read(hdr)
                            assertTrue(String(hdr, 0, n, StandardCharsets.ISO_8859_1).startsWith("HTTP/1.1 200"))

                            val msg = "STREAM_V4_$idx"
                            out.write(msg.toByteArray(StandardCharsets.UTF_8))
                            out.flush()
                            client.shutdownOutput()
                            val reply = String(inp.readBytes(), StandardCharsets.UTF_8)
                            assertEquals(msg, reply)
                            true
                        }
                    }
                }
                val futures = clientPool.invokeAll(tasks, 15, TimeUnit.SECONDS)
                futures.forEach { f -> assertTrue(f.get()) }
            } finally {
                clientPool.shutdownNow()
            }

            // 6. Stop and immediately re-bind exact same ports -> ZERO BindException!
            proxy.stop()
            assertFalse(proxy.telemetry.value.isRunning)
            assertEquals(0, proxy.telemetry.value.activeConnections)

            val rebound = HighSpeedProxyEngine(
                httpPort = savedHttpPort,
                socksPort = savedSocksPort,
                udpRelayPort = savedUdpPort,
                enableLegacyMirror = false,
            )
            engine = rebound
            rebound.start()
            assertTrue(rebound.telemetry.value.isRunning)
            assertEquals(savedHttpPort, rebound.currentHttpPort)
            assertEquals(savedSocksPort, rebound.currentSocksPort)
            assertEquals(savedUdpPort, rebound.currentUdpRelayPort)
        } finally {
            runCatching { echoServer.close() }
            acceptThread.interrupt()
            echoPool.shutdownNow()
        }
    }

    @Test
    fun `live UDP-over-TCP multiplexer relays concurrent IPv4 UDP datagrams and cleans sessions cleanly`() {
        val udpEchoServer = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val echoThread = Thread {
            val buf = ByteArray(2048)
            val pkt = DatagramPacket(buf, buf.size)
            while (!udpEchoServer.isClosed) {
                try {
                    udpEchoServer.receive(pkt)
                    val data = pkt.data.copyOfRange(pkt.offset, pkt.offset + pkt.length)
                    val replyPayload = ("ECHO:" + String(data, StandardCharsets.UTF_8)).toByteArray(StandardCharsets.UTF_8)
                    val reply = DatagramPacket(replyPayload, replyPayload.size, pkt.address, pkt.port)
                    udpEchoServer.send(reply)
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val proxy = HighSpeedProxyEngine(
                httpPort = 0,
                socksPort = 0,
                udpRelayPort = 0,
                enableLegacyMirror = false,
            ).also {
                engine = it
                it.start()
            }

            val loopbackBytes = byteArrayOf(127, 0, 0, 1)
            Socket("127.0.0.1", proxy.currentUdpRelayPort).use { client ->
                client.soTimeout = 4000
                val out = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
                val inp = DataInputStream(BufferedInputStream(client.getInputStream()))

                // Send 2 concurrent UDP sessions (simulating Proton WireGuard + DNS over single TCP mux)
                UdpOverTcpCodec.writeFrame(
                    out,
                    UdpFrame(
                        sessionId = 101,
                        atyp = UdpOverTcpCodec.ATYP_IPV4,
                        address = loopbackBytes,
                        port = udpEchoServer.localPort,
                        payload = "PROTON_WG_PING".toByteArray(StandardCharsets.UTF_8),
                    ),
                )
                UdpOverTcpCodec.writeFrame(
                    out,
                    UdpFrame(
                        sessionId = 202,
                        atyp = UdpOverTcpCodec.ATYP_IPV4,
                        address = loopbackBytes,
                        port = udpEchoServer.localPort,
                        payload = "DNS_QUERY_1_1_1_1".toByteArray(StandardCharsets.UTF_8),
                    ),
                )

                val replies = mutableMapOf<Int, String>()
                repeat(2) {
                    val frame = UdpOverTcpCodec.readFrame(inp)
                    assertNotNull("Expected UDP reply frame over TCP mux", frame)
                    assertEquals(UdpOverTcpCodec.ATYP_IPV4, frame!!.atyp)
                    assertEquals(udpEchoServer.localPort, frame.port)
                    replies[frame.sessionId] = String(frame.payload, StandardCharsets.UTF_8)
                }

                assertEquals("ECHO:PROTON_WG_PING", replies[101])
                assertEquals("ECHO:DNS_QUERY_1_1_1_1", replies[202])

                // Send ATYP_CLOSE for both sessions
                UdpOverTcpCodec.writeFrame(out, UdpFrame(101, UdpOverTcpCodec.ATYP_CLOSE, ByteArray(0), 0, ByteArray(0)))
                UdpOverTcpCodec.writeFrame(out, UdpFrame(202, UdpOverTcpCodec.ATYP_CLOSE, ByteArray(0), 0, ByteArray(0)))
            }

            // Wait briefly for server cleanup and assert zero leaked UDP sessions
            Thread.sleep(150)
            assertEquals(0, proxy.telemetry.value.activeUdpSessions)
        } finally {
            runCatching { udpEchoServer.close() }
            echoThread.interrupt()
        }
    }
}
