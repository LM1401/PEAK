package com.example.peak.server

import fi.iki.elonen.NanoHTTPD
import java.io.IOException

class PeakPhoneConfigServer(
    port: Int,
    private val sessionToken: String,
    private val onConfigUpdate: (String) -> Unit
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val method = session.method
        val uri = session.uri
        val token = session.headers["authorization"]?.removePrefix("Bearer ")?.trim()

        if (token != sessionToken) {
            return newFixedLengthResponse(Response.Status.UNAUTHORIZED, MIME_PLAINTEXT, "Unauthorized")
        }

        return when {
            method == Method.POST && uri == "/config" -> {
                val map = mutableMapOf<String, String>()
                try {
                    session.parseBody(map)
                    val body = map["postData"] ?: ""
                    onConfigUpdate(body)
                    newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "Success")
                } catch (e: Exception) {
                    newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Error parsing body")
                }
            }
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found")
        }
    }

    companion object {
        fun startServer(token: String, onUpdate: (String) -> Unit): PeakPhoneConfigServer? {
            for (port in 8080..8089) {
                try {
                    val server = PeakPhoneConfigServer(port, token, onUpdate)
                    server.start(SOCKET_READ_TIMEOUT, false)
                    return server
                } catch (e: IOException) {
                    // Try next port
                }
            }
            return null
        }
    }
}