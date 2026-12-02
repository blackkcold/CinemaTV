package dev.cinematv.playback

import androidx.media3.common.PlaybackException

/**
 * User-facing copy for a playback failure.
 *
 * Never include [PlaybackException.message]: HTTP/data-source failures can carry the signed
 * CDN URL and its query parameters, and the player panel is a public surface. The mapping is
 * by stable Media3 error code, so a media URL never reaches the screen or the failover text.
 */
object PlaybackErrorCopy {
    fun text(errorCode: Int): String = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
            "网络或片源连接失败，请检查片源与网络后重试。"

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED ->
            "此设备无法解码该视频，请尝试其他片源或画质。"

        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
            "音频轨初始化失败，请尝试其他片源。"

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
            "视频格式无法解析，请尝试其他片源。"

        else -> "视频解码或网络错误，请重试或更换片源。"
    }
}
