package com.bunker.urltest

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

object UrlChecker {
    private const val CONNECT_TIMEOUT_MS = 2500
    private const val READ_TIMEOUT_MS = 2500
    private const val MAX_PARALLEL_CHECKS = 6

    private val builtInTargets: List<Triple<String, String, String>> = listOf(
        Triple("google", "Google", "https://www.google.com/generate_204"),
        Triple("telegram", "Telegram", "https://t.me"),
        Triple("instagram", "Instagram", "https://www.instagram.com/"),
        Triple("youtube", "YouTube", "https://www.youtube.com/generate_204"),
        Triple("cloudflare", "Cloudflare", "https://cp.cloudflare.com/generate_204"),
        Triple("gstatic", "Gstatic", "https://connectivitycheck.gstatic.com/generate_204"),
        Triple("firefox_portal", "Firefox", "https://detectportal.firefox.com/canonical.html")
    )

    fun targets(context: Context): List<Triple<String, String, String>> {
        val custom = CustomServiceStore.getAll(context).map {
            Triple("custom_${it.id}", it.name, it.url)
        }
        val hidden = CustomServiceStore.hiddenBuiltIns(context)
        val visibleBuiltIns = builtInTargets.filterNot { hidden.contains(it.first) }
        return visibleBuiltIns + custom
    }

    /**
     * Checks targets with a small concurrency limit so a large custom list
     * cannot create hundreds of simultaneous sockets.
     */
    suspend fun checkAll(
        targets: List<Triple<String, String, String>>,
        timeoutMs: Long = 3200L
    ): List<CheckResult> = coroutineScope {
        val semaphore = Semaphore(MAX_PARALLEL_CHECKS)
        targets.map { target ->
            async {
                semaphore.withPermit {
                    withTimeoutOrNull(timeoutMs) {
                        withContext(Dispatchers.IO) { check(target) }
                    } ?: CheckResult(target.first, target.second, null, null)
                }
            }
        }.awaitAll()
    }

    fun check(t: Triple<String, String, String>): CheckResult {
        var conn: HttpURLConnection? = null
        return try {
            val startTime = System.nanoTime()
            conn = (URL(t.third).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", "Bunker-URL-Test/1.1.7 (Android)")
                setRequestProperty("Connection", "close")
                setRequestProperty("Accept", "*/*")
            }

            val responseCode = conn.responseCode
            val latencyMs = (System.nanoTime() - startTime) / 1_000_000
            CheckResult(t.first, t.second, latencyMs, responseCode)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CheckResult(t.first, t.second, null, null)
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
