package com.orbssexp.phonecam.protocol

import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * TCP server for the native v1 protocol. The desktop connects and speaks first (`hello`); the phone answers
 * `auth`, verifies `auth_ok`, and the peer becomes the single active desktop. Sockets, clock and timeouts are
 * injectable so everything is tested on the JVM with a fake desktop.
 */
class PeerServer(
    private val secret: ByteArray,
    private val deviceName: String,
    private val preferredPort: Int = 47810,
    private val advertiser: Advertiser,
    private val events: PeerEvents,
    private val log: (String) -> Unit,
    private val statusProvider: () -> Pair<Float?, Boolean?>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val handshakeTimeoutMs: Long = 5_000,
    private val rxWatchdogMs: Long = 6_000,
    private val maxPendingPeers: Int = 4,
) {
    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val pending = ArrayList<Peer>()
    private var active: Peer? = null
    private var running = false
    private val nextId = AtomicInteger(1)

    @Volatile private var backpressure = Backpressure(DEFAULT_BITRATE, clock)

    /** Target encoder bitrate; feeds the backpressure limit. */
    @Volatile var bitrateBps: Int = DEFAULT_BITRATE
        set(value) {
            field = value
            synchronized(lock) { backpressure = Backpressure(value, clock) }
        }

    val port: Int get() = serverSocket?.localPort ?: 0

    fun start() {
        synchronized(lock) {
            if (running) return
            val ss = bindServer()
            serverSocket = ss
            running = true
            acceptThread = Thread({ acceptLoop(ss) }, "phonecam-accept").also {
                it.isDaemon = true
                it.start()
            }
        }
        advertiser.start(deviceName, port, Auth.serviceId(secret))
        log("server listening on port $port")
    }

    fun stop() {
        val peers: List<Peer>
        val ss: ServerSocket?
        synchronized(lock) {
            if (!running) return
            running = false
            ss = serverSocket
            peers = pending.toList() + listOfNotNull(active)
            pending.clear()
            active = null
        }
        advertiser.stop()
        try { ss?.close() } catch (e: IOException) { /* ignore */ }
        peers.forEach { it.close("server stopped") }
        acceptThread?.join(1000)
    }

    fun sendControl(c: Control) {
        val p = synchronized(lock) { active } ?: return
        p.enqueue(Frames.encode(Frames.TYPE_CONTROL, Control.toJson(c).toByteArray(Charsets.UTF_8)))
    }

    /**
     * Sends one access unit to the active desktop. Deltas are dropped until the first keyframe after (re)auth,
     * and while backpressure says so; a keyframe request goes out through [PeerEvents] after recovery.
     */
    fun sendVideo(ptsUs: Long, keyframe: Boolean, rot: Int, annexB: ByteArray) {
        val p: Peer
        val bp: Backpressure
        synchronized(lock) {
            p = active ?: return
            bp = backpressure
        }
        if (p.awaitingFirstKeyframe) {
            if (!keyframe) return
            p.awaitingFirstKeyframe = false
        }
        val drop = bp.shouldDrop(keyframe, p.backlog.get())
        if (bp.needsKeyframeRequest()) events.onKeyframeRequested()
        if (drop) return
        p.enqueue(Frames.encode(Frames.TYPE_VIDEO, Frames.videoPayload(ptsUs, keyframe, rot, annexB)))
    }

    fun backlogBytes(): Int = synchronized(lock) { active }?.backlog?.get() ?: 0

    private fun bindServer(): ServerSocket {
        for (attempt in 1..2) {
            try {
                val ss = ServerSocket()
                try {
                    ss.bind(InetSocketAddress(preferredPort))
                    return ss
                } catch (e: IOException) {
                    ss.close()
                    throw e
                }
            } catch (e: IOException) {
                log("bind $preferredPort failed (attempt $attempt): ${e.message}")
                if (attempt == 1) Thread.sleep(100)
            }
        }
        val ss = ServerSocket()
        ss.bind(InetSocketAddress(0))
        return ss
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (true) {
            val sock = try {
                ss.accept()
            } catch (e: IOException) {
                if (!ss.isClosed) log("accept failed: ${e.message}")
                return
            }
            try {
                sock.tcpNoDelay = true
            } catch (e: IOException) { /* ignore */ }
            val peer = Peer(nextId.getAndIncrement(), sock)
            val evicted = ArrayList<Peer>()
            synchronized(lock) {
                pending += peer
                while (pending.size > maxPendingPeers) evicted += pending.removeAt(0)
            }
            evicted.forEach { it.close("evicted: too many pending peers") }
            Thread({ serve(peer) }, "phonecam-peer-${peer.id}").also {
                it.isDaemon = true
                it.start()
            }
        }
    }

    private fun serve(p: Peer) {
        try {
            if (!handshake(p)) return
            if (!activate(p)) return
            readLoop(p)
        } catch (e: SocketTimeoutException) {
            p.close(if (p.authenticated) "no data for ${rxWatchdogMs}ms" else "handshake timeout")
        } catch (e: ProtocolError) {
            p.close("protocol error: ${e.message}")
        } catch (e: IOException) {
            p.close("io: ${e.message}")
        } catch (e: RuntimeException) {
            p.close("error: ${e.javaClass.simpleName}")
        } finally {
            p.close("done")
        }
    }

    /** Waits for hello, answers auth, verifies auth_ok. Returns false (peer closed) on any failure. */
    private fun handshake(p: Peer): Boolean {
        val deadline = clock() + handshakeTimeoutMs
        val hello = p.readHandshake(deadline) as? Handshake.Hello
        if (hello == null || hello.v != 1 || hello.nonce.isEmpty() || hello.nonce.length > MAX_NONCE) {
            p.close("bad hello")
            return false
        }
        val phoneNonce = Auth.newNonce()
        p.writeDirect(
            Frames.encode(
                Frames.TYPE_CONTROL,
                Handshake.toJson(Handshake.AuthReply(phoneNonce, Auth.phoneProof(secret, hello.nonce, phoneNonce)))
                    .toByteArray(Charsets.UTF_8),
            ),
        )
        val ok = p.readHandshake(deadline) as? Handshake.AuthOk
        if (ok == null || !Auth.verifyDesktopProof(secret, phoneNonce, hello.nonce, ok.proof)) {
            p.close("bad auth proof")
            return false
        }
        return true
    }

    private fun activate(p: Peer): Boolean {
        val previous: Peer?
        synchronized(lock) {
            if (!running || p.closed) return false
            pending.remove(p)
            previous = active
            active = p
            p.authenticated = true
            backpressure = Backpressure(bitrateBps, clock)
        }
        p.startWriter()
        previous?.close("replaced by a newer desktop")
        log("desktop #${p.id} authenticated")
        events.onDesktopConnected(true)
        return true
    }

    private fun readLoop(p: Peer) {
        while (!p.closed) {
            val f = p.readFrame(clock() + rxWatchdogMs) ?: return
            if (f.type != Frames.TYPE_CONTROL) continue
            when (val c = Control.parse(f.payload.toString(Charsets.UTF_8))) {
                is Control.Ping -> {
                    val (battery, charging) = statusProvider()
                    p.enqueue(
                        Frames.encode(
                            Frames.TYPE_CONTROL,
                            Control.toJson(Control.Pong(c.t, battery, charging)).toByteArray(Charsets.UTF_8),
                        ),
                    )
                }
                Control.Keyframe -> events.onKeyframeRequested()
                is Control.Set -> events.onSet(c)
                else -> Unit
            }
        }
    }

    private fun peerClosed(p: Peer, reason: String) {
        synchronized(lock) {
            pending.remove(p)
            if (active === p) active = null
        }
        log("close #${p.id}: $reason")
    }

    private inner class Peer(val id: Int, val socket: Socket) {
        @Volatile var closed = false
        @Volatile var authenticated = false
        @Volatile var awaitingFirstKeyframe = true
        val backlog = AtomicInteger(0)

        private val decoder = Frames.Decoder()
        private val readBuf = ByteArray(16 * 1024)
        private val queue = LinkedBlockingQueue<ByteArray>()
        private var writer: Thread? = null

        /** Reads one frame, blocking up to [deadlineMs] (per [clock]); null on EOF. */
        fun readFrame(deadlineMs: Long): Frames.Frame? {
            while (true) {
                decoder.next()?.let { return it }
                val remaining = deadlineMs - clock()
                if (remaining <= 0) throw SocketTimeoutException()
                socket.soTimeout = remaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val n = socket.getInputStream().read(readBuf)
                if (n < 0) return null
                decoder.feed(readBuf, n)
            }
        }

        /** Next handshake message, skipping non-control frames; null on EOF or an unparsable message. */
        fun readHandshake(deadlineMs: Long): Handshake.Message? {
            while (true) {
                val f = readFrame(deadlineMs) ?: return null
                if (f.type != Frames.TYPE_CONTROL) continue
                return Handshake.parse(f.payload.toString(Charsets.UTF_8))
            }
        }

        fun writeDirect(bytes: ByteArray) {
            val out = socket.getOutputStream()
            out.write(bytes)
            out.flush()
        }

        fun enqueue(bytes: ByteArray) {
            if (closed) return
            backlog.addAndGet(bytes.size)
            queue.add(bytes)
        }

        fun startWriter() {
            writer = Thread({
                try {
                    val out = socket.getOutputStream()
                    while (!closed) {
                        val b = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        out.write(b)
                        out.flush()
                        backlog.addAndGet(-b.size)
                    }
                } catch (e: IOException) {
                    close("write failed: ${e.message}")
                } catch (e: InterruptedException) {
                    // closing
                }
            }, "phonecam-writer-$id").also {
                it.isDaemon = true
                it.start()
            }
        }

        @Synchronized fun close(reason: String) {
            if (closed) return
            closed = true
            try { socket.close() } catch (e: IOException) { /* ignore */ }
            queue.clear()
            backlog.set(0)
            peerClosed(this, reason)
        }
    }

    private companion object {
        const val DEFAULT_BITRATE = 5_000_000
        const val MAX_NONCE = 128
    }
}
