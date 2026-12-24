package dev.runplan.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import dev.runplan.app.MainActivity
import dev.runplan.app.R
import dev.runplan.app.RunPlanApp
import java.time.LocalDate
import java.time.ZoneId

/** One of the home screen widgets: tapping it opens the app. */
abstract class HomeWidget(val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        HomeWidgets.draw(ctx, manager, kind, ids)
        HomeWidgets.wakeAfterMidnight(ctx)
    }

    /** It was resized. */
    override fun onAppWidgetOptionsChanged(ctx: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        HomeWidgets.draw(ctx, manager, kind, intArrayOf(id))
}

class NextWorkoutWidget : HomeWidget(WidgetKind.NEXT)
class CountdownWidget : HomeWidget(WidgetKind.COUNTDOWN)
class WeekWidget : HomeWidget(WidgetKind.WEEK)

/** Redraws the widgets for the new day. */
class NewDayReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = HomeWidgets.refresh(ctx)
}

object HomeWidgets {
    private fun provider(ctx: Context, kind: WidgetKind) = ComponentName(
        ctx, when (kind) {
            WidgetKind.NEXT -> NextWorkoutWidget::class.java
            WidgetKind.COUNTDOWN -> CountdownWidget::class.java
            WidgetKind.WEEK -> WeekWidget::class.java
        },
    )

    /** Redraws every widget on the home screen, after a run or a change to the plan. */
    fun refresh(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx) ?: return
        val placed = WidgetKind.entries.map { it to manager.getAppWidgetIds(provider(ctx, it)) }.filter { it.second.isNotEmpty() }
        if (placed.isEmpty()) return
        placed.forEach { (kind, ids) -> draw(ctx, manager, kind, ids) }
        wakeAfterMidnight(ctx)
    }

    fun draw(ctx: Context, manager: AppWidgetManager, kind: WidgetKind, ids: IntArray) {
        val art = WidgetArt(ctx)
        val store = RunPlanApp.store
        val today = LocalDate.now().toEpochDay()
        ids.forEach { id ->
            val o = manager.getAppWidgetOptions(id)
            // upright, a widget is its least width and its greatest height
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: kind.widthDp
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: kind.heightDp
            val view = art.view(kind, store.state.value, store.plan.value, today, w.coerceIn(80, 600), h.coerceIn(60, 500))
            manager.updateAppWidget(id, RemoteViews(ctx.packageName, R.layout.widget_picture).apply {
                setImageViewBitmap(R.id.widget_picture, view.picture)
                setContentDescription(R.id.widget_picture, view.words)
                setOnClickPendingIntent(R.id.widget_picture, open(ctx, null))
                setViewVisibility(R.id.widget_play, if (view.startId != null) View.VISIBLE else View.GONE)
                if (view.startId != null) setOnClickPendingIntent(R.id.widget_play, open(ctx, view.startId))
            })
        }
    }

    private fun open(ctx: Context, startId: String?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (startId != null) i.putExtra(MainActivity.EXTRA_START_WORKOUT, startId)
        return PendingIntent.getActivity(ctx, if (startId != null) 21 else 20, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** "Today" changes at midnight: redraw soon after, whenever the phone is next awake. */
    fun wakeAfterMidnight(ctx: Context) {
        val at = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).plusMinutes(1).toInstant().toEpochMilli()
        val again = PendingIntent.getBroadcast(ctx, 22, Intent(ctx, NewDayReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC, at, again)
    }

    fun canAdd(ctx: Context): Boolean = AppWidgetManager.getInstance(ctx)?.isRequestPinAppWidgetSupported == true

    /** Asks the phone to put a widget on the home screen; the phone checks with the person first. */
    fun add(ctx: Context, kind: WidgetKind) {
        AppWidgetManager.getInstance(ctx)?.requestPinAppWidget(provider(ctx, kind), null, null)
    }
}
