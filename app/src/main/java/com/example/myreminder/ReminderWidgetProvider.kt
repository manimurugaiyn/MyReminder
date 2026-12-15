package com.example.myreminder

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WidgetColorTheme(val label: String, val accentHex: Long) {
    BLUE("Classic Blue", 0xFF2962FF),
    GREEN("Emerald Green", 0xFF2E7D32),
    ORANGE("Sunset Orange", 0xFFD84315),
    PURPLE("Royal Purple", 0xFF6A1B9A),
    CHARCOAL("Charcoal Slate", 0xFF37474F);

    companion object {
        fun fromName(name: String?): WidgetColorTheme {
            return entries.firstOrNull { it.name == name } ?: BLUE
        }
    }
}

object WidgetPreferences {
    private const val PREFS_NAME = "my_reminder_widget_prefs"
    private const val KEY_THEME = "widget_color_theme"

    fun getTheme(context: Context): WidgetColorTheme {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WidgetColorTheme.fromName(prefs.getString(KEY_THEME, WidgetColorTheme.BLUE.name))
    }

    fun setTheme(context: Context, theme: WidgetColorTheme) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_THEME, theme.name).apply()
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
        const val EXTRA_QUICK_ADD = "extra_widget_quick_add"
        const val EXTRA_REMINDER_ID = "extra_widget_reminder_id"

        fun notifyAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, ReminderWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(componentName)
            if (ids.isNotEmpty()) {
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
            val theme = WidgetPreferences.getTheme(context)
            val accentColorInt = theme.accentHex.toInt()

            views.setTextColor(R.id.widget_title, accentColorInt)
            views.setInt(R.id.widget_quick_add_btn, "setBackgroundColor", accentColorInt)

            val serviceIntent = Intent(context, ReminderWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list_view, serviceIntent)
            views.setEmptyView(R.id.widget_list_view, R.id.widget_empty_text)

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_QUICK_ADD, true)
            }
            val quickAddPending = PendingIntent.getActivity(
                context,
                1001,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_quick_add_btn, quickAddPending)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                1002,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPending)

            val itemClickTemplate = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val itemClickPending = PendingIntent.getActivity(
                context,
                1003,
                itemClickTemplate,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list_view, itemClickPending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

class ReminderWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ReminderWidgetFactory(applicationContext)
    }
}

class ReminderWidgetFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<ReminderEntity> = emptyList()
    private val dateTimeFormat = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
    private val dateOnlyFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val dao = ReminderDatabase.getInstance(context).reminderDao()
        items = dao.getActiveRemindersSync()
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_reminder_item)
        if (position !in items.indices) return views

        val reminder = items[position]
        val theme = WidgetPreferences.getTheme(context)
        val accentColorInt = theme.accentHex.toInt()

        views.setTextViewText(R.id.widget_item_title, reminder.title)

        val trigger = reminder.triggerTimeMillis
        if (trigger != null && trigger > 0L) {
            val formatted = if (reminder.isAllDay) {
                dateOnlyFormat.format(Date(trigger))
            } else {
                dateTimeFormat.format(Date(trigger))
            }
            views.setTextViewText(R.id.widget_item_time, formatted)
            views.setViewVisibility(R.id.widget_item_time, View.VISIBLE)
            if (trigger < System.currentTimeMillis()) {
                views.setTextColor(R.id.widget_item_time, 0xFFE65100.toInt())
            } else {
                views.setTextColor(R.id.widget_item_time, accentColorInt)
            }
        } else {
            views.setViewVisibility(R.id.widget_item_time, View.GONE)
        }

        val fillInIntent = Intent().apply {
            putExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, reminder.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = items.getOrNull(position)?.id ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
