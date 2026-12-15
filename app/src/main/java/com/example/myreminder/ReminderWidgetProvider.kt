package com.example.myreminder

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReminderWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId)
        }
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        const val EXTRA_OPEN_QUICK_ADD = "extra_open_quick_add"

        fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, ReminderWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isNotEmpty()) {
                @Suppress("DEPRECATION")
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_list_view)
                for (id in appWidgetIds) {
                    updateSingleWidget(context, appWidgetManager, id)
                }
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_reminder)

            // Header title opens the main app
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                1001,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header_title, openAppPending)

            // "+ Quick Add" button opens app with focus directly in the Quick Add bar
            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_QUICK_ADD, true)
            }
            val quickAddPending = PendingIntent.getActivity(
                context,
                1002,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_quick_add_btn, quickAddPending)

            // Connect scrollable ListView to ReminderWidgetService
            val serviceIntent = Intent(context, ReminderWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_list_view, serviceIntent)
            views.setEmptyView(R.id.widget_list_view, R.id.widget_empty_view)

            // Item click template opens the tapped reminder's Detail screen
            val itemClickIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val itemClickPending = PendingIntent.getActivity(
                context,
                1003,
                itemClickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list_view, itemClickPending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

class ReminderWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ReminderRemoteViewsFactory(applicationContext)
    }
}

private class ReminderRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var reminders: List<ReminderEntity> = emptyList()

    override fun onCreate() {
        loadData()
    }

    override fun onDataSetChanged() {
        loadData()
    }

    private fun loadData() {
        reminders = try {
            runBlocking {
                ReminderDatabase.getInstance(context)
                    .reminderDao()
                    .getScheduledRemindersSync()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun onDestroy() {
        reminders = emptyList()
    }

    override fun getCount(): Int = reminders.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_reminder_item)
        if (position < 0 || position >= reminders.size) return views

        val item = reminders[position]
        views.setTextViewText(
            R.id.widget_item_title,
            item.title.ifBlank { "Untitled reminder" }
        )

        val timeStr = item.triggerTimeMillis?.let { millis ->
            val fmt = if (item.isAllDay) {
                SimpleDateFormat("EEE, MMM d", Locale.getDefault())
            } else {
                SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault())
            }
            fmt.format(Date(millis))
        } ?: "No due time"

        views.setTextViewText(R.id.widget_item_time, timeStr)

        val fillInIntent = Intent().apply {
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, item.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = reminders.getOrNull(position)?.id ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
