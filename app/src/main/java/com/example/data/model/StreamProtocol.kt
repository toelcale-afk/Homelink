package com.example.data.model

enum class StreamProtocol(
    val displayName: String,
    val shortLabel: String,
    val defaultPort: Int,
    val description: String
) {
    HOMELINK_MJPEG(
        displayName = "HomeLink Native Bridge",
        shortLabel = "HomeLink",
        defaultPort = 8765,
        description = "Direct low-latency LAN MJPEG video stream + UDP gamepad/keyboard/mouse input using homelink_host.py on your Steam Machine."
    ),
    SUNSHINE_WEB(
        displayName = "Sunshine / WebRTC Portal",
        shortLabel = "Web / Sunshine",
        defaultPort = 47990,
        description = "Connect to Sunshine, Selkies-GStreamer, or any browser-based WebRTC stream hosted on your Steam Machine."
    ),
    CUSTOM_MJPEG(
        displayName = "Custom HTTP / MJPEG",
        shortLabel = "Custom Stream",
        defaultPort = 8080,
        description = "Connect to a custom FFmpeg, OBS, or GStreamer HTTP MJPEG endpoint on your home network."
    );

    companion object {
        fun fromName(name: String): StreamProtocol =
            entries.firstOrNull { it.name == name } ?: HOMELINK_MJPEG
    }
}
