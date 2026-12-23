package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.AppReleaseManifest
import com.mokidor.atelierp.domain.model.AppUpdateAsset
import com.mokidor.atelierp.domain.model.AppUpdateCheckResult
import com.mokidor.atelierp.domain.model.AppUpdateDownloadState
import com.mokidor.atelierp.domain.model.ProxyDetectionResult
import kotlinx.coroutines.flow.Flow

/**
 * Repository contract for checking AtelierP GitHub Releases, streaming APK downloads with
 * automatic direct/CDN failover, and verifying SHA-256 integrity prior to native installation.
 */
interface AppUpdateRepository {

    val currentVersionName: String

    fun inspectProxyStatus(): ProxyDetectionResult

    suspend fun checkForUpdate(forceManual: Boolean = false): Result<AppUpdateCheckResult>

    fun downloadAndVerifyApk(
        release: AppReleaseManifest,
        asset: AppUpdateAsset,
    ): Flow<AppUpdateDownloadState>
}
