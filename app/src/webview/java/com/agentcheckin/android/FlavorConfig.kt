package com.agentcheckin.android

object FlavorConfig {
    const val IS_NO_WEBVIEW = false
    const val APP_TITLE = "Agent 签到"
    const val INTRO_TAGLINE = "Web 登录  ·  本机加密  ·  WorkBuddy + Qoder + 豆包"
    const val CARD_LOGIN_HINT = "点击下方按钮完成网页登录"
    const val STORAGE_FALLBACK_HINT = "建议更新系统 WebView 后重新登录。"
    const val DISCLAIMER =
        "本应用是非官方个人工具，仅用于你自己账号的每日签到。\n\n" +
            "它会在内置网页中完成官方登录，并在本机加密保存令牌或网页会话 Cookie；" +
            "不会上传到第三方服务器。自动化操作可能违反平台服务条款，存在账号受限、临时风控或签到失败的风险。\n\n" +
            "请勿用于多账号、代签、批量注册或其他超出个人账号范围的用途。继续即表示你已知晓并自行承担风险。"
}
