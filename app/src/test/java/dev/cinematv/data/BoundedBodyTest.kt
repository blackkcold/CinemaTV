package dev.cinematv.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream

class BoundedBodyTest {
    @Test fun acceptsExactlyTheLimitAndRejectsOneMoreByte() {
        val body = ByteArray(16) { index -> ('a' + index).code.toByte() }
        assertArrayEquals(body, readBoundedBytes(ByteArrayInputStream(body), 16))
        assertThrows(LibreTvProtocolException::class.java) {
            readBoundedBytes(ByteArrayInputStream(body), 15)
        }
    }

    @Test fun multibyteUtf8IsCountedByBytesNotCharacters() {
        val text = "一二三".toByteArray(Charsets.UTF_8) // 9 bytes
        assertEquals(9, text.size)
        assertEquals("一二三", String(readBoundedBytes(ByteArrayInputStream(text), 9), Charsets.UTF_8))
        assertThrows(LibreTvProtocolException::class.java) {
            readBoundedBytes(ByteArrayInputStream(text), 8)
        }
    }
}
