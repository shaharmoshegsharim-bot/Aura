package com.aura.mindfulhabits

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class WidgetHabitItem(
    val id: String,
    val icon: String,
    val title: String,
    val percent: Int
)

object AuraSyncStore {
    private const val PREFS = "aura_widget_sync_v2"

    private val MOTIVATIONAL_QUOTES = listOf(
        "Small steps every day build who you are becoming ✨",
        "Consistency is gentleness, not perfection 🌿",
        "Even 1% today keeps your promise alive 🩵",
        "Breathe in calm — you are growing daily 🫧",
        "Show up softly; every tiny ritual counts 🌸"
    )

    fun saveFromApp(ctx: Context, json: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString("habits_json", json).apply()
    }

    fun loadHabits(ctx: Context): List<WidgetHabitItem> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("habits_json", null) ?: return listOf(
            WidgetHabitItem("h1", "🧘‍♀️", "Workout", 0),
            WidgetHabitItem("h2", "🧺", "Tidy Room", 0)
        )
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                WidgetHabitItem(
                    id = o.getString("id"),
                    icon = o.optString("icon", "🌿"),
                    title = o.optString("title", "Habit"),
                    percent = o.optInt("percent", 0)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun toggleHabitFromWidget(ctx: Context, habitId: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("habits_json", null) ?: return
        val arr = JSONArray(raw)
        val pendingArr = JSONArray(prefs.getString("pending_toggles", "[]") ?: "[]")

        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("id") == habitId) {
                val next = if (o.optInt("percent", 0) > 0) 0 else 100
                o.put("percent", next)

                val changeObj = JSONObject().apply {
                    put("id", habitId)
                    put("percent", next)
                    put("dateIso", LocalDate.now().toString())
                }
                pendingArr.put(changeObj)
            }
        }
        prefs.edit()
            .putString("habits_json", arr.toString())
            .putString("pending_toggles", pendingArr.toString())
            .apply()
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
        val idx = (LocalDate.now().dayOfYear + offset) % MOTIVATIONAL_QUOTES.size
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
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, AuraWidgetReceiver::class.java))
            for (id in ids) {
                updateWidget(context, mgr, id)
            }
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val habits = AuraSyncStore.loadHabits(context)
            val completed = habits.count { it.percent > 0 }
            val pct = (completed * 100) / habits.size.coerceAtLeast(1)
            val quote = AuraSyncStore.dailyQuote(context)

            val views = RemoteViews(context.packageName, R.layout.aura_widget_layout)
            views.setTextViewText(R.id.widget_quote_text, "✨ $quote")
            views.setTextViewText(R.id.widget_percent_badge, "$pct%")

            // לחיצה על המשפט מחליפה משפט השראה
            val quoteIntent = Intent(context, AuraWidgetReceiver::class.java).apply {
                action = ACTION_NEXT_QUOTE
            }
            val quotePending = PendingIntent.getBroadcast(
                context, 101, quoteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_quote_row, quotePending)

            // לחיצה על כפתור הענן פותחת את האפליקציה
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context, 102, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_cloud_btn, openAppPending)

            // מילוי הדינמי של כפתורי ההרגלים בתוך ה-HorizontalScrollView לגלילה חלקה לצד
            views.removeAllViews(R.id.widget_habits_container)
            habits.forEachIndexed { index, habit ->
                val itemView = RemoteViews(context.packageName, R.layout.aura_widget_habit_pill)
                val isDone = habit.percent > 0
                val shortTitle = habit.title.split("/").first().trim().take(11)
                val label = if (isDone) "${habit.icon} $shortTitle ✓" else "${habit.icon} $shortTitle"

                itemView.setTextViewText(R.id.pill_text, label)
                val bgRes = when {
                    habit.percent >= 100 -> R.drawable.bg_pill_mint
                    habit.percent >= 50 -> R.drawable.bg_pill_sky
                    habit.percent > 0 -> R.drawable.bg_pill_lavender
                    else -> R.drawable.bg_pill_mist
                }
                itemView.setInt(R.id.pill_root, "setBackgroundResource", bgRes)

                val toggleIntent = Intent(context, AuraWidgetReceiver::class.java).apply {
                    action = ACTION_TOGGLE_HABIT
                    putExtra(EXTRA_HABIT_ID, habit.id)
                }
                val togglePending = PendingIntent.getBroadcast(
                    context, 200 + index, toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                itemView.setOnClickPendingIntent(R.id.pill_root, togglePending)
                views.addView(R.id.widget_habits_container, itemView)
            }

            manager.updateAppWidget(widgetId, views)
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
       if (isDone) {
                                Spacer(modifier = GlanceModifier.width(2.dp))
                                GlanceText(
                                    text = "✓",
                                    style = GlanceTextStyle(
                                        color = ColorProvider(Color(0xFF059669)),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }

                    if (allItems.size > 4) {
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        Box(
                            modifier = GlanceModifier
                                .size(32.dp)
                                .background(ColorProvider(Color.White))
                                .cornerRadius(12.dp)
                                .clickable(actionRunCallback<NextHabitsPageAction>()),
                            contentAlignment = Alignment.Center
                        ) {
                            GlanceText(
                                text = "›",
                                style = GlanceTextStyle(
                                    color = ColorProvider(Color(0xFF334155)),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

class ToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[ActionParameters.Key<String>("id")] ?: return
        AuraSyncStore.toggle(context, id)
        AuraHomeWidget().updateAll(context)
    }
}

class CycleQuoteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        AuraSyncStore.nextQuote(context)
        AuraHomeWidget().updateAll(context)
    }
}

class NextHabitsPageAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val total = AuraSyncStore.load(context).size
        AuraSyncStore.nextPage(context, total)
        AuraHomeWidget().updateAll(context)
    }
}

class AuraWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = AuraHomeWidget()
}

class MainActivity : ComponentActivity() {
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private lateinit var webView: WebView
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCb?.onReceiveValue(if (res.resultCode == Activity.RESULT_OK) res.data?.data?.let { arrayOf(it) } else null)
        fileCb = null
    }

    inner class Bridge {
        @JavascriptInterface fun syncWidget(json: String) {
            AuraSyncStore.save(this@MainActivity, json)
            CoroutineScope(Dispatchers.Main).launch { AuraHomeWidget().updateAll(this@MainActivity) }
        }
        @JavascriptInterface fun consumeWidgetToggle(): String {
            val p = getSharedPreferences("aura_widget_sync", 0)
            return (p.getString("toggle", "") ?: "").also { if (it.isNotEmpty()) p.edit().remove("toggle").apply() }
        }
        @JavascriptInterface fun openPinterestSearch(q: String) {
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
            webViewClient = WebViewClient()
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
}
