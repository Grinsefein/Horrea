package com.lateinlabs.pocketdrive.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.lateinlabs.pocketdrive.MainActivity
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PocketDriveWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_SHORTCUT_ACTION = "shortcut_action"

        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, PocketDriveWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                updateWidgets(appContext, manager, ids)
            }
        }

        private suspend fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val summary = runCatching {
                val all = AppDatabase.getInstance(context).driveDao().getAllFilesSnapshot()
                    .filter { !it.isTrashed && !it.isSpam }
                val fileCount = all.count { !it.isFolder }
                val folderCount = all.count { it.isFolder }
                val usedBytes = all.filter { !it.isFolder }.sumOf { it.sizeBytes }
                "$fileCount files · $folderCount folders · ${formatBytes(usedBytes)}"
            }.getOrElse {
                "Tap to open PocketDrive"
            }

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_pocketdrive)
                views.setTextViewText(R.id.widget_summary, summary)
                views.setOnClickPendingIntent(
                    R.id.widget_root,
                    buildActionIntent(context, null, appWidgetId * 10 + 1)
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_open,
                    buildActionIntent(context, null, appWidgetId * 10 + 2)
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_note,
                    buildActionIntent(context, "new_note", appWidgetId * 10 + 3)
                )
                views.setOnClickPendingIntent(
                    R.id.widget_btn_upload,
                    buildActionIntent(context, "upload", appWidgetId * 10 + 4)
                )
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildActionIntent(
            context: Context,
            action: String?,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (action != null) {
                    putExtra(EXTRA_SHORTCUT_ACTION, action)
                }
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun formatBytes(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format("%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format("%.1f MB", mb)
            val gb = mb / 1024.0
            return String.format("%.2f GB", gb)
        }
    }
}
