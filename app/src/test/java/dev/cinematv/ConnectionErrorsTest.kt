package dev.cinematv

import dev.cinematv.data.LibreTvHttpException
import dev.cinematv.data.LibreTvProtocolException
import org.junit.Assert.*
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException

class ConnectionErrorsTest {
    @Test fun categorizesAuthAndNetwork() {
        assertEquals(ConnectionFailure.AUTHENTICATION,
            ConnectionErrors.classify(Exception("HTTP 401: missing session")))
        assertEquals(ConnectionFailure.FORBIDDEN,
            ConnectionErrors.classify(Exception("HTTP 403")))
        assertEquals(ConnectionFailure.NETWORK,
            ConnectionErrors.classify(Exception("Connection refused")))
        assertEquals(ConnectionFailure.TIMEOUT,
            ConnectionErrors.classify(Exception("Socket timed out")))
    }

    @Test fun typedStatusCannotBeReclassifiedByAnUntrustedServerMessage() {
        assertEquals(ConnectionFailure.RATE_LIMITED,
            ConnectionErrors.classify(LibreTvHttpException(429, "unauthorized HTTP 401")))
        assertEquals(ConnectionFailure.SERVER,
            ConnectionErrors.classify(LibreTvHttpException(503, "HTTP 401")))
        assertEquals(ConnectionFailure.AUTHENTICATION,
            ConnectionErrors.classify(LibreTvHttpException(401, "未登录")))
        assertEquals(ConnectionFailure.PROTOCOL,
            ConnectionErrors.classify(LibreTvProtocolException("missing episodes")))
    }

    @Test fun failedConnectionsShowOnlyTheLocalizedNetworkMessage() {
        val failures = listOf(
            ConnectException("Failed to connect to /127.0.0.1:12345"),
            Exception("Failed to connect to /127.0.0.1:12345"),
            ConnectException(),
        )
        failures.forEach {
            assertEquals(ConnectionFailure.NETWORK, ConnectionErrors.classify(it))
            assertEquals("网络不可用或服务器无法访问", ConnectionErrors.message(it))
            assertFalse(ConnectionErrors.message(it).contains("127.0.0.1"))
        }
    }

    @Test fun timeoutHttpAndProtocolKeepPriorityOverConnectionText() {
        assertEquals(ConnectionFailure.TIMEOUT,
            ConnectionErrors.classify(SocketTimeoutException("Failed to connect")))
        assertEquals(ConnectionFailure.TIMEOUT,
            ConnectionErrors.classify(Exception("Failed to connect: timed out")))
        assertEquals(ConnectionFailure.FORBIDDEN,
            ConnectionErrors.classify(LibreTvHttpException(403, "Failed to connect")))
        assertEquals(ConnectionFailure.PROTOCOL,
            ConnectionErrors.classify(LibreTvProtocolException("Failed to connect")))
    }
}
