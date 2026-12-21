package com.bunker.urltest

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume

data class ReleaseUpdate(
    val version: String,
    val releaseUrl: String,
    val notes: String
)

object ReleaseUpdateChecker {
    private const val PREFS = "release_update_cache"
    private const val KEY_CACHE = "cache"
    private const val KEY_DISMISSED = "dismissed_version"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    private val releaseUrls = listOf(
        "https://api.github.com/repos/ANT1VEN0M/Bunker-Url-Test/releases/latest",
        "https://ghfast.top/https://api.github.com/repos/ANT1VEN0M/Bunker-Url-Test/releases/latest",
        "https://ghproxy.net/https://api.github.com/repos/ANT1VEN0M/Bunker-Url-Test/releases/latest"
    )

    fun dismiss(context: Context, version: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DISMISSED, version)
            .apply()
    }

    suspend fun check(context: Context): ReleaseUpdate? = withContext(Dispatchers.IO) {
        val current = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val cached = readCache(prefs)
        if (cached != null && now - cached.checkedAt in 0..CACHE_TTL_MS) {
            return@withContext buildUpdate(prefs, current, cached)
        }

        for (releaseEndpoint in releaseUrls) {
            val release = fetchJson(releaseEndpoint) ?: continue
            val latest = release.optString("tag_name").removePrefix("v").trim()
            if (latest.isBlank()) continue

            val assets = release.optJSONArray("assets")
            var apkUrl = ""
            if (assets != null) {
                for (index in 0 until assets.length()) {
                    val asset = assets.optJSONObject(index) ?: continue
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                        apkUrl = url
                        break
                    }
                }
            }
            val downloadUrl = when {
                apkUrl.startsWith("https://github.com/") -> "https://ghfast.top/$apkUrl"
                apkUrl.isNotBlank() -> apkUrl
                else -> release.optString("html_url").ifBlank {
                    "https://github.com/ANT1VEN0M/Bunker-Url-Test/releases/latest"
                }
            }
            val entry = CachedUpdate(now, latest, downloadUrl, release.optString("body"))
            writeCache(prefs, entry)
            return@withContext buildUpdate(prefs, current, entry)
        }

        // Offline fallback: show a previously cached update if one is still relevant.
        if (cached != null) buildUpdate(prefs, current, cached) else null
    }

    private fun buildUpdate(
        prefs: android.content.SharedPreferences,
        current: String,
        cached: CachedUpdate
    ): ReleaseUpdate? {
        if (cached.latest.isBlank() || !isNewer(cached.latest, current)) return null
        if (prefs.getString(KEY_DISMISSED, null) == cached.latest) return null
        return ReleaseUpdate(cached.latest, cached.url, cached.notes)
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val currentParts = current.split(".").map { it.toIntOrNull() ?: 0 }
        val latestParts = latest.split(".").map { it.toIntOrNull() ?: 0 }
        return (0 until maxOf(currentParts.size, latestParts.size)).firstNotNullOfOrNull { index ->
            val a = latestParts.getOrElse(index) { 0 }
            val b = currentParts.getOrElse(index) { 0 }
            if (a == b) null else a > b
        } ?: false
    }

    private data class CachedUpdate(
        val checkedAt: Long,
        val latest: String,
        val url: String,
        val notes: String
    )

    private fun readCache(prefs: android.content.SharedPreferences): CachedUpdate? {
        val raw = prefs.getString(KEY_CACHE, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            CachedUpdate(
                checkedAt = obj.optLong("checkedAt", 0L),
                latest = obj.optString("latest"),
                url = obj.optString("url"),
                notes = obj.optString("notes")
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(prefs: android.content.SharedPreferences, entry: CachedUpdate) {
        val obj = JSONObject()
            .put("checkedAt", entry.checkedAt)
            .put("latest", entry.latest)
            .put("url", entry.url)
            .put("notes", entry.notes)
        prefs.edit().putString(KEY_CACHE, obj.toString()).apply()
    }

    private suspend fun fetchJson(url: String): JSONObject? = suspendCancellableCoroutine { cont ->
        val request = try {
            Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Bunker-URL-Test-Android")
                .get()
                .build()
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val call = HttpClients.update.newCall(request)
        cont.invokeOnCancellation {
            try {
                call.cancel()
            } catch (_: Exception) {
            }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val json = try {
                    response.use { resp ->
                        if (resp.code != 200) null else {
                            val body = resp.body?.byteStream()
                            val text = body?.use { stream ->
                                val out = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(16 * 1024)
                                var total = 0
                                while (true) {
                                    val read = stream.read(buffer)
                                    if (read < 0) break
                                    total += read
                                    if (total > MAX_RESPONSE_BYTES) break
                                    out.write(buffer, 0, read)
                                }
                                String(out.toByteArray(), Charsets.UTF_8)
                            }.orEmpty()
                            if (text.isBlank()) null else JSONObject(text)
                        }
                    }
                } catch (_: Exception) {
                    null
                }
                if (cont.isActive) cont.resume(json)
            }
        })
    }
}
