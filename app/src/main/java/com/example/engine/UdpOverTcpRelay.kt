package com.example.engine

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Framed UDP-over-TCP multiplexer for ADB USB tunneling (port 18089).
 *
 * Because Android's `adb forward` only tunnels TCP sockets, standard RFC 1928 SOCKS5
 * UDP ASSOCIATE drops UDP packets over USB. This engine frames real UDP datagrams
 * (DNS, WireGuard, OpenVPN UDP, QUIC, games) over a single TCP_NODELAY connection so
 * Windows `tun2socks` + `Wintun` can route ALL TCP + UDP traffic through the phone's
 * active VPN without root and without ever disturbing the phone VPN.
 *
 * Binary Frame Format (big-endian):
 *   [4B sessionId][1B atyp][addr: 4B IPv4 or 16B IPv6][2B port][2B payloadLen][payload]
 *   Control frame: atyp=0x00 closes `sessionId` (or keepalive if sessionId==0).
 */
data class UdpFrame(
    val sessionId: Int,
    val atyp: Byte,
    val address: ByteArray,
    val port: Int,
    val payload: ByteArray,
)

object UdpOverTcpCodec {
    const val ATYP_CLOSE: Byte = 0x00
    const val ATYP_IPV4: Byte = 0x01
    const val ATYP_IPV6: Byte = 0x04
    const val MAX_UDP_PAYLOAD = 65_507

    @Throws(IOException::class)
    fun readFrame(input: DataInputStream): UdpFrame? {
        val sessionId = try {
            input.readInt()
        } catch (_: EOFException) {
            return null
        }
        val atyp = input.readByte()
        if (atyp == ATYP_CLOSE) {
            return UdpFrame(
                sessionId = sessionId,
                atyp = ATYP_CLOSE,
                address = ByteArray(0),
                port = 0,
                payload = ByteArray(0),
            )
        }
        val addrLen = when (atyp) {
            ATYP_IPV4 -> 4
            ATYP_IPV6 -> 16
            else -> throw IOException("Unsupported UDP frame atyp: $atyp")
        }
        val addrBytes = ByteArray(addrLen)
        input.readFully(addrBytes)
        val port = input.readUnsignedShort()
        val payloadLen = input.readUnsignedShort()
        if (payloadLen > MAX_UDP_PAYLOAD) {
            throw IOException("UDP frame payload too large: $payloadLen")
        }
        val payload = ByteArray(payloadLen)
        if (payloadLen > 0) {
            input.readFully(payload)
        }
        return UdpFrame(
            sessionId = sessionId,
            atyp = atyp,
            address = addrBytes,
            port = port,
            payload = payload,
        )
    }

    @Throws(IOException::class)
    fun writeFrame(output: DataOutputStream, frame: UdpFrame) {
        output.writeInt(frame.sessionId)
        output.writeByte(frame.atyp.toInt())
        if (frame.atyp == ATYP_CLOSE) {
            output.flush()
            return
        }
        output.write(frame.address)
        output.writeShort(frame.port and 0xFFFF)
        output.writeShort(frame.payload.size and 0xFFFF)
        if (frame.payload.isNotEmpty()) {
            output.write(frame.payload)
        }
        output.flush()
    }
}

class UdpOverTcpClientHandler(
    private val runningFlag: AtomicBoolean,
    private val activeUdpSessionsCounter: AtomicInteger,
    private val relayedBytesCounter: AtomicLong,
    private val ioDispatcher: CoroutineDispatcher,
    private val onTelemetryChange: () -> Unit,
    private val datagramSocketFactory: () -> DatagramSocket = {
        DatagramSocket().apply {
            runCatching { receiveBufferSize = HighSpeedProxyEngine.SOCKET_BUFFER_BYTES }
            runCatching { sendBufferSize = HighSpeedProxyEngine.SOCKET_BUFFER_BYTES }
            soTimeout = SOCKET_POLL_TIMEOUT_MS
        }
    },
) {
    private class UdpSession(
        val sessionId: Int,
        val socket: DatagramSocket,
        val lastActivityMs: AtomicLong = AtomicLong(System.currentTimeMillis()),
        val closed: AtomicBoolean = AtomicBoolean(false),
    )

    fun handleConnection(client: Socket, parentScope: CoroutineScope) {
        val sessions = ConcurrentHashMap<Int, UdpSession>()
        val writeLock = Any()
        val connectionOpen = AtomicBoolean(true)

        val input = DataInputStream(BufferedInputStream(client.getInputStream(), STREAM_BUFFER_BYTES))
        val output = DataOutputStream(BufferedOutputStream(client.getOutputStream(), STREAM_BUFFER_BYTES))

        fun closeSession(sessionId: Int) {
            val removed = sessions.remove(sessionId) ?: return
            if (removed.closed.compareAndSet(false, true)) {
                runCatching { removed.socket.close() }
                activeUdpSessionsCounter.decrementAndGet().coerceAtLeast(0)
                onTelemetryChange()
            }
        }

        fun getOrCreateSession(sessionId: Int): UdpSession? {
            sessions[sessionId]?.let { existing ->
                existing.lastActivityMs.set(System.currentTimeMillis())
                return existing
            }
            if (sessions.size >= MAX_UDP_SESSIONS_PER_CLIENT) {
                evictOldestSession(sessions, ::closeSession)
            }
            val dgramSocket = runCatching { datagramSocketFactory() }.getOrNull() ?: return null
            val created = UdpSession(sessionId = sessionId, socket = dgramSocket)
            val prev = sessions.putIfAbsent(sessionId, created)
            if (prev != null) {
                runCatching { dgramSocket.close() }
                prev.lastActivityMs.set(System.currentTimeMillis())
                return prev
            }
            activeUdpSessionsCounter.incrementAndGet()
            onTelemetryChange()

            parentScope.launch(ioDispatcher) {
                val recvBuf = ByteArray(UdpOverTcpCodec.MAX_UDP_PAYLOAD)
                val packet = DatagramPacket(recvBuf, recvBuf.size)
                try {
                    while (runningFlag.get() && connectionOpen.get() && !created.closed.get() && isActive) {
                        try {
                            dgramSocket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            val idleMs = System.currentTimeMillis() - created.lastActivityMs.get()
                            if (idleMs > SESSION_IDLE_TIMEOUT_MS) break
                            continue
                        }
                        created.lastActivityMs.set(System.currentTimeMillis())
                        val rawAddr = packet.address?.address ?: continue
                        val atyp = when (rawAddr.size) {
                            4 -> UdpOverTcpCodec.ATYP_IPV4
                            16 -> UdpOverTcpCodec.ATYP_IPV6
                            else -> continue
                        }
                        val payloadCopy = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                        val replyFrame = UdpFrame(
                            sessionId = sessionId,
                            atyp = atyp,
                            address = rawAddr,
                            port = packet.port,
                            payload = payloadCopy,
                        )
                        synchronized(writeLock) {
                            UdpOverTcpCodec.writeFrame(output, replyFrame)
                        }
                        relayedBytesCounter.addAndGet(payloadCopy.size.toLong())
                    }
                } catch (_: IOException) {
                    // Closed cleanly or client disconnected
                } finally {
                    closeSession(sessionId)
                }
            }
            return created
        }

        try {
            // Keepalive TCP connection: disable read timeout so idle UDP mux never drops!
            runCatching {
                client.soTimeout = 0
                client.tcpNoDelay = true
                client.keepAlive = true
            }
            while (runningFlag.get() && !client.isClosed) {
                val frame = UdpOverTcpCodec.readFrame(input) ?: break
                if (frame.atyp == UdpOverTcpCodec.ATYP_CLOSE) {
                    if (frame.sessionId != 0) {
                        closeSession(frame.sessionId)
                    }
                    continue
                }
                if (frame.port !in 1..65535) continue
                val session = getOrCreateSession(frame.sessionId) ?: continue
                runCatching {
                    val destAddr = InetAddress.getByAddress(frame.address)
                    val outPacket = DatagramPacket(frame.payload, frame.payload.size, destAddr, frame.port)
                    session.socket.send(outPacket)
                    session.lastActivityMs.set(System.currentTimeMillis())
                    relayedBytesCounter.addAndGet(frame.payload.size.toLong())
                }
            }
        } catch (_: IOException) {
            // Normal client disconnect
        } finally {
            connectionOpen.set(false)
            sessions.keys.toList().forEach { id -> closeSession(id) }
        }
    }

    private fun evictOldestSession(
        sessions: ConcurrentHashMap<Int, UdpSession>,
        closer: (Int) -> Unit,
    ) {
        val oldest = sessions.values.minByOrNull { it.lastActivityMs.get() } ?: return
        closer(oldest.sessionId)
    }

    companion object {
        private const val STREAM_BUFFER_BYTES = 65_536
        private const val SOCKET_POLL_TIMEOUT_MS = 5_000
        private const val SESSION_IDLE_TIMEOUT_MS = 180_000L
        private const val MAX_UDP_SESSIONS_PER_CLIENT = 512
    }
}
