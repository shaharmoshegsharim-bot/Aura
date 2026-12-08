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
import androidx.glance.text.Text as GlanceText
import androidx.glance.text.TextStyle as GlanceTextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray

object AuraSyncStore {
    private const val PREFS = "aura_widget_sync"
    fun save(ctx: Context, json: String) = ctx.getSharedPreferences(PREFS, 0).edit().putString("data", json).apply()
    fun load(ctx: Context): List<Triple<String, String, Int>> {
        val raw = ctx.getSharedPreferences(PREFS, 0).getString("data", null) ?: return listOf(
            Triple("h1", "🧘‍♀️ Workout", 0), Triple("h2", "🧺 Tidy Room", 0)
        )
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Triple(o.getString("id"), "${o.getString("icon")} ${o.getString("title")}", o.getInt("percent"))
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
}

class AuraHomeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = AuraSyncStore.load(context)
        val pct = (items.count { it.third > 0 } * 100) / items.size.coerceAtLeast(1)
        provideContent {
            Column(GlanceModifier.fillMaxSize().background(ColorProvider(Color(0xFFF4F9FD))).cornerRadius(24.dp).padding(14.dp)) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GlanceText("☁️ Aura Today", style = GlanceTextStyle(ColorProvider(Color(0xFF1E293B)), 15.sp))
                    Spacer(GlanceModifier.defaultWeight())
                    GlanceText("$pct% ✨", style = GlanceTextStyle(ColorProvider(Color(0xFF0284C7)), 13.sp))
                }
                Spacer(GlanceModifier.height(8.dp))
                items.take(3).forEach { (hId, label, p) ->
                    val bg = when { p >= 100 -> Color(0xFFA7F3D0); p >= 50 -> Color(0xFFBAE6FD); p > 0 -> Color(0xFFDDD6FE); else -> Color.White }
                    Row(
                        GlanceModifier.fillMaxWidth().padding(vertical = 3.dp).background(ColorProvider(bg)).cornerRadius(14.dp).padding(10.dp)
                            .clickable(actionRunCallback<ToggleAction>(actionParametersOf(ActionParameters.Key<String>("id") to hId))),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlanceText(label, style = GlanceTextStyle(ColorProvider(Color(0xFF1E293B)), 13.sp), maxLines = 1)
                        Spacer(GlanceModifier.defaultWeight())
                        GlanceText(if (p > 0) "$p%" else "○", style = GlanceTextStyle(ColorProvider(Color(0xFF64748B)), 12.sp))
                    }
                }
            }
        }
    }
}

class AuraMiniHomeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = AuraSyncStore.load(context)
        val pct = (items.count { it.third > 0 } * 100) / items.size.coerceAtLeast(1)
        provideContent {
            Column(GlanceModifier.fillMaxSize().background(ColorProvider(Color(0xFFF0F9FF))).cornerRadius(22.dp).padding(10.dp)) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GlanceText("🫧 Aura", style = GlanceTextStyle(ColorProvider(Color(0xFF1E293B)), 13.sp))
                    Spacer(GlanceModifier.defaultWeight())
                    GlanceText("$pct%", style = GlanceTextStyle(ColorProvider(Color(0xFF0284C7)), 12.sp))
                }
                Spacer(modifier = GlanceModifier.height(6.dp))
                items.take(2).forEach { (hId, label, p) ->
                    val bg = if (p > 0) Color(0xFFA7F3D0) else Color.White
                    val shortEmoji = label.split(" ").firstOrNull() ?: "🌿"
                    Row(
                        GlanceModifier.fillMaxWidth().padding(vertical = 2.dp).background(ColorProvider(bg)).cornerRadius(10.dp).padding(horizontal = 8.dp, vertical = 5.dp)
                            .clickable(actionRunCallback<ToggleAction>(actionParametersOf(ActionParameters.Key<String>("id") to hId))),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlanceText("$shortEmoji ${if (p > 0) "✓" else "○"}", style = GlanceTextStyle(ColorProvider(Color(0xFF1E293B)), 12.sp), maxLines = 1)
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
        AuraMiniHomeWidget().updateAll(context)
    }
}

class AuraWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = AuraHomeWidget() }
class AuraMiniWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = AuraMiniHomeWidget() }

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
            CoroutineScope(Dispatchers.Main).launch {
                AuraHomeWidget().updateAll(this@MainActivity)
                AuraMiniHomeWidget().updateAll(this@MainActivity)
            }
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
