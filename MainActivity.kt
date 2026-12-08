package com.aura.mindfulhabits

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text as GlanceText
import androidx.glance.text.TextStyle as GlanceTextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.LocalDate

data class WidgetHabitItem(
    val id: String,
    val icon: String,
    val title: String,
    val percent: Int
)

object AuraSyncStore {
    private const val PREFS = "aura_widget_sync"

    private val MOTIVATIONAL_QUOTES = listOf(
        "Small steps every day build who you are becoming ✨",
        "Consistency is gentleness, not perfection 🌿",
        "Even 1% today keeps your promise alive 🩵",
        "Breathe in calm — you are growing daily 🫧",
        "Show up softly; every tiny ritual counts 🌸"
    )

    fun save(ctx: Context, json: String) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString("data", json).apply()
    }

    fun load(ctx: Context): List<WidgetHabitItem> {
        val raw = ctx.getSharedPreferences(PREFS, 0).getString("data", null) ?: return listOf(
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

    fun toggle(ctx: Context, id: String) {
        val raw = ctx.getSharedPreferences(PREFS, 0).getString("data", null) ?: return
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("id") == id) {
                val next = if (o.getInt("percent") > 0) 0 else 100
                o.put("percent", next)
                ctx.getSharedPreferences(PREFS, 0).edit().putString("toggle", "$id:$next").apply()
            }
        }
        save(ctx, arr.toString())
    }

    fun dailyQuote(ctx: Context): String {
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        val offset = prefs.getInt("quote_offset", 0)
        val idx = (LocalDate.now().dayOfYear + offset) % MOTIVATIONAL_QUOTES.size
        return MOTIVATIONAL_QUOTES[idx]
    }

    fun nextQuote(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        val next = (prefs.getInt("quote_offset", 0) + 1) % MOTIVATIONAL_QUOTES.size
        prefs.edit().putInt("quote_offset", next).apply()
    }

    fun pageOffset(ctx: Context): Int = ctx.getSharedPreferences(PREFS, 0).getInt("page_offset", 0)

    fun nextPage(ctx: Context, totalItems: Int) {
        if (totalItems <= 4) return
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        val cur = prefs.getInt("page_offset", 0)
        val next = if (cur + 4 >= totalItems) 0 else cur + 4
        prefs.edit().putInt("page_offset", next).apply()
    }
}

class AuraHomeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val allItems = AuraSyncStore.load(context)
        val quote = AuraSyncStore.dailyQuote(context)
        val completedCount = allItems.count { it.percent > 0 }
        val pct = (completedCount * 100) / allItems.size.coerceAtLeast(1)

        val offset = AuraSyncStore.pageOffset(context).coerceAtMost((allItems.size - 1).coerceAtLeast(0))
        val visibleItems = if (allItems.isEmpty()) emptyList() else allItems.drop(offset).take(4)

        provideContent {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(Color(0xFFF3E8FF)))
                    .cornerRadius(24.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionRunCallback<CycleQuoteAction>()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlanceText(
                        text = "✨ $quote",
                        style = GlanceTextStyle(
                            color = ColorProvider(Color(0xFF334155)),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Box(
                        modifier = GlanceModifier
                            .background(ColorProvider(Color(0xFFA7F3D0)))
                            .cornerRadius(10.dp)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        GlanceText(
                            text = "$pct%",
                            style = GlanceTextStyle(
                                color = ColorProvider(Color(0xFF0F172A)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.height(6.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(36.dp)
                            .background(ColorProvider(Color(0xFFBAE6FD)))
                            .cornerRadius(13.dp)
                            .clickable(actionStartActivity<MainActivity>()),
                        contentAlignment = Alignment.Center
                    ) {
                        GlanceText(
                            text = "☁️",
                            style = GlanceTextStyle(fontSize = 17.sp)
                        )
                    }

                    visibleItems.forEach { habit ->
                        val isDone = habit.percent > 0
                        val pillBg = when {
                            habit.percent >= 100 -> Color(0xFFA7F3D0)
                            habit.percent >= 50 -> Color(0xFFBAE6FD)
                            habit.percent > 0 -> Color(0xFFDDD6FE)
                            else -> Color(0xFFFDF2F8)
                        }
                        val shortName = habit.title.split("/").first().trim().take(7)

                        Spacer(modifier = GlanceModifier.width(5.dp))
                        Row(
                            modifier = GlanceModifier
                                .height(36.dp)
                                .background(ColorProvider(pillBg))
                                .cornerRadius(13.dp)
                                .padding(horizontal = 8.dp)
                                .clickable(
                                    actionRunCallback<ToggleAction>(
                                        actionParametersOf(ActionParameters.Key<String>("id") to habit.id)
                                    )
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlanceText(
                                text = habit.icon,
                                style = GlanceTextStyle(fontSize = 14.sp)
                            )
                            Spacer(modifier = GlanceModifier.width(3.dp))
                            GlanceText(
                                text = shortName,
                                style = GlanceTextStyle(
                                    color = ColorProvider(Color(0xFF1E293B)),
                                    fontSize = 10.sp,
                                    fontWeight = if (isDone) FontWeight.Bold else FontWeight.Medium
                                ),
                                maxLines = 1
                            )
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
