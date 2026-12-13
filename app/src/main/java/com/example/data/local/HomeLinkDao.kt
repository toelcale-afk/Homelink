package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.DiagnosticRunEntity
import com.example.data.model.SteamHostEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HomeLinkDao {

    @Query("SELECT * FROM steam_hosts ORDER BY lastConnectedAt DESC, createdAt DESC")
    fun observeHosts(): Flow<List<SteamHostEntity>>

    @Query("SELECT * FROM steam_hosts WHERE id = :id LIMIT 1")
    suspend fun getHostById(id: Long): SteamHostEntity?

    @Query("SELECT * FROM steam_hosts WHERE ipAddress = :ipAddress LIMIT 1")
    suspend fun findHostByIp(ipAddress: String): SteamHostEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHost(host: SteamHostEntity): Long

    @Update
    suspend fun updateHost(host: SteamHostEntity)

    @Query("UPDATE steam_hosts SET lastLatencyMs = :latencyMs WHERE id = :id")
    suspend fun updateHostLatency(id: Long, latencyMs: Int?)

    @Query("UPDATE steam_hosts SET lastConnectedAt = :timestamp WHERE id = :id")
    suspend fun markHostConnected(id: Long, timestamp: Long)

    @Query("DELETE FROM steam_hosts WHERE id = :id")
    suspend fun deleteHostById(id: Long)

    @Query("SELECT * FROM diagnostic_runs ORDER BY timestamp DESC LIMIT 20")
    fun observeDiagnosticRuns(): Flow<List<DiagnosticRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDiagnosticRun(run: DiagnosticRunEntity)

    @Query("DELETE FROM diagnostic_runs")
    suspend fun clearDiagnosticRuns()
}
