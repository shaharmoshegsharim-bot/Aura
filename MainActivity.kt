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
import java.time.LocalDate

data class WidgetHabitItem(
    val id: String,
    val icon: String,
    val title: String,
    val percent: Int
)

object AuraSyncStore {
    private const val PREFS = "aura_widget_sync_v4"

    private val MOTIVATIONAL_QUOTES = listOf(
        "Small steps every day build who you are becoming ✨",
        "Consistency is gentleness, not perfection 🌿",
        "Even 1% today keeps your promise alive 🩵",
        "Breathe in calm — you are growing daily 🫧",
        "Show up softly; every tiny ritual counts 🌸"
    )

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
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id", "").ifBlank { "h_$i" }
                WidgetHabitItem(
                    id = id,
                    icon = o.optString("icon", "🌿").ifBlank { "🌿" },
                    title = o.optString("title", "Habit").ifBlank { "Habit" },
                    percent = o.optInt("percent", 0).coerceIn(0, 100)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun toggleHabitFromWidget(ctx: Context, habitId: String) {
        runCatching {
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
                    pendingArr.put(JSONObject().apply {
                        put("id", habitId)
                        put("percent", next)
                        put("dateIso", LocalDate.now().toString())
                    })
                }
            }
            prefs.edit()
                .putString("habits_json", arr.toString())
                .putString("pending_toggles", pendingArr.toString())
                .apply()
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
        val prefs =
