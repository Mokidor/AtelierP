package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.ImportResult

interface BackupRepository {
    suspend fun exportJson(): Result<String>
    suspend fun importJson(json: String): Result<ImportResult>
}
