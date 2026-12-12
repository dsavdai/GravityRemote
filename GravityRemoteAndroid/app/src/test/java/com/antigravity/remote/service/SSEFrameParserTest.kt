package com.antigravity.remote.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SSEFrameParserTest {
    @Test
    fun handlesSplitMultiByteUtf8AndCrlfAndMultilineData() {
        val rawStream = (
            "id: 42\r\n" +
                "event: message\r\n" +
                "data: {\"type\":\"text_delta\",\r\n" +
                "data: \"delta\":\"你好，反重力安卓版\"}\r\n" +
                "\r\n"
            ).toByteArray(Charsets.UTF_8)

        val parser = SSEFrameParser()
        val frames = mutableListOf<SSEFrame>()
        for (b in rawStream) {
            parser.append(b.toInt() and 0xFF)?.let { frames.add(it) }
        }
        parser.flush()?.let { frames.add(it) }

        assertEquals(1, frames.size)
        val f = frames[0]
        assertNotNull(f)
        assertEquals("42", f.id)
        assertEquals("message", f.event)
        assertEquals("{\"type\":\"text_delta\",\n\"delta\":\"你好，反重力安卓版\"}", f.data)
    }
}
