package com.example.peak.player

import com.example.peak.domain.model.AddonStream
import com.example.peak.domain.model.MediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class StreamHandoffManagerTest {

    @Before
    fun setUp() {
        StreamHandoffManager.clear()
    }

    @After
    fun tearDown() {
        StreamHandoffManager.clear()
    }

    @Test
    fun setStream_storesStreamAndPeekReturnsItForCorrectIdentity() {
        val stream = AddonStream(name = "Test Stream", url = "https://example.com/video.mp4")
        StreamHandoffManager.setStream("550", MediaType.MOVIE, null, null, stream)

        val peeked = StreamHandoffManager.peekStream("550", MediaType.MOVIE)
        assertNotNull(peeked)
        assertEquals(stream, peeked?.stream)
        assertNull(peeked?.season)
        assertNull(peeked?.episode)
    }

    @Test
    fun setStream_withSeasonAndEpisode_storesAndReturnsContext() {
        val stream = AddonStream(name = "Test Stream", url = "https://example.com/video.mp4")
        StreamHandoffManager.setStream("123", MediaType.TV, season = 2, episode = 5, stream = stream)

        val retrieved = StreamHandoffManager.getAndClearStream("123", MediaType.TV)
        assertNotNull(retrieved)
        assertEquals(stream, retrieved?.stream)
        assertEquals(2, retrieved?.season)
        assertEquals(5, retrieved?.episode)
    }

    @Test
    fun getAndClearStream_matchingIdentity_returnsStreamAndClearsIt() {
        val stream = AddonStream(name = "Test Stream", url = "https://example.com/video.mp4")
        StreamHandoffManager.setStream("550", MediaType.MOVIE, stream = stream)

        val retrieved = StreamHandoffManager.getAndClearStream("550", MediaType.MOVIE)
        assertNotNull(retrieved)
        assertEquals(stream, retrieved?.stream)

        // Subsequent calls return null after clearing
        assertNull(StreamHandoffManager.peekStream("550", MediaType.MOVIE))
        assertNull(StreamHandoffManager.getAndClearStream("550", MediaType.MOVIE))
    }

    @Test
    fun getAndClearStream_mismatchedMediaId_returnsNullAndPreservesStream() {
        val stream = AddonStream(name = "Test Stream", url = "https://example.com/video.mp4")
        StreamHandoffManager.setStream("550", MediaType.MOVIE, stream = stream)

        // Query with different media ID ("999")
        val retrieved = StreamHandoffManager.getAndClearStream("999", MediaType.MOVIE)
        assertNull(retrieved)

        // Stream remains preserved for original media ID ("550")
        val correctPeek = StreamHandoffManager.peekStream("550", MediaType.MOVIE)
        assertNotNull(correctPeek)
        assertEquals(stream, correctPeek?.stream)
    }

    @Test
    fun getAndClearStream_mismatchedMediaType_returnsNullAndPreservesStream() {
        val stream = AddonStream(name = "Test Stream", url = "https://example.com/video.mp4")
        StreamHandoffManager.setStream("550", MediaType.MOVIE, stream = stream)

        // Query with different media type (TV instead of MOVIE)
        val retrieved = StreamHandoffManager.getAndClearStream("550", MediaType.TV)
        assertNull(retrieved)

        // Stream remains preserved for MOVIE type
        val correctPeek = StreamHandoffManager.peekStream("550", MediaType.MOVIE)
        assertNotNull(correctPeek)
        assertEquals(stream, correctPeek?.stream)
    }

    @Test
    fun setStream_replacesPendingStream() {
        val stream1 = AddonStream(name = "Stream 1", url = "https://example.com/1.mp4")
        val stream2 = AddonStream(name = "Stream 2", url = "https://example.com/2.mp4")

        StreamHandoffManager.setStream("550", MediaType.MOVIE, stream = stream1)
        StreamHandoffManager.setStream("550", MediaType.MOVIE, stream = stream2)

        val peeked = StreamHandoffManager.peekStream("550", MediaType.MOVIE)
        assertEquals(stream2, peeked?.stream)
    }

    @Test
    fun clear_resetsActiveStream() {
        val stream = AddonStream(name = "Test Stream", url = "https://example.com/video.mp4")
        StreamHandoffManager.setStream("550", MediaType.MOVIE, stream = stream)
        StreamHandoffManager.clear()

        assertNull(StreamHandoffManager.peekStream("550", MediaType.MOVIE))
    }
}
