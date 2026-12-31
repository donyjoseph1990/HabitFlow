package com.dony.habitflow.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class HabitItem(
    val id: String,
    val title: String,
    val isBad: Boolean = false,
    val target: String = "Daily",
    val quitStart: String = ""
)

data class SavingEntry(
    val id: String,
    val amount: Double,
    val note: String,
    val date: String
)

data class DayLog(
    val doneIds: Set<String> = emptySet(),
    val avoidedIds: Set<String> = emptySet(),
    val exerciseMin: Int = 0,
    val exerciseType: String = "Walking",
    val skillMin: Int = 0,
    val savedAmount: Double = 0.0,
    val wakeHit: Boolean = false,
    val bedHit: Boolean = false
)

data class ReminderItem(
    val key: String,
    val label: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean,
    val habitId: String = ""
)

data class AppState(
    val userName: String = "Friend",
    val email: String = "",
    val passwordHash: String = "",
    val isGuest: Boolean = true,
    val currency: String = "INR",
    val themeMode: String = "system",
    val accent: String = "teal",
    val savingsGoal: Double = 50000.0,
    val skillName: String = "New Skill",
    val skillDailyGoalMin: Int = 30,
    val skillTotalMin: Int = 0,
    val bedtime: String = "23:00",
    val wakeTime: String = "06:30",
    val habits: List<HabitItem> = emptyList(),
    val savings: List<SavingEntry> = emptyList(),
    val logs: Map<String, DayLog> = emptyMap(),
    val reminders: List<ReminderItem> = emptyList()
)

fun todayIso(offsetDays: Int = 0): String {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, offsetDays)
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
}

fun daysBetween(startIso: String, endIso: String = todayIso()): Int {
    return runCatching {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val a = sdf.parse(startIso) ?: return 0
        val b = sdf.parse(endIso) ?: return 0
        ((b.time - a.time) / 86_400_000L).toInt().coerceAtLeast(0)
    }.getOrDefault(0)
}

fun currencySymbol(code: String): String = when (code) {
    "INR" -> "₹"
    "SAR" -> "SAR "
    "AED" -> "AED "
    "USD" -> "$"
    "EUR" -> "€"
    else -> "₹"
}

fun defaultAppState(): AppState {
    val today = todayIso()
    return AppState(
        habits = listOf(
            HabitItem("h_exercise", "Morning Exercise", false, "30 min"),
            HabitItem("h_skill", "Learn New Skill", false, "30 min"),
            HabitItem("h_savings", "Daily Savings", false, "Log today"),
            HabitItem("b_reels", "No Late Night Reels", true, "Stay clean", today)
        ),
        reminders = listOf(
            ReminderItem("wake", "Wake-up Check", 6, 30, true),
            ReminderItem("exercise", "Morning Exercise", 6, 45, true, "h_exercise"),
            ReminderItem("skill", "Skill Practice", 20, 0, true, "h_skill"),
            ReminderItem("savings", "Daily Savings", 21, 0, true, "h_savings"),
            ReminderItem("sleep", "Sleep Wind-Down", 22, 30, true),
            ReminderItem("recap", "Evening Recap", 21, 30, true)
        )
    )
}

object HabitStore {
    private const val PREF = "habitflow_store"
    private const val KEY_JSON = "state_json"

    fun load(context: Context): AppState {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_JSON, null)
            ?: return defaultAppState()
        return runCatching { fromJson(JSONObject(raw)) }.getOrElse { defaultAppState() }
    }

    fun save(context: Context, state: AppState) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_JSON, toJson(state).toString())
            .apply()
    }

    fun toJson(s: AppState): JSONObject {
        val j = JSONObject()
        j.put("userName", s.userName)
        j.put("email", s.email)
        j.put("passwordHash", s.passwordHash)
        j.put("isGuest", s.isGuest)
        j.put("currency", s.currency)
        j.put("themeMode", s.themeMode)
        j.put("accent", s.accent)
        j.put("savingsGoal", s.savingsGoal)
        j.put("skillName", s.skillName)
        j.put("skillDailyGoalMin", s.skillDailyGoalMin)
        j.put("skillTotalMin", s.skillTotalMin)
        j.put("bedtime", s.bedtime)
        j.put("wakeTime", s.wakeTime)

        val hArr = JSONArray()
        s.habits.forEach {
            hArr.put(JSONObject().apply {
                put("id", it.id); put("title", it.title); put("isBad", it.isBad)
                put("target", it.target); put("quitStart", it.quitStart)
            })
        }
        j.put("habits", hArr)

        val sArr = JSONArray()
        s.savings.forEach {
            sArr.put(JSONObject().apply {
                put("id", it.id); put("amount", it.amount); put("note", it.note); put("date", it.date)
            })
        }
        j.put("savings", sArr)

        val lObj = JSONObject()
        s.logs.forEach { (k, v) ->
            lObj.put(k, JSONObject().apply {
                put("doneIds", JSONArray(v.doneIds.toList()))
                put("avoidedIds", JSONArray(v.avoidedIds.toList()))
                put("exerciseMin", v.exerciseMin)
                put("exerciseType", v.exerciseType)
                put("skillMin", v.skillMin)
                put("savedAmount", v.savedAmount)
                put("wakeHit", v.wakeHit)
                put("bedHit", v.bedHit)
            })
        }
        j.put("logs", lObj)

        val rArr = JSONArray()
        s.reminders.forEach {
            rArr.put(JSONObject().apply {
                put("key", it.key); put("label", it.label); put("hour", it.hour)
                put("minute", it.minute); put("enabled", it.enabled); put("habitId", it.habitId)
            })
        }
        j.put("reminders", rArr)
        return j
    }

    private fun fromJson(j: JSONObject): AppState {
        val def = defaultAppState()
        val habits = mutableListOf<HabitItem>()
        j.optJSONArray("habits")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                habits.add(HabitItem(o.getString("id"), o.getString("title"), o.optBoolean("isBad"), o.optString("target", "Daily"), o.optString("quitStart", todayIso())))
            }
        }
        val savings = mutableListOf<SavingEntry>()
        j.optJSONArray("savings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                savings.add(SavingEntry(o.getString("id"), o.optDouble("amount", 0.0), o.optString("note", "Saved"), o.optString("date", todayIso())))
            }
        }
        val logs = mutableMapOf<String, DayLog>()
        j.optJSONObject("logs")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = obj.optJSONObject(k) ?: continue
                val dSet = mutableSetOf<String>()
                o.optJSONArray("doneIds")?.let { a -> for (i in 0 until a.length()) dSet.add(a.getString(i)) }
                val aSet = mutableSetOf<String>()
                o.optJSONArray("avoidedIds")?.let { a -> for (i in 0 until a.length()) aSet.add(a.getString(i)) }
                logs[k] = DayLog(
                    doneIds = dSet,
                    avoidedIds = aSet,
                    exerciseMin = o.optInt("exerciseMin", 0),
                    exerciseType = o.optString("exerciseType", "Walking"),
                    skillMin = o.optInt("skillMin", 0),
                    savedAmount = o.optDouble("savedAmount", 0.0),
                    wakeHit = o.optBoolean("wakeHit", false),
                    bedHit = o.optBoolean("bedHit", false)
                )
            }
        }
        val rems = mutableListOf<ReminderItem>()
        j.optJSONArray("reminders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                rems.add(ReminderItem(o.getString("key"), o.getString("label"), o.optInt("hour", 9), o.optInt("minute", 0), o.optBoolean("enabled", true), o.optString("habitId", "")))
            }
        }
        return AppState(
            userName = j.optString("userName", def.userName),
            email = j.optString("email", ""),
            passwordHash = j.optString("passwordHash", ""),
            isGuest = j.optBoolean("isGuest", true),
            currency = j.optString("currency", "INR"),
            themeMode = j.optString("themeMode", "system"),
            accent = j.optString("accent", "teal"),
            savingsGoal = j.optDouble("savingsGoal", 50000.0),
            skillName = j.optString("skillName", "New Skill"),
            skillDailyGoalMin = j.optInt("skillDailyGoalMin", 30),
            skillTotalMin = j.optInt("skillTotalMin", 0),
            bedtime = j.optString("bedtime", "23:00"),
            wakeTime = j.optString("wakeTime", "06:30"),
            habits = if (habits.isEmpty() && !j.has("habits")) def.habits else habits,
            savings = savings,
            logs = logs,
            reminders = if (rems.isEmpty()) def.reminders else rems
        )
    }

    fun markHabitDoneToday(context: Context, habitId: String) {
        if (habitId.isBlank()) return
        val s = load(context)
        val today = todayIso()
        val cur = s.logs[today] ?: DayLog()
        save(context, s.copy(logs = s.logs + (today to cur.copy(doneIds = cur.doneIds + habitId))))
    }
}
