package com.example.cast

import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

data class H264ReceiverStatus(
    val isStreaming: Boolean = false,
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 0
)

/**
 * Phase 7.1: Projector-Side TCP H.264 Hardware Stream Receiver on Port 8082.
 * Binds incoming H.264 NAL stream directly to the active projector `TextureView` Surface via [H264SurfaceDecoder].
 */
class H264ReceiverServer(
    private val port: Int = H264StreamProtocol.DEFAULT_H264_PORT
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var acceptJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var activeClient: Socket? = null
    private val decoder = H264SurfaceDecoder()

    @Volatile
    private var activeSurface: Surface? = null

    private val _status = MutableStateFlow(H264ReceiverStatus())
    val status: StateFlow<H264ReceiverStatus> = _status.asStateFlow()

    fun start(onStreamStarted: () -> Unit = {}) {
        if (acceptJob?.isActive == true) return
        acceptJob = scope.launch {
            runCatching {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = ss
                while (isActive) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: continue
                    runCatching { activeClient?.close() }
                    activeClient = client
                    client.tcpNoDelay = true
                    client.receiveBufferSize = 256 * 1024
                    _status.value = _status.value.copy(isStreaming = true)
                    onStreamStarted()
                    attachClientToSurfaceIfReady()
                }
            }
        }
    }

    fun attachSurface(surface: Surface) {
        activeSurface = surface
        attachClientToSurfaceIfReady()
    }

    fun detachSurface() {
        activeSurface = null
        decoder.stop()
    }

    private fun attachClientToSurfaceIfReady() {
        val client = activeClient ?: return
        val surface = activeSurface ?: return
        if (client.isClosed) return
        decoder.startDecodingStream(
            inputStream = client.getInputStream(),
            outputSurface = surface,
            onResolutionChanged = { w, h, fps ->
                _status.value = H264ReceiverStatus(isStreaming = true, width = w, height = h, fps = fps)
            },
            onStreamClosed = {
                runCatching { client.close() }
                _status.value = H264ReceiverStatus(isStreaming = false)
            }
        )
    }

    fun stop() {
        acceptJob?.cancel()
        decoder.stop()
        runCatching { activeClient?.close() }
        runCatching { serverSocket?.close() }
        activeClient = null
        serverSocket = null
        _status.value = H264ReceiverStatus(isStreaming = false)
    }
}
