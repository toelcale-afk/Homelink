package com.example.data.local

import com.example.data.model.DiagnosticRunEntity
import com.example.data.model.SteamHostEntity
import com.example.data.model.StreamPreferences
import kotlinx.coroutines.flow.Flow

class HomeLinkRepository(
    private val dao: HomeLinkDao,
    private val preferencesRepository: PreferencesRepository
) {
    val hosts: Flow<List<SteamHostEntity>> = dao.observeHosts()
    val diagnosticRuns: Flow<List<DiagnosticRunEntity>> = dao.observeDiagnosticRuns()
    val preferences: Flow<StreamPreferences> = preferencesRepository.preferencesFlow

    suspend fun saveHost(host: SteamHostEntity): Long {
        return if (host.id == 0L) {
            dao.insertHost(host)
        } else {
            dao.updateHost(host)
            host.id
        }
    }

    suspend fun findHostByIp(ip: String): SteamHostEntity? = dao.findHostByIp(ip)

    suspend fun deleteHost(id: Long) = dao.deleteHostById(id)

    suspend fun updateHostLatency(id: Long, latencyMs: Int?) = dao.updateHostLatency(id, latencyMs)

    suspend fun markHostConnected(id: Long) = dao.markHostConnected(id, System.currentTimeMillis())

    suspend fun saveDiagnosticRun(run: DiagnosticRunEntity) = dao.insertDiagnosticRun(run)

    suspend fun clearDiagnosticRuns() = dao.clearDiagnosticRuns()

    suspend fun updatePreferences(transform: (StreamPreferences) -> StreamPreferences) {
        preferencesRepository.updatePreferences(transform)
    }
}
