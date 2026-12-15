package com.bunker.urltest

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Rolling 24-hour history stored locally on the device. */
object AvailabilityHistoryStore {
    private const val PREFS = "availability_history"
    private const val KEY_DATA = "samples"
    private const val WINDOW_MS = 24L * 60L * 60L * 1000L
    private const val MAX_SAMPLES_PER_SERVICE = 600
    private val lock = Any()

    data class Stats(
        val id: String,
        val title: String,
        val checks: Int,
        val availablePercent: Double,
        val latestAvailable: Boolean,
        val hourly: String
    )

    fun record(context: Context, results: List<CheckResult>) {
        if (results.isEmpty()) return
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val root = try { JSONObject(prefs.getString(KEY_DATA, "{}") ?: "{}") }
                catch (_: Exception) { JSONObject() }
            val now = System.currentTimeMillis()
            val cutoff = now - WINDOW_MS

            results.forEach { result ->
                val samples = root.optJSONArray(result.id) ?: JSONArray()
                val kept = JSONArray()
                for (i in 0 until samples.length()) {
                    val item = samples.optJSONObject(i) ?: continue
                    if (item.optLong("at") >= cutoff) kept.put(item)
                }
                val last = kept.optJSONObject(kept.length() - 1)
                // Prevent duplicate samples if foreground and background briefly overlap.
                if (last == null || now - last.optLong("at") >= 5_000L) {
                    kept.put(JSONObject()
                        .put("at", now)
                        .put("available", result.available)
                        .put("title", result.title))
                }
                val trimmed = JSONArray()
                val start = (kept.length() - MAX_SAMPLES_PER_SERVICE).coerceAtLeast(0)
                for (i in start until kept.length()) trimmed.put(kept.getJSONObject(i))
                root.put(result.id, trimmed)
            }
            prefs.edit().putString(KEY_DATA, root.toString()).apply()
        }
    }

    fun buildReport(context: Context): String {
        val stats = getStats(context)
        if (stats.isEmpty()) {
            return "История пока пустая.\nВключи мониторинг — результаты начнут сохраняться автоматически."
        }
        return buildString {
            append("Период: последние 24 часа\n")
            append("Хранение: только на этом устройстве\n\n")
            stats.forEachIndexed { index, item ->
                if (index > 0) append("\n")
                append(if (item.latestAvailable) "🟢 " else "🔴 ")
                append(item.title).append('\n')
                append("Доступность: ")
                append(String.format(Locale.getDefault(), "%.1f%%", item.availablePercent))
                append("  •  Проверок: ").append(item.checks).append('\n')
                append("Сейчас: ").append(if (item.latestAvailable) "ДОСТУПЕН" else "НЕТ ДОСТУПА").append('\n')
                append("По часам: ").append(item.hourly)
            }
            append("\n\nШкала: █ 100%  ▓ ≥75%  ▒ ≥50%  ░ ниже 50%  × 0%  · нет данных")
        }
    }

    fun getStats(context: Context): List<Stats> {
        synchronized(lock) {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_DATA, "{}") ?: "{}"
            val root = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            val now = System.currentTimeMillis()
            val cutoff = now - WINDOW_MS
            val output = mutableListOf<Stats>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val samples = root.optJSONArray(id) ?: continue
                val recent = mutableListOf<JSONObject>()
                for (i in 0 until samples.length()) {
                    val item = samples.optJSONObject(i) ?: continue
                    if (item.optLong("at") in cutoff..now) recent.add(item)
                }
                if (recent.isEmpty()) continue

                val successes = recent.count { it.optBoolean("available") }
                val latest = recent.maxByOrNull { it.optLong("at") } ?: continue
                val hourly = buildString {
                    for (bucket in 23 downTo 0) {
                        val from = now - (bucket + 1L) * 60L * 60L * 1000L
                        val to = now - bucket.toLong() * 60L * 60L * 1000L
                        val values = recent.filter { it.optLong("at") in (from until to) }
                        if (values.isEmpty()) append('·') else {
                            val percent = values.count { it.optBoolean("available") }.toDouble() / values.size
                            append(when {
                                percent >= 0.999 -> '█'
                                percent >= 0.75 -> '▓'
                                percent >= 0.50 -> '▒'
                                percent > 0.0 -> '░'
                                else -> '×'
                            })
                        }
                    }
                }
                output.add(Stats(
                    id = id,
                    title = latest.optString("title", id),
                    checks = recent.size,
                    availablePercent = successes.toDouble() * 100.0 / recent.size,
                    latestAvailable = latest.optBoolean("available"),
                    hourly = hourly
                ))
            }
            return output.sortedBy { it.title.lowercase(Locale.ROOT) }
        }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_DATA).apply()
    }
}
