package com.example.myreminder

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WidgetColorTheme(
    val label: String,
    val headerColorInt: Int,
    val accentColorInt: Int
) {
    BLUE("Classic Blue", Color.parseColor("#1A73E8"), Color.parseColor("#1A73E8")),
    GREEN("Emerald Green", Color.parseColor("#188038"), Color.parseColor("#188038")),
    ORANGE("Sunset Orange", Color.parseColor("#E8710A"), Color.parseColor("#E8710A")),
    PURPLE("Royal Purple", Color.parseColor("#7627BB"), Color.parseColor("#7627BB")),
    CHARCOAL("Charcoal Slate", Color.parseColor("#3C4043"), Color.parseColor("#5F6368"));

    fun key(): String = name

    companion object {
        fun fromKey(key: String?): WidgetColorTheme {
            return entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: BLUE
        }
    }
}

class ReminderWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGETS ||
            intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE
        ) {
            notifyAllWidgets(context)
        }
    }

    companion object {
        const val EXTRA_WIDGET_ACTION = "extra_widget_action"
        const val ACTION_QUICK_ADD = "com.example.myreminder.ACTION_QUICK_ADD"
        const val ACTION_OPEN_DETAIL = "com.example.myreminder.ACTION_OPEN_DETAIL"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        private const val ACTION_REFRESH_WIDGETS = "com.example.myreminder.ACTION_REFRESH_WIDGETS"

        fun notifyAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, ReminderWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isNotEmpty()) {
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_list_view)
                for (id in appWidgetIds) {
                    updateAppWidget(context, appWidgetManager, id)
                }
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val theme = WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))
            val views = RemoteViews(context.packageName, R.layout.widget_reminder)

            views.setInt(R.id.widget_title, "setTextColor", theme.headerColorInt)
            views.setInt(R.id.widget_quick_add_btn, "setTextColor", theme.accentColorInt)

            // Open main app when tapping title
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                100 + appWidgetId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPendingIntent)

            // Quick Add button intent
            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_QUICK_ADD)
            }
            val quickAddPendingIntent = PendingIntent.getActivity(
                context,
                200 + appWidgetId,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_quick_add_btn, quickAddPendingIntent)

            // RemoteViewsService adapter for scrollable list
            val serviceIntent = Intent(context, ReminderWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list_view, serviceIntent)
            views.setEmptyView(R.id.widget_list_view, R.id.widget_empty_text)

            // Item click template to open reminder detail
            val itemClickIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_DETAIL)
            }
            val itemClickPendingIntent = PendingIntent.getActivity(
                context,
                300 + appWidgetId,
                itemClickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list_view, itemClickPendingIntent)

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
    private val dateFormat = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())

    override fun onCreate() {
        loadReminders()
    }

    override fun onDataSetChanged() {
        loadReminders()
    }

    private fun loadReminders() {
        reminders = try {
            runBlocking {
                ReminderDatabase.getInstance(context).reminderDao().getActiveRemindersSync()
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
        val theme = WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))
        val now = System.currentTimeMillis()

        views.setTextViewText(R.id.widget_item_title, item.title)

        val trigger = item.triggerAtMillis
        if (trigger != null && trigger > 0L) {
            views.setViewVisibility(R.id.widget_item_time, View.VISIBLE)
            views.setTextViewText(R.id.widget_item_time, dateFormat.format(Date(trigger)))
            val timeColor = if (trigger < now) {
                Color.parseColor("#E65100")
            } else {
                theme.accentColorInt
            }
            views.setTextColor(R.id.widget_item_time, timeColor)
        } else {
            views.setViewVisibility(R.id.widget_item_time, View.GONE)
        }

        val fillInIntent = Intent().apply {
            putExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION, ReminderWidgetProvider.ACTION_OPEN_DETAIL)
            putExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, item.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        return reminders.getOrNull(position)?.id ?: position.toLong()
    }

    override fun hasStableIds(): Boolean = true
}
