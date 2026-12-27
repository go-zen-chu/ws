package xyz.amasuda.ws

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.io.File

/** One line of a page widget's list. */
data class WidgetRow(val type: Type, val text: String, val count: Int? = null) {
    enum class Type { HEADING, ITEM, CARD }
}

/** Lays a digest out as the widget's rows: each section's heading followed by its items (cards on a board). */
object WidgetRows {
    fun of(digest: PageDigest): List<WidgetRow> {
        val itemType = if (digest.kind == DigestKind.BOARD) WidgetRow.Type.CARD else WidgetRow.Type.ITEM
        return digest.sections.flatMap { section ->
            val heading = if (section.heading.isNotEmpty()) listOf(WidgetRow(WidgetRow.Type.HEADING, section.heading, section.count)) else emptyList()
            heading + section.items.map { WidgetRow(itemType, it) }
        }
    }
}

/** The home screen widget that shows the last saved content of one widget page. */
class PageWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        widgetIds.forEach { PageWidgets.render(context, manager, it) }
    }

    override fun onDeleted(context: Context, widgetIds: IntArray) {
        PageWidgets.pageStore(context).unbind(widgetIds)
    }
}

/** Draws page widgets and builds the intents that open their page in ws. */
object PageWidgets {
    const val ACTION_OPEN_PAGE = "xyz.amasuda.ws.action.OPEN_WIDGET_PAGE"
    const val SNAPSHOT_DIR = "widgets"

    fun pageStore(context: Context) = WidgetPageStore(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    fun snapshotStore(context: Context) = WidgetSnapshotStore(File(context.filesDir, SNAPSHOT_DIR))

    /** Redraws every widget that shows [url], e.g. after its content was saved. */
    fun refresh(context: Context, url: String) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val placed = manager.getAppWidgetIds(ComponentName(context, PageWidgetProvider::class.java)).toSet()
        pageStore(context).widgetsFor(url).filter { it in placed }.forEach { render(context, manager, it) }
    }

    /** Draws the widget [widgetId]: its page's title, when the content was saved, and the content as a list. */
    fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val url = pageStore(context).boundUrl(widgetId)
        val snapshot = url?.let { snapshotStore(context).load(it) }
        val page = url?.let { WidgetPages.find(it, pageStore(context).pages()) }
        val views = RemoteViews(context.packageName, R.layout.widget_page)
        views.setTextViewText(R.id.widget_title, snapshot?.digest?.title?.ifBlank { null } ?: page?.title?.ifBlank { null } ?: url ?: context.getString(R.string.app_name))
        views.setTextViewText(R.id.widget_time, snapshot?.let { savedAtLabel(context, it.savedAt) }.orEmpty())
        views.setTextViewText(
            R.id.widget_empty,
            context.getString(if (url == null) R.string.widget_not_set_up else R.string.widget_no_content),
        )
        val service = Intent(context, PageWidgetService::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        // The data makes each widget's intent distinct, so every widget gets its own list.
        service.data = Uri.parse(service.toUri(Intent.URI_INTENT_SCHEME))
        @Suppress("DEPRECATION") // The replacement (RemoteCollectionItems) needs API 31; minSdk is 29.
        views.setRemoteAdapter(R.id.widget_list, service)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        if (url != null) {
            views.setOnClickPendingIntent(R.id.widget_root, openPage(context, url, widgetId * 2, PendingIntent.FLAG_IMMUTABLE))
            // List rows only fill in this template, which therefore has to be mutable.
            views.setPendingIntentTemplate(R.id.widget_list, openPage(context, url, widgetId * 2 + 1, PendingIntent.FLAG_MUTABLE))
        }
        manager.updateAppWidget(widgetId, views)
        manager.notifyAppWidgetViewDataChanged(widgetId, R.id.widget_list)
    }

    /** "Saved" with the date and time; absolute, since the widget is not redrawn as time passes. */
    private fun savedAtLabel(context: Context, savedAt: Long): String = context.getString(
        R.string.widget_saved_at,
        DateUtils.formatDateTime(context, savedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
    )

    private fun openPage(context: Context, url: String, requestCode: Int, mutability: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_PAGE)
            .setData(Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutability)
    }
}

/** Serves the rows of each page widget's list. */
class PageWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        PageWidgetRowsFactory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))
}

/** The rows of one widget, read from its page's saved snapshot whenever the widget is told its data changed. */
class PageWidgetRowsFactory(private val context: Context, private val widgetId: Int) : RemoteViewsService.RemoteViewsFactory {
    private var rows = listOf<WidgetRow>()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val url = PageWidgets.pageStore(context).boundUrl(widgetId)
        rows = url?.let { PageWidgets.snapshotStore(context).load(it) }?.let { WidgetRows.of(it.digest) }.orEmpty()
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_item)
        val layout = when (row.type) {
            WidgetRow.Type.HEADING -> R.layout.widget_heading
            WidgetRow.Type.ITEM -> R.layout.widget_item
            WidgetRow.Type.CARD -> R.layout.widget_card
        }
        val text = if (row.count != null) context.getString(R.string.widget_heading_count, row.text, row.count) else row.text
        return RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.widget_row_text, text)
            setOnClickFillInIntent(R.id.widget_row_text, Intent())
        }
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = WidgetRow.Type.entries.size

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false
}
