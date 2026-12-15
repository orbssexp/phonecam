package com.orbssexp.phonecam.protocol

import com.orbssexp.phonecam.protocol.Vectors.b
import com.orbssexp.phonecam.protocol.Vectors.hex
import com.orbssexp.phonecam.protocol.Vectors.i
import com.orbssexp.phonecam.protocol.Vectors.l
import com.orbssexp.phonecam.protocol.Vectors.s
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class PeerServerTest {
    private class RecordingAdvertiser : Advertiser {
        @Volatile var name: String? = null
        @Volatile var port: Int = -1
        @Volatile var id: String? = null
        @Volatile var stopped = false
        override fun start(name: String, port: Int, serviceId: String) {
            this.name = name; this.port = port; this.id = serviceId
        }
        override fun stop() { stopped = true }
    }

    private class RecordingEvents : PeerEvents {
        val sets = CopyOnWriteArrayList<Control.Set>()
        val keyframes = AtomicInteger()
        val connected = AtomicInteger()
        override fun onSet(set: Control.Set) { sets += set }
        override fun onKeyframeRequested() { keyframes.incrementAndGet() }
        override fun onDesktopConnected(authenticated: Boolean) { if (authenticated) connected.incrementAndGet() }
    }

    private val k = Vectors.k
    private val advertiser = RecordingAdvertiser()
    private val events = RecordingEvents()
    private val desktops = mutableListOf<FakeDesktop>()
    private var server: PeerServer? = null

    private fun newServer(
        preferredPort: Int = 0,
        handshakeTimeoutMs: Long = 5_000,
        rxWatchdogMs: Long = 6_000,
        maxPendingPeers: Int = 4,
    ): PeerServer {
        val s = PeerServer(
            secret = k, deviceName = "Test Phone", preferredPort = preferredPort,
            advertiser = advertiser, events = events, log = {},
            statusProvider = { 0.5f to true },
            handshakeTimeoutMs = handshakeTimeoutMs, rxWatchdogMs = rxWatchdogMs, maxPendingPeers = maxPendingPeers,
        )
        s.start()
        server = s
        return s
    }

    private fun desktop(s: PeerServer, receiveBuffer: Int = 0): FakeDesktop =
        FakeDesktop(s.port, receiveBuffer).also { desktops += it }

    /** Connects and authenticates one desktop and waits until the server reports it. */
    private fun authed(s: PeerServer, receiveBuffer: Int = 0): FakeDesktop {
        val before = events.connected.get()
        val d = desktop(s, receiveBuffer)
        d.handshake(k)
        await("desktop connected") { events.connected.get() > before }
        return d
    }

    private fun await(what: String, timeoutMs: Long = 5_000, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("timeout waiting for: $what")
            Thread.sleep(5)
        }
    }

    @AfterEach fun cleanup() {
        desktops.forEach { it.close() }
        server?.stop()
    }

    private val keyVec get() = Vectors.frame("video_key")
    private val deltaVec get() = Vectors.frame("video_delta")

    private fun PeerServer.sendVec(v: kotlinx.serialization.json.JsonObject) =
        sendVideo(v.l("pts_us"), v.b("keyframe"), v.i("rot"), hex(v.s("annexb_hex")))

    @Test fun handshake_completes_and_peer_becomes_active() {
        val s = newServer()
        val d = authed(s)
        assertEquals(1, events.connected.get())
        s.sendControl(Control.Resumed)
        assertEquals(Control.Resumed, d.readControl())
    }

    @Test fun wrong_proof_closes_socket() {
        val s = newServer()
        val d = desktop(s)
        d.handshake(k, badProof = true)
        assertTrue(d.awaitClosed())
        assertEquals(0, events.connected.get())
    }

    @Test fun silent_peer_is_closed_after_handshake_timeout() {
        val s = newServer(handshakeTimeoutMs = 300)
        val d = desktop(s)
        assertTrue(d.awaitClosed(3000))
    }

    @Test fun second_authenticated_desktop_replaces_first() {
        val s = newServer()
        val first = authed(s)
        val second = authed(s)
        assertTrue(first.awaitClosed())
        s.sendControl(Control.Keyframe)
        assertEquals(Control.Keyframe, second.readControl())
        assertEquals(2, events.connected.get())
    }

    @Test fun more_than_four_pending_peers_evicts_the_oldest() {
        val s = newServer(handshakeTimeoutMs = 30_000)
        val peers = (1..5).map { desktop(s).also { Thread.sleep(30) } }
        assertTrue(peers[0].awaitClosed())
        // the newest one is still waiting for a hello
        assertThrows(SocketTimeoutException::class.java) { peers[4].readFrame(300) }
    }

    @Test fun ping_gets_pong_with_same_t() {
        val s = newServer()
        val d = authed(s)
        d.sendControl(Control.Ping(987654321L))
        assertEquals(Control.Pong(987654321L, 0.5f, true), d.readControl())
    }

    @Test fun keyframe_request_reaches_events() {
        val s = newServer()
        val d = authed(s)
        d.sendControlJson("""{"type":"keyframe"}""")
        await("keyframe request") { events.keyframes.get() == 1 }
    }

    @Test fun set_reaches_events_with_fields() {
        val s = newServer()
        val d = authed(s)
        d.sendControlJson("""{"type":"set","profile":"fps60","zoom":2.5,"torch":true,"lens":"2"}""")
        await("set") { events.sets.isNotEmpty() }
        assertEquals(Control.Set("fps60", 2.5f, true, "2"), events.sets[0])
    }

    @Test fun video_frames_arrive_with_pts_flags_rot_and_annexb_intact() {
        val s = newServer()
        val d = authed(s)
        s.sendVec(keyVec)
        s.sendVec(deltaVec)
        for (v in listOf(keyVec, deltaVec)) {
            val f = d.readFrame()!!
            assertEquals(Frames.TYPE_VIDEO, f.type)
            val expected = hex(v.s("frame_hex")).copyOfRange(5, hex(v.s("frame_hex")).size)
            assertArrayEquals(expected, f.payload)
        }
    }

    @Test fun deltas_are_dropped_until_first_keyframe_after_auth() {
        val s = newServer()
        val d = authed(s)
        s.sendVec(deltaVec)
        s.sendVec(keyVec)
        s.sendVec(deltaVec)
        val first = d.readFrame()!!
        assertArrayEquals(hex(keyVec.s("frame_hex")).copyOfRange(5, hex(keyVec.s("frame_hex")).size), first.payload)
        val second = d.readFrame()!!
        assertArrayEquals(hex(deltaVec.s("frame_hex")).copyOfRange(5, hex(deltaVec.s("frame_hex")).size), second.payload)
        assertThrows(SocketTimeoutException::class.java) { d.readFrame(200) }
    }

    @Test fun slow_reader_triggers_backpressure_drop_then_keyframe_request() {
        val s = newServer()
        s.bitrateBps = 5_000_000 // limit 600 KB
        val d = authed(s, receiveBuffer = 4096)
        s.sendVideo(1, true, 0, ByteArray(1000))
        val big = ByteArray(100_000)
        var pts = 2L
        // The desktop does not read: the backlog grows until the limit is passed.
        val deadline = System.currentTimeMillis() + 20_000
        while (s.backlogBytes() <= 600_000) {
            check(System.currentTimeMillis() < deadline) { "backlog never grew" }
            s.sendVideo(pts++, false, 0, big)
            Thread.sleep(1)
        }
        val backlogAtLimit = s.backlogBytes()
        s.sendVideo(pts++, false, 0, big) // dropped: backlog must not grow
        assertTrue(s.backlogBytes() <= backlogAtLimit)
        assertEquals(0, events.keyframes.get())
        // Now drain; once the backlog is small the server asks for a keyframe.
        val drain = Thread {
            try {
                while (d.readFrame(500) != null) { /* discard */ }
            } catch (e: Exception) { /* closed or idle */ }
        }.also { it.isDaemon = true; it.start() }
        await("keyframe request after recovery", timeoutMs = 20_000) {
            s.sendVideo(pts++, false, 0, ByteArray(100))
            events.keyframes.get() >= 1
        }
        // A keyframe now goes through again.
        s.sendVideo(pts++, true, 0, ByteArray(100))
        drain.join(100)
    }

    @Test fun rx_watchdog_closes_silent_active_peer() {
        val s = newServer(rxWatchdogMs = 300)
        val d = authed(s)
        assertTrue(d.awaitClosed(3000))
    }

    @Test fun falls_back_to_ephemeral_port_when_preferred_is_taken() {
        ServerSocket(0).use { taken ->
            val s = newServer(preferredPort = taken.localPort)
            assertNotEquals(taken.localPort, s.port)
            assertTrue(s.port > 0)
            assertEquals(s.port, advertiser.port)
            // and it still works
            authed(s)
        }
    }

    @Test fun advertiser_receives_name_port_and_service_id() {
        val s = newServer()
        assertEquals("Test Phone", advertiser.name)
        assertEquals(s.port, advertiser.port)
        assertEquals(Vectors.str("service_id"), advertiser.id)
        assertNotNull(advertiser.id)
        s.stop()
        assertTrue(advertiser.stopped)
        assertFalse(advertiser.port == 0)
    }
}
