package com.example.peak.domain.model

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class AddonStreamModelsTest {

    private val gson = Gson()

    @Test
    fun parseStream_withFullDebridMetadata_parsesCorrectly() {
        val json = """
        {
            "name": "Debrid Stream",
            "title": "Quality: 1080p",
            "infoHash": "0123456789abcdef0123456789abcdef01234567",
            "fileIdx": 2,
            "behaviorHints": {
                "notVideo": false,
                "audioDelayMs": -1500.5,
                "videoSize": 1234567890
            },
            "clientResolve": {
                "type": "debrid",
                "infoHash": "0123456789abcdef0123456789abcdef01234567",
                "service": "realdebrid",
                "isCached": true,
                "stream": {
                    "raw": {
                        "parsed": {
                            "raw_title": "Original.Title.1080p",
                            "year": 2026
                        }
                    }
                }
            },
            "subtitles": [
                {
                    "url": "https://example.com/sub.srt",
                    "lang": "en"
                }
            ]
        }
        """.trimIndent()

        val stream = gson.fromJson(json, AddonStream::class.java)

        assertEquals("Debrid Stream", stream.name)
        assertEquals("0123456789abcdef0123456789abcdef01234567", stream.infoHash)
        assertEquals(2, stream.fileIdx)

        val hints = stream.behaviorHints
        assertNotNull(hints)
        assertEquals(-1500.5, hints?.audioDelayMs)
        assertEquals(1234567890L, hints?.videoSize)

        val resolve = stream.clientResolve
        assertNotNull(resolve)
        assertEquals("debrid", resolve?.type)
        assertEquals("realdebrid", resolve?.service)
        assertEquals(true, resolve?.isCached)
        assertEquals("Original.Title.1080p", resolve?.stream?.raw?.parsed?.rawTitle)
        assertEquals(2026, resolve?.stream?.raw?.parsed?.year)

        val subtitles = stream.subtitles
        assertNotNull(subtitles)
        assertEquals(1, subtitles?.size)
        assertEquals("en", subtitles?.get(0)?.lang)
    }

    @Test
    fun parseStream_withUnknownProperties_ignoresSafely() {
        val json = """
        {
            "name": "HTTP Stream",
            "url": "https://example.com/video.mp4",
            "unknown_field": "some value"
        }
        """.trimIndent()

        val stream = gson.fromJson(json, AddonStream::class.java)
        assertEquals("HTTP Stream", stream.name)
        assertEquals("https://example.com/video.mp4", stream.url)
    }
}
