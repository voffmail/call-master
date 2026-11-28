package space.csky.callmaster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.csky.callmaster.net.SseParser

class SseParserTest {

    @Test
    fun parsesSingleFrame() {
        val parser = SseParser()
        val frames = parser.push("data: {\"type\":\"server.connected\"}\n\n")
        assertEquals(1, frames.size)
        assertEquals("{\"type\":\"server.connected\"}", frames[0].data)
    }

    @Test
    fun handlesPartialChunks() {
        val parser = SseParser()
        assertTrue(parser.push("data: {\"type\":\"ses").isEmpty())
        assertTrue(parser.push("sion.step.ended\"}").isEmpty())
        val frames = parser.push("\n\n")
        assertEquals(1, frames.size)
        assertEquals("{\"type\":\"session.step.ended\"}", frames[0].data)
    }

    @Test
    fun handlesMultipleFramesInOneChunk() {
        val parser = SseParser()
        val frames = parser.push("data: one\n\ndata: two\n\n")
        assertEquals(2, frames.size)
        assertEquals("one", frames[0].data)
        assertEquals("two", frames[1].data)
    }

    @Test
    fun handlesMultilineDataAndEventField() {
        val parser = SseParser()
        val frames = parser.push("event: custom\ndata: line1\ndata: line2\n\n")
        assertEquals(1, frames.size)
        assertEquals("custom", frames[0].event)
        assertEquals("line1\nline2", frames[0].data)
    }

    @Test
    fun ignoresCommentsHeartbeatsAndCrlf() {
        val parser = SseParser()
        val frames = parser.push(": heartbeat\r\n\r\ndata: x\r\n\r\n")
        assertEquals(1, frames.size)
        assertEquals("x", frames[0].data)
    }

    @Test
    fun dropsEmptyFrames() {
        val parser = SseParser()
        assertTrue(parser.push("\n\n\n").isEmpty())
    }
}
