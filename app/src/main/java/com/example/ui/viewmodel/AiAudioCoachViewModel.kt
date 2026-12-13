package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.firebase.AiAudioCoachService
import com.example.firebase.AiAudioTuningRecommendation
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "AiAudioCoachViewModel"

sealed interface AiTuningState {
    data object Idle : AiTuningState
    data object Loading : AiTuningState
    data class Success(
        val recommendation: AiAudioTuningRecommendation,
        val applied: Boolean = false
    ) : AiTuningState
    data class Error(val message: String) : AiTuningState
}

data class AiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String
)

data class AiCoachUiState(
    val tuningState: AiTuningState = AiTuningState.Idle,
    val chatMessages: List<AiChatMessage> = emptyList(),
    val streamingReply: String? = null,
    val isChatLoading: Boolean = false,
    val chatError: String? = null,
    val inputDraft: String = ""
)

class AiAudioCoachViewModel(
    private val aiService: AiAudioCoachService = AiAudioCoachService()
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiCoachUiState())
    val uiState: StateFlow<AiCoachUiState> = _uiState.asStateFlow()

    private val conversationHistory = mutableListOf<Content>()

    fun updateInputDraft(text: String) {
        _uiState.update { it.copy(inputDraft = text) }
    }

    fun clearChatError() {
        _uiState.update { it.copy(chatError = null) }
    }

    fun clearChat() {
        conversationHistory.clear()
        _uiState.update {
            it.copy(
                chatMessages = emptyList(),
                streamingReply = null,
                isChatLoading = false,
                chatError = null
            )
        }
    }

    fun markTuningApplied() {
        _uiState.update { state ->
            val current = state.tuningState
            if (current is AiTuningState.Success) {
                state.copy(tuningState = current.copy(applied = true))
            } else {
                state
            }
        }
    }

    fun analyzeLiveAudio(mainState: MainUiState) {
        if (_uiState.value.tuningState is AiTuningState.Loading) return
        val snapshot = buildTelemetrySnapshot(mainState)

        viewModelScope.launch {
            _uiState.update { it.copy(tuningState = AiTuningState.Loading) }
            try {
                val recommendation = aiService.analyzeTelemetryAndRecommend(snapshot)
                _uiState.update {
                    it.copy(
                        tuningState = AiTuningState.Success(
                            recommendation = recommendation,
                            applied = false
                        )
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Telemetry analysis timed out after fallback attempt", e)
                _uiState.update {
                    it.copy(
                        tuningState = AiTuningState.Error(
                            "Analysis timed out. Please check your connection and try again."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Telemetry analysis failed", e)
                _uiState.update {
                    it.copy(
                        tuningState = AiTuningState.Error(
                            e.localizedMessage ?: "Gemini analysis failed."
                        )
                    )
                }
            }
        }
    }

    fun sendMessage(mainState: MainUiState, overridePrompt: String? = null) {
        val rawPrompt = (overridePrompt ?: _uiState.value.inputDraft).trim()
        if (rawPrompt.isBlank() || _uiState.value.isChatLoading || _uiState.value.streamingReply != null) {
            return
        }

        val userMsg = AiChatMessage(isUser = true, text = rawPrompt)
        val telemetryContext = buildTelemetrySnapshot(mainState)
        val contextualMessage = buildString {
            appendLine(rawPrompt)
            appendLine()
            appendLine("[Current Live App Telemetry]")
            append(telemetryContext)
        }

        _uiState.update {
            it.copy(
                inputDraft = if (overridePrompt == null) "" else it.inputDraft,
                chatMessages = it.chatMessages + userMsg,
                isChatLoading = true,
                streamingReply = null,
                chatError = null
            )
        }

        viewModelScope.launch {
            try {
                val replyText = aiService.sendChatMessageStream(
                    history = conversationHistory.toList(),
                    userMessageWithContext = contextualMessage,
                    onStreamingText = { partial ->
                        _uiState.update {
                            it.copy(
                                isChatLoading = false,
                                streamingReply = partial
                            )
                        }
                    }
                )
                if (replyText.isNotBlank()) {
                    conversationHistory.add(content("user") { text(rawPrompt) })
                    conversationHistory.add(content("model") { text(replyText) })
                    _uiState.update {
                        it.copy(
                            chatMessages = it.chatMessages + AiChatMessage(isUser = false, text = replyText),
                            streamingReply = null,
                            isChatLoading = false
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            streamingReply = null,
                            isChatLoading = false,
                            chatError = "Gemini returned an empty response. Please try again."
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat streaming timed out after fallback attempt", e)
                _uiState.update {
                    it.copy(
                        streamingReply = null,
                        isChatLoading = false,
                        chatError = "Response timed out. Please try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat streaming failed", e)
                _uiState.update {
                    it.copy(
                        streamingReply = null,
                        isChatLoading = false,
                        chatError = e.localizedMessage ?: "Failed to get response from Gemini."
                    )
                }
            }
        }
    }

    private fun buildTelemetrySnapshot(state: MainUiState): String {
        val t = state.telemetry
        val s = state.syncSettings
        val v = state.volumeState
        val p = state.devicePrefs
        return buildString {
            appendLine("- Connection: ${state.connectionState.name} (peer=${state.connectedPeerName ?: "none"}, os=${state.connectedPeerOs ?: "n/a"}, streaming=${state.isStreamActive})")
            appendLine("- Transport: ${p.preferredTransport.name}, USB debugging=${state.usbDebugStatus.isUsbDebuggingEnabled}, USB bridge ready=${state.usbBridgeAvailable}")
            appendLine("- Network: online=${state.internetStatus.isConnected} (${state.internetStatus.transportLabel})")
            appendLine("- Telemetry: RTT=${"%.1f".format(t.rttMs)} ms, Jitter=${"%.1f".format(t.jitterMs)} ms, BufferFill=${"%.1f".format(t.bufferFillMs)} ms, Drift=${"%.1f".format(t.driftPpm)} ppm, Signal=${t.signalQualityPercent}%, PacketsLost=${t.packetsLost}")
            appendLine("- Current SyncSettings: targetBufferMs=${s.targetBufferMs}, latencyCalibrationMs=${s.latencyCalibrationMs}, adaptiveBuffering=${s.adaptiveBuffering}, driftCorrection=${s.driftCorrection}, lowLatencyMode=${s.lowLatencyMode}, useTcpAudioFallback=${s.useTcpAudioFallback}")
            appendLine("- Volumes: laptop=${(v.laptopVolume * 100).toInt()}% (muted=${v.laptopMuted}), android=${(v.androidVolume * 100).toInt()}% (muted=${v.androidMuted}), linked=${v.linkVolumes}")
            appendLine("- Multi-Phone Group Hosting: ${state.groupHostState.isHosting} (${state.groupHostState.connectedPeers.size} peer speakers)")
        }
    }
}
