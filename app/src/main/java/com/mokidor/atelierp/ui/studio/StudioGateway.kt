package com.mokidor.atelierp.ui.studio

import com.mokidor.atelierp.domain.model.GenerationJobState
import com.mokidor.atelierp.domain.model.GenerationRequest
import kotlinx.coroutines.flow.StateFlow

/**
 * Decoupled gateway bridging [StudioViewModel] with the background generation orchestrator
 * so UI code never imports `data.*` implementation packages.
 */
interface StudioGenerationGateway {
    val activeJobState: StateFlow<GenerationJobState>
    suspend fun submitGeneration(request: GenerationRequest): Result<String>
    suspend fun interruptActiveJob(): Result<Unit>
}
