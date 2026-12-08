package com.arc2898.selftrack.sync

import android.content.Context
import android.util.Log
import com.arc2898.selftrack.security.EncryptedStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class SyncPeerInfo(
    val peerId: String,
    val address: String,
    val isConnected: Boolean
)

class CrossPlatformSyncManager(
    private val context: Context,
    private val encryptedStorage: EncryptedStorageManager,
    private val port: Int = 8989
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var server: SecureSyncServer? = null

    private val _syncState = MutableStateFlow(false)
    val syncState: StateFlow<Boolean> = _syncState.asStateFlow()

    private val _connectedPeers = MutableStateFlow<List<SyncPeerInfo>>(emptyList())
    val connectedPeers: StateFlow<List<SyncPeerInfo>> = _connectedPeers.asStateFlow()

    private val syncSecretKey: SecretKeySpec by lazy {
        val pass = encryptedStorage.getSecureString("sync_shared_secret")
        require(pass.isNotBlank()) { "Configure a sync shared secret before sending telemetry." }
        val sha = MessageDigest.getInstance("SHA-256")
        SecretKeySpec(sha.digest(pass.toByteArray(Charsets.UTF_8)), "AES")
    }

    fun startSyncServer() {
        if (server != null) return
        try {
            server = SecureSyncServer(port).apply {
                isReuseAddr = true
                start()
            }
            _syncState.value = true
            Log.d("CrossPlatformSync", "Encrypted Sync Server started on port $port")
        } catch (e: Exception) {
            Log.e("CrossPlatformSync", "Failed to start sync server", e)
            _syncState.value = false
        }
    }

    fun stopSyncServer() {
        runCatching {
            server?.stop()
            server = null
            _syncState.value = false
            _connectedPeers.value = emptyList()
        }
    }

    fun broadcastTelemetry(jsonPayload: String) {
        val encrypted = encryptPayload(jsonPayload)
        scope.launch {
            server?.broadcast(encrypted)
        }
    }

    private fun encryptPayload(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, syncSecretKey)
        val iv = cipher.iv
        val encryptedBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encryptedBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encryptedBytes, 0, combined, iv.size, encryptedBytes.size)
        return android.util.Base64.encodeToString(combined, android.util.Base64.NO_WRAP)
    }

    private inner class SecureSyncServer(port: Int) : WebSocketServer(InetSocketAddress(port)) {
        override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
            val peerId = conn.remoteSocketAddress?.toString() ?: "Unknown Peer"
            Log.d("CrossPlatformSync", "Peer connected: $peerId")
            updatePeers()
        }

        override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
            Log.d("CrossPlatformSync", "Peer disconnected")
            updatePeers()
        }

        override fun onMessage(conn: WebSocket, message: String) {
            Log.d("CrossPlatformSync", "Received encrypted message from cross-platform peer")
            // Handle sync requests or acknowledgments if needed
        }

        override fun onError(conn: WebSocket?, ex: Exception) {
            Log.e("CrossPlatformSync", "Sync server error", ex)
        }

        override fun onStart() {
            Log.d("CrossPlatformSync", "Sync server started successfully")
        }

        private fun updatePeers() {
            val peers = connections.mapIndexed { index, ws ->
                SyncPeerInfo(
                    peerId = "Peer #${index + 1}",
                    address = ws.remoteSocketAddress?.toString() ?: "Unknown",
                    isConnected = ws.isOpen
                )
            }
            _connectedPeers.value = peers
        }
    }
}
