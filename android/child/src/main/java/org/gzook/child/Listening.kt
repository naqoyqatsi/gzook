package org.gzook.child

import android.content.Context
import android.text.format.DateUtils
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors

/**
 * Lets a parent listen to the phone's microphone over WebRTC. The child sees a notification for as
 * long as it lasts, and the microphone turns on only after it shows. One session at a time; all its
 * work runs on one thread.
 */
class Listening(private val context: Context) {
    private val thread = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
    private var session: Session? = null
    private var api: Api? = null
    private val factory by lazy { createFactory() }

    private inner class Session(val id: String, val by: String, val iceServers: List<IceServer>) {
        val started: Instant = Instant.now()
        var peer: PeerConnection? = null
        var source: AudioSource? = null
        var track: AudioTrack? = null
        var remoteSet = false
        val early = mutableListOf<SignalData.Candidate>()
        var lost: Job? = null
        var connected = false
    }

    /** A parent asked to listen. A new session replaces the one before. */
    fun requested(event: ListenRequested, api: Api) = scope.launch {
        this@Listening.api = api
        session?.let { end(it, tellServer = null) }
        val s = Session(event.listenId, event.byName, event.iceServers)
        session = s
        Log.i(TAG, "${event.byName} wants to listen")
        ListenService.start(context, event.byName)
        watch(s)
    }

    /** Called by [ListenService] once its notification shows, or with false if Android refused it. */
    fun shown(ok: Boolean) = scope.launch {
        val s = session ?: return@launch
        if (!ok) return@launch end(s, tellServer = REASON_MIC_UNAVAILABLE)
        if (s.peer == null) open(s)
    }

    fun signal(event: ListenSignal) = scope.launch {
        val s = session?.takeIf { it.id == event.listenId } ?: return@launch
        val peer = s.peer ?: return@launch
        event.data.description?.let {
            peer.setRemoteDescription(Done { remoteSet(s) }, SessionDescription(SessionDescription.Type.fromCanonicalForm(it.type), it.sdp))
        }
        event.data.candidate?.let { if (s.remoteSet) peer.addIceCandidate(it.toWebRtc()) else s.early += it }
    }

    fun ended(event: ListenEnded) = scope.launch {
        session?.takeIf { it.id == event.listenId }?.let { end(it, tellServer = null) }
    }

    /** The WebSocket is gone: the session ends unless it comes back in time. */
    fun disconnected() = scope.launch { session?.let(::watch) }

    /** The WebSocket is back. The server may have ended the session meanwhile. */
    fun reconnected(api: Api) = scope.launch {
        this@Listening.api = api
        val s = session ?: return@launch
        try {
            api.listenCheck(s.id)
            if (s.peer?.connectionState() == PeerConnection.PeerConnectionState.CONNECTED) s.lost?.cancel()
        } catch (e: ApiException) {
            if (e.code == "not_found") end(s, tellServer = null)
        } catch (_: IOException) {
        }
    }

    private fun open(s: Session) {
        val config = PeerConnection.RTCConfiguration(
            s.iceServers.map {
                PeerConnection.IceServer.builder(it.urls).setUsername(it.username.orEmpty()).setPassword(it.credential.orEmpty()).createIceServer()
            },
        ).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val peer = factory.createPeerConnection(config, Observer(s)) ?: return end(s, tellServer = REASON_MIC_UNAVAILABLE)
        s.peer = peer
        s.source = factory.createAudioSource(MediaConstraints())
        s.track = factory.createAudioTrack("mic", s.source).also { peer.addTrack(it, listOf("gzook")) }
        peer.createOffer(
            Created { offer ->
                peer.setLocalDescription(Done { send(s, SignalData(description = SignalData.Description(offer.type.canonicalForm(), offer.description))) }, offer)
            },
            MediaConstraints(),
        )
    }

    private fun remoteSet(s: Session) = scope.launch {
        s.remoteSet = true
        for (candidate in s.early) s.peer?.addIceCandidate(candidate.toWebRtc())
        s.early.clear()
    }

    private fun send(s: Session, data: SignalData) = scope.launch {
        try {
            api?.listenSignal(s.id, data)
        } catch (e: IOException) {
            Log.w(TAG, "Could not send connection data: ${e.message}")
        }
    }

    /** Ends [s] if it isn't connected within [GRACE]. */
    private fun watch(s: Session) {
        s.lost?.cancel()
        s.lost = scope.launch {
            delay(GRACE.toMillis())
            if (session === s) end(s, tellServer = REASON_CONNECTION_LOST)
        }
    }

    /** Closes [s]. [tellServer] is the reason to send with `listen.stop`, or null if the server knows. */
    private fun end(s: Session, tellServer: String?) {
        if (session !== s) return
        session = null
        s.lost?.cancel()
        s.peer?.close()
        s.peer?.dispose()
        s.track?.dispose()
        s.source?.dispose()
        ListenService.stop(context)
        Log.i(TAG, "Listening ended")
        tellServer?.let { reason ->
            val api = api
            scope.launch {
                try {
                    api?.listenStop(s.id, reason)
                } catch (_: IOException) {
                }
            }
        }
        if (!s.connected) return
        val from = DateUtils.formatDateTime(context, s.started.toEpochMilli(), DateUtils.FORMAT_SHOW_TIME)
        val to = DateUtils.formatDateTime(context, System.currentTimeMillis(), DateUtils.FORMAT_SHOW_TIME)
        context.app.messages.add(context.getString(R.string.listened_title, s.by), context.getString(R.string.listened_text, from, to))
    }

    private fun createFactory(): PeerConnectionFactory {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        val audio = JavaAudioDeviceModule.builder(context)
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(message: String) = micFailed(message)
                override fun onWebRtcAudioRecordStartError(code: JavaAudioDeviceModule.AudioRecordStartErrorCode, message: String) = micFailed(message)
                override fun onWebRtcAudioRecordError(message: String) = micFailed(message)
            })
            .createAudioDeviceModule()
        return PeerConnectionFactory.builder().setAudioDeviceModule(audio).createPeerConnectionFactory()
    }

    private fun micFailed(message: String) {
        Log.w(TAG, "The microphone failed: $message")
        scope.launch { session?.let { end(it, tellServer = REASON_MIC_UNAVAILABLE) } }
    }

    private inner class Observer(private val s: Session) : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            send(s, SignalData(candidate = SignalData.Candidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)))
        }

        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            scope.launch {
                if (session !== s) return@launch
                when (state) {
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        s.connected = true
                        s.lost?.cancel()
                    }
                    PeerConnection.PeerConnectionState.DISCONNECTED, PeerConnection.PeerConnectionState.FAILED -> watch(s)
                    else -> Unit
                }
            }
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
    }

    /** An [SdpObserver] for setting a description. */
    private class Done(private val then: () -> Unit) : SdpObserver {
        override fun onSetSuccess() = then()
        override fun onSetFailure(error: String) = Log.w(TAG, "Could not set a description: $error").let {}
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onCreateFailure(error: String) = Unit
    }

    /** An [SdpObserver] for creating a description. */
    private class Created(private val then: (SessionDescription) -> Unit) : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = then(description)
        override fun onCreateFailure(error: String) = Log.w(TAG, "Could not create an offer: $error").let {}
        override fun onSetSuccess() = Unit
        override fun onSetFailure(error: String) = Unit
    }

    private companion object {
        const val TAG = "gzook.listening"
        const val REASON_MIC_UNAVAILABLE = "mic_unavailable"
        const val REASON_CONNECTION_LOST = "connection_lost"
        val GRACE: Duration = Duration.ofSeconds(30)
    }
}

private fun SignalData.Candidate.toWebRtc() = IceCandidate(sdpMid.orEmpty(), sdpMLineIndex ?: 0, candidate)
