package com.example.myreminder

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WidgetColorTheme(
    val id: Int,
    val label: String,
    val headerHex: String,
    val accentHex: String
) {
    BLUE(0, "Classic Blue", "#2962FF", "#2962FF"),
    GREEN(1, "Emerald Green", "#00796B", "#00796B"),
    ORANGE(2, "Sunset Orange", "#E65100", "#E65100"),
    PURPLE(3, "Royal Purple", "#6A1B9A", "#6A1B9A"),
    CHARCOAL(4, "Charcoal Slate", "#37474F", "#455A64");

    companion object {
        fun fromId(id: Int): WidgetColorTheme =
            entries.firstOrNull { it.id == id } ?: BLUE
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
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        const val EXTRA_WIDGET_ACTION = "extra_widget_action"
        const val ACTION_QUICK_ADD = "action_quick_add"
        const val ACTION_OPEN_DETAIL = "action_open_detail"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"

        private const val PREFS_NAME = "myreminder_widget_prefs"
        private const val KEY_THEME_ID = "widget_theme_id"

        fun getWidgetTheme(context: Context): WidgetColorTheme {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return WidgetColorTheme.fromId(prefs.getInt(KEY_THEME_ID, 0))
        }

        fun setWidgetTheme(context: Context, themeId: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_THEME_ID, themeId)
                .apply()
            notifyAllWidgets(context)
        }

        fun notifyAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ReminderWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                for (id in ids) {
                    updateAppWidget(context, manager, id)
                }
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list_view)
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val theme = getWidgetTheme(context)
            val accentColor = Color.parseColor(theme.accentHex)
            val views = RemoteViews(context.packageName, R.layout.widget_reminder)

            views.setTextViewText(R.id.widget_title, "MyReminder")
            views.setTextColor(R.id.widget_title, accentColor)
            views.setTextColor(R.id.widget_quick_add_btn, accentColor)

            // Header / Title opens app normally
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                appWidgetId * 10 + 1,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPending)

            // + Quick Add button opens app directly to Quick Add bar
            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_QUICK_ADD)
            }
            val quickAddPending = PendingIntent.getActivity(
                context,
                appWidgetId * 10 + 2,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_quick_add_btn, quickAddPending)

            // RemoteViewsService for the scrollable reminders list
            val serviceIntent = Intent(context, ReminderWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list_view, serviceIntent)
            views.setEmptyView(R.id.widget_list_view, R.id.widget_empty_text)

            // Row click template to open reminder detail
            val itemClickIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_DETAIL)
            }
            val itemClickPending = PendingIntent.getActivity(
                context,
                appWidgetId * 10 + 3,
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

class ReminderRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var reminders: List<ReminderEntity> = emptyList()
    private val dateFmt = SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault())

    override fun onCreate() {}

    override fun onDataSetChanged() {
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
        if (position !in reminders.indices) return views

        val item = reminders[position]
        val theme = ReminderWidgetProvider.getWidgetTheme(context)
        val accentColor = Color.parseColor(theme.accentHex)

        views.setTextViewText(R.id.widget_item_title, item.title.ifBlank { "Untitled reminder" })
        val timeText = item.triggerTimeMillis?.let { dateFmt.format(Date(it)) } ?: "No due date"
        views.setTextViewText(R.id.widget_item_time, timeText)
        views.setTextColor(R.id.widget_item_time, accentColor)

        val fillInIntent = Intent().apply {
            putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_DETAIL)
            putExtra(EXTRA_REMINDER_ID, item.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = reminders.getOrNull(position)?.id ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
