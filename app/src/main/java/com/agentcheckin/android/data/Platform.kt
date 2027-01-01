package com.agentcheckin.android.data

enum class Platform(
    val displayName: String,
    val storageKey: String,
    val defaultTime: String
) {
    WORKBUDDY("WorkBuddy", "workbuddy", "09:00"),
    QODER("Qoder", "qoder", "10:05"),
    DOUBAO("豆包", "doubao", "09:30")
}
