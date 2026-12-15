package com.orbssexp.phonecam.protocol

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** A plain-socket desktop that speaks the native v1 protocol against a [PeerServer]. */
class FakeDesktop(port: Int, receiveBuffer: Int = 0) : AutoCloseable {
    val socket = Socket()
    private val decoder = Frames.Decoder()
    private val buf = ByteArray(64 * 1024)

    init {
        if (receiveBuffer > 0) socket.receiveBufferSize = receiveBuffer
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 3000)
    }

    fun send(bytes: ByteArray) {
        socket.getOutputStream().write(bytes)
        socket.getOutputStream().flush()
    }

    fun sendControlJson(json: String) = send(Frames.encode(Frames.TYPE_CONTROL, json.toByteArray(Charsets.UTF_8)))
    fun sendControl(c: Control) = sendControlJson(Control.toJson(c))

    /** Next frame, null on EOF; throws [SocketTimeoutException] when nothing arrives in [timeoutMs]. */
    fun readFrame(timeoutMs: Int = 3000): Frames.Frame? {
        socket.soTimeout = timeoutMs
        while (true) {
            decoder.next()?.let { return it }
            val n = try {
                socket.getInputStream().read(buf)
            } catch (e: SocketTimeoutException) {
                throw e
            } catch (e: IOException) {
                return null
            }
            if (n < 0) return null
            decoder.feed(buf, n)
        }
    }

    fun readControl(timeoutMs: Int = 3000): Control? {
        while (true) {
            val f = readFrame(timeoutMs) ?: return null
            if (f.type == Frames.TYPE_CONTROL) return Control.parse(f.payload.toString(Charsets.UTF_8))
        }
    }

    /** True when the server closes the connection within [timeoutMs]; data still in flight is discarded. */
    fun awaitClosed(timeoutMs: Long = 3000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                if (readFrame(200) == null) return true
            } catch (e: SocketTimeoutException) {
                // keep waiting
            } catch (e: ProtocolError) {
                return true
            }
        }
        return false
    }

    /** Runs hello / auth / auth_ok. With [badProof] the desktop proof is wrong. Returns the phone nonce. */
    fun handshake(k: ByteArray, pcNonce: String = Vectors.str("pc_nonce"), badProof: Boolean = false): String {
        sendControlJson(Handshake.toJson(Handshake.Hello(1, pcNonce)))
        val reply = Handshake.parse(readFrame()!!.payload.toString(Charsets.UTF_8)) as Handshake.AuthReply
        check(reply.proof == Auth.phoneProof(k, pcNonce, reply.nonce)) { "phone proof mismatch" }
        var proof = Auth.desktopProof(k, reply.nonce, pcNonce)
        if (badProof) proof = (if (proof[0] == '0') "1" else "0") + proof.substring(1)
        sendControlJson(Handshake.toJson(Handshake.AuthOk(proof)))
        return reply.nonce
    }

    override fun close() {
        try {
            socket.close()
        } catch (e: IOException) {
            // ignore
        }
    }
}
