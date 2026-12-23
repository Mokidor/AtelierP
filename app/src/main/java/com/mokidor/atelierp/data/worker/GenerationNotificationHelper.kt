package com.mokidor.atelierp.data.worker

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mokidor.atelierp.R

/**
 * Manages the `atelierp_generation` NotificationChannel and posts progress, completion,
 * interruption, and error notifications while safely respecting Android 13+ `POST_NOTIFICATIONS`.
 */
object GenerationNotificationHelper {

    const val CHANNEL_ID: String = "atelierp_generation"
    const val EXTRA_PROMPT_ID: String = "extra_prompt_id"

    private const val NOTIFICATION_ID_PROGRESS: Int = 4101
    private const val NOTIFICATION_ID_RESULT_BASE: Int = 4200

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_generation_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_generation_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    fun showProgress(
        context: Context,
        promptTitle: String,
        statusText: String,
        current: Int = 0,
        max: Int = 0,
        promptId: String? = null,
    ) {
        ensureChannel(context)
        if (!canPostNotifications(context)) return

        val title = promptTitle.trim().takeIf { it.isNotEmpty() }
            ?: context.getString(R.string.notification_generation_running)

        val contentText = if (max > 0) {
            val safeCurrent = current.coerceIn(0, max)
            val pct = (safeCurrent * 100) / max
            "$statusText ($safeCurrent/$max · $pct%)"
        } else {
            statusText
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setProgress(max.coerceAtLeast(0), current.coerceAtLeast(0), max <= 0)

        createLaunchPendingIntent(context, promptId)?.let { builder.setContentIntent(it) }

        safeNotify(context, NOTIFICATION_ID_PROGRESS, builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showCompleted(
        context: Context,
        promptTitle: String,
        imageCount: Int,
        promptId: String? = null,
        comfyPromptId: String? = null,
    ) {
        ensureChannel(context)
        cancelProgress(context)
        if (!canPostNotifications(context)) return

        val title = context.getString(R.string.notification_generation_succeeded)
        val cleanPromptTitle = promptTitle.trim()
        val body = when {
            cleanPromptTitle.isNotEmpty() && imageCount > 0 ->
                "「$cleanPromptTitle」已保存 $imageCount 张图像至图库"
            imageCount > 0 ->
                "已保存 $imageCount 张生成图像至图库"
            cleanPromptTitle.isNotEmpty() ->
                "「$cleanPromptTitle」生成任务已结束"
            else ->
                "生成任务已完成"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        createLaunchPendingIntent(context, promptId)?.let { builder.setContentIntent(it) }

        safeNotify(context, resultNotificationId(comfyPromptId ?: promptId), builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showError(
        context: Context,
        promptTitle: String,
        errorMessage: String,
        promptId: String? = null,
        comfyPromptId: String? = null,
    ) {
        ensureChannel(context)
        cancelProgress(context)
        if (!canPostNotifications(context)) return

        val cleanPromptTitle = promptTitle.trim()
        val title = if (cleanPromptTitle.isNotEmpty()) {
            "${context.getString(R.string.notification_generation_failed)} · $cleanPromptTitle"
        } else {
            context.getString(R.string.notification_generation_failed)
        }
        val body = errorMessage.trim().ifBlank { "生成过程出现异常，请打开应用查看详情。" }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOngoing(false)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        createLaunchPendingIntent(context, promptId)?.let { builder.setContentIntent(it) }

        safeNotify(context, resultNotificationId(comfyPromptId ?: promptId), builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showInterrupted(
        context: Context,
        promptTitle: String,
        promptId: String? = null,
        comfyPromptId: String? = null,
    ) {
        ensureChannel(context)
        cancelProgress(context)
        if (!canPostNotifications(context)) return

        val title = context.getString(R.string.notification_generation_interrupted)
        val cleanPromptTitle = promptTitle.trim()
        val body = if (cleanPromptTitle.isNotEmpty()) {
            "「$cleanPromptTitle」生成任务已中断"
        } else {
            "后台图像生成任务已中断"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        createLaunchPendingIntent(context, promptId)?.let { builder.setContentIntent(it) }

        safeNotify(context, resultNotificationId(comfyPromptId ?: promptId), builder.build())
    }

    fun cancelProgress(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_PROGRESS)
        }
    }

    private fun createLaunchPendingIntent(context: Context, promptId: String?): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: return null
        launchIntent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (!promptId.isNullOrBlank()) {
            launchIntent.putExtra(EXTRA_PROMPT_ID, promptId)
        }
        val requestCode = (promptId?.hashCode() ?: 0) and 0x7FFF
        return PendingIntent.getActivity(
            context,
            requestCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun resultNotificationId(key: String?): Int {
        if (key.isNullOrBlank()) return NOTIFICATION_ID_RESULT_BASE
        val offset = (key.hashCode() and 0x7FFFFFFF) % 500
        return NOTIFICATION_ID_RESULT_BASE + offset
    }

    @SuppressLint("MissingPermission")
    private fun safeNotify(
        context: Context,
        notificationId: Int,
        notification: android.app.Notification,
    ) {
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Gracefully ignore if notification permission was revoked mid-flight.
        }
    }
}
