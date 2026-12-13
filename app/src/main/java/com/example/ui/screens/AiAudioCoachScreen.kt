package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.model.SyncSettings
import com.example.ui.components.StudioCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.AiChatMessage
import com.example.ui.viewmodel.AiCoachUiState
import com.example.ui.viewmodel.AiTuningState
import com.example.ui.viewmodel.MainUiState

private val QUICK_COACH_PROMPTS = listOf(
    "Fix Wi-Fi audio crackle or drops",
    "Minimize laptop-to-phone lip-sync delay",
    "Help me set up USB ADB audio bridge",
    "Best settings for multi-phone speaker sync"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAudioCoachScreen(
    mainUiState: MainUiState,
    coachUiState: AiCoachUiState,
    onAnalyzeTelemetry: () -> Unit,
    onApplySyncSettings: (SyncSettings) -> Unit,
    onInputDraftChange: (String) -> Unit,
    onSendMessage: (String?) -> Unit,
    onClearChat: () -> Unit,
    onClearChatError: () -> Unit,
    onBack: () -> Unit
) {
    val scrollState = rememberScrollState()

    LaunchedEffect(coachUiState.chatMessages.size, coachUiState.streamingReply?.length) {
        if (coachUiState.chatMessages.isNotEmpty() || coachUiState.streamingReply != null) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SyncCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Text("AI Sound Coach")
                }
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("ai_coach_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (coachUiState.chatMessages.isNotEmpty()) {
                    IconButton(
                        onClick = onClearChat,
                        modifier = Modifier.testTag("ai_coach_clear_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear conversation",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBlack)
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Live Telemetry Auto-Tune Card (Structured JSON Gemini Output)
                StudioCard(highlightBorder = coachUiState.tuningState is AiTuningState.Success) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = NeonPurple
                            )
                            Column {
                                Text(
                                    text = "Live Audio Auto-Tuner",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Powered by Gemini • Firebase AI Logic",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SyncCyan
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Text(
                        text = "Transport: ${mainUiState.devicePrefs.preferredTransport.name} • " +
                            "Buffer: ${mainUiState.syncSettings.targetBufferMs} ms • " +
                            "Offset: ${mainUiState.syncSettings.latencyCalibrationMs} ms • " +
                            "RTT: ${"%.1f".format(mainUiState.telemetry.rttMs)} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(12.dp))

                    val isAnalyzing = coachUiState.tuningState is AiTuningState.Loading
                    Button(
                        onClick = onAnalyzeTelemetry,
                        enabled = !isAnalyzing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("ai_diagnose_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonPurple,
                            contentColor = Color(0xFF140524)
                        )
                    ) {
                        if (isAnalyzing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color(0xFF140524),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("Analyzing live telemetry...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Diagnose & Auto-Tune Audio", fontWeight = FontWeight.Bold)
                        }
                    }

                    when (val tuning = coachUiState.tuningState) {
                        AiTuningState.Idle, AiTuningState.Loading -> Unit
                        is AiTuningState.Error -> {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_tuning_error_banner"),
                                shape = RoundedCornerShape(12.dp),
                                color = AlertCrimson.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = tuning.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AlertCrimson,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        is AiTuningState.Success -> {
                            val rec = tuning.recommendation
                            val sync = rec.suggestedSync
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.45f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = rec.summary,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = SyncCyan
                                    )
                                    Text(
                                        text = rec.diagnosis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (rec.tips.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            rec.tips.forEach { tip ->
                                                Text(
                                                    text = "• $tip",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "Suggested: Buffer ${sync.targetBufferMs} ms • Offset ${sync.latencyCalibrationMs} ms • " +
                                            "Low-Latency ${if (sync.lowLatencyMode) "ON" else "OFF"} • " +
                                            "TCP Fallback ${if (sync.useTcpAudioFallback) "ON" else "OFF"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricViolet
                                    )
                                    Button(
                                        onClick = { onApplySyncSettings(sync) },
                                        enabled = !tuning.applied,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("ai_apply_tuning_button"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (tuning.applied) SignalEmerald else SyncCyan,
                                            contentColor = Color(0xFF041D24)
                                        )
                                    ) {
                                        Icon(
                                            imageVector = if (tuning.applied) Icons.Rounded.CheckCircle else Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text(
                                            text = if (tuning.applied) "AI Tuning Applied & Synced" else "Apply AI Tuning",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Quick Prompt Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QUICK_COACH_PROMPTS.forEachIndexed { idx, prompt ->
                        AssistChip(
                            onClick = { onSendMessage(prompt) },
                            label = { Text(prompt, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("ai_quick_prompt_$idx"),
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = ObsidianElevated,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = BorderStroke(1.dp, DeepPurpleBorder)
                        )
                    }
                }

                // 3. Multi-Turn Streaming Conversation
                if (coachUiState.chatMessages.isEmpty() && !coachUiState.isChatLoading && coachUiState.streamingReply == null) {
                    StudioCard {
                        Text(
                            text = "Ask the Gemini Sound Engineer",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Ask about Wi-Fi jitter, lip-sync calibration, Windows companion pairing, USB ADB audio routing, or multi-phone speaker placement. Your live audio telemetry is attached automatically.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        coachUiState.chatMessages.forEach { msg ->
                            ChatBubble(message = msg)
                        }
                        coachUiState.streamingReply?.let { partial ->
                            ChatBubble(
                                message = AiChatMessage(
                                    id = "streaming",
                                    isUser = false,
                                    text = partial
                                ),
                                isStreaming = true
                            )
                        }
                        if (coachUiState.isChatLoading) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, DeepPurpleBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = SyncCyan
                                    )
                                    Text(
                                        text = "Gemini is thinking...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                coachUiState.chatError?.let { err ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_chat_error_banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = AlertCrimson.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = AlertCrimson,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onClearChatError,
                                modifier = Modifier.testTag("ai_dismiss_chat_error_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss error",
                                    tint = AlertCrimson,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
            }
        }

        // Bottom Chat Input Bar
        Surface(
            color = ObsidianSurface,
            border = BorderStroke(1.dp, DeepPurpleBorder)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val busy = coachUiState.isChatLoading || coachUiState.streamingReply != null
                    OutlinedTextField(
                        value = coachUiState.inputDraft,
                        onValueChange = onInputDraftChange,
                        placeholder = { Text("Ask Gemini about audio sync or setup...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = { if (!busy) onSendMessage(null) }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_chat_input")
                    )
                    IconButton(
                        onClick = { onSendMessage(null) },
                        enabled = !busy && coachUiState.inputDraft.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ai_chat_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send question to Gemini",
                            tint = if (!busy && coachUiState.inputDraft.isNotBlank()) NeonPurple
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: AiChatMessage,
    isStreaming: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 540.dp),
            shape = RoundedCornerShape(16.dp),
            color = if (message.isUser) NeonPurple.copy(alpha = 0.18f) else ObsidianElevated,
            border = BorderStroke(
                1.dp,
                if (message.isUser) NeonPurple.copy(alpha = 0.55f) else DeepPurpleBorder
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!message.isUser) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = SyncCyan,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = when {
                            message.isUser -> "You"
                            isStreaming -> "Gemini • Streaming..."
                            else -> "Gemini Sound Coach"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (message.isUser) ElectricViolet else SyncCyan
                    )
                }
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
