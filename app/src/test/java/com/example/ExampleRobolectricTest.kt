package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.model.VolumeState
import com.example.protocol.PairingQrParser
import com.example.ui.screens.VolumeControlsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.FamSoundTrackerTheme
import com.example.ui.viewmodel.MainUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun readAppNameFromContext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Fam Sound Tracker", appName)
    }

    @Test
    fun pairingQrParser_parsesValidAndRejectsInvalid() {
        val parsed = PairingQrParser.parse(
            "famsound://pair?host=192.168.1.50&port=52410&udp=52411&code=482913&name=StudioLaptop"
        )
        assertNotNull(parsed)
        assertEquals("192.168.1.50", parsed!!.host)
        assertEquals(52410, parsed.controlPort)
        assertEquals(52411, parsed.udpPort)
        assertEquals("482913", parsed.pairingCode)
        assertEquals("StudioLaptop", parsed.deviceName)

        assertNull(PairingQrParser.parse("https://example.com"))
        assertNull(PairingQrParser.parse("famsound://pair?host=192.168.1.50&code=123"))
    }

    @Test
    fun welcomeScreen_displaysBrandAndCta() {
        var clickedConnect = false
        composeRule.setContent {
            FamSoundTrackerTheme {
                WelcomeScreen(
                    onConnectClick = { clickedConnect = true },
                    onDashboardClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Fam Sound Tracker").assertIsDisplayed()
        composeRule.onNodeWithTag("welcome_connect_button").performClick()
        composeRule.waitForIdle()
        assertTrue(clickedConnect)
    }

    @Test
    fun volumeControlsScreen_triggersMuteAndResetCallbacks() {
        var resetCalled = false
        var laptopMuteCalled = false
        composeRule.setContent {
            FamSoundTrackerTheme {
                VolumeControlsScreen(
                    uiState = MainUiState(volumeState = VolumeState(laptopVolume = 0.6f, androidVolume = 0.7f)),
                    onLaptopVolumeChange = {},
                    onAndroidVolumeChange = {},
                    onToggleLaptopMute = { laptopMuteCalled = true },
                    onToggleAndroidMute = {},
                    onToggleLinkVolumes = {},
                    onResetVolumes = { resetCalled = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("volume_laptop_mute_button").performClick()
        composeRule.onNodeWithTag("volume_reset_button").performClick()
        composeRule.waitForIdle()
        assertTrue(laptopMuteCalled)
        assertTrue(resetCalled)
    }
}
