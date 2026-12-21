package com.bunker.urltest

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object CustomServiceStore {
    private const val PREFS = "custom_services"
    private const val KEY_ITEMS = "items"
    private const val KEY_HIDDEN_BUILT_INS = "hidden_built_ins"

    fun hiddenBuiltIns(context: Context): Set<String> {
        val stringSet = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_HIDDEN_BUILT_INS, emptySet())
        return stringSet?.toSet() ?: emptySet()
    }

    fun hideBuiltIn(context: Context, id: String) {
        val hidden = hiddenBuiltIns(context).toMutableSet()
        hidden.add(id)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_HIDDEN_BUILT_INS, hidden)
            .apply()
    }

    fun restoreBuiltIns(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ITEMS)
            .remove(KEY_HIDDEN_BUILT_INS)
            .apply()
        context.getSharedPreferences("custom_service", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    fun replaceBuiltIn(context: Context, builtInId: String, name: String, url: String): Boolean {
        if (name.isBlank() || !isValidUrl(url)) return false
        if (findDuplicate(context, name, url) != null) return false
        hideBuiltIn(context, builtInId)
        add(context, name, url)
        return true
    }

    fun getAll(context: Context): List<CustomService> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null) ?: return emptyList()
        val list = mutableListOf<CustomService>()
        return try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    CustomService(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        url = obj.getString("url")
                    )
                )
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun add(context: Context, name: String, url: String): CustomService? {
        if (name.isBlank() || !isValidUrl(url)) return null
        if (findDuplicate(context, name, url) != null) return null
        val service = CustomService(
            id = UUID.randomUUID().toString().take(8),
            name = name.trim(),
            url = normalizeUrl(url)
        )
        val list = getAll(context).toMutableList()
        list.add(service)
        save(context, list)
        return service
    }

    fun update(context: Context, id: String, name: String, url: String): Boolean {
        if (name.isBlank() || !isValidUrl(url)) return false
        if (findDuplicate(context, name, url, excludeId = id) != null) return false
        val existing = getAll(context)
        if (existing.none { it.id == id }) return false
        val list = existing.map {
            if (it.id == id) it.copy(name = name.trim(), url = normalizeUrl(url)) else it
        }
        save(context, list)
        return true
    }

    private fun findDuplicate(context: Context, name: String, url: String, excludeId: String? = null): CustomService? {
        val normalizedName = name.trim()
        val normalizedUrl = normalizeUrl(url)
        return getAll(context).firstOrNull { service ->
            service.id != excludeId && (
                service.name.equals(normalizedName, ignoreCase = true) ||
                    service.url.equals(normalizedUrl, ignoreCase = true)
            )
        }
    }

    fun remove(context: Context, id: String) {
        val list = getAll(context).filterNot { it.id == id }
        save(context, list)
    }

    fun exportText(context: Context): String =
        getAll(context).joinToString("\n") { "${it.name}\t${it.url}" }

    fun importText(context: Context, text: String): Int {
        var added = 0
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isBlank() || line.startsWith("#")) return@forEach
            val parts = line.split('\t', limit = 2)
            val rawUrl = (if (parts.size == 2) parts[1] else parts[0]).trim()
            if (rawUrl.isBlank()) return@forEach
            val name = if (parts.size == 2 && parts[0].isNotBlank()) {
                parts[0].trim()
            } else {
                runCatching { Uri.parse(normalizeUrl(rawUrl)).host }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: rawUrl
            }
            if (add(context, name.take(60), rawUrl) != null) added++
        }
        return added
    }

    private fun save(context: Context, services: List<CustomService>) {
        val arr = JSONArray()
        services.forEach { service ->
            arr.put(
                JSONObject()
                    .put("id", service.id)
                    .put("name", service.name)
                    .put("url", service.url)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }

    fun isValidUrl(value: String): Boolean {
        return try {
            val uri = Uri.parse(normalizeUrl(value))
            val scheme = uri.scheme
            val port = uri.port
            val portValid = port == -1 || port in 1..65535
            (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank() && portValid
        } catch (_: Throwable) {
            false
        }
    }

    fun normalizeUrl(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }
}
