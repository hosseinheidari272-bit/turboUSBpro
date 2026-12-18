// TurboUSB Pro v5.7 - Native Windows SOCKS5 IOCP Async TCP + Multi-Lane DNS/UDP Bridge
// Pure C# 5.0 (.NET Framework 4.x built-in csc.exe & Add-Type compatible, zero dependencies).
// Uses named worker classes/methods only (zero inline anonymous delegates) to eliminate CS0121/CS1026.
// Architecture:
//   - TCP CONNECT: Non-blocking IOCP Async (Socket.BeginReceive / BeginSend) -> 0 blocked threads/socket
//   - UDP ASSOCIATE: Dedicated Express DNS (:53) Mux Lane + 4 Parallel Bulk-UDP Mux Lanes -> zero HoL blocking

using System;
using System.Collections.Concurrent;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;

namespace TurboUsbBridge
{
    internal sealed class UdpAssociation
    {
        public int SessionId;
        public UdpClient Udp;
        public volatile IPEndPoint ClientEndPoint;
        public volatile bool Closed;
        public int LaneMask;
    }

    internal sealed class UdpMuxLane
    {
        private const byte ATYP_CLOSE = 0x00;
        private const byte ATYP_IPV4 = 0x01;
        private const byte ATYP_IPV6 = 0x04;

        private readonly int _upstreamPort;
        private readonly ConcurrentDictionary<int, UdpAssociation> _sessions;
        private readonly string _laneName;
        private readonly object _connLock = new object();
        private readonly object _writeLock = new object();
        private TcpClient _tcp;
        private NetworkStream _stream;
        private volatile bool _running = true;

        public UdpMuxLane(int upstreamPort, ConcurrentDictionary<int, UdpAssociation> sessions, string laneName)
        {
            _upstreamPort = upstreamPort;
            _sessions = sessions;
            _laneName = laneName;

            Thread readerThread = new Thread(new ThreadStart(ReadLoop));
            readerThread.IsBackground = true;
            readerThread.Name = "TurboUdpReader_" + _laneName;
            readerThread.Start();

            Thread keepAliveThread = new Thread(new ThreadStart(KeepAliveLoop));
            keepAliveThread.IsBackground = true;
            keepAliveThread.Name = "TurboUdpKeepAlive_" + _laneName;
            keepAliveThread.Start();
        }

        public void SendDatagram(int sessionId, byte atyp, byte[] addrBytes, int port, byte[] payload, int payloadOffset, int payloadLen)
        {
            if (!_running) return;
            int frameLen = 4 + 1 + addrBytes.Length + 2 + 2 + payloadLen;
            byte[] frame = new byte[frameLen];
            WriteInt32BE(frame, 0, sessionId);
            frame[4] = atyp;
            Buffer.BlockCopy(addrBytes, 0, frame, 5, addrBytes.Length);
            int off = 5 + addrBytes.Length;
            frame[off] = (byte)((port >> 8) & 0xFF);
            frame[off + 1] = (byte)(port & 0xFF);
            frame[off + 2] = (byte)((payloadLen >> 8) & 0xFF);
            frame[off + 3] = (byte)(payloadLen & 0xFF);
            if (payloadLen > 0)
            {
                Buffer.BlockCopy(payload, payloadOffset, frame, off + 4, payloadLen);
            }

            for (int attempt = 0; attempt < 2; attempt++)
            {
                try
                {
                    NetworkStream stream = EnsureConnected();
                    if (stream == null) return;
                    lock (_writeLock)
                    {
                        stream.Write(frame, 0, frame.Length);
                    }
                    return;
                }
                catch
                {
                    ResetConnection();
                }
            }
        }

        public void SendCloseFrame(int sessionId)
        {
            try
            {
                NetworkStream stream = _stream;
                if (stream == null) return;
                byte[] frame = new byte[5];
                WriteInt32BE(frame, 0, sessionId);
                frame[4] = ATYP_CLOSE;
                lock (_writeLock)
                {
                    stream.Write(frame, 0, frame.Length);
                }
            }
            catch
            {
                // Ignore close-frame errors during shutdown
            }
        }

        private void KeepAliveLoop()
        {
            while (_running)
            {
                Thread.Sleep(25000);
                if (!_running) break;
                try
                {
                    if (_sessions.IsEmpty) continue;
                    NetworkStream stream = _stream;
                    if (stream == null) continue;
                    byte[] ping = new byte[5];
                    WriteInt32BE(ping, 0, 0);
                    ping[4] = ATYP_CLOSE;
                    lock (_writeLock)
                    {
                        stream.Write(ping, 0, ping.Length);
                    }
                }
                catch
                {
                    ResetConnection();
                }
            }
        }

        private NetworkStream EnsureConnected()
        {
            NetworkStream current = _stream;
            if (current != null) return current;

            lock (_connLock)
            {
                if (_stream != null) return _stream;
                try
                {
                    TcpClient client = new TcpClient();
                    client.NoDelay = true;
                    client.ReceiveBufferSize = 1048576;
                    client.SendBufferSize = 1048576;
                    try { client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.KeepAlive, true); } catch { }
                    client.Connect(IPAddress.Loopback, _upstreamPort);
                    _tcp = client;
                    _stream = client.GetStream();
                    return _stream;
                }
                catch
                {
                    return null;
                }
            }
        }

        private void ResetConnection()
        {
            lock (_connLock)
            {
                try { if (_stream != null) _stream.Close(); } catch { }
                try { if (_tcp != null) _tcp.Close(); } catch { }
                _stream = null;
                _tcp = null;
            }
        }

        private void ReadLoop()
        {
            byte[] header4 = new byte[4];
            byte[] atypBuf = new byte[1];
            byte[] addr4 = new byte[4];
            byte[] addr16 = new byte[16];
            byte[] portLenBuf = new byte[4];
            byte[] payloadBuf = new byte[65536];
            byte[] socksUdpBuf = new byte[65560];

            while (_running)
            {
                NetworkStream stream = EnsureConnected();
                if (stream == null)
                {
                    Thread.Sleep(120);
                    continue;
                }

                try
                {
                    if (!ReadExact(stream, header4, 0, 4))
                    {
                        ResetConnection();
                        Thread.Sleep(80);
                        continue;
                    }
                    int sessionId = ReadInt32BE(header4, 0);

                    if (!ReadExact(stream, atypBuf, 0, 1))
                    {
                        ResetConnection();
                        continue;
                    }
                    byte atyp = atypBuf[0];
                    if (atyp == ATYP_CLOSE) continue;

                    int addrLen;
                    byte[] addrBytes;
                    if (atyp == ATYP_IPV4)
                    {
                        addrLen = 4;
                        addrBytes = addr4;
                    }
                    else if (atyp == ATYP_IPV6)
                    {
                        addrLen = 16;
                        addrBytes = addr16;
                    }
                    else
                    {
                        ResetConnection();
                        continue;
                    }

                    if (!ReadExact(stream, addrBytes, 0, addrLen))
                    {
                        ResetConnection();
                        continue;
                    }

                    if (!ReadExact(stream, portLenBuf, 0, 4))
                    {
                        ResetConnection();
                        continue;
                    }
                    int srcPort = (portLenBuf[0] << 8) | portLenBuf[1];
                    int payloadLen = (portLenBuf[2] << 8) | portLenBuf[3];
                    if (payloadLen > 65507)
                    {
                        ResetConnection();
                        continue;
                    }

                    if (payloadLen > 0 && !ReadExact(stream, payloadBuf, 0, payloadLen))
                    {
                        ResetConnection();
                        continue;
                    }

                    UdpAssociation assoc;
                    if (_sessions.TryGetValue(sessionId, out assoc) && !assoc.Closed)
                    {
                        IPEndPoint targetEp = assoc.ClientEndPoint;
                        if (targetEp != null)
                        {
                            // Wrap into RFC 1928 SOCKS5 UDP reply datagram:
                            // [0x00, 0x00, 0x00, ATYP, SRC.ADDR, SRC.PORT, DATA]
                            int totalLen = 4 + addrLen + 2 + payloadLen;
                            socksUdpBuf[0] = 0x00;
                            socksUdpBuf[1] = 0x00;
                            socksUdpBuf[2] = 0x00;
                            socksUdpBuf[3] = atyp;
                            Buffer.BlockCopy(addrBytes, 0, socksUdpBuf, 4, addrLen);
                            socksUdpBuf[4 + addrLen] = (byte)((srcPort >> 8) & 0xFF);
                            socksUdpBuf[5 + addrLen] = (byte)(srcPort & 0xFF);
                            if (payloadLen > 0)
                            {
                                Buffer.BlockCopy(payloadBuf, 0, socksUdpBuf, 6 + addrLen, payloadLen);
                            }
                            try
                            {
                                assoc.Udp.Send(socksUdpBuf, totalLen, targetEp);
                            }
                            catch
                            {
                                // Client socket closed
                            }
                        }
                    }
                }
                catch
                {
                    ResetConnection();
                    Thread.Sleep(150);
                }
            }
        }

        public void Stop()
        {
            _running = false;
            ResetConnection();
        }

        private static bool ReadExact(Stream s, byte[] buf, int offset, int count)
        {
            int total = 0;
            while (total < count)
            {
                int r = s.Read(buf, offset + total, count - total);
                if (r <= 0) return false;
                total += r;
            }
            return true;
        }

        private static void WriteInt32BE(byte[] buf, int off, int value)
        {
            buf[off] = (byte)((value >> 24) & 0xFF);
            buf[off + 1] = (byte)((value >> 16) & 0xFF);
            buf[off + 2] = (byte)((value >> 8) & 0xFF);
            buf[off + 3] = (byte)(value & 0xFF);
        }

        private static int ReadInt32BE(byte[] buf, int off)
        {
            return (buf[off] << 24) | (buf[off + 1] << 16) | (buf[off + 2] << 8) | buf[off + 3];
        }
    }

    internal sealed class MultiLaneUdpMuxClient
    {
        private const int BULK_LANE_COUNT = 4;
        private const int DNS_LANE_BIT = 16;
        private const int SIO_UDP_CONNRESET = -1744830452;

        private readonly ConcurrentDictionary<int, UdpAssociation> _sessions = new ConcurrentDictionary<int, UdpAssociation>();
        private readonly UdpMuxLane _dnsLane;
        private readonly UdpMuxLane[] _bulkLanes;

        public MultiLaneUdpMuxClient(int upstreamPort)
        {
            _dnsLane = new UdpMuxLane(upstreamPort, _sessions, "DNS53");
            _bulkLanes = new UdpMuxLane[BULK_LANE_COUNT];
            for (int i = 0; i < BULK_LANE_COUNT; i++)
            {
                _bulkLanes[i] = new UdpMuxLane(upstreamPort, _sessions, "BULK" + i.ToString());
            }
        }

        public static void DisableUdpConnReset(UdpClient udp)
        {
            try
            {
                udp.Client.IOControl(SIO_UDP_CONNRESET, new byte[] { 0, 0, 0, 0 }, null);
            }
            catch
            {
                // Ignore on platforms that do not need this ioctl
            }
        }

        public void Register(UdpAssociation assoc)
        {
            _sessions[assoc.SessionId] = assoc;
        }

        public void SendDatagram(UdpAssociation assoc, byte atyp, byte[] addrBytes, int port, byte[] payload, int payloadOffset, int payloadLen)
        {
            if (port == 53)
            {
                SetLaneBit(assoc, 1 << DNS_LANE_BIT);
                _dnsLane.SendDatagram(assoc.SessionId, atyp, addrBytes, port, payload, payloadOffset, payloadLen);
                return;
            }

            int laneIdx = (assoc.SessionId & 0x7FFFFFFF) % BULK_LANE_COUNT;
            SetLaneBit(assoc, 1 << laneIdx);
            _bulkLanes[laneIdx].SendDatagram(assoc.SessionId, atyp, addrBytes, port, payload, payloadOffset, payloadLen);
        }

        public void Unregister(int sessionId)
        {
            UdpAssociation removed;
            if (_sessions.TryRemove(sessionId, out removed))
            {
                removed.Closed = true;
                try { removed.Udp.Close(); } catch { }
                int mask = Thread.VolatileRead(ref removed.LaneMask);
                if ((mask & (1 << DNS_LANE_BIT)) != 0)
                {
                    _dnsLane.SendCloseFrame(sessionId);
                }
                for (int i = 0; i < BULK_LANE_COUNT; i++)
                {
                    if ((mask & (1 << i)) != 0)
                    {
                        _bulkLanes[i].SendCloseFrame(sessionId);
                    }
                }
            }
        }

        public void Stop()
        {
            _dnsLane.Stop();
            for (int i = 0; i < BULK_LANE_COUNT; i++)
            {
                _bulkLanes[i].Stop();
            }
            foreach (var kv in _sessions)
            {
                kv.Value.Closed = true;
                try { kv.Value.Udp.Close(); } catch { }
            }
            _sessions.Clear();
        }

        private static void SetLaneBit(UdpAssociation assoc, int bit)
        {
            while (true)
            {
                int current = Thread.VolatileRead(ref assoc.LaneMask);
                if ((current & bit) != 0) return;
                int updated = current | bit;
                if (Interlocked.CompareExchange(ref assoc.LaneMask, updated, current) == current) return;
            }
        }
    }

    internal sealed class AsyncHalfPipe
    {
        private const int BUFFER_SIZE = 262144;

        private readonly Socket _src;
        private readonly Socket _dst;
        private readonly AsyncTcpBridge _owner;
        private readonly byte[] _buffer = new byte[BUFFER_SIZE];
        private readonly AsyncCallback _onReceive;
        private readonly AsyncCallback _onSend;
        private int _sendOffset;
        private int _sendRemaining;
        private int _finished;

        public AsyncHalfPipe(Socket src, Socket dst, AsyncTcpBridge owner)
        {
            _src = src;
            _dst = dst;
            _owner = owner;
            _onReceive = new AsyncCallback(OnReceive);
            _onSend = new AsyncCallback(OnSend);
        }

        public void Start()
        {
            BeginReceive();
        }

        private void BeginReceive()
        {
            if (_owner.IsClosed || Thread.VolatileRead(ref _finished) != 0)
            {
                Finish();
                return;
            }
            try
            {
                _src.BeginReceive(_buffer, 0, _buffer.Length, SocketFlags.None, _onReceive, null);
            }
            catch
            {
                Finish();
            }
        }

        private void OnReceive(IAsyncResult ar)
        {
            int n = 0;
            SocketError err = SocketError.Success;
            try
            {
                n = _src.EndReceive(ar, out err);
            }
            catch
            {
                Finish();
                return;
            }

            if (err != SocketError.Success || n <= 0)
            {
                try { _dst.Shutdown(SocketShutdown.Send); } catch { }
                Finish();
                return;
            }

            _sendOffset = 0;
            _sendRemaining = n;
            BeginSendChunk();
        }

        private void BeginSendChunk()
        {
            if (_owner.IsClosed || Thread.VolatileRead(ref _finished) != 0)
            {
                Finish();
                return;
            }
            try
            {
                _dst.BeginSend(_buffer, _sendOffset, _sendRemaining, SocketFlags.None, _onSend, null);
            }
            catch
            {
                _owner.ForceAbort();
                Finish();
            }
        }

        private void OnSend(IAsyncResult ar)
        {
            int sent = 0;
            SocketError err = SocketError.Success;
            try
            {
                sent = _dst.EndSend(ar, out err);
            }
            catch
            {
                _owner.ForceAbort();
                Finish();
                return;
            }

            if (err != SocketError.Success || sent <= 0)
            {
                _owner.ForceAbort();
                Finish();
                return;
            }

            _sendOffset += sent;
            _sendRemaining -= sent;
            if (_sendRemaining > 0)
            {
                BeginSendChunk();
            }
            else
            {
                BeginReceive();
            }
        }

        private void Finish()
        {
            if (Interlocked.CompareExchange(ref _finished, 1, 0) == 0)
            {
                _owner.NotifyHalfPipeClosed();
            }
        }
    }

    internal sealed class AsyncTcpBridge
    {
        private readonly TcpClient _client;
        private readonly TcpClient _upstream;
        private readonly AsyncHalfPipe _clientToUp;
        private readonly AsyncHalfPipe _upToClient;
        private int _remainingHalfPipes = 2;
        private int _closedAll;

        public AsyncTcpBridge(TcpClient client, TcpClient upstream)
        {
            _client = client;
            _upstream = upstream;
            _clientToUp = new AsyncHalfPipe(client.Client, upstream.Client, this);
            _upToClient = new AsyncHalfPipe(upstream.Client, client.Client, this);
        }

        public bool IsClosed
        {
            get { return Thread.VolatileRead(ref _closedAll) != 0; }
        }

        public void Start()
        {
            _clientToUp.Start();
            _upToClient.Start();
        }

        public void NotifyHalfPipeClosed()
        {
            if (Interlocked.Decrement(ref _remainingHalfPipes) <= 0)
            {
                CloseBoth();
            }
        }

        public void ForceAbort()
        {
            CloseBoth();
        }

        private void CloseBoth()
        {
            if (Interlocked.CompareExchange(ref _closedAll, 1, 0) != 0) return;
            try { _upstream.Close(); } catch { }
            try { _client.Close(); } catch { }
        }
    }

    internal sealed class UdpReaderWorker
    {
        private readonly UdpAssociation _assoc;
        private readonly MultiLaneUdpMuxClient _udpMux;

        public UdpReaderWorker(UdpAssociation assoc, MultiLaneUdpMuxClient udpMux)
        {
            _assoc = assoc;
            _udpMux = udpMux;
        }

        public void Run()
        {
            UdpClient udp = _assoc.Udp;
            while (!_assoc.Closed)
            {
                try
                {
                    IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                    byte[] pkt = udp.Receive(ref remote);
                    if (pkt == null || pkt.Length < 10) continue;
                    _assoc.ClientEndPoint = remote;

                    // RFC 1928 UDP header: [RSV(2)][FRAG(1)][ATYP(1)][DST.ADDR][DST.PORT][DATA]
                    if (pkt[2] != 0x00) continue; // Ignore fragmented SOCKS5 UDP
                    byte atyp = pkt[3];
                    int pos = 4;
                    byte outAtyp = atyp;
                    byte[] ipBytes = null;

                    if (atyp == 0x01)
                    {
                        if (pkt.Length < pos + 6) continue;
                        ipBytes = new byte[4];
                        Buffer.BlockCopy(pkt, pos, ipBytes, 0, 4);
                        pos += 4;
                    }
                    else if (atyp == 0x04)
                    {
                        if (pkt.Length < pos + 18) continue;
                        ipBytes = new byte[16];
                        Buffer.BlockCopy(pkt, pos, ipBytes, 0, 16);
                        pos += 16;
                    }
                    else if (atyp == 0x03)
                    {
                        if (pkt.Length < pos + 1) continue;
                        int dlen = pkt[pos];
                        pos += 1;
                        if (pkt.Length < pos + dlen + 2) continue;
                        string host = Encoding.ASCII.GetString(pkt, pos, dlen);
                        pos += dlen;
                        try
                        {
                            IPAddress[] addrs = Dns.GetHostAddresses(host);
                            if (addrs.Length == 0) continue;
                            IPAddress chosen = addrs[0];
                            for (int i = 0; i < addrs.Length; i++)
                            {
                                if (addrs[i].AddressFamily == AddressFamily.InterNetwork)
                                {
                                    chosen = addrs[i];
                                    break;
                                }
                            }
                            ipBytes = chosen.GetAddressBytes();
                            outAtyp = (ipBytes.Length == 4) ? (byte)0x01 : (byte)0x04;
                        }
                        catch
                        {
                            continue;
                        }
                    }
                    else
                    {
                        continue;
                    }

                    int destPort = (pkt[pos] << 8) | pkt[pos + 1];
                    pos += 2;
                    int payloadLen = pkt.Length - pos;
                    if (payloadLen < 0) continue;

                    _udpMux.SendDatagram(_assoc, outAtyp, ipBytes, destPort, pkt, pos, payloadLen);
                }
                catch (ObjectDisposedException)
                {
                    break;
                }
                catch (SocketException)
                {
                    if (_assoc.Closed) break;
                    Thread.Sleep(5);
                }
                catch
                {
                    if (_assoc.Closed) break;
                }
            }
        }
    }

    internal static class Program
    {
        private static int _listenPort = 18090;
        private static int _upstreamSocksPort = 18088;
        private static int _upstreamUdpMuxPort = 18089;
        private static int _nextSessionId = 1;
        private static MultiLaneUdpMuxClient _udpMux;
        private static TcpListener _listener;

        public static int Main(string[] args)
        {
            if (args.Length >= 1 && args[0] == "--check")
            {
                Console.WriteLine("TURBO_BRIDGE_OK");
                return 0;
            }
            if (args.Length >= 1) int.TryParse(args[0], out _listenPort);
            if (args.Length >= 2) int.TryParse(args[1], out _upstreamSocksPort);
            if (args.Length >= 3) int.TryParse(args[2], out _upstreamUdpMuxPort);

            ThreadPool.SetMinThreads(512, 512);
            _udpMux = new MultiLaneUdpMuxClient(_upstreamUdpMuxPort);

            _listener = new TcpListener(IPAddress.Loopback, _listenPort);
            try
            {
                _listener.Start(512);
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine("TurboUSB SOCKS5 Bridge bind error on port " + _listenPort + ": " + ex.Message);
                _udpMux.Stop();
                return 1;
            }
            Console.WriteLine("TurboUSB v5.7 SOCKS5 Bridge READY [IOCP Async + 5-Lane DNS/UDP] on 127.0.0.1:" + _listenPort +
                " -> TCP:" + _upstreamSocksPort + " | UDP-Mux:" + _upstreamUdpMuxPort);

            Console.CancelKeyPress += new ConsoleCancelEventHandler(OnCancelKeyPress);

            try
            {
                WaitCallback acceptCallback = new WaitCallback(HandleClientCallback);
                while (true)
                {
                    TcpClient client = _listener.AcceptTcpClient();
                    ThreadPool.QueueUserWorkItem(acceptCallback, client);
                }
            }
            catch
            {
                return 0;
            }
            finally
            {
                _udpMux.Stop();
            }
        }

        private static void OnCancelKeyPress(object sender, ConsoleCancelEventArgs e)
        {
            if (_udpMux != null) _udpMux.Stop();
            try { if (_listener != null) _listener.Stop(); } catch { }
        }

        private static void HandleClientCallback(object state)
        {
            HandleClient((TcpClient)state);
        }

        private static void HandleClient(TcpClient client)
        {
            try
            {
                client.NoDelay = true;
                client.ReceiveBufferSize = 1048576;
                client.SendBufferSize = 1048576;
                NetworkStream stream = client.GetStream();

                // 1. SOCKS5 Greeting: [VER][NMETHODS][METHODS...]
                byte[] greetHdr = new byte[2];
                if (!ReadExact(stream, greetHdr, 0, 2) || greetHdr[0] != 0x05)
                {
                    client.Close();
                    return;
                }
                int nMethods = greetHdr[1];
                if (nMethods > 0)
                {
                    byte[] methods = new byte[nMethods];
                    if (!ReadExact(stream, methods, 0, nMethods))
                    {
                        client.Close();
                        return;
                    }
                }
                // Reply NO AUTH (0x05, 0x00)
                stream.Write(new byte[] { 0x05, 0x00 }, 0, 2);

                // 2. SOCKS5 Request Header: [VER][CMD][RSV][ATYP]
                byte[] reqHdr = new byte[4];
                if (!ReadExact(stream, reqHdr, 0, 4) || reqHdr[0] != 0x05)
                {
                    client.Close();
                    return;
                }

                byte cmd = reqHdr[1];
                byte atyp = reqHdr[3];
                byte[] addrRaw;

                if (atyp == 0x01)
                {
                    addrRaw = new byte[4];
                    if (!ReadExact(stream, addrRaw, 0, 4)) { client.Close(); return; }
                }
                else if (atyp == 0x03)
                {
                    byte[] lenBuf = new byte[1];
                    if (!ReadExact(stream, lenBuf, 0, 1)) { client.Close(); return; }
                    int dlen = lenBuf[0];
                    addrRaw = new byte[1 + dlen];
                    addrRaw[0] = (byte)dlen;
                    if (dlen > 0 && !ReadExact(stream, addrRaw, 1, dlen)) { client.Close(); return; }
                }
                else if (atyp == 0x04)
                {
                    addrRaw = new byte[16];
                    if (!ReadExact(stream, addrRaw, 0, 16)) { client.Close(); return; }
                }
                else
                {
                    SendSocksError(stream, 0x08);
                    client.Close();
                    return;
                }

                byte[] portRaw = new byte[2];
                if (!ReadExact(stream, portRaw, 0, 2)) { client.Close(); return; }

                if (cmd == 0x01)
                {
                    HandleTcpConnect(client, stream, reqHdr, addrRaw, portRaw);
                }
                else if (cmd == 0x03)
                {
                    HandleUdpAssociate(client, stream);
                }
                else
                {
                    SendSocksError(stream, 0x07);
                    client.Close();
                }
            }
            catch
            {
                try { client.Close(); } catch { }
            }
        }

        private static void HandleTcpConnect(TcpClient client, NetworkStream clientStream, byte[] reqHdr, byte[] addrRaw, byte[] portRaw)
        {
            TcpClient upstream = null;
            bool handedOff = false;
            try
            {
                upstream = new TcpClient();
                upstream.NoDelay = true;
                upstream.ReceiveBufferSize = 1048576;
                upstream.SendBufferSize = 1048576;
                try { upstream.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.KeepAlive, true); } catch { }
                upstream.Connect(IPAddress.Loopback, _upstreamSocksPort);
                NetworkStream upStream = upstream.GetStream();

                // Forward SOCKS5 greeting + original CONNECT frame to Android SOCKS5 engine
                upStream.Write(new byte[] { 0x05, 0x01, 0x00 }, 0, 3);

                byte[] upGreet = new byte[2];
                if (!ReadExact(upStream, upGreet, 0, 2) || upGreet[0] != 0x05 || upGreet[1] != 0x00)
                {
                    SendSocksError(clientStream, 0x01);
                    return;
                }

                byte[] fullReq = new byte[4 + addrRaw.Length + 2];
                Buffer.BlockCopy(reqHdr, 0, fullReq, 0, 4);
                Buffer.BlockCopy(addrRaw, 0, fullReq, 4, addrRaw.Length);
                Buffer.BlockCopy(portRaw, 0, fullReq, 4 + addrRaw.Length, 2);
                upStream.Write(fullReq, 0, fullReq.Length);

                // Hand off to non-blocking IOCP AsyncTcpBridge (0 blocked threads per socket)
                AsyncTcpBridge bridge = new AsyncTcpBridge(client, upstream);
                bridge.Start();
                handedOff = true;
            }
            catch
            {
                try { SendSocksError(clientStream, 0x05); } catch { }
            }
            finally
            {
                if (!handedOff)
                {
                    try { if (upstream != null) upstream.Close(); } catch { }
                    try { client.Close(); } catch { }
                }
            }
        }

        private static void HandleUdpAssociate(TcpClient tcpControl, NetworkStream controlStream)
        {
            UdpClient udp = new UdpClient(new IPEndPoint(IPAddress.Loopback, 0));
            udp.Client.ReceiveBufferSize = 1048576;
            udp.Client.SendBufferSize = 1048576;
            MultiLaneUdpMuxClient.DisableUdpConnReset(udp);

            int boundPort = ((IPEndPoint)udp.Client.LocalEndPoint).Port;
            int sessionId = Interlocked.Increment(ref _nextSessionId);
            if (sessionId == 0) sessionId = Interlocked.Increment(ref _nextSessionId);

            UdpAssociation assoc = new UdpAssociation();
            assoc.SessionId = sessionId;
            assoc.Udp = udp;
            _udpMux.Register(assoc);

            // Reply with 127.0.0.1:<boundPort>
            byte[] reply = new byte[]
            {
                0x05, 0x00, 0x00, 0x01,
                127, 0, 0, 1,
                (byte)((boundPort >> 8) & 0xFF),
                (byte)(boundPort & 0xFF)
            };
            controlStream.Write(reply, 0, reply.Length);

            // Receive UDP datagrams from tun2socks on a dedicated named-method thread
            UdpReaderWorker readerWorker = new UdpReaderWorker(assoc, _udpMux);
            Thread udpReader = new Thread(new ThreadStart(readerWorker.Run));
            udpReader.IsBackground = true;
            udpReader.Start();

            // Hold TCP control socket open per RFC 1928 until tun2socks closes it
            try
            {
                byte[] sink = new byte[64];
                while (controlStream.Read(sink, 0, sink.Length) > 0) { }
            }
            catch
            {
                // Normal TCP control close
            }
            finally
            {
                _udpMux.Unregister(sessionId);
                try { tcpControl.Close(); } catch { }
            }
        }

        private static void SendSocksError(Stream s, byte rep)
        {
            byte[] err = new byte[] { 0x05, rep, 0x00, 0x01, 0, 0, 0, 0, 0, 0 };
            s.Write(err, 0, err.Length);
        }

        private static bool ReadExact(Stream s, byte[] buf, int offset, int count)
        {
            int total = 0;
            while (total < count)
            {
                int r = s.Read(buf, offset + total, count - total);
                if (r <= 0) return false;
                total += r;
            }
            return true;
        }
    }
}
