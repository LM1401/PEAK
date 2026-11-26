package com.example.peak.player.network

import okhttp3.Dns
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException

class IPv4FirstDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        try {
            val addresses = InetAddress.getAllByName(hostname).toList()
            return addresses.sortedByDescending { it is Inet4Address }
        } catch (e: NullPointerException) {
            throw UnknownHostException("Broken system behaviour for dns lookup of $hostname").apply {
                initCause(e)
            }
        }
    }
}