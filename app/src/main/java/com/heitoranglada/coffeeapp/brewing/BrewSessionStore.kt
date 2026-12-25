package com.heitoranglada.coffeeapp.brewing

import android.content.Context
import android.os.SystemClock
import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.PourCodec
import org.json.JSONArray
import org.json.JSONObject

/** Guarda o preparo em andamento em disco. */
class BrewSessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("brew_session", Context.MODE_PRIVATE)

    fun save(s: BrewSession?) {
        if (s == null) {
            prefs.edit().clear().apply()
            return
        }
        val json = JSONObject()
            // O relógio interno zera quando o celular reinicia; guarda a hora de verdade.
            .put("startedWall", System.currentTimeMillis() - (SystemClock.elapsedRealtime() - s.startedAt))
            .put("recipeId", s.recipeId)
            .put("dose", s.dose)
            .put("title", s.title)
            .put("method", s.method.name)
            .put("steps", PourCodec.encode(s.steps))
            .put("target", s.targetSeconds)
            .put("yield", s.yieldGrams)
            .put("windowMin", s.windowMin)
            .put("windowMax", s.windowMax)
            .put("marks", PourCodec.encode(s.marks))
            .put("holds", JSONArray(s.holds))
            .put("stoppedMs", s.stoppedMs)
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    fun load(): BrewSession? = runCatching {
        val o = JSONObject(prefs.getString(KEY, null) ?: return null)
        val age = System.currentTimeMillis() - o.getLong("startedWall")
        // Preparo esquecido há muito tempo não volta.
        if (age !in 0..MAX_AGE_MS) return null
        val holds = o.getJSONArray("holds")
        BrewSession(
            startedAt = SystemClock.elapsedRealtime() - age,
            recipeId = o.getLong("recipeId"),
            dose = o.double("dose"),
            title = o.getString("title"),
            method = BrewMethod.valueOf(o.getString("method")),
            steps = PourCodec.decode(o.getString("steps")),
            targetSeconds = o.int("target"),
            yieldGrams = o.double("yield"),
            windowMin = o.int("windowMin"),
            windowMax = o.int("windowMax"),
            marks = PourCodec.decode(o.getString("marks")),
            holds = List(holds.length()) { holds.getInt(it) },
            stoppedMs = if (o.has("stoppedMs")) o.getLong("stoppedMs") else null,
        )
    }.getOrNull()

    private fun JSONObject.int(key: String): Int? = if (has(key)) getInt(key) else null
    private fun JSONObject.double(key: String): Double? = if (has(key)) getDouble(key) else null

    private companion object {
        const val KEY = "session"
        const val MAX_AGE_MS = 60 * 60 * 1000L
    }
}
