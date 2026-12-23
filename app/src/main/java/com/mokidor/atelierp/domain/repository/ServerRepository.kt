package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerSecret
import kotlinx.coroutines.flow.Flow

interface ServerRepository {
    fun observeServers(): Flow<List<ComfyServerConfig>>
    fun observeActiveServer(): Flow<ComfyServerConfig?>
    suspend fun getServerById(id: String): ComfyServerConfig?
    suspend fun saveServer(config: ComfyServerConfig, secret: ServerSecret? = null): ComfyServerConfig
    suspend fun setActiveServer(id: String)
    suspend fun updateCapabilities(id: String, capabilities: ServerCapabilities, checkedAt: Long)
    suspend fun deleteServer(id: String)
}
