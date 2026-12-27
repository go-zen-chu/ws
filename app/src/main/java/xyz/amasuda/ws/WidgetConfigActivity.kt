package xyz.amasuda.ws

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Shown when a page widget is placed (or reconfigured): picks which widget page it shows. */
class WidgetConfigActivity : Activity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Backing out leaves no half-set-up widget on the home screen.
        setResult(RESULT_CANCELED, resultIntent())
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContentView(buildLayout(PageWidgets.pageStore(this).pages()))
    }

    private fun buildLayout(pages: List<WidgetPage>): ScrollView {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        list.addView(TextView(this).apply {
            text = getString(R.string.widget_choose_page)
            setTextColor(Palette.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(0, 0, 0, dp(8))
        })
        if (pages.isEmpty()) {
            list.addView(TextView(this).apply {
                text = getString(R.string.widget_no_pages)
                setTextColor(Palette.MUTED)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })
        }
        pages.forEach { page -> list.addView(pageRow(page)) }
        return ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            addView(list)
        }
    }

    private fun pageRow(page: WidgetPage) = TextView(this).apply {
        text = listOf(page.title, page.url).filter { it.isNotBlank() }.distinct().joinToString("\n")
        setTextColor(Palette.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(0, dp(8), 0, dp(8))
        isFocusable = true
        setOnClickListener { pick(page) }
    }

    private fun pick(page: WidgetPage) {
        PageWidgets.pageStore(this).bind(widgetId, page.url)
        PageWidgets.render(this, AppWidgetManager.getInstance(this), widgetId)
        setResult(RESULT_OK, resultIntent())
        finish()
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
}
