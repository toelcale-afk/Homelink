package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "diagnostic_runs")
data class DiagnosticRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hostLabel: String,
    val ipAddress: String,
    val port: Int,
    val avgLatencyMs: Double,
    val minLatencyMs: Double,
    val maxLatencyMs: Double,
    val jitterMs: Double,
    val packetLossPercent: Int,
    val readinessGrade: String,
    val transportType: String,
    val timestamp: Long = System.currentTimeMillis()
)
