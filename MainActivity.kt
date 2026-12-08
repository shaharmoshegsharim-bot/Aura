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
import androidx.glance.appwidget.lazy.LazyRow
import androidx.glance.appwidget.lazy.items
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
}

class AuraHomeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = AuraSyncStore.load(context)
        val quote = AuraSyncStore.dailyQuote(context)
        val completedCount = items
