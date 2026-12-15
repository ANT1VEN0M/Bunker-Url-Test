package com.bunker.urltest

data class CheckResult(
    val id: String,
    val title: String,
    val latencyMs: Long?,
    val httpCode: Int?
) {
    // A successful TCP/TLS connection is not enough: client and server errors
    // must remain unavailable instead of being reported as a working service.
    val available: Boolean
        get() = httpCode != null && httpCode in 200..399

    val label: String
        get() = when {
            httpCode == null -> "НЕТ ДОСТУПА"
            available -> latencyMs?.let { "$it ms • HTTP $httpCode" } ?: "HTTP $httpCode"
            else -> latencyMs?.let { "HTTP $httpCode • $it ms" } ?: "HTTP $httpCode"
        }
}
