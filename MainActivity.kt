package com.aura.mindfulhabits

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import androidx.room.*
import androidx.work.*
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object AuraColors {
    val CloudBackground = Color(0xFFF6F9FC)
    val SkyPastel = Color(0xFFBAE6FD)
    val SkyDeep = Color(0xFF38BDF8)
    val LavenderPastel = Color(0xFFDDD6FE)
    val LavenderDeep = Color(0xFF8B5CF6)
    val MintPastel = Color(0xFFA7F3D0)
    val MistGray = Color(0xFFE2E8F0)
    val InkPrimary = Color(0xFF1E293B)
    val InkMuted = Color(0xFF64748B)

    fun colorForCompletion(percent: Int): Color = when {
        percent >= 100 -> MintPastel
        percent >= 50  -> SkyPastel
        percent > 0    -> LavenderPastel
        else           -> MistGray
    }

    fun statusLabelForCompletion(percent: Int): String = when {
        percent >= 100 -> "Full Bloom — 100% Complete 🌿"
        percent >= 50  -> "Partial Flow — Streak Protected ☁️"
        percent > 0    -> "Mini Habit — Promise Kept ✨"
        else           -> "Rest Day — No Guilt 🤍"
    }
}

enum class HabitFrequency { DAILY, FLEXIBLE_WEEKLY }

@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val icon: String,
    val miniVersion: String,
    val frequency: HabitFrequency,
    val mantra: String,
    val pinnedNotes: String = "",
    val visionBoardUris: String = ""
)

@Entity(tableName = "habit_logs", primaryKeys = ["habitId", "dateIso"])
data class HabitLogEntity(
    val habitId: Int,
    val dateIso: String,
    val completionPercent: Int,
    val reflectionNote: String = ""
)

@Dao
interface HabitDao {
    @Query("SELECT * FROM habits ORDER BY id ASC")
    fun getAllHabitsFlow(): Flow<List<HabitEntity>>
    @Query("SELECT * FROM habits")
    suspend fun getAllHabitsOnce(): List<HabitEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHabit(habit: HabitEntity)
    @Update
    suspend fun updateHabit(habit: HabitEntity)
    @Delete
    suspend fun deleteHabit(habit: HabitEntity)
    @Query("SELECT * FROM habit_logs WHERE dateIso = :dateIso")
    suspend fun getLogsForDateOnce(dateIso: String): List<HabitLogEntity>
    @Query("SELECT * FROM habit_logs")
    fun getAllLogsFlow(): Flow<List<HabitLogEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLog(log: HabitLogEntity)
}

class Converters {
    @TypeConverter fun fromFreq(value: HabitFrequency): String = value.name
    @TypeConverter fun toFreq(value: String): HabitFrequency = HabitFrequency.valueOf(value)
}

@Database(entities = [HabitEntity::class, HabitLogEntity::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class AuraDatabase : RoomDatabase() {
    abstract fun habitDao(): HabitDao
    companion object {
        @Volatile private var INSTANCE: AuraDatabase? = null
        fun getInstance(context: Context): AuraDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext, AuraDatabase::class.java, "aura_sanctuary_db").build().also { INSTANCE = it }
            }
    }
}

class AuraHomeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = AuraDatabase.getInstance(context)
        val todayIso = LocalDate.now().toString()
        val habits = db.habitDao().getAllHabitsOnce()
        val todayLogs = db.habitDao().getLogsForDateOnce(todayIso).associateBy { it.habitId }
        val completedCount = habits.count { (todayLogs[it.id]?.completionPercent ?: 0) > 0 }
        val totalCount = habits.size.coerceAtLeast(1)
        val progressPercent = (completedCount * 100) / totalCount

        provideContent {
            GlanceColumn(
                modifier = GlanceModifier.fillMaxSize().background(ColorProvider(Color(0xFFF4F9FD))).cornerRadius(24.dp).padding(14.dp)
            ) {
                GlanceRow(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = GlanceAlignment.CenterVertically) {
                    GlanceText(text = "☁️ Aura Today", style = GlanceTextStyle(color = ColorProvider(AuraColors.InkPrimary), fontSize = 15.sp, fontWeight = androidx.glance.text.FontWeight.Bold))
                    GlanceSpacer(modifier = GlanceModifier.defaultWeight())
                    GlanceBox(modifier = GlanceModifier.background(ColorProvider(AuraColors.MintPastel)).cornerRadius(12.dp).padding(horizontal = 8.dp, vertical = 3.dp)) {
                        GlanceText(text = "$progressPercent% ✨", style = GlanceTextStyle(color = ColorProvider(AuraColors.InkPrimary), fontSize = 12.sp))
                    }
                }
                GlanceSpacer(modifier = GlanceModifier.height(10.dp))
                habits.take(3).forEach { habit ->
                    val currentPct = todayLogs[habit.id]?.completionPercent ?: 0
                    val isDone = currentPct > 0
                    val chipBg = if (isDone) AuraColors.colorForCompletion(currentPct) else Color.White
                    GlanceRow(
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp).background(ColorProvider(chipBg)).cornerRadius(14.dp).padding(horizontal = 10.dp, vertical = 7.dp)
                            .clickable(actionRunCallback<ToggleHabitWidgetAction>(actionParametersOf(HabitIdKey to habit.id))),
                        verticalAlignment = GlanceAlignment.CenterVertically
                    ) {
                        GlanceText(text = "${habit.icon}  ${habit.title}", style = GlanceTextStyle(color = ColorProvider(AuraColors.InkPrimary), fontSize = 13.sp), maxLines = 1)
                        GlanceSpacer(modifier = GlanceModifier.defaultWeight())
                        GlanceText(text = if (isDone) "$currentPct%" else "○", style = GlanceTextStyle(color = ColorProvider(AuraColors.InkMuted), fontSize = 12.sp))
                    }
                }
            }
        }
    }
    companion object { val HabitIdKey = ActionParameters.Key<Int>("habit_id") }
}

class ToggleHabitWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val habitId = parameters[AuraHomeWidget.HabitIdKey] ?: return
        val db = AuraDatabase.getInstance(context)
        val todayIso = LocalDate.now().toString()
        val existing = db.habitDao().getLogsForDateOnce(todayIso).find { it.habitId == habitId }
        val nextPercent = if ((existing?.completionPercent ?: 0) > 0) 0 else 100
        db.habitDao().upsertLog(HabitLogEntity(habitId, todayIso, nextPercent, existing?.reflectionNote ?: ""))
        AuraHomeWidget().updateAll(context)
    }
}

class AuraWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AuraHomeWidget()
}

class MindfulReminderWorker(private val context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {
    override suspend fun doWork(): Result {
        val db = AuraDatabase.getInstance(context)
        val habits = db.habitDao().getAllHabitsOnce()
        val today = LocalDate.now()
        val pendingWeekly = habits.filter { it.frequency == HabitFrequency.FLEXIBLE_WEEKLY }
        val message = if (today.dayOfWeek.value >= DayOfWeek.THURSDAY.value && pendingWeekly.isNotEmpty()) {
            "Gentle reminder 🌊: Don't forget your weekly goal (${pendingWeekly.first().title})!"
        } else {
            "Take a deep breath ☁️. Even your mini version keeps your streak alive today."
        }
        val channelId = "aura_mindful_channel"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Daily Mindful Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Aura — Daily Mindful Check-in")
            .setContentText(message)
            .setAutoCancel(true).build()
        manager.notify(1001, notification)
        return Result.success()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reminderRequest = PeriodicWorkRequestBuilder<MindfulReminderWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("AuraDailyReminder", ExistingPeriodicWorkPolicy.KEEP, reminderRequest)
        setContent { AuraAppRoot() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuraAppRoot() {
    val context = LocalContext.current
    val db = remember { AuraDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()
    val habits by db.habitDao().getAllHabitsFlow().collectAsState(initial = emptyList())
    val allLogs by db.habitDao().getAllLogsFlow().collectAsState(initial = emptyList())
    val todayIso = remember { LocalDate.now().toString() }
    val todayLogsMap = remember(allLogs, todayIso) { allLogs.filter { it.dateIso == todayIso }.associateBy { it.habitId } }

    LaunchedEffect(Unit) {
        if (db.habitDao().getAllHabitsOnce().isEmpty()) {
            db.habitDao().insertHabit(HabitEntity(title = "Morning Workout / אימון בוקר", icon = "🧘‍♀️", miniVersion = "1 push-up / שכיבת שמיכה אחת", frequency = HabitFrequency.DAILY, mantra = "I show up for my body every day."))
            db.habitDao().insertHabit(HabitEntity(title = "Tidy My Room / לסדר את החדר", icon = "🧺", miniVersion = "Put 3 items back in place", frequency = HabitFrequency.FLEXIBLE_WEEKLY, mantra = "A calm space creates a calm mind."))
            AuraHomeWidget().updateAll(context)
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var seekModalHabit by remember { mutableStateOf<HabitEntity?>(null) }
    var sanctuaryHabit by remember { mutableStateOf<HabitEntity?>(null) }
    var showAddHabitDialog by remember { mutableStateOf(false) }
    val quote = remember { listOf("Small steps every day build the person you are becoming. ☁️", "Consistency is gentleness, not perfection. 🌿", "Even 1% today keeps your promise alive. ✨").random() }

    Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE0F2FE), Color(0xFFF3E8FF), Color(0xFFF6F9FC))))) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Row(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("AURA SANCTUARY", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AuraColors.SkyDeep, letterSpacing = 1.5.sp)
                        Text(when (selectedTab) { 0 -> "Today"; 1 -> "Insights & Pixels"; else -> "Mindful Journal" }, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AuraColors.InkPrimary)
                    }
                    IconButton(onClick = { showAddHabitDialog = true }, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.9f))) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add", tint = AuraColors.InkPrimary)
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = Color.White.copy(alpha = 0.88f), modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).clip(RoundedCornerShape(28.dp))) {
                    NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Text("☁️", fontSize = 18.sp) }, label = { Text("Today", fontSize = 11.sp) })
                    NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Text("✨", fontSize = 18.sp) }, label = { Text("Insights", fontSize = 11.sp) })
                    NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Text("📖", fontSize = 18.sp) }, label = { Text("Journal", fontSize = 11.sp) })
                }
            }
        ) { innerPadding ->
            when (selectedTab) {
                0 -> LazyColumn(modifier = Modifier.padding(innerPadding).fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 100.dp)) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.85f)).padding(18.dp)) {
                            Column {
                                Text("✨ DAILY INTENTION", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AuraColors.LavenderDeep)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(quote, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AuraColors.InkPrimary)
                            }
                        }
                    }
                    items(habits, key = { it.id }) { habit ->
                        val percent = todayLogsMap[habit.id]?.completionPercent ?: 0
                        val cardColor by animateColorAsState(if (percent > 0) AuraColors.colorForCompletion(percent).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.85f), tween(350), label = "bg")
                        val streakCount = allLogs.count { it.habitId == habit.id && it.completionPercent > 0 }
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(cardColor).pointerInput(habit.id) {
                                detectTapGestures(
                                    onTap = {
                                        scope.launch {
                                            val next = if (percent > 0) 0 else 100
                                            db.habitDao().upsertLog(HabitLogEntity(habit.id, todayIso, next, todayLogsMap[habit.id]?.reflectionNote ?: ""))
                                            AuraHomeWidget().updateAll(context)
                                        }
                                    },
                                    onLongPress = { seekModalHabit = habit }
                                )
                            }.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(18.dp)).background(Color.White), contentAlignment = Alignment.Center) { Text(habit.icon, fontSize = 22.sp) }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(habit.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AuraColors.InkPrimary)
                                Text("Mini: ${habit.miniVersion}", fontSize = 12.sp, color = AuraColors.InkMuted)
                                Text("🔥 $streakCount days • ${if (percent > 0) "$percent% Done" else "Tap or Hold"}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AuraColors.InkPrimary.copy(alpha = 0.75f))
                            }
                            IconButton(onClick = { sanctuaryHabit = habit }, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White)) { Text("🪐", fontSize = 16.sp) }
                        }
                    }
                }
                1 -> {
                    val missedLogs = allLogs.filter { it.completionPercent == 0 }
                    val worstDay = missedLogs.mapNotNull { runCatching { LocalDate.parse(it.dateIso).dayOfWeek }.getOrNull() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                    LazyColumn(modifier = Modifier.padding(innerPadding).fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(bottom = 100.dp)) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(AuraColors.LavenderPastel.copy(alpha = 0.55f)).padding(18.dp)) {
                                Text(if (worstDay != null) "🔮 Insight: You tend to miss habits most on ${worstDay.name}. Lean on your Mini Version then! 🌿" else "🔮 You're shining across every day of the week! ✨", fontSize = 14.sp, color = AuraColors.InkPrimary)
                            }
                        }
                        items(habits) { habit ->
                            val logsByDate = allLogs.filter { it.habitId == habit.id }.associateBy { it.dateIso }
                            val last30 = (29 downTo 0).map { LocalDate.now().minusDays(it.toLong()) }
                            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.85f)).padding(18.dp)) {
                                Text("${habit.icon} ${habit.title}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    last30.chunked(10).forEach { row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            row.forEach { d ->
                                                val pct = logsByDate[d.toString()]?.completionPercent ?: 0
                                                Box(modifier = Modifier.weight(1f).height(24.dp).clip(RoundedCornerShape(8.dp)).background(AuraColors.colorForCompletion(pct)), contentAlignment = Alignment.Center) {
                                                    Text("${d.dayOfMonth}", fontSize = 9.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    val habitMap = habits.associateBy { it.id }
                    val noted = allLogs.filter { it.reflectionNote.isNotBlank() }.sortedByDescending { it.dateIso }
                    LazyColumn(modifier = Modifier.padding(innerPadding).fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 100.dp)) {
                        items(noted) { log ->
                            val h = habitMap[log.habitId]
                            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.9f)).padding(16.dp)) {
                                Text("${h?.icon ?: "🌿"} ${h?.title ?: "Habit"} • ${log.dateIso} (${log.completionPercent}%)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(log.reflectionNote, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }

        seekModalHabit?.let { habit ->
            var sliderVal by remember { mutableFloatStateOf((todayLogsMap[habit.id]?.completionPercent ?: 50).toFloat()) }
            var note by remember { mutableStateOf(todayLogsMap[habit.id]?.reflectionNote ?: "") }
            AlertDialog(
                onDismissRequest = { seekModalHabit = null },
                title = { Text("${habit.icon} ${habit.title}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AuraColors.colorForCompletion(sliderVal.toInt())).padding(14.dp), contentAlignment = Alignment.Center) {
                            Text("${sliderVal.toInt()}% — ${AuraColors.statusLabelForCompletion(sliderVal.toInt())}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Slider(value = sliderVal, onValueChange = { sliderVal = it }, valueRange = 0f..100f)
                        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Why partial / skipped?") }, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            db.habitDao().upsertLog(HabitLogEntity(habit.id, todayIso, sliderVal.toInt(), note))
                            AuraHomeWidget().updateAll(context)
                            seekModalHabit = null
                        }
                    }) { Text("Save") }
                }
            )
        }

        sanctuaryHabit?.let { habit ->
            var title by remember { mutableStateOf(habit.title) }
            var mini by remember { mutableStateOf(habit.miniVersion) }
            var mantra by remember { mutableStateOf(habit.mantra) }
            var notes by remember { mutableStateOf(habit.pinnedNotes) }
            var imgUrl by remember { mutableStateOf("") }
            val images = habit.visionBoardUris.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            ModalBottomSheet(onDismissRequest = { sanctuaryHabit = null }, containerColor = AuraColors.CloudBackground) {
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${habit.icon} Habit Sanctuary", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { scope.launch { db.habitDao().deleteHabit(habit); sanctuaryHabit = null; AuraHomeWidget().updateAll(context) } }) { Text("Delete", color = Color.Red) }
                    }
                    if (images.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(images) { url -> AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(120.dp).clip(RoundedCornerShape(20.dp))) }
                        }
                    }
                    Row {
                        OutlinedTextField(value = imgUrl, onValueChange = { imgUrl = it }, placeholder = { Text("Pinterest / Image URL") }, modifier = Modifier.weight(1f))
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = {
                            if (imgUrl.isNotBlank()) {
                                val updated = habit.copy(visionBoardUris = (images + imgUrl.trim()).joinToString(","))
                                scope.launch { db.habitDao().updateHabit(updated); sanctuaryHabit = updated; imgUrl = "" }
                            }
                        }) { Text("+") }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = mini, onValueChange = { mini = it }, label = { Text("Mini Version") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = mantra, onValueChange = { mantra = it }, label = { Text("Mantra") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Important Notes") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            db.habitDao().updateHabit(habit.copy(title = title, miniVersion = mini, mantra = mantra, pinnedNotes = notes))
                            sanctuaryHabit = null
                            AuraHomeWidget().updateAll(context)
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Save Changes") }
                }
            }
        }

        if (showAddHabitDialog) {
            var icon by remember { mutableStateOf("🌿") }
            var title by remember { mutableStateOf("") }
            var mini by remember { mutableStateOf("") }
            var freq by remember { mutableStateOf(HabitFrequency.DAILY) }
            AlertDialog(
                onDismissRequest = { showAddHabitDialog = false },
                title = { Text("New Habit") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = icon, onValueChange = { icon = it }, label = { Text("Icon") })
                        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Name (EN / עברית)") })
                        OutlinedTextField(value = mini, onValueChange = { mini = it }, label = { Text("Mini Version") })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = freq == HabitFrequency.DAILY, onClick = { freq = HabitFrequency.DAILY }, label = { Text("Daily") })
                            FilterChip(selected = freq == HabitFrequency.FLEXIBLE_WEEKLY, onClick = { freq = HabitFrequency.FLEXIBLE_WEEKLY }, label = { Text("Weekly") })
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (title.isNotBlank()) {
                            scope.launch {
                                db.habitDao().insertHabit(HabitEntity(title = title, icon = icon, miniVersion = mini.ifBlank { "1 minute" }, frequency = freq, mantra = "Growing every day."))
                                AuraHomeWidget().updateAll(context)
                                showAddHabitDialog = false
                            }
                        }
                    }) { Text("Create") }
                }
            )
        }
    }
}
 
