package com.bunker.urltest

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UrlTestWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            show(context, appWidgetManager, id)
        }
        enqueueRefresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            enqueueRefresh(context)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private const val REFRESH_WORK_NAME = "bunker-url-widget-refresh"
        private const val ACTION_REFRESH = "com.bunker.urltest.ACTION_WIDGET_REFRESH"

        private fun enqueueRefresh(context: Context) {
            val request = OneTimeWorkRequestBuilder<UrlTestWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                REFRESH_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        private fun views(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_url_test)
            val openIntent = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val refreshIntent = PendingIntent.getBroadcast(
                context,
                2,
                Intent(context, UrlTestWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.widget_root, openIntent)
            v.setOnClickPendingIntent(R.id.widget_refresh, refreshIntent)
            return v
        }

        fun show(context: Context, manager: AppWidgetManager, id: Int) {
            manager.updateAppWidget(id, views(context))
        }

        fun render(context: Context, data: List<CheckResult>) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, UrlTestWidget::class.java)) ?: return
            val mapping = mapOf(
                "google" to R.id.widget_google,
                "telegram" to R.id.widget_telegram,
                "instagram" to R.id.widget_instagram,
                "youtube" to R.id.widget_youtube,
                "custom" to R.id.widget_custom
            )

            val updatedAt = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            for (widgetId in ids) {
                val v = views(context)
                v.setTextViewText(R.id.widget_updated, "Обновлено: $updatedAt")
                for (result in data) {
                    val targetViewId = mapping[result.id] ?: if (result.id.startsWith("custom_")) R.id.widget_custom else null
                    if (targetViewId != null) {
                        v.setTextViewText(targetViewId, "${result.title}  •  ${result.label}")
                        val textColor = if (result.available) Color.parseColor("#45b879") else Color.parseColor("#e0444e")
                        v.setTextColor(targetViewId, textColor)
                        if (targetViewId == R.id.widget_custom) {
                            v.setViewVisibility(targetViewId, View.VISIBLE)
                        }
                    }
                }
                manager.updateAppWidget(widgetId, v)
            }
        }
    }
}
