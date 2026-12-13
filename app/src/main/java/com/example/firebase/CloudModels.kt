package com.example.firebase

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserAudioProfile(
    val userId: String = "",
    val displayName: String = "Studio User",
    val email: String? = null,
    val preferredTransport: String = "WIFI",
    val autoReconnect: Boolean = true,
    val autoPairWifi: Boolean = true,
    val autoPairUsb: Boolean = true,
    val autoRunOnInternet: Boolean = true,
    val keepScreenAwake: Boolean = false,
    val batterySaverAudio: Boolean = false,
    val targetBufferMs: Long = 35L,
    val latencyCalibrationMs: Long = 0L,
    val adaptiveBuffering: Boolean = true,
    val driftCorrection: Boolean = true,
    val lowLatencyMode: Boolean = true,
    val useTcpAudioFallback: Boolean = false,
    val laptopVolume: Double = 0.85,
    val androidVolume: Double = 0.85,
    val linkVolumes: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedPairedDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val host: String = "",
    val controlPort: Long = 52410L,
    val udpPort: Long = 52411L,
    val os: String = "Desktop",
    val lastTransport: String = "WIFI",
    val favorite: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
