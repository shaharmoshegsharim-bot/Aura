package com.aura.mindfulhabits

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WidgetHabitItem(
    val id: String,
    val icon: String,
    val title: String,
    val percent: Int
)

object AuraSyncStore {
    private const val PREFS = "aura_widget_sync_v7"

    private val MOTIVATIONAL_QUOTES = listOf(
        "Small steps every day build who you are becoming",
        "Consistency is gentleness, not perfection",
        "Even 1% today keeps your promise alive",
        "Breathe in calm — you are growing daily",
        "Show up softly; every tiny ritual counts"
    )

    private fun todayStr(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    }

    fun saveFromApp(ctx: Context, json: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("habits_json", json)
            .apply()
    }

    fun loadHabits(ctx: Context): List<WidgetHabitItem> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("habits_json", null) ?: return listOf(
            WidgetHabitItem("h1", "🧘‍♀️", "Workout", 0),
            WidgetHabitItem("h2", "🧺", "Tidy Room", 0)
        )
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<WidgetHabitItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "h_$i")
                val icon = o.optString("icon", "🌿")
                val title = o.optString("title", "Habit")
                val percent = o.optInt("percent", 0)
                result.add(WidgetHabitItem(id, icon, title, percent))
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun toggleHabitFromWidget(ctx: Context, habitId: String) {
        try {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = prefs.getString("habits_json", null) ?: return
            val arr = JSONArray(raw)
            val pendingRaw = prefs.getString("pending_toggles", "[]") ?: "[]"
            val pendingArr = JSONArray(pendingRaw)

            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") == habitId) {
                    val next = if (o.optInt("percent", 0) > 0) 0 else 100
                    o.put("percent", next)
                    val changeObj = JSONObject()
                    changeObj.put("id", habitId)
                    changeObj.put("percent", next)
                    changeObj.put("dateIso", todayStr())
                    pendingArr.put(changeObj)
                }
            }
            prefs.edit()
                .putString("habits_json", arr.toString())
                .putString("pending_toggles", pendingArr.toString())
                .apply()
        } catch (e: Exception) {
        }
    }

    fun consumePendingToggles(ctx: Context): String {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = prefs.getString("pending_toggles", "[]") ?: "[]"
        if (pending != "[]") {
            prefs.edit().putString("pending_toggles", "[]").apply()
        }
        return pending
    }

    fun dailyQuote(ctx: Context): String {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val offset = prefs.getInt("quote_offset", 0)
        val dayNum = (System.currentTimeMillis() / 86400000L).toInt()
        val idx = Math.abs((dayNum + offset) % MOTIVATIONAL_QUOTES.size)
        return MOTIVATIONAL_QUOTES[idx]
    }

    fun nextQuote(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = (prefs.getInt("quote_offset", 0) + 1) % MOTIVATIONAL_QUOTES.size
        prefs.edit().putInt("quote_offset", next).apply()
    }

    fun pageOffset(ctx: Context): Int {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("page_offset", 0)
    }

    fun nextPage(ctx: Context, totalItems: Int) {
        if (totalItems <= 4) return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = prefs.getInt("page_offset", 0)
        val next = if (cur + 4 >= totalItems) 0 else cur + 4
        prefs.edit().putInt("page_offset", next).apply()
    }
}

class AuraWidgetReceiver : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        const val EXTRA_WIDGET_CMD = "extra_widget_cmd"
        const val EXTRA_HABIT_ID = "extra_habit_id"
        const val CMD_TOGGLE = "cmd_toggle"
        const val CMD_NEXT_QUOTE = "cmd_next_quote"
        const val CMD_NEXT_PAGE = "cmd_next_page"
        const val CMD_OPEN_APP = "cmd_open_app"

        fun refreshAllWidgets(context: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, AuraWidgetReceiver::class.java))
                for (id in ids) {
                    updateWidget(context, mgr, id)
                }
            } catch (e: Exception) {
            }
        }

        private fun createCmdPendingIntent(context: Context, reqCode: Int, cmd: String, habitId: String? = null): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = "$cmd.req.$reqCode"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_CMD, cmd)
                if (habitId != null) {
                    putExtra(EXTRA_HABIT_ID, habitId)
                }
            }
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            try {
                val allHabits = AuraSyncStore.loadHabits(context)
                val completed = allHabits.count { it.percent > 0 }
                val pct = if (allHabits.isEmpty()) 0 else (completed * 100) / allHabits.size
                val quote = AuraSyncStore.dailyQuote(context)

                val safeOffset = if (allHabits.isEmpty()) 0 else AuraSyncStore.pageOffset(context).coerceIn(0, (allHabits.size - 1).coerceAtLeast(0))
                val visibleHabits = if (allHabits.isEmpty()) emptyList() else allHabits.drop(safeOffset).take(4)

                val views = RemoteViews(context.packageName, R.layout.aura_widget_layout)
                views.setTextViewText(R.id.widget_quote_text, quote)
                views.setTextViewText(R.id.widget_percent_badge, "$pct%")

                views.setOnClickPendingIntent(R.id.widget_quote_row, createCmdPendingIntent(context, 101, CMD_NEXT_QUOTE))
                views.setOnClickPendingIntent(R.id.widget_cloud_btn, createCmdPendingIntent(context, 102, CMD_OPEN_APP))

                for (slot in 0 until 4) {
                    val pillId = context.resources.getIdentifier("habit_pill_$slot", "id", context.packageName)
                    if (pillId == 0) continue

                    if (slot < visibleHabits.size) {
                        val habit = visibleHabits[slot]
                        val isDone = habit.percent > 0
                        val shortTitle = habit.title.split("/").first().trim().take(8)
                        val label = if (isDone) "${habit.icon} $shortTitle ✓" else "${habit.icon} $shortTitle"

                        views.setViewVisibility(pillId, View.VISIBLE)
                        views.setTextViewText(pillId, label)
                        views.setOnClickPendingIntent(pillId, createCmdPendingIntent(context, 200 + slot, CMD_TOGGLE, habit.id))
                    } else {
                        views.setViewVisibility(pillId, View.GONE)
                    }
                }

                val nextBtnId = context.resources.getIdentifier("widget_next_btn", "id", context.packageName)
                if (nextBtnId != 0) {
                    if (allHabits.size > 4) {
                        views.setViewVisibility(nextBtnId, View.VISIBLE)
                        views.setOnClickPendingIntent(nextBtnId, createCmdPendingIntent(context, 103, CMD_NEXT_PAGE))
                    } else {
                        views.setViewVisibility(nextBtnId, View.GONE)
                    }
                }

                manager.updateAppWidget(widgetId, views)
            } catch (e: Exception) {
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private lateinit var webView: WebView
    private var pageReady = false

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCb?.onReceiveValue(if (res.resultCode == Activity.RESULT_OK) res.data?.data?.let { arrayOf(it) } else null)
        fileCb = null
    }

    inner class Bridge {
        @JavascriptInterface
        fun syncWidget(json: String) {
            AuraSyncStore.saveFromApp(this@MainActivity, json)
            runOnUiThread {
                AuraWidgetReceiver.refreshAllWidgets(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun consumeWidgetToggles(): String {
            return AuraSyncStore.consumePendingToggles(this@MainActivity)
        }

        @JavascriptInterface
        fun openPinterestSearch(q: String) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.pinterest.com/search/pins/?q=${Uri.encode(q)}")))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            addJavascriptInterface(Bridge(), "AndroidBridge")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    pageReady = true
                    pushPendingWidgetChangesToWeb()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView?, cb: ValueCallback<Array<Uri>>?, p: FileChooserParams?): Boolean {
                    fileCb?.onReceiveValue(null); fileCb = cb
                    picker.launch(Intent(Intent.ACTION_GET_CONTENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" })
                    return true
                }
            }
        }
        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
        handleWidgetCommand(intent, finishIfBackgroundToggle = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetCommand(intent, finishIfBackgroundToggle = true)
    }

    private fun handleWidgetCommand(intent: Intent?, finishIfBackgroundToggle: Boolean) {
        val cmd = intent?.getStringExtra(AuraWidgetReceiver.EXTRA_WIDGET_CMD) ?: return
        when (cmd) {
            AuraWidgetReceiver.CMD_TOGGLE -> {
                val habitId = intent.getStringExtra(AuraWidgetReceiver.EXTRA_HABIT_ID) ?: return
                AuraSyncStore.toggleHabitFromWidget(this, habitId)
                AuraWidgetReceiver.refreshAllWidgets(this)
                if (pageReady) pushPendingWidgetChangesToWeb()
                if (finishIfBackgroundToggle) {
                    moveTaskToBack(true)
                }
            }
            AuraWidgetReceiver.CMD_NEXT_QUOTE -> {
                AuraSyncStore.nextQuote(this)
                AuraWidgetReceiver.refreshAllWidgets(this)
                if (finishIfBackgroundToggle) {
                    moveTaskToBack(true)
                }
            }
            AuraWidgetReceiver.CMD_NEXT_PAGE -> {
                val total = AuraSyncStore.loadHabits(this).size
                AuraSyncStore.nextPage(this, total)
                AuraWidgetReceiver.refreshAllWidgets(this)
                if (finishIfBackgroundToggle) {
                    moveTaskToBack(true)
                }
            }
            AuraWidgetReceiver.CMD_OPEN_APP -> {
                if (pageReady) pushPendingWidgetChangesToWeb()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (pageReady) {
            pushPendingWidgetChangesToWeb()
        }
    }

    private fun pushPendingWidgetChangesToWeb() {
        webView.evaluateJavascript("if(window.syncFromNativeWidget){window.syncFromNativeWidget();}", null)
    }
}
