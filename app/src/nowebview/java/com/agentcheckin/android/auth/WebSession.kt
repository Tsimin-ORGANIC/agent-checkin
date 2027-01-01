package com.agentcheckin.android.auth

@Suppress("UNUSED_PARAMETER")
object WebSession {
    suspend fun cookieFor(urls: List<String>): String? = null

    fun clearCookies() = Unit
}
