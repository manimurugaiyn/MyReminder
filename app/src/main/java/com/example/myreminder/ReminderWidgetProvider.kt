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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WidgetColorTheme(
    val id: Int,
    val label: String,
    val headerBgHex: String,
    val accentTextHex: String
) {
    BLUE(0, "Classic Blue", "#2962FF", "#2962FF"),
    GREEN(1, "Emerald Green", "#2E7D32", "#2E7D32"),
    ORANGE(2, "Sunset Orange", "#E65100", "#E65100"),
    PURPLE(3, "Royal Purple", "#6A1B9A", "#6A1B9A"),
    CHARCOAL(4, "Charcoal Slate", "#37474F", "#546E7A");

    companion object {
        fun fromId(id: Int): WidgetColorTheme = entries.firstOrNull { it.id == id } ?: BLUE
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

    companion object {
        const val EXTRA_WIDGET_ACTION = "extra_widget_action"
        const val ACTION_QUICK_ADD = "action_widget_quick_add"
        const val ACTION_OPEN_DETAIL = "action_widget_open_detail"
        const val EXTRA_REMINDER_ID = "extra_widget_reminder_id"

        private const val PREFS_NAME = "myreminder_widget_prefs"
        private const val KEY_WIDGET_THEME = "widget_color_theme"

        fun getWidgetColorTheme(context: Context): WidgetColorTheme {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return WidgetColorTheme.fromId(prefs.getInt(KEY_WIDGET_THEME, 0))
        }

        fun setWidgetColorTheme(context: Context, theme: WidgetColorTheme) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_WIDGET_THEME, theme.id)
                .apply()
            notifyAllWidgets(context)
        }

        fun notifyAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ReminderWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                @Suppress("DEPRECATION")
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list_view)
                for (id in ids) {
                    updateAppWidget(context, manager, id)
                }
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_reminder)
            val theme = getWidgetColorTheme(context)
            val headerColor = Color.parseColor(theme.headerBgHex)

            views.setInt(R.id.widget_header_container, "setBackgroundColor", headerColor)
            views.setTextViewText(R.id.widget_title, "MyReminder")
            views.setEmptyView(R.id.widget_list_view, R.id.widget_empty_text)

            // Open main app when header title is tapped
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                1001,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPending)

            // Open Quick Add bar when "+ Quick Add" is tapped
            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_QUICK_ADD)
            }
            val quickAddPending = PendingIntent.getActivity(
                context,
                1002,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_quick_add_btn, quickAddPending)

            // Bind RemoteViewsService for the scrollable list of reminders
            val serviceIntent = Intent(context, ReminderWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_list_view, serviceIntent)

            // Template PendingIntent for tapping individual reminder rows
            val rowTemplateIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_DETAIL)
            }
            val rowTemplatePending = PendingIntent.getActivity(
                context,
                1003,
                rowTemplateIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list_view, rowTemplatePending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

class ReminderWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ReminderWidgetViewsFactory(applicationContext)
    }
}

private class ReminderWidgetViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var items: List<ReminderEntity> = emptyList()
    private val converters = Converters()

    override fun onCreate() {
        loadItems()
    }

    override fun onDataSetChanged() {
        loadItems()
    }

    private fun loadItems() {
        items = try {
            ReminderDatabase.getInstance(context).reminderDao().getActiveRemindersSync()
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        if (position < 0 || position >= items.size) {
            return RemoteViews(context.packageName, R.layout.widget_reminder_item)
        }
        val reminder = items[position]
        val row = RemoteViews(context.packageName, R.layout.widget_reminder_item)
        val theme = ReminderWidgetProvider.getWidgetColorTheme(context)
        val accentColor = Color.parseColor(theme.accentTextHex)

        val checklist = converters.jsonToChecklist(reminder.checklistJson)
        val displayTitle = reminder.title.ifBlank {
            if (checklist.isNotEmpty()) "Checklist (${checklist.size} items)" else "Untitled reminder"
        }
        row.setTextViewText(R.id.widget_item_title, displayTitle)

        val triggerMillis = reminder.triggerTimeMillis
        if (triggerMillis != null) {
            val fmt = if (reminder.isAllDay) {
                SimpleDateFormat("EEE, MMM d", Locale.getDefault())
            } else {
                SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
            }
            val isPast = triggerMillis < System.currentTimeMillis()
            row.setViewVisibility(R.id.widget_item_time, View.VISIBLE)
            row.setTextViewText(R.id.widget_item_time, fmt.format(Date(triggerMillis)))
            row.setTextColor(
                R.id.widget_item_time,
                if (isPast) Color.parseColor("#D84315") else accentColor
            )
        } else {
            row.setViewVisibility(R.id.widget_item_time, View.GONE)
        }

        val fillInIntent = Intent().apply {
            putExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION, ReminderWidgetProvider.ACTION_OPEN_DETAIL)
            putExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, reminder.id)
        }
        row.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)

        return row
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = items.getOrNull(position)?.id ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
