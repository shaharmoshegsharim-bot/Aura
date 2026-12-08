package com.aura.mindfulhabits

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.core.app.NotificationCompat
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
import androidx.glance.layout.Alignment as GlanceAlignment
import androidx.glance.layout.Box as GlanceBox
import androidx.glance.layout.Column as GlanceColumn
import androidx.glance.layout.Row as GlanceRow
import androidx.glance.layout.Spacer as GlanceSpacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text as GlanceText
import androidx.glance.text.TextStyle as GlanceTextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

// ============================================================================
// 1. SHARED SYNC STORE (מחבר בזמן אמת בין הממשק הקסום לווידג'ט על מסך הבית)
// ============================================================================
object AuraSyncStore {
    private const val PREFS_NAME = "aura_widget_sync_prefs"
    private const val KEY_WIDGET_JSON = "widget_habits_json"

    data class WidgetHabitItem(
        val id: String,
        val icon: String,
        val title: String,
        val percent: Int
    )

    fun saveWidgetState(context: Context, jsonStr: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WIDGET_JSON, jsonStr)
            .apply()
    }

    fun getWidgetHabits(context: Context): List<WidgetHabitItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WIDGET_JSON, null)
        if (raw.isNullOrBlank()) {
            return listOf(
                WidgetHabitItem("h1", "🧘‍♀️", "Workout / אימון בוקר", 0),
                WidgetHabitItem("h2", "🧺", "Tidy My Room / לסדר את החדר", 0)
            )
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<WidgetHabitItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    WidgetHabitItem(
                        id = obj.optString("id", "h$i"),
                        icon = obj.optString("icon", "🌿"),
                        title = obj.optString("title", "Habit"),
                        percent = obj.optInt("percent", 0)
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun toggleHabitFromWidget(context: Context, habitId: String) {
        val items = getWidgetHabits(context).toMutableList()
        val idx = items.indexOfFirst { it.id == habitId }
        if (idx >= 0) {
            val cur = items[idx]
            val nextPct = if (cur.percent > 0) 0 else 100
            items[idx] = cur.copy(percent = nextPct)
            val arr = JSONArray()
            items.forEach {
                val o = JSONObject()
                o.put("id", it.id)
                o.put("icon", it.icon)
                o.put("title", it.title)
                o.put("percent", it.percent)
                arr.put(o)
            }
            saveWidgetState(context, arr.toString())
            // שמירת דגל כדי שהאפליקציה תעדכן את עצמה בפתיחה הבאה
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("pending_widget_toggle", "$habitId:${items[idx].percent}")
                .apply()
        }
    }
}

// ============================================================================
// 2. REAL ANDROID HOME SCREEN WIDGET (Jetpack Glance)
// ============================================================================
class AuraHomeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val habits = AuraSyncStore.getWidgetHabits(context)
        val completedCount = habits.count { it.percent > 0 }
        val totalCount = habits.size.coerceAtLeast(1)
        val progressPercent = (completedCount * 100) / totalCount

        provideContent {
            GlanceColumn(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(Color(0xFFF4F9FD)))
                    .cornerRadius(24.dp)
                    .padding(14.dp)
            ) {
                GlanceRow(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = GlanceAlignment.CenterVertically
                ) {
                    GlanceText(
                        text = "☁️ Aura Today",
                        style = GlanceTextStyle(
                            color = ColorProvider(Color(0xFF1E293B)),
                            fontSize = 15.sp,
                            fontWeight = androidx.glance.text.FontWeight.Bold
                        )
                    )
                    GlanceSpacer(modifier = GlanceModifier.defaultWeight())
                    GlanceBox(
                        modifier = GlanceModifier
                            .background(ColorProvider(Color(0xFFA7F3D0)))
                            .cornerRadius(12.dp)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        GlanceText(
                            text = "$progressPercent% ✨",
                            style = GlanceTextStyle(
                                color = ColorProvider(Color(0xFF1E293B)),
                                fontSize = 12.sp
                            )
                        )
                    }
                }
                GlanceSpacer(modifier = GlanceModifier.height(10.dp))
                habits.take(3).forEach { habit ->
                    val isDone = habit.percent > 0
                    val chipBg = when {
                        habit.percent >= 100 -> Color(0xFFA7F3D0)
                        habit.percent >= 50  -> Color(0xFFBAE6FD)
                        habit.percent > 0    -> Color(0xFFDDD6FE)
                        else                 -> Color.White
                    }
                    GlanceRow(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(ColorProvider(chipBg))
                            .cornerRadius(14.dp)
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .clickable(
                                actionRunCallback<ToggleHabitWidgetAction>(
                                    actionParametersOf(HabitIdKey to habit.id)
                                )
                            ),
                        verticalAlignment = GlanceAlignment.CenterVertically
                    ) {
                        GlanceText(
                            text = "${habit.icon}  ${habit.title}",
                            style = GlanceTextStyle(
                                color = ColorProvider(Color(0xFF1E293B)),
                                fontSize = 13.sp
                            ),
                            maxLines = 1
                        )
                        GlanceSpacer(modifier = GlanceModifier.defaultWeight())
                        GlanceText(
                            text = if (isDone) "${habit.percent}%" else "○",
                            style = GlanceTextStyle(
                                color = ColorProvider(Color(0xFF64748B)),
                                fontSize = 12.sp
                            )
                        )
                    }
                }
            }
        }
    }

    companion object {
        val HabitIdKey = ActionParameters.Key<String>("habit_id")
    }
}

class ToggleHabitWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val habitId = parameters[AuraHomeWidget.HabitIdKey] ?: return
        AuraSyncStore.toggleHabitFromWidget(context, habitId)
        AuraHomeWidget().updateAll(context)
    }
}

class AuraWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AuraHomeWidget()
}

// ============================================================================
// 3. DAILY MINDFUL REMINDER WORKER
// ============================================================================
class MindfulReminderWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {
    override suspend fun doWork(): Result {
        val channelId = "aura_mindful_channel"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Daily Mindful Reminders", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("☁️ Aura — Daily Mindful Check-in")
            .setContentText("Take a deep breath. Even your mini version keeps your streak alive today ✨")
            .setAutoCancel(true)
            .build()
        manager.notify(1001, notification)
        return Result.success()
    }
}

// ============================================================================
// 4. MAIN ACTIVITY — FULL AURA SANCTUARY UI + GALLERY PICKER + WIDGET SYNC
// ============================================================================
class MainActivity : ComponentActivity() {

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var webView: WebView

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val results: Array<Uri>? = if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            result.data?.data?.let { arrayOf(it) }
        } else {
            null
        }
        filePathCallback?.onReceiveValue(results)
        filePathCallback = null
    }

    inner class AuraAndroidBridge {
        @JavascriptInterface
        fun syncWidget(jsonStr: String) {
            AuraSyncStore.saveWidgetState(this@MainActivity, jsonStr)
            CoroutineScope(Dispatchers.Main).launch {
                AuraHomeWidget().updateAll(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun consumeWidgetToggle(): String {
            val prefs = getSharedPreferences("aura_widget_sync_prefs", Context.MODE_PRIVATE)
            val pending = prefs.getString("pending_widget_toggle", "") ?: ""
            if (pending.isNotEmpty()) {
                prefs.edit().remove("pending_widget_toggle").apply()
            }
            return pending
        }

        @JavascriptInterface
        fun openPinterestSearch(query: String) {
            val encoded = Uri.encode(query.ifBlank { "aesthetic wellness vision board" })
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.pinterest.com/search/pins/?q=$encoded"))
            startActivity(intent)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val reminderRequest = PeriodicWorkRequestBuilder<MindfulReminderWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "AuraDailyReminder",
            ExistingPeriodicWorkPolicy.KEEP,
            reminderRequest
        )

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            addJavascriptInterface(AuraAndroidBridge(), "AndroidBridge")

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    evaluateJavascript("if(window.checkWidgetSync) window.checkWidgetSync();", null)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }
                    filePickerLauncher.launch(Intent.createChooser(intent, "Choose Vision Board Photo"))
                    return true
                }
            }
        }

        setContentView(webView)
        webView.loadDataWithBaseURL("https://aura.sanctuary.local/", buildMagicAuraHtml(), "text/html", "UTF-8", null)
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.evaluateJavascript("if(window.checkWidgetSync) window.checkWidgetSync();", null)
        }
    }

    private fun buildMagicAuraHtml(): String = """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <title>Aura — Mindful Habit Sanctuary</title>
  <script src="https://cdn.tailwindcss.com"></script>
  <link href="https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@400;500;600;700&display=swap" rel="stylesheet">
  <style>
    * { font-family: 'Plus Jakarta Sans', sans-serif; -webkit-tap-highlight-color: transparent; }
    body {
      background: radial-gradient(circle at 12% 12%, #E0F2FE 0%, transparent 45%),
                  radial-gradient(circle at 88% 18%, #EDE9FE 0%, transparent 45%),
                  radial-gradient(circle at 50% 88%, #ECFDF5 0%, transparent 50%),
                  #F6F9FC;
      color: #1E293B;
      min-height: 100vh;
      user-select: none;
    }
    input[type=range].aura-slider { -webkit-appearance: none; width: 100%; background: transparent; }
    input[type=range].aura-slider::-webkit-slider-runnable-track {
      height: 14px; border-radius: 9999px;
      background: linear-gradient(90deg, #E2E8F0 0%, #DDD6FE 35%, #BAE6FD 70%, #A7F3D0 100%);
    }
    input[type=range].aura-slider::-webkit-slider-thumb {
      -webkit-appearance: none; height: 28px; width: 28px; border-radius: 50%;
      background: #ffffff; border: 3px solid #38BDF8;
      box-shadow: 0 4px 12px rgba(56, 189, 248, 0.35); margin-top: -7px;
    }
    .glass {
      background: rgba(255, 255, 255, 0.84);
      backdrop-filter: blur(18px);
      border: 1px solid rgba(255, 255, 255, 0.95);
    }
    .lined-paper {
      background-color: #FFFFFF;
      background-image: linear-gradient(to bottom, transparent 31px, #E2E8F0 32px);
      background-size: 100% 32px;
      line-height: 32px;
      padding-top: 6px;
    }
    @keyframes floatCloud { 0%, 100% { transform: translateY(0px); } 50% { transform: translateY(-4px); } }
    .float-cloud { animation: floatCloud 4.5s ease-in-out infinite; }
    @keyframes popIn { 0% { opacity: 0; transform: scale(0.95) translateY(8px); } 100% { opacity: 1; transform: scale(1) translateY(0); } }
    .pop-in { animation: popIn 0.24s cubic-bezier(0.16, 1, 0.3, 1) forwards; }
  </style>
</head>
<body class="flex justify-center items-start">
  <div class="w-full max-w-md min-h-screen flex flex-col relative overflow-hidden">
    <header class="px-6 pt-6 pb-3 flex items-center justify-between z-10">
      <div>
        <div class="flex items-center gap-2">
          <span class="text-[11px] font-bold uppercase tracking-widest text-sky-500">Aura Sanctuary</span>
          <span class="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-pulse"></span>
        </div>
        <h1 id="header-title" class="text-2xl font-bold text-slate-800 tracking-tight mt-0.5">Today</h1>
      </div>
      <button onclick="openAddHabitModal()"
        class="w-10 h-10 rounded-2xl bg-gradient-to-tr from-sky-300 via-indigo-200 to-emerald-200 text-slate-800 font-bold text-xl flex items-center justify-center shadow-sm active:scale-95 transition">
        +
      </button>
    </header>

    <main id="main-view" class="flex-1 overflow-y-auto px-5 pb-28 space-y-5"></main>

    <nav class="fixed bottom-4 left-4 right-4 max-w-md mx-auto glass rounded-3xl px-3 py-2.5 shadow-lg flex items-center justify-around z-20">
      <button onclick="switchTab('today')" data-tab="today" class="nav-btn flex flex-col items-center gap-1 px-4 py-1.5 rounded-2xl transition text-sky-600 bg-sky-50/90 font-semibold">
        <span class="text-lg">☁️</span><span class="text-[11px]">Today</span>
      </button>
      <button onclick="switchTab('insights')" data-tab="insights" class="nav-btn flex flex-col items-center gap-1 px-4 py-1.5 rounded-2xl transition text-slate-500">
        <span class="text-lg">✨</span><span class="text-[11px]">Insights & Year</span>
      </button>
      <button onclick="switchTab('journal')" data-tab="journal" class="nav-btn flex flex-col items-center gap-1 px-4 py-1.5 rounded-2xl transition text-slate-500">
        <span class="text-lg">📖</span><span class="text-[11px]">Journal</span>
      </button>
    </nav>

    <!-- Seek Bar Modal -->
    <div id="seek-modal" class="hidden fixed inset-0 bg-slate-900/30 backdrop-blur-sm z-50 flex items-end justify-center p-4">
      <div class="bg-white/95 w-full max-w-sm rounded-[32px] p-6 shadow-xl border border-white pop-in">
        <div class="flex items-center justify-between mb-3">
          <div class="flex items-center gap-2.5">
            <span id="seek-habit-icon" class="text-2xl bg-sky-50 w-11 h-11 rounded-2xl flex items-center justify-center">🧘‍♀️</span>
            <div>
              <h3 id="seek-habit-name" class="font-bold text-slate-800 text-base" dir="auto">Workout</h3>
              <p id="seek-habit-mini" class="text-xs text-slate-500" dir="auto">Mini: 1 push-up</p>
            </div>
          </div>
          <button onclick="closeModal('seek-modal')" class="w-8 h-8 rounded-full bg-slate-100 text-slate-500 flex items-center justify-center text-sm">✕</button>
        </div>
        <div class="my-5 text-center p-4 rounded-3xl transition-colors duration-300" id="seek-preview-box" style="background-color: #BAE6FD;">
          <div class="text-3xl font-bold text-slate-800" id="seek-percent-label">50%</div>
          <div class="text-xs font-medium text-slate-700 mt-1" id="seek-status-label">Partial Flow — Streak Protected ☁️</div>
        </div>
        <div class="mb-5">
          <input type="range" id="seek-range" min="0" max="100" step="5" value="50" class="aura-slider" oninput="updateSeekPreview(this.value)">
          <div class="flex justify-between text-[11px] text-slate-400 mt-2 px-1">
            <span>0% Rest</span><span>25% Mini</span><span>60% Partial</span><span>100% Full</span>
          </div>
        </div>
        <div class="mb-5">
          <label class="block text-xs font-semibold text-slate-600 mb-1.5">Mindful Note (Why partial / skipped, or reflection?)</label>
          <textarea id="seek-note-input" rows="2" dir="auto" placeholder="לדוגמה: הייתי עייפה היום אז עשיתי רק את גרסת המיני..."
            class="w-full rounded-2xl bg-slate-50 border border-slate-200 px-3.5 py-2.5 text-sm text-slate-700 focus:outline-none"></textarea>
        </div>
        <button onclick="saveSeekProgress()" class="w-full py-3.5 rounded-2xl bg-slate-800 text-white font-semibold text-sm shadow-md">
          Save Progress & Color Day
        </button>
      </div>
    </div>

    <!-- Habit Sanctuary ("Whole World") Modal -->
    <div id="sanctuary-modal" class="hidden fixed inset-0 bg-slate-900/30 backdrop-blur-sm z-50 flex items-center justify-center">
      <div class="bg-[#F8FAFC] w-full max-w-md h-full flex flex-col overflow-hidden pop-in">
        <div class="px-6 pt-6 pb-4 bg-white/90 border-b border-slate-100 flex items-center justify-between">
          <button onclick="closeModal('sanctuary-modal')" class="px-3 py-1.5 rounded-xl bg-slate-100 text-slate-600 text-xs font-semibold">← Back</button>
          <span class="text-xs font-bold uppercase tracking-wider text-indigo-400">💕 Habit World</span>
          <button onclick="deleteCurrentSanctuaryHabit()" class="px-3 py-1.5 rounded-xl bg-rose-50 text-rose-500 text-xs font-semibold">Delete</button>
        </div>
        <div id="sanctuary-content" class="flex-1 overflow-y-auto p-6 space-y-6"></div>
      </div>
    </div>

    <!-- Add Habit Modal -->
    <div id="add-habit-modal" class="hidden fixed inset-0 bg-slate-900/30 backdrop-blur-sm z-50 flex items-end justify-center p-4">
      <div class="bg-white/95 w-full max-w-sm rounded-[32px] p-6 shadow-xl border border-white pop-in">
        <div class="flex items-center justify-between mb-4">
          <h3 class="font-bold text-lg text-slate-800">New Mindful Habit</h3>
          <button onclick="closeModal('add-habit-modal')" class="w-8 h-8 rounded-full bg-slate-100 text-slate-500 flex items-center justify-center text-sm">✕</button>
        </div>
        <div class="space-y-4">
          <div class="flex gap-3">
            <div class="w-16">
              <label class="block text-[11px] font-semibold text-slate-500 mb-1">Icon</label>
              <input id="new-habit-icon" type="text" value="🌿" maxlength="2" class="w-full text-center text-2xl py-2 rounded-2xl bg-sky-50 border border-sky-100">
            </div>
            <div class="flex-1">
              <label class="block text-[11px] font-semibold text-slate-500 mb-1">Habit Name (EN / עברית)</label>
              <input id="new-habit-name" type="text" dir="auto" placeholder="לדוגמה: אימון / Read" class="w-full px-3.5 py-2.5 rounded-2xl bg-slate-50 border border-slate-200 text-sm">
            </div>
          </div>
          <div>
            <label class="block text-[11px] font-semibold text-indigo-500 mb-1">✨ Mini Version (Streak Saver)</label>
            <input id="new-habit-mini" type="text" dir="auto" placeholder="לדוגמה: שכיבת שמיכה אחת" class="w-full px-3.5 py-2.5 rounded-2xl bg-indigo-50/60 border border-indigo-100 text-sm">
          </div>
          <div class="grid grid-cols-2 gap-2">
            <button type="button" id="freq-daily-btn" onclick="setNewHabitFreq('daily')" class="py-2.5 px-3 rounded-2xl text-xs font-semibold border border-sky-300 bg-sky-50 text-sky-700">☀️ Every Day</button>
            <button type="button" id="freq-weekly-btn" onclick="setNewHabitFreq('weekly')" class="py-2.5 px-3 rounded-2xl text-xs font-semibold border border-slate-200 bg-white text-slate-600">🌊 Flexible Weekly</button>
          </div>
          <div>
            <label class="block text-[11px] font-semibold text-slate-500 mb-1">Inspiring Mantra</label>
            <input id="new-habit-quote" type="text" dir="auto" placeholder="I am becoming the best version of myself." class="w-full px-3.5 py-2.5 rounded-2xl bg-slate-50 border border-slate-200 text-sm">
          </div>
          <button onclick="createNewHabit()" class="w-full py-3.5 rounded-2xl bg-gradient-to-r from-sky-400 to-indigo-400 text-white font-semibold text-sm shadow-md">
            Add to My Sanctuary ✨
          </button>
        </div>
      </div>
    </div>

    <div id="aura-toast" class="hidden fixed top-6 left-1/2 -translate-x-1/2 z-[60] bg-slate-800/90 text-white text-xs font-medium px-4 py-2.5 rounded-full shadow-lg"></div>
  </div>

  <script>
    const STORAGE_KEY = 'aura_native_magic_v1';
    const TODAY_ISO = new Date().toISOString().split('T')[0];
    const QUOTES = [
      "Small steps every day build the person you are becoming. ☁️",
      "Consistency is gentleness, not perfection. 🌿",
      "Even 1% today keeps your promise to yourself alive. ✨",
      "Breathe in calm, breathe out pressure. We improve every day. 🩵"
    ];

    let state = loadState();
    let currentTab = 'today';
    let selectedInsightsHabitId = 'all';
    let activeSeekHabitId = null;
    let activeSanctuaryHabitId = null;
    let newHabitFreq = 'daily';

    function loadState() {
      try {
        const raw = localStorage.getItem(STORAGE_KEY);
        if (raw) return JSON.parse(raw);
      } catch (e) {}
      return {
        habits: [
          {
            id: 'h1',
            icon: '🧘‍♀️',
            title: 'Workout / אימון בוקר',
            miniVersion: '1 push-up / שכיבת שמיכה אחת',
            frequency: 'daily',
            mantra: 'I move my body out of love, not punishment.',
            notes: 'Keep workout clothes ready the night before. Even 1 push-up counts!',
            images: [
              'https://images.unsplash.com/photo-1544367567-0f2fcb009e0b?auto=format&fit=crop&w=400&q=80',
              'https://images.unsplash.com/photo-1518611012118-696072aa579a?auto=format&fit=crop&w=400&q=80'
            ]
          },
          {
            id: 'h2',
            icon: '🧺',
            title: 'Tidy My Room / לסדר את החדר',
            miniVersion: 'Put 3 items back in place',
            frequency: 'weekly',
            mantra: 'A serene room creates a serene mind.',
            notes: 'Flexible weekly habit — anytime before Saturday evening.',
            images: [
              'https://images.unsplash.com/photo-1513694203232-719a280e022f?auto=format&fit=crop&w=400&q=80'
            ]
          }
        ],
        logs: {},
        brainDumps: []
      };
    }

    function saveState() {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
      syncWithAndroidWidget();
    }

    function syncWithAndroidWidget() {
      if (window.AndroidBridge && window.AndroidBridge.syncWidget) {
        const payload = state.habits.map(h => ({
          id: h.id,
          icon: h.icon,
          title: h.title,
          percent: state.logs[h.id + '_' + TODAY_ISO]?.percent || 0
        }));
        window.AndroidBridge.syncWidget(JSON.stringify(payload));
      }
    }

    window.checkWidgetSync = function() {
      if (window.AndroidBridge && window.AndroidBridge.consumeWidgetToggle) {
        const toggled = window.AndroidBridge.consumeWidgetToggle();
        if (toggled && toggled.includes(':')) {
          const [hId, pctStr] = toggled.split(':');
          const pct = parseInt(pctStr, 10) || 0;
          state.logs[hId + '_' + TODAY_ISO] = {
            habitId: hId,
            dateIso: TODAY_ISO,
            percent: pct,
            note: state.logs[hId + '_' + TODAY_ISO]?.note || ''
          };
          localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
          renderCurrentTab();
        }
      }
    };

    function showToast(msg) {
      const el = document.getElementById('aura-toast');
      el.textContent = msg;
      el.classList.remove('hidden');
      clearTimeout(window._toastTimer);
      window._toastTimer = setTimeout(() => el.classList.add('hidden'), 2500);
    }

    function getColorForPercent(pct) {
      if (pct >= 100) return '#A7F3D0';
      if (pct >= 50)  return '#BAE6FD';
      if (pct > 0)    return '#DDD6FE';
      return '#E2E8F0';
    }

    function getStatusLabel(pct) {
      if (pct >= 100) return 'Full Bloom — 100% Complete 🌿';
      if (pct >= 50)  return 'Partial Flow — Streak Protected ☁️';
      if (pct > 0)    return 'Mini Habit — Promise Kept ✨';
      return 'Rest Day — Zero Guilt 🤍';
    }

    function calculateStreak(habitId) {
      let streak = 0;
      const now = new Date();
      for (let i = 0; i < 365; i++) {
        const d = new Date(now);
        d.setDate(now.getDate() - i);
        const iso = d.toISOString().split('T')[0];
        const log = state.logs[habitId + '_' + iso];
        if (log && log.percent > 0) streak++;
        else if (i > 0) break;
      }
      return streak;
    }

    function generateSmartInsights() {
      const dayNames = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
      const dayTotals = [0, 0, 0, 0, 0, 0, 0];
      const dayMisses = [0, 0, 0, 0, 0, 0, 0];
      const dailyHabits = state.habits.filter(h => h.frequency === 'daily');
      if (dailyHabits.length === 0) return { summaryText: 'Add a daily habit to unlock personalized rhythm insights! ✨' };

      const now = new Date();
      let hasAnyHistory = false;
      for (let i = 1; i <= 14; i++) {
        const d = new Date(now);
        d.setDate(now.getDate() - i);
        const iso = d.toISOString().split('T')[0];
        const dow = d.getDay();
        dailyHabits.forEach(h => {
          dayTotals[dow]++;
          const log = state.logs[h.id + '_' + iso];
          if (log && log.percent > 0) hasAnyHistory = true;
          else dayMisses[dow]++;
        });
      }

      if (!hasAnyHistory) {
        return { summaryText: 'Start checking off your rituals this week! Aura will learn your energy rhythm and highlight your strongest & busiest days automatically. ✨' };
      }

      let worstDow = 0, highestRate = -1;
      for (let d = 0; d < 7; d++) {
        if (dayTotals[d] > 0) {
          const rate = dayMisses[d] / dayTotals[d];
          if (rate > highestRate) { highestRate = rate; worstDow = d; }
        }
      }
      const missPct = Math.round(highestRate * 100);
      return {
        summaryText: missPct > 20
          ? 'You tend to skip habits most on <b>' + dayNames[worstDow] + 's</b>. Lean on your <b>Mini Version</b> on ' + dayNames[worstDow] + 's to keep your streak effortless! 🌿'
          : 'Your consistency is glowing across every day of the week! ✨'
      };
    }

    function switchTab(tab) {
      currentTab = tab;
      document.querySelectorAll('.nav-btn').forEach(btn => {
        const active = btn.dataset.tab === tab;
        btn.className = active
          ? 'nav-btn flex flex-col items-center gap-1 px-4 py-1.5 rounded-2xl transition text-sky-600 bg-sky-50/90 font-semibold'
          : 'nav-btn flex flex-col items-center gap-1 px-4 py-1.5 rounded-2xl transition text-slate-500';
      });
      const titles = { today: 'Today', insights: 'Insights & Year', journal: 'Mindful Journal' };
      document.getElementById('header-title').textContent = titles[tab];
      renderCurrentTab();
    }

    function renderCurrentTab() {
      if (currentTab === 'today') renderTodayTab();
      else if (currentTab === 'insights') renderInsightsTab();
      else renderJournalTab();
    }

    function getGreeting() {
      const hr = new Date().getHours();
      if (hr < 12) return 'Good Morning, Sunshine ☀️';
      if (hr < 18) return 'Peaceful Afternoon ☁️';
      return 'Calm Evening, Dreamer 🌙';
    }

    function renderTodayTab() {
      const main = document.getElementById('main-view');
      const randomQuote = QUOTES[Math.floor(Math.random() * QUOTES.length)];
      const totalHabits = state.habits.length;
      const sumPct = state.habits.reduce((acc, h) => acc + (state.logs[h.id + '_' + TODAY_ISO]?.percent || 0), 0);
      const dailyProgress = totalHabits > 0 ? Math.round(sumPct / totalHabits) : 0;
      const bestStreak = state.habits.reduce((max, h) => Math.max(max, calculateStreak(h.id)), 0);

      const radius = 26;
      const circumference = 2 * Math.PI * radius;
      const offset = circumference - (dailyProgress / 100) * circumference;

      const cardsHtml = state.habits.map(h => {
        const log = state.logs[h.id + '_' + TODAY_ISO];
        const pct = log ? log.percent : 0;
        const streak = calculateStreak(h.id);
        const bgStyle = pct > 0 ? 'background-color: ' + getColorForPercent(pct) + '99;' : 'background-color: rgba(255,255,255,0.88);';

        return '<div onmousedown="startHold(\'' + h.id + '\')" onmouseup="endHold(\'' + h.id + '\')" onmouseleave="cancelHold()"' +
          ' ontouchstart="startHold(\'' + h.id + '\')" ontouchend="endHold(\'' + h.id + '\')"' +
          ' style="' + bgStyle + '"' +
          ' class="p-4 rounded-[28px] border border-white shadow-sm transition-all duration-300 flex items-center gap-3.5 cursor-pointer active:scale-[0.99]">' +
          '<div class="w-12 h-12 rounded-2xl bg-white/95 flex items-center justify-center text-2xl shadow-sm shrink-0">' + h.icon + '</div>' +
          '<div class="flex-1 min-w-0">' +
            '<div class="flex items-center gap-2">' +
              '<h3 class="font-bold text-slate-800 text-[15px] truncate" dir="auto">' + h.title + '</h3>' +
              (h.frequency === 'weekly' ? '<span class="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-white/90 text-sky-600 shrink-0">Weekly 🌊</span>' : '') +
            '</div>' +
            '<p class="text-xs text-slate-500 truncate mt-0.5" dir="auto">✨ Mini: ' + h.miniVersion + '</p>' +
            '<div class="flex items-center gap-2 mt-1.5 text-[11px] font-semibold text-slate-600">' +
              '<span>🔥 ' + streak + 'd streak</span><span>•</span><span>' + (pct > 0 ? pct + '% done' : 'Tap or Hold') + '</span>' +
            '</div>' +
          '</div>' +
          '<button onclick="event.stopPropagation(); openSanctuary(\'' + h.id + '\')" onmousedown="event.stopPropagation()" ontouchstart="event.stopPropagation()"' +
          ' class="w-10 h-10 rounded-2xl bg-white/95 border border-indigo-100 flex items-center justify-center text-base shadow-sm shrink-0">🪐</button>' +
        '</div>';
      }).join('');

      main.innerHTML =
        '<div class="p-5 rounded-[32px] bg-gradient-to-br from-white/95 via-sky-50/90 to-indigo-50/90 border border-white shadow-sm">' +
          '<div class="flex items-center justify-between gap-4">' +
            '<div class="flex-1">' +
              '<div class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-white/90 text-[10px] font-bold text-sky-600 shadow-sm mb-2">' +
                '<span>' + getGreeting() + '</span>' +
              '</div>' +
              '<p class="text-[14px] font-semibold text-slate-700 leading-relaxed">"' + randomQuote + '"</p>' +
              '<div class="flex items-center gap-2.5 mt-3 text-[11px] font-semibold">' +
                '<span class="px-2.5 py-1 rounded-xl bg-amber-50 text-amber-700">🔥 Best: ' + bestStreak + 'd</span>' +
                '<span class="px-2.5 py-1 rounded-xl bg-emerald-50 text-emerald-700">🌿 ' + (dailyProgress === 100 ? 'All Blooming!' : 'Growing Daily') + '</span>' +
              '</div>' +
            '</div>' +
            '<div class="relative w-16 h-16 flex items-center justify-center shrink-0 float-cloud">' +
              '<svg class="w-16 h-16 -rotate-90" viewBox="0 0 64 64">' +
                '<circle cx="32" cy="32" r="' + radius + '" stroke="#E2E8F0" stroke-width="6" fill="none" />' +
                '<circle cx="32" cy="32" r="' + radius + '" stroke="#38BDF8" stroke-width="6" fill="none"' +
                ' stroke-dasharray="' + circumference + '" stroke-dashoffset="' + offset + '" stroke-linecap="round" />' +
              '</svg>' +
              '<span class="absolute text-xs font-bold text-slate-800">' + dailyProgress + '%</span>' +
            '</div>' +
          '</div>' +
        '</div>' +
        '<div class="flex items-center justify-between px-1">' +
          '<span class="text-xs font-bold text-slate-600">Today\'s Rituals</span>' +
          '<span class="text-[11px] text-slate-400">Tap = 100% • Hold = Slider • 🪐 = World</span>' +
        '</div>' +
        '<div class="space-y-3.5">' + cardsHtml + '</div>';
    }

    let holdTimer = null, isLongPress = false;
    function startHold(id) { isLongPress = false; holdTimer = setTimeout(() => { isLongPress = true; openSeekModal(id); }, 400); }
    function endHold(id) { clearTimeout(holdTimer); if (!isLongPress) toggleQuickHabit(id); }
    function cancelHold() { clearTimeout(holdTimer); }

    function toggleQuickHabit(id) {
      const key = id + '_' + TODAY_ISO;
      const next = (state.logs[key]?.percent || 0) > 0 ? 0 : 100;
      state.logs[key] = { habitId: id, dateIso: TODAY_ISO, percent: next, note: state.logs[key]?.note || '' };
      saveState();
      renderCurrentTab();
      if (next === 100) showToast('✨ Full Bloom! Promise kept');
    }

    function openSeekModal(id) {
      const h = state.habits.find(item => item.id === id);
      if (!h) return;
      activeSeekHabitId = id;
      const log = state.logs[id + '_' + TODAY_ISO];
      const pct = log ? log.percent : 50;
      document.getElementById('seek-habit-icon').textContent = h.icon;
      document.getElementById('seek-habit-name').textContent = h.title;
      document.getElementById('seek-habit-mini').textContent = 'Mini: ' + h.miniVersion;
      document.getElementById('seek-range').value = pct;
      document.getElementById('seek-note-input').value = log?.note || '';
      updateSeekPreview(pct);
      document.getElementById('seek-modal').classList.remove('hidden');
    }

    function updateSeekPreview(val) {
      const pct = parseInt(val, 10);
      document.getElementById('seek-preview-box').style.backgroundColor = getColorForPercent(pct);
      document.getElementById('seek-percent-label').textContent = pct + '%';
      document.getElementById('seek-status-label').textContent = getStatusLabel(pct);
    }

    function saveSeekProgress() {
      if (!activeSeekHabitId) return;
      const pct = parseInt(document.getElementById('seek-range').value, 10);
      const note = document.getElementById('seek-note-input').value.trim();
      state.logs[activeSeekHabitId + '_' + TODAY_ISO] = { habitId: activeSeekHabitId, dateIso: TODAY_ISO, percent: pct, note };
      saveState();
      closeModal('seek-modal');
      renderCurrentTab();
      showToast(pct > 0 ? '☁️ Saved ' + pct + '% — Streak protected!' : '🤍 Rest day logged');
    }

    function openSanctuary(id) {
      const h = state.habits.find(item => item.id === id);
      if (!h) return;
      activeSanctuaryHabitId = id;
      const imagesHtml = (h.images || []).map((src, idx) =>
        '<div class="relative rounded-2xl overflow-hidden aspect-square bg-sky-50 border border-white shadow-sm">' +
          '<img src="' + src + '" class="w-full h-full object-cover" />' +
          '<button onclick="removeVisionImage(' + idx + ')" class="absolute top-1.5 right-1.5 w-6 h-6 rounded-full bg-slate-900/60 text-white text-xs flex items-center justify-center">✕</button>' +
        '</div>'
      ).join('');

      document.getElementById('sanctuary-content').innerHTML =
        '<div class="flex items-center gap-3.5">' +
          '<div class="w-16 h-16 rounded-3xl bg-white shadow-sm flex items-center justify-center text-3xl">' + h.icon + '</div>' +
          '<div class="flex-1">' +
            '<span class="text-[10px] font-bold uppercase tracking-wider text-sky-500">' + (h.frequency === 'weekly' ? '🌊 Flexible Weekly Ritual' : '☀️ Daily Ritual') + '</span>' +
            '<input id="sanc-title" type="text" dir="auto" value="' + h.title + '" class="w-full font-bold text-lg text-slate-800 bg-transparent border-b border-transparent focus:border-sky-300 focus:outline-none mt-0.5" />' +
          '</div>' +
        '</div>' +
        '<div class="p-4 rounded-3xl bg-gradient-to-r from-indigo-50 to-sky-50 border border-white">' +
          '<label class="block text-[11px] font-bold text-indigo-500 mb-1">✨ Mini Version (Your Streak Lifeline)</label>' +
          '<input id="sanc-mini" type="text" dir="auto" value="' + h.miniVersion + '" class="w-full text-sm font-semibold text-slate-700 bg-white/80 rounded-xl px-3 py-2 border border-indigo-100" />' +
        '</div>' +
        '<div class="p-4 rounded-3xl bg-white border border-slate-100">' +
          '<label class="block text-[11px] font-bold text-emerald-600 mb-1">💫 Inspiring Mantra & Why It Matters</label>' +
          '<textarea id="sanc-mantra" rows="2" dir="auto" class="w-full text-sm text-slate-700 bg-emerald-50/30 rounded-xl px-3 py-2 border border-emerald-100">' + (h.mantra || '') + '</textarea>' +
        '</div>' +
        '<div class="space-y-3">' +
          '<div class="flex items-center justify-between flex-wrap gap-2">' +
            '<h4 class="text-xs font-bold text-slate-700">🖼️ Vision Board & Pinterest</h4>' +
            '<div class="flex items-center gap-1.5">' +
              '<button onclick="openPinterestApp()" class="px-2.5 py-1.5 rounded-xl bg-rose-100 text-rose-800 text-[11px] font-semibold">📌 Open Pinterest</button>' +
              '<label class="px-2.5 py-1.5 rounded-xl bg-sky-100 text-sky-800 text-[11px] font-semibold cursor-pointer">+ Gallery<input type="file" accept="image/*" class="hidden" onchange="handleGalleryUpload(event)" /></label>' +
            '</div>' +
          '</div>' +
          '<div class="flex items-center gap-2">' +
            '<input id="sanc-pinterest-url" type="url" placeholder="🔗 Paste Pinterest image link..." class="flex-1 text-xs bg-white rounded-xl px-3 py-2 border border-sky-100" />' +
            '<button onclick="addPinterestImage()" class="px-3 py-2 rounded-xl bg-rose-500 text-white text-[11px] font-semibold shrink-0">+ Pin</button>' +
          '</div>' +
          '<div class="grid grid-cols-3 gap-2.5">' + (imagesHtml || '<div class="col-span-3 p-5 rounded-2xl bg-white text-center text-xs text-slate-400 border border-dashed border-slate-200">Upload from your gallery or paste a Pinterest link ✨</div>') + '</div>' +
        '</div>' +
        '<div class="p-4 rounded-3xl bg-white border border-slate-100">' +
          '<label class="block text-[11px] font-bold text-slate-600 mb-1">📌 Pinned Habit Notes</label>' +
          '<textarea id="sanc-notes" rows="3" dir="auto" class="w-full lined-paper text-xs text-slate-700 rounded-xl px-3 border border-slate-100">' + (h.notes || '') + '</textarea>' +
        '</div>' +
        '<button onclick="saveSanctuaryChanges()" class="w-full py-3.5 rounded-2xl bg-slate-800 text-white font-semibold text-sm shadow-md">Save Habit World ✨</button>';

      document.getElementById('sanctuary-modal').classList.remove('hidden');
    }

    function openPinterestApp() {
      const h = state.habits.find(item => item.id === activeSanctuaryHabitId);
      const q = h ? h.title : 'aesthetic vision board';
      if (window.AndroidBridge && window.AndroidBridge.openPinterestSearch) {
        window.AndroidBridge.openPinterestSearch(q);
      }
    }

    function handleGalleryUpload(event) {
      const file = event.target.files?.[0];
      if (!file || !activeSanctuaryHabitId) return;
      const reader = new FileReader();
      reader.onload = function(e) {
        const img = new Image();
        img.onload = function() {
          const canvas = document.createElement('canvas');
          const maxDim = 420;
          let w = img.width, h = img.height;
          if (w > h && w > maxDim) { h = Math.round(h * maxDim / w); w = maxDim; }
          else if (h > maxDim) { w = Math.round(w * maxDim / h); h = maxDim; }
          canvas.width = w; canvas.height = h;
          canvas.getContext('2d').drawImage(img, 0, 0, w, h);
          const habit = state.habits.find(item => item.id === activeSanctuaryHabitId);
          if (habit) {
            if (!habit.images) habit.images = [];
            habit.images.push(canvas.toDataURL('image/jpeg', 0.78));
            saveState();
            openSanctuary(activeSanctuaryHabitId);
            showToast('🖼️ Added to your Vision Board!');
          }
        };
        img.src = e.target.result;
      };
      reader.readAsDataURL(file);
    }

    function removeVisionImage(idx) {
      const habit = state.habits.find(item => item.id === activeSanctuaryHabitId);
      if (!habit || !habit.images) return;
      habit.images.splice(idx, 1);
      saveState();
      openSanctuary(activeSanctuaryHabitId);
    }

    function addPinterestImage() {
      const url = document.getElementById('sanc-pinterest-url')?.value.trim();
      if (!url || !activeSanctuaryHabitId) { showToast('Paste an image link first 🔗'); return; }
      const habit = state.habits.find(item => item.id === activeSanctuaryHabitId);
      if (habit) {
        if (!habit.images) habit.images = [];
        habit.images.push(url);
        saveState();
        openSanctuary(activeSanctuaryHabitId);
        showToast('📌 Pinned to your Vision Board!');
      }
    }

    function saveSanctuaryChanges() {
      const habit = state.habits.find(item => item.id === activeSanctuaryHabitId);
      if (!habit) return;
      habit.title = document.getElementById('sanc-title').value.trim() || habit.title;
      habit.miniVersion = document.getElementById('sanc-mini').value.trim() || habit.miniVersion;
      habit.mantra = document.getElementById('sanc-mantra').value.trim();
      habit.notes = document.getElementById('sanc-notes').value.trim();
      saveState();
      closeModal('sanctuary-modal');
      renderCurrentTab();
      showToast('🪐 Habit Sanctuary updated!');
    }

    function deleteCurrentSanctuaryHabit() {
      state.habits = state.habits.filter(h => h.id !== activeSanctuaryHabitId);
      saveState();
      closeModal('sanctuary-modal');
      renderCurrentTab();
    }

    function setInsightsFilter(id) { selectedInsightsHabitId = id; renderInsightsTab(); }

    function getDayAverageOrHabitPercent(iso) {
      if (selectedInsightsHabitId !== 'all') return state.logs[selectedInsightsHabitId + '_' + iso]?.percent || 0;
      if (state.habits.length === 0) return 0;
      const sum = state.habits.reduce((acc, h) => acc + (state.logs[h.id + '_' + iso]?.percent || 0), 0);
      return Math.round(sum / state.habits.length);
    }

    function renderInsightsTab() {
      const main = document.getElementById('main-view');
      const insights = generateSmartInsights();
      const filterPills = [
        '<button onclick="setInsightsFilter(\'all\')" class="px-3.5 py-1.5 rounded-2xl text-xs font-semibold shrink-0 ' + (selectedInsightsHabitId === 'all' ? 'bg-slate-800 text-white' : 'bg-white/80 text-slate-600') + '">✨ All Habits</button>',
        ...state.habits.map(h => '<button onclick="setInsightsFilter(\'' + h.id + '\')" class="px-3.5 py-1.5 rounded-2xl text-xs font-semibold shrink-0 ' + (selectedInsightsHabitId === h.id ? 'bg-slate-800 text-white' : 'bg-white/80 text-slate-600') + '">' + h.icon + ' ' + h.title + '</button>')
      ].join('');

      const now = new Date();
      let monthGridHtml = '';
      for (let i = 29; i >= 0; i--) {
        const d = new Date(now);
        d.setDate(now.getDate() - i);
        const iso = d.toISOString().split('T')[0];
        const pct = getDayAverageOrHabitPercent(iso);
        monthGridHtml += '<div style="background-color:' + getColorForPercent(pct) + ';" class="aspect-square rounded-xl flex items-center justify-center text-[10px] font-bold text-slate-700 border border-white/60">' + d.getDate() + '</div>';
      }

      let yearPixelsHtml = '';
      for (let i = 364; i >= 0; i--) {
        const d = new Date(now);
        d.setDate(now.getDate() - i);
        const iso = d.toISOString().split('T')[0];
        const pct = getDayAverageOrHabitPercent(iso);
        yearPixelsHtml += '<div style="background-color:' + getColorForPercent(pct) + ';" class="w-2.5 h-2.5 rounded-[3px]"></div>';
      }

      main.innerHTML =
        '<div class="p-5 rounded-[30px] bg-gradient-to-br from-indigo-100/80 via-sky-50/90 to-purple-50/80 border border-white">' +
          '<div class="flex items-center gap-2 mb-1.5"><span>🔮</span><span class="text-[11px] font-bold uppercase tracking-wider text-indigo-600">Smart Rhythm Insight</span></div>' +
          '<p class="text-xs text-slate-700 leading-relaxed">' + insights.summaryText + '</p>' +
        '</div>' +
        '<div class="flex items-center gap-2 overflow-x-auto pb-1">' + filterPills + '</div>' +
        '<div class="p-5 rounded-[30px] glass space-y-3">' +
          '<div class="flex items-center justify-between"><h3 class="text-xs font-bold text-slate-800">🗓️ Last 30 Days Color Flow</h3><span class="text-[10px] text-slate-400">Pastel Intensity</span></div>' +
          '<div class="grid grid-cols-7 gap-1.5">' + monthGridHtml + '</div>' +
        '</div>' +
        '<div class="p-5 rounded-[30px] glass space-y-3">' +
          '<div class="flex items-center justify-between"><h3 class="text-xs font-bold text-slate-800">🌈 Year in Pixels (365 Days)</h3><span class="text-[10px] font-semibold text-sky-600">Every day counts</span></div>' +
          '<div class="flex flex-wrap gap-1">' + yearPixelsHtml + '</div>' +
        '</div>';
    }

    function renderJournalTab() {
      const main = document.getElementById('main-view');
      if (!state.brainDumps) state.brainDumps = [];

      const habitOptions = [
        '<option value="general">☁️ General Thought / Brain Dump</option>',
        ...state.habits.map(h => '<option value="' + h.id + '">' + h.icon + ' Linked to: ' + h.title + '</option>')
      ].join('');

      const brainDumpsHtml = state.brainDumps.slice().reverse().map(note => {
        const linked = note.habitId !== 'general' ? state.habits.find(h => h.id === note.habitId) : null;
        const badge = linked
          ? '<span class="text-[10px] font-bold px-2.5 py-0.5 rounded-full bg-sky-100 text-sky-700">' + linked.icon + ' ' + linked.title + '</span>'
          : '<span class="text-[10px] font-bold px-2.5 py-0.5 rounded-full bg-indigo-100 text-indigo-700">☁️ Brain Dump</span>';
        return '<div class="p-4 rounded-[26px] bg-white/95 border border-white shadow-sm">' +
          '<div class="flex items-center justify-between mb-2">' + badge +
          '<div class="flex items-center gap-2"><span class="text-[10px] text-slate-400">' + note.dateIso + '</span>' +
          '<button onclick="deleteBrainDump(\'' + note.id + '\')" class="text-xs text-slate-300">✕</button></div></div>' +
          '<div class="lined-paper rounded-xl px-3 text-xs text-slate-700 whitespace-pre-wrap" dir="auto">' + note.text + '</div>' +
        '</div>';
      }).join('');

      const notedLogs = Object.values(state.logs).filter(l => l.note && l.note.trim().length > 0).sort((a, b) => b.dateIso.localeCompare(a.dateIso));
      const entriesHtml = notedLogs.length
        ? notedLogs.map(l => {
            const h = state.habits.find(item => item.id === l.habitId);
            return '<div class="p-4 rounded-3xl glass">' +
              '<div class="flex items-center justify-between mb-1.5">' +
                '<span class="text-xs font-bold text-slate-800">' + (h ? h.icon + ' ' + h.title : 'Habit') + '</span>' +
                '<span class="text-[10px] font-semibold px-2 py-0.5 rounded-full" style="background-color:' + getColorForPercent(l.percent) + '">' + l.dateIso + ' • ' + l.percent + '%</span>' +
              '</div>' +
              '<p class="text-xs text-slate-600" dir="auto">' + l.note + '</p>' +
            '</div>';
          }).join('')
        : '<div class="p-6 rounded-3xl glass text-center text-xs text-slate-400">Hold any habit on Today screen to log why it was partial/skipped ☁️</div>';

      main.innerHTML =
        '<div class="p-5 rounded-[30px] bg-white/95 border border-white space-y-3">' +
          '<div class="flex items-center justify-between">' +
            '<span class="text-xs font-bold text-slate-800">✍️ Mindful Brain Dump & Notes</span>' +
            '<select id="brain-dump-link" class="text-[11px] font-semibold bg-sky-50 text-slate-700 rounded-xl px-2.5 py-1.5 border border-sky-100 max-w-[165px]">' + habitOptions + '</select>' +
          '</div>' +
          '<textarea id="brain-dump-input" rows="3" dir="auto" placeholder="Write anything on your mind, reminders to keep, or thoughts linked to a habit..." class="w-full lined-paper rounded-2xl border border-slate-100 px-3 text-xs text-slate-700 focus:outline-none"></textarea>' +
          '<button onclick="addBrainDumpNote()" class="w-full py-2.5 rounded-2xl bg-gradient-to-r from-sky-400 to-indigo-400 text-white text-xs font-semibold">Save Note to Notebook ✨</button>' +
        '</div>' +
        '<div class="space-y-3"><h3 class="text-xs font-bold uppercase tracking-wider text-slate-400 px-1">🗒️ Your Notebook Entries</h3>' + (brainDumpsHtml || '<p class="text-xs text-slate-400 px-1">Your lined notebook is ready.</p>') + '</div>' +
        '<div class="space-y-3 pt-2"><h3 class="text-xs font-bold uppercase tracking-wider text-slate-400 px-1">📖 Habit Check-in Reflections</h3>' + entriesHtml + '</div>';
    }

    function addBrainDumpNote() {
      const text = document.getElementById('brain-dump-input').value.trim();
      const link = document.getElementById('brain-dump-link').value;
      if (!text) { showToast('Write a thought first ✍️'); return; }
      if (!state.brainDumps) state.brainDumps = [];
      state.brainDumps.push({ id: 'bd_' + Date.now(), dateIso: TODAY_ISO, habitId: link, text });
      saveState();
      renderJournalTab();
      showToast('🗒️ Saved to your notebook!');
    }

    function deleteBrainDump(id) {
      state.brainDumps = (state.brainDumps || []).filter(n => n.id !== id);
      saveState();
      renderJournalTab();
    }

    function openAddHabitModal() { document.getElementById('add-habit-modal').classList.remove('hidden'); }
    function setNewHabitFreq(freq) {
      newHabitFreq = freq;
      document.getElementById('freq-daily-btn').className = freq === 'daily' ? 'py-2.5 px-3 rounded-2xl text-xs font-semibold border border-sky-300 bg-sky-50 text-sky-700' : 'py-2.5 px-3 rounded-2xl text-xs font-semibold border border-slate-200 bg-white text-slate-600';
      document.getElementById('freq-weekly-btn').className = freq === 'weekly' ? 'py-2.5 px-3 rounded-2xl text-xs font-semibold border border-sky-300 bg-sky-50 text-sky-700' : 'py-2.5 px-3 rounded-2xl text-xs font-semibold border border-slate-200 bg-white text-slate-600';
    }

    function createNewHabit() {
      const icon = document.getElementById('new-habit-icon').value.trim() || '🌿';
      const title = document.getElementById('new-habit-name').value.trim();
      const mini = document.getElementById('new-habit-mini').value.trim() || 'Just 1 minute';
      const mantra = document.getElementById('new-habit-quote').value.trim() || 'I am improving every day.';
      if (!title) { showToast('Please enter a habit name ✨'); return; }
      state.habits.push({ id: 'h_' + Date.now(), icon, title, miniVersion: mini, frequency: newHabitFreq, mantra, notes: '', images: [] });
      saveState();
      closeModal('add-habit-modal');
      renderCurrentTab();
      showToast('🌿 New ritual added!');
    }

    function closeModal(id) { document.getElementById(id).classList.add('hidden'); }

    syncWithAndroidWidget();
    renderTodayTab();
  </script>
</body>
</html>
    """.trimIndent()
} 
