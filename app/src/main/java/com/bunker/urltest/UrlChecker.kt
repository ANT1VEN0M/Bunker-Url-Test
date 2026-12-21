package com.bunker.urltest

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

object UrlChecker {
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
                        check(target)
                    } ?: CheckResult(target.first, target.second, null, null)
                }
            }
        }.awaitAll()
    }

    suspend fun check(t: Triple<String, String, String>): CheckResult =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { cont ->
                val startTime = System.nanoTime()
                val request = try {
                    Request.Builder()
                        .url(t.third)
                        .header("User-Agent", "Bunker-URL-Test/1.1.10 (Android)")
                        .header("Connection", "close")
                        .header("Accept", "*/*")
                        .get()
                        .build()
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(CheckResult(t.first, t.second, null, null))
                    return@suspendCancellableCoroutine
                }

                val call = HttpClients.probe.newCall(request)
                cont.invokeOnCancellation {
                    try {
                        call.cancel()
                    } catch (_: Exception) {
                    }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) {
                            cont.resume(CheckResult(t.first, t.second, null, null))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val latencyMs = (System.nanoTime() - startTime) / 1_000_000
                        val code = response.code
                        try {
                            response.close()
                        } catch (_: Exception) {
                        }
                        if (cont.isActive) {
                            cont.resume(CheckResult(t.first, t.second, latencyMs, code))
                        }
                    }
                })
            }
        }
}
