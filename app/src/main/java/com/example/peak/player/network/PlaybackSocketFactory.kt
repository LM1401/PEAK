package com.example.peak.player.network

import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory

class PlaybackSocketFactory : SocketFactory() {
    private val defaultFactory = getDefault()

    override fun createSocket(): Socket {
        return defaultFactory.createSocket().apply {
            tcpNoDelay = true
            try {
                receiveBufferSize = 8 * 1024 * 1024
            } catch (e: Exception) {
                // Ignore if kernel rejects
            }
        }
    }

    override fun createSocket(host: String, port: Int): Socket {
        return defaultFactory.createSocket(host, port).apply { tcpNoDelay = true }
    }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
        return defaultFactory.createSocket(host, port, localHost, localPort).apply { tcpNoDelay = true }
    }

    override fun createSocket(host: InetAddress, port: Int): Socket {
        return defaultFactory.createSocket(host, port).apply { tcpNoDelay = true }
    }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket {
        return defaultFactory.createSocket(address, port, localAddress, localPort).apply { tcpNoDelay = true }
    }
}