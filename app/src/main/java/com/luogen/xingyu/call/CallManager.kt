package com.luogen.xingyu.call

import android.content.Context
import android.media.AudioManager
import android.view.View
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Protocol
import com.luogen.xingyu.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class CallParticipant(
    val userId: String,
    val name: String,
    val videoOn: Boolean = true,
    val audioOn: Boolean = true
)

data class CallUiState(
    val active: Boolean = false,
    val incoming: Boolean = false,
    val video: Boolean = false,
    val convId: String = "",
    val convName: String = "",
    val callId: String = "",
    val peerId: String = "",
    val selfId: String = "",
    val participants: List<CallParticipant> = emptyList(),
    val connecting: Boolean = false,
    val connected: Boolean = false,
    val startedAt: Long = 0L,
    val muted: Boolean = false,
    val cameraOff: Boolean = false,
    val speakerOn: Boolean = false,
    val frontCamera: Boolean = true,
    val group: Boolean = false,
    val error: String = "",
    val ended: Boolean = false
)

class CallManager {
    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    var eglBase: EglBase? = null
        private set
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private val remoteRenderers = ConcurrentHashMap<String, SurfaceViewRenderer>()
    private val remoteTracks = ConcurrentHashMap<String, VideoTrack>()

    private data class PeerConn(
        val userId: String,
        var pc: PeerConnection? = null,
        var pendingCandidates: MutableList<IceCandidate> = mutableListOf(),
        var videoOn: Boolean = true,
        var audioOn: Boolean = true
    )

    private val peers = ConcurrentHashMap<String, PeerConn>()
    private var timerJob: Job? = null
    private var ringJob: Job? = null
    private var audioManager: AudioManager? = null
    private var initialized = false
    private var conv: Conversation? = null
    @Volatile private var pendingOffer: Pair<String, SessionDescription>? = null

    private val iceServers = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302",
        "stun:stun.miwifi.com:3478",
        "stun:stun.chat.bilibili.com:3478"
    )

    fun init(context: Context) {
        this.context = context.applicationContext
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private fun ensureFactory() {
        if (initialized && factory != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val egl = EglBase.create()
        eglBase = egl
        val encoder = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        val decoder = DefaultVideoDecoderFactory(egl.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .setVideoEncoderFactory(encoder)
            .setVideoDecoderFactory(decoder)
            .createPeerConnectionFactory()
        initialized = true
    }

    private fun createLocalTracks(needVideo: Boolean) {
        val f = factory ?: return
        if (audioTrack == null) {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            }
            audioSource = f.createAudioSource(constraints)
            audioTrack = f.createAudioTrack("xingyu_audio", audioSource)
        }
        if (needVideo && videoTrack == null) {
            videoSource = f.createVideoSource(false)
            videoTrack = f.createVideoTrack("xingyu_video", videoSource)
            textureHelper = SurfaceTextureHelper.create("XingYuCapture", eglBase?.eglBaseContext)
            capturer = createCameraCapturer(Camera2Enumerator(context)) ?: createCameraCapturer(Camera1Enumerator(true))
            capturer?.initialize(textureHelper, context, videoSource?.capturerObserver)
            runCatching { capturer?.startCapture(1280, 720, 30) }
        }
    }

    private fun createCameraCapturer(enumerator: CameraEnumerator): CameraVideoCapturer? {
        val names = enumerator.deviceNames
        for (name in names) {
            if (enumerator.isFrontFacing(name)) {
                enumerator.createCapturer(name, null)?.let { return it }
            }
        }
        for (name in names) {
            enumerator.createCapturer(name, null)?.let { return it }
        }
        return null
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        localRenderer = renderer
        runCatching {
            renderer.init(eglBase?.eglBaseContext, null)
            renderer.setMirror(true)
            videoTrack?.addSink(renderer)
        }
    }

    fun detachLocalRenderer(renderer: SurfaceViewRenderer) {
        runCatching { videoTrack?.removeSink(renderer); renderer.release() }
        if (localRenderer === renderer) localRenderer = null
    }

    fun attachRemoteRenderer(userId: String, renderer: SurfaceViewRenderer) {
        remoteRenderers[userId] = renderer
        runCatching {
            renderer.init(eglBase?.eglBaseContext, null)
            remoteTracks[userId]?.addSink(renderer)
        }
    }

    fun detachRemoteRenderer(userId: String, renderer: SurfaceViewRenderer) {
        runCatching { remoteTracks[userId]?.removeSink(renderer); renderer.release() }
        remoteRenderers.remove(userId)
    }

    private fun peerConnectionConfig(): PeerConnection.RTCConfiguration {
        val ice = iceServers.map { PeerConnection.IceServer.builder(it).createIceServer() }
        return PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
    }

    private fun getOrCreatePeer(userId: String): PeerConn {
        peers[userId]?.let { if (it.pc != null) return it }
        val f = factory ?: throw IllegalStateException("WebRTC 未初始化")
        val conn = PeerConn(userId)
        val pc = f.createPeerConnection(peerConnectionConfig(), object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (state == PeerConnection.IceConnectionState.CONNECTED ||
                    state == PeerConnection.IceConnectionState.COMPLETED
                ) {
                    markConnected()
                }
                if (state == PeerConnection.IceConnectionState.FAILED) {
                    _state.value = _state.value.copy(error = "网络连接失败，通话可能中断")
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate ?: return
                sendSignal(conn.userId, "ice", buildJsonObject {
                    put("sdpMid", candidate.sdpMid)
                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                    put("candidate", candidate.sdp)
                }.toString())
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(channel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track() ?: return
                if (track is VideoTrack) {
                    remoteTracks[conn.userId] = track
                    remoteRenderers[conn.userId]?.let { r ->
                        runCatching { track.addSink(r) }
                    }
                }
            }
        }) ?: throw IllegalStateException("无法创建通话连接")
        conn.pc = pc
        audioTrack?.let { pc.addTrack(it, listOf("xingyu_stream")) }
        videoTrack?.let { pc.addTrack(it, listOf("xingyu_stream")) }
        peers[userId] = conn
        return conn
    }

    fun startCall(conv: Conversation, video: Boolean, peerIds: List<String>, peerNames: Map<String, String> = emptyMap()) {
        if (_state.value.active) return
        val self = Engine.activeAccount.value ?: return
        ensureFactory()
        createLocalTracks(video)
        this.conv = conv
        val callId = UUID.randomUUID().toString().take(12)
        val participants = peerIds.map { CallParticipant(it, peerNames[it] ?: it.substringBefore("@")) }
        _state.value = CallUiState(
            active = true, incoming = false, video = video, convId = conv.id,
            convName = conv.name, callId = callId, selfId = self.userId,
            participants = participants, connecting = true, group = conv.isGroup,
            speakerOn = video, startedAt = 0L
        )
        setSpeaker(video)
        peerIds.forEach { target ->
            sendSignalTo(conv, target, "ring", buildJsonObject {
                put("video", video)
                put("name", self.displayName.ifEmpty { self.username })
                put("peers", peerIds.joinToString(","))
            }.toString(), callId)
        }
        ringJob?.cancel()
        ringJob = scope.launch {
            delay(45000)
            if (_state.value.active && !_state.value.connected) {
                endCall("无人接听")
            }
        }
        Notifier.onOutgoingCall(context, conv, video)
    }

    fun answer() {
        val s = _state.value
        if (!s.incoming) return
        val self = Engine.activeAccount.value ?: return
        ensureFactory()
        createLocalTracks(s.video)
        _state.value = s.copy(incoming = false, connecting = true, selfId = self.userId)
        setSpeaker(s.video)
        val c = conv ?: return
        notifyPeers("accept", buildJsonObject {
            put("video", s.video)
            put("name", self.displayName.ifEmpty { self.username })
        }.toString())
        pendingOffer?.let { (userId, offer) ->
            handleOffer(c, userId, offer)
            pendingOffer = null
        }
        Notifier.cancelCall(context)
    }

    fun decline() {
        val s = _state.value
        if (!s.active) return
        notifyPeers("decline", "{}")
        cleanup(s.incoming || s.connected)
        Notifier.cancelCall(context)
    }

    fun hangup() {
        val s = _state.value
        if (!s.active) return
        notifyPeers("hangup", "{}")
        val duration = if (s.connected && s.startedAt > 0) System.currentTimeMillis() - s.startedAt else 0
        cleanup(true)
        if (s.convId.isNotEmpty()) {
            Engine.appendCallLog(
                s.convId,
                if (duration > 0) "通话结束 · ${formatDuration(duration)}" else "已取消通话",
                s.video, duration
            )
        }
        Notifier.cancelCall(context)
    }

    private fun cleanup(log: Boolean) {
        ringJob?.cancel()
        timerJob?.cancel()
        peers.values.forEach { runCatching { it.pc?.close() } }
        peers.clear()
        remoteTracks.clear()
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        capturer = null
        runCatching { videoSource?.dispose() }
        runCatching { videoTrack?.dispose() }
        videoSource = null
        videoTrack = null
        runCatching { audioSource?.dispose() }
        runCatching { audioTrack?.dispose() }
        audioSource = null
        audioTrack = null
        runCatching { textureHelper?.dispose() }
        textureHelper = null
        audioManager?.let { am ->
            runCatching { am.isSpeakerphoneOn = false }
            runCatching { am.mode = AudioManager.MODE_NORMAL }
        }
        _state.value = _state.value.copy(active = false, connected = false, incoming = false, ended = true, participants = emptyList())
    }

    private fun notifyPeers(channel: String, payload: String) {
        val s = _state.value
        val c = conv ?: return
        val targets = s.participants.map { it.userId }.ifEmpty { listOf(s.peerId) }
        scope.launch {
            targets.filter { it.isNotEmpty() && it != s.selfId }.forEach { target ->
                runCatching { Engine.sendCallSignal(c, target, s.callId, channel, payload, s.video) }
            }
        }
    }

    private fun sendSignal(target: String, channel: String, payload: String) {
        val s = _state.value
        val c = conv ?: return
        scope.launch { runCatching { Engine.sendCallSignal(c, target, s.callId, channel, payload, s.video) } }
    }

    private fun sendSignalTo(conv: Conversation, target: String, channel: String, payload: String, callId: String) {
        scope.launch { runCatching { Engine.sendCallSignal(conv, target, callId, channel, payload, _state.value.video) } }
    }

    fun onSignal(convId: String, raw: String) {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val from = obj["from"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val fromName = obj["fromName"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val target = obj["target"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val callId = obj["callId"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val channel = obj["channel"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val payload = obj["payload"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val video = obj["video"]?.jsonPrimitive?.contentOrNull == "true"
        val self = Engine.activeAccount.value?.userId.orEmpty()
        if (target.isNotEmpty() && target != self && target != Engine.activeAccount.value?.username) return
        if (from == self) return
        val current = _state.value

        when (channel) {
            "ring" -> {
                if (current.active) {
                    // 忙线
                    val c = Engine.conversation(convId)
                    if (c != null) {
                        scope.launch {
                            runCatching {
                                Engine.sendCallSignal(c, from, callId, "busy", "{}", video)
                            }
                        }
                    }
                    return
                }
                val c = Engine.conversation(convId) ?: return
                conv = c
                val names = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()
                val peerList = names?.get("peers")?.jsonPrimitive?.contentOrNull
                    ?.split(",")?.filter { it.isNotEmpty() && it != self } ?: listOf(from)
                _state.value = CallUiState(
                    active = true, incoming = true, video = video, convId = convId,
                    convName = c.name, callId = callId, peerId = from, selfId = self,
                    participants = peerList.map { CallParticipant(it, if (it == from) fromName.ifEmpty { it } else it) },
                    connecting = false, group = c.isGroup || peerList.size > 1
                )
                Notifier.onIncomingCall(context, c, from, fromName, video, callId)
            }
            "accept" -> {
                if (current.callId != callId) return
                addParticipant(from, fromName)
                val c = conv ?: return
                if (!current.group && peers.isEmpty()) {
                    val userName = fromName.ifEmpty { from }
                    val pc = getOrCreatePeer(from)
                    createOffer(c, userName)
                } else {
                    createOfferIfNeeded(c, from)
                }
                _state.value = _state.value.copy(connecting = true)
            }
            "decline" -> {
                if (current.callId != callId) return
                removeParticipant(from)
                if (_state.value.participants.isEmpty() && !_state.value.connected) {
                    endCall("对方已拒绝")
                }
            }
            "busy" -> {
                if (current.callId != callId) return
                endCall("对方正在通话中")
            }
            "offer" -> {
                if (current.callId != callId) return
                val sdp = parseSdp(payload) ?: return
                val c = conv ?: return
                if (current.incoming) {
                    pendingOffer = from to sdp
                    return
                }
                addParticipant(from, fromName)
                handleOffer(c, from, sdp)
            }
            "answer" -> {
                val sdp = parseSdp(payload) ?: return
                peers[from]?.pc?.setRemoteDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() {
                        flushCandidates(from)
                        markConnected()
                    }
                }, sdp)
            }
            "ice" -> {
                val cand = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return
                val c = IceCandidate(
                    cand["sdpMid"]?.jsonPrimitive?.contentOrNull,
                    cand["sdpMLineIndex"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                    cand["candidate"]?.jsonPrimitive?.contentOrNull.orEmpty()
                )
                val peer = peers[from]
                if (peer?.pc?.remoteDescription != null) {
                    runCatching { peer?.pc?.addIceCandidate(c) }
                } else {
                    peer?.pendingCandidates?.add(c)
                }
            }
            "join" -> {
                if (current.callId != callId) return
                addParticipant(from, fromName)
                createOfferIfNeeded(conv ?: return, from)
            }
            "leave" -> {
                removeParticipant(from)
                peers.remove(from)?.let { runCatching { it.pc?.close() } }
                if (_state.value.participants.isEmpty()) endCall("通话已结束")
            }
            "hangup" -> {
                if (_state.value.callId != callId) return
                val duration = if (_state.value.connected && _state.value.startedAt > 0)
                    System.currentTimeMillis() - _state.value.startedAt else 0
                removeParticipant(from)
                if (peers.isEmpty() || _state.value.participants.isEmpty()) {
                    val s = _state.value
                    cleanup(true)
                    if (s.convId.isNotEmpty()) {
                        Engine.appendCallLog(s.convId,
                            if (duration > 0) "通话结束 · ${formatDuration(duration)}" else "未接来电",
                            s.video, duration)
                    }
                    Notifier.cancelCall(context)
                }
            }
        }
    }

    private fun parseSdp(payload: String): SessionDescription? {
        val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
        val sdp = obj["sdp"]?.jsonPrimitive?.contentOrNull ?: return null
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "offer"
        return SessionDescription(
            if (type == "answer") SessionDescription.Type.ANSWER else SessionDescription.Type.OFFER, sdp
        )
    }

    private fun addParticipant(userId: String, name: String) {
        val s = _state.value
        if (s.participants.any { it.userId == userId }) return
        val list = s.participants + CallParticipant(userId, name.ifEmpty { userId.substringBefore("@") })
        _state.value = _state.value.copy(participants = list)
    }

    private fun removeParticipant(userId: String) {
        val s = _state.value
        _state.value = _state.value.copy(participants = s.participants.filterNot { it.userId == userId })
    }

    private fun handleOffer(c: Conversation, userId: String, offer: SessionDescription) {
        val peer = getOrCreatePeer(userId)
        peer.pc?.setRemoteDescription(object : SdpObserverAdapter() {
            override fun onSetSuccess() {
                flushCandidates(userId)
                createAnswer(userId, c)
            }
        }, offer)
    }

    private fun createOffer(c: Conversation, peerName: String) {
        createOfferInternal(c, peerName)
    }

    private fun createOfferIfNeeded(c: Conversation, userId: String) {
        val myId = _state.value.selfId
        if (myId.isEmpty()) return
        if (myId < userId) {
            createOfferInternal(c, userId)
        }
    }

    private fun createOfferInternal(c: Conversation, userId: String) {
        val peer = getOrCreatePeer(userId)
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", _state.value.video.toString()))
        }
        peer.pc?.createOffer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc ?: return
                peer.pc?.setLocalDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() {
                        sendSignal(userId, "offer", buildJsonObject {
                            put("sdp", desc.description); put("type", "offer")
                        }.toString())
                    }
                }, desc)
            }

            override fun onCreateFailure(error: String?) {
                _state.value = _state.value.copy(error = "建立通话失败：${error ?: "未知错误"}")
            }
        }, constraints)
    }

    private fun createAnswer(userId: String, c: Conversation) {
        val peer = peers[userId] ?: return
        val constraints = MediaConstraints()
        peer.pc?.createAnswer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc ?: return
                peer.pc?.setLocalDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() {
                        sendSignal(userId, "answer", buildJsonObject {
                            put("sdp", desc.description); put("type", "answer")
                        }.toString())
                    }
                }, desc)
            }
        }, constraints)
    }

    private fun flushCandidates(userId: String) {
        val peer = peers[userId] ?: return
        peer.pendingCandidates.forEach { runCatching { peer.pc?.addIceCandidate(it) } }
        peer.pendingCandidates.clear()
    }

    private fun markConnected() {
        val s = _state.value
        if (s.connected) return
        ringJob?.cancel()
        _state.value = s.copy(connected = true, connecting = false, startedAt = System.currentTimeMillis())
        startTimer()
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                delay(1000)
                val s = _state.value
                if (!s.active) break
            }
        }
    }

    fun toggleMute(): Boolean {
        val muted = !_state.value.muted
        audioTrack?.setEnabled(!muted)
        _state.value = _state.value.copy(muted = muted)
        return muted
    }

    fun toggleCamera(): Boolean {
        val off = !_state.value.cameraOff
        videoTrack?.setEnabled(!off)
        runCatching { if (off) capturer?.stopCapture() else capturer?.startCapture(1280, 720, 30) }
        _state.value = _state.value.copy(cameraOff = off)
        return off
    }

    fun switchCamera() {
        runCatching {
            if (capturer is CameraVideoCapturer) {
                (capturer as CameraVideoCapturer).switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                    override fun onCameraSwitchDone(isFrontFacing: Boolean) {
                        _state.value = _state.value.copy(frontCamera = isFrontFacing)
                        localRenderer?.setMirror(isFrontFacing)
                    }

                    override fun onCameraSwitchError(errorDescription: String?) {
                        _state.value = _state.value.copy(error = "切换摄像头失败：${errorDescription ?: ""}")
                    }
                })
            }
        }
    }

    fun setSpeaker(on: Boolean) {
        val am = audioManager ?: return
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.isSpeakerphoneOn = on
        }
        _state.value = _state.value.copy(speakerOn = on)
    }

    fun toggleSpeaker(): Boolean {
        val on = !_state.value.speakerOn
        setSpeaker(on)
        return on
    }

    private fun endCall(reason: String) {
        val s = _state.value
        notifyPeers("leave", "{}")
        cleanup(true)
        if (s.convId.isNotEmpty()) {
            Engine.appendCallLog(s.convId, reason, s.video, 0)
        }
        Notifier.cancelCall(context)
        _state.value = _state.value.copy(error = reason)
    }

    fun reset() {
        if (!_state.value.active) {
            _state.value = CallUiState()
        }
    }

    fun formatDuration(ms: Long): String {
        val total = ms / 1000
        val m = total / 60
        val s = total % 60
        return "%02d:%02d".format(m, s)
    }

    private open class SdpObserverAdapter : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(p0: String?) {}
        override fun onSetFailure(p0: String?) {}
    }
}