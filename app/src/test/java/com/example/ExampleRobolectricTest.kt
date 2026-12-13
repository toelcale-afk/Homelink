package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appNameMatchesHomeLink() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("HomeLink", context.getString(R.string.app_name))
    }

    @Test
    fun navigateAcrossAllFourTabs_rendersPrimaryActions() {
        composeRule.waitForIdle()

        // 1. Default tab: ShadowCast Play stage with live detection banner
        composeRule.onNodeWithTag("shadowcast_detection_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("rescan_shadowcast_button").assertIsDisplayed()
        composeRule.onNodeWithTag("start_shadowcast_video_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("play_pin_pair_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("play_open_connect_button").performScrollTo().assertIsDisplayed()

        // 2. Switch to Stream (Moonlight-style client) tab
        composeRule.onNodeWithTag("nav_tab_stream").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scan_linux_hosts_button").assertIsDisplayed()
        composeRule.onNodeWithTag("linux_host_ip_input").assertIsDisplayed()
        composeRule.onNodeWithTag("probe_linux_host_button").assertIsDisplayed()

        // 3. Switch to Connect (Bluetooth HID + Direct Cable + Secure PIN Pairing) tab
        composeRule.onNodeWithTag("nav_tab_connect").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_controller_pin_dialog_button").assertIsDisplayed()
        composeRule.onNodeWithTag("select_bt_transport_chip").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("select_cable_transport_chip").performScrollTo().assertIsDisplayed()

        // Switch to Direct Cable mode inside Connect tab
        composeRule.onNodeWithTag("select_cable_transport_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cable_ip_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cable_connect_button").performScrollTo().assertIsDisplayed()

        // 4. Switch to Linux Host / Setup tab
        composeRule.onNodeWithTag("nav_tab_setup").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("download_linux_host_button").assertIsDisplayed()
        composeRule.onNodeWithTag("copy_linux_host_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun secureControllerPinDialog_generatesRandomPinAndSwitchesModes() {
        composeRule.waitForIdle()

        // Open Secure Steam Machine PIN Pairing dialog from ShadowCast tab
        composeRule.onNodeWithTag("play_pin_pair_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Verify random 4-digit PIN display, regenerate button, and Authenticate button
        composeRule.onNodeWithTag("generated_pin_display").assertIsDisplayed()
        composeRule.onNodeWithTag("regenerate_pin_button").assertIsDisplayed()
        composeRule.onNodeWithTag("authenticate_controller_pin_button").assertIsDisplayed()

        // Regenerate random 4-digit PIN cleanly
        composeRule.onNodeWithTag("regenerate_pin_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("generated_pin_display").assertIsDisplayed()

        // Switch to Enter Host PIN mode and verify 4-digit PIN input field
        composeRule.onNodeWithTag("pin_mode_enter_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("enter_host_pin_input").assertIsDisplayed()

        // Close dialog cleanly
        composeRule.onNodeWithTag("dismiss_pin_dialog_button").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun streamTabDownloadButton_routesToLinuxHostTab() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_stream").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("stream_download_linux_host_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("download_linux_host_button").assertIsDisplayed()
    }
}
