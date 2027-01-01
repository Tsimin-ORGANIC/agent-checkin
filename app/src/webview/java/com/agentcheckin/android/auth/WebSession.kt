package com.agentcheckin.android.auth

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WebSession {
    suspend fun cookieFor(urls: List<String>): String? = withContext(Dispatchers.Main.immediate) {
        val manager = CookieManager.getInstance()
        manager.flush()
        val pairs = LinkedHashMap<String, String>()
        for (url in urls) {
            val raw = manager.getCookie(url) ?: continue
            for (part in raw.split(";")) {
                val trimmed = part.trim()
                if (trimmed.isEmpty() || !trimmed.contains("=")) continue
                val name = trimmed.substringBefore("=").trim()
                val value = trimmed.substringAfter("=", "").trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    pairs[name] = value
                }
            }
        }
        if (pairs.isEmpty()) {
            null
        } else {
            pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }

    fun clearCookies() {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }
}
