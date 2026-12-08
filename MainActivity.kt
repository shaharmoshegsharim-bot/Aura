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
    private const val PREFS = "aura_widget_sync_v5"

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
}

class AuraWidgetReceiver : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_HABIT -> {
                val habitId = intent.getStringExtra(EXTRA_HABIT_ID) ?: return
                AuraSyncStore.toggleHabitFromWidget(context, habitId)
                refreshAllWidgets(context)
            }
            ACTION_NEXT_QUOTE -> {
                AuraSyncStore.nextQuote(context)
                refreshAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_HABIT = "com.aura.mindfulhabits.ACTION_TOGGLE_HABIT"
        const val ACTION_NEXT_QUOTE = "com.aura.mindfulhabits.ACTION_NEXT_QUOTE"
        const val EXTRA_HABIT_ID = "extra_habit_id"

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

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            try {
                val habits = AuraSyncStore.loadHabits(context)
                val completed = habits.count { it.percent > 0 }
                val pct = if (habits.isEmpty()) 0 else (completed * 100) / habits.size
                val quote = AuraSyncStore.dailyQuote(context)

                val views = RemoteViews(context.packageName, R.layout.aura_widget_layout)
                views.setTextViewText(R.id.widget_quote_text, quote)
                views.setTextViewText(R.id.widget_percent_badge, "$pct%")

                val quoteIntent = Intent(context, AuraWidgetReceiver::class.java)
                quoteIntent.action = ACTION_NEXT_QUOTE
                val quotePending = PendingIntent.getBroadcast(
                    context,
                    101,
                    quoteIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_quote_row, quotePending)

                val openAppIntent = Intent(context, MainActivity::class.java)
                openAppIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                val openAppPending = PendingIntent.getActivity(
                    context,
                    102,
                    openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_cloud_btn, openAppPending)

                for (i in 0 until 25) {
                    val pillId = context.resources.getIdentifier("habit_pill_$i", "id", context.packageName)
                    if (pillId == 0) continue

                    if (i < habits.size) {
                        val habit = habits[i]
                        val isDone = habit.percent > 0
                        val shortTitle = habit.title.split("/").first().trim().take(10)
                        val label = if (isDone) "${habit.icon} $shortTitle ✓" else "${habit.icon} $shortTitle"

                        views.setViewVisibility(pillId, View.VISIBLE)
                        views.setTextViewText(pillId, label)

                        val toggleIntent = Intent(context, AuraWidgetReceiver::class.java)
                        toggleIntent.action = ACTION_TOGGLE_HABIT
                        toggleIntent.putExtra(EXTRA_HABIT_ID, habit.id)
                        toggleIntent.data = Uri.parse("aura://habit/$i/${habit.id.hashCode()}")
                        val togglePending = PendingIntent.getBroadcast(
                            context,
                            300 + i,
                            toggleIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        views.setOnClickPendingIntent(pillId, togglePending)
                    } else {
                        views.setViewVisibility(pillId, View.GONE)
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
