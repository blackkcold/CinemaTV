package dev.cinematv.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackErrorCopyTest {
    private val codes = listOf(
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_UNSPECIFIED,
    )

    @Test
    fun everyKnownFailureHasReadableCopyWithoutTransportDetail() {
        for (code in codes) {
            val text = PlaybackErrorCopy.text(code)
            assertTrue("blank copy for $code", text.isNotBlank())
            for (leak in listOf("http", "://", "%", "?", "&")) {
                assertFalse("transport detail in copy for $code: $text", text.contains(leak, ignoreCase = true))
            }
        }
    }

    @Test
    fun unknownCodesUseTheGenericCopy() {
        assertTrue(PlaybackErrorCopy.text(Int.MAX_VALUE).isNotBlank())
        assertTrue(PlaybackErrorCopy.text(PlaybackException.ERROR_CODE_UNSPECIFIED).isNotBlank())
    }
}
