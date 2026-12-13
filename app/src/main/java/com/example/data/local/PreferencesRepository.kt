package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.InputTransportMode
import com.example.data.model.StreamPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.homeLinkDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "homelink_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val PREFERRED_TRANSPORT = stringPreferencesKey("preferred_transport")
        val MOUSE_SENSITIVITY = floatPreferencesKey("mouse_sensitivity")
        val SCROLL_SPEED = intPreferencesKey("scroll_speed")
        val VIDEO_FILL_SCREEN = booleanPreferencesKey("video_fill_screen")
        val SHOW_HUD = booleanPreferencesKey("show_hud")
        val SHOW_VIRTUAL_GAMEPAD = booleanPreferencesKey("show_virtual_gamepad")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val LAST_CABLE_IP = stringPreferencesKey("last_cable_ip")
        val LAST_CABLE_PORT = intPreferencesKey("last_cable_port")
    }

    val preferencesFlow: Flow<StreamPreferences> = context.homeLinkDataStore.data.map { prefs ->
        StreamPreferences(
            preferredTransport = InputTransportMode.fromName(prefs[Keys.PREFERRED_TRANSPORT]),
            mouseSensitivity = prefs[Keys.MOUSE_SENSITIVITY] ?: 1.6f,
            scrollSpeed = prefs[Keys.SCROLL_SPEED] ?: 3,
            videoFillScreen = prefs[Keys.VIDEO_FILL_SCREEN] ?: false,
            showHudByDefault = prefs[Keys.SHOW_HUD] ?: true,
            showVirtualGamepad = prefs[Keys.SHOW_VIRTUAL_GAMEPAD] ?: false,
            keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: true,
            lastDirectCableIp = prefs[Keys.LAST_CABLE_IP] ?: "10.42.0.1",
            lastDirectCablePort = prefs[Keys.LAST_CABLE_PORT] ?: 8766
        )
    }

    suspend fun updatePreferences(transform: (StreamPreferences) -> StreamPreferences) {
        context.homeLinkDataStore.edit { prefs ->
            val current = StreamPreferences(
                preferredTransport = InputTransportMode.fromName(prefs[Keys.PREFERRED_TRANSPORT]),
                mouseSensitivity = prefs[Keys.MOUSE_SENSITIVITY] ?: 1.6f,
                scrollSpeed = prefs[Keys.SCROLL_SPEED] ?: 3,
                videoFillScreen = prefs[Keys.VIDEO_FILL_SCREEN] ?: false,
                showHudByDefault = prefs[Keys.SHOW_HUD] ?: true,
                showVirtualGamepad = prefs[Keys.SHOW_VIRTUAL_GAMEPAD] ?: false,
                keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: true,
                lastDirectCableIp = prefs[Keys.LAST_CABLE_IP] ?: "10.42.0.1",
                lastDirectCablePort = prefs[Keys.LAST_CABLE_PORT] ?: 8766
            )
            val updated = transform(current)
            prefs[Keys.PREFERRED_TRANSPORT] = updated.preferredTransport.name
            prefs[Keys.MOUSE_SENSITIVITY] = updated.mouseSensitivity
            prefs[Keys.SCROLL_SPEED] = updated.scrollSpeed
            prefs[Keys.VIDEO_FILL_SCREEN] = updated.videoFillScreen
            prefs[Keys.SHOW_HUD] = updated.showHudByDefault
            prefs[Keys.SHOW_VIRTUAL_GAMEPAD] = updated.showVirtualGamepad
            prefs[Keys.KEEP_SCREEN_AWAKE] = updated.keepScreenAwake
            prefs[Keys.LAST_CABLE_IP] = updated.lastDirectCableIp
            prefs[Keys.LAST_CABLE_PORT] = updated.lastDirectCablePort
        }
    }
}
