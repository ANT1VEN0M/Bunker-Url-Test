package com.bunker.urltest

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object MonitorAlertPreferences {
    private const val PREFS = "monitor_alerts"
    private const val KEY_ENABLED = "enabled"
    private const val CHANNEL_ID = "bunker_connection_alerts"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "События доступности",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Уведомления о потере и восстановлении доступа к сервисам"
            enableVibration(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .build()
            )
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    fun recordTransitions(
        context: Context,
        services: List<CheckResult>,
        apps: List<AppNetworkResult>
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val alertsEnabled = prefs.getBoolean(KEY_ENABLED, true)
        val editor = prefs.edit()

        services.forEach { result ->
            recordState(context, prefs, editor, "service_${result.id}", result.available, result.title, false, alertsEnabled)
        }
        apps.forEach { result ->
            recordState(context, prefs, editor, "app_${result.packageName}", result.isAvailable, result.appLabel, true, alertsEnabled)
        }
        editor.apply()
    }

    private fun recordState(
        context: Context,
        prefs: android.content.SharedPreferences,
        editor: android.content.SharedPreferences.Editor,
        key: String,
        available: Boolean,
        label: String,
        isApp: Boolean,
        alertsEnabled: Boolean
    ) {
        val hadPrevious = prefs.contains(key)
        val previous = prefs.getBoolean(key, available)
        editor.putBoolean(key, available)
        if (!hadPrevious || previous == available || !alertsEnabled) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        createChannel(context)
        val title = when {
            isApp && available -> "Сеть приложения восстановлена"
            isApp -> "Приложение потеряло доступ к сети"
            available -> "Доступ восстановлен"
            else -> "Сервис недоступен"
        }
        val message = if (available) "$label снова отвечает на проверку." else "$label перестал отвечать на проверку."
        val openIntent = PendingIntent.getActivity(
            context, 7001, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup("bunker_network_events")
            .build()

        val notificationId = 10_000 + (key.hashCode() and 0x7fffffff) % 1_000_000
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Notification permission may be revoked while monitoring is running.
        }
    }
}
