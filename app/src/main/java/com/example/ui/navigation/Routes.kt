package com.example.ui.navigation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute {
    @Serializable
    @SerialName("fam_welcome")
    data object Welcome : AppRoute

    @Serializable
    @SerialName("fam_dashboard")
    data object Dashboard : AppRoute

    @Serializable
    @SerialName("fam_connect")
    data object ConnectDevices : AppRoute

    @Serializable
    @SerialName("fam_stream_screen")
    data object AudioStreaming : AppRoute

    @Serializable
    @SerialName("fam_sync_cfg")
    data object SyncSettings : AppRoute

    @Serializable
    @SerialName("fam_volumes")
    data object VolumeControls : AppRoute

    @Serializable
    @SerialName("fam_sources_route")
    data object AudioSources : AppRoute

    @Serializable
    @SerialName("fam_settings")
    data object DeviceSettings : AppRoute

    @Serializable
    @SerialName("fam_about")
    data object AboutApp : AppRoute

    @Serializable
    @SerialName("fam_qr_scanner")
    data object QrScanner : AppRoute

    @Serializable
    @SerialName("fam_ai_coach")
    data object AiAudioCoach : AppRoute
}
