package com.agentcheckin.android

object FlavorConfig {
    const val IS_NO_WEBVIEW = true
    const val APP_TITLE = "Agent 签到（无 WebView）"
    const val INTRO_TAGLINE = "系统浏览器 / 手动凭据  ·  本机加密  ·  WorkBuddy + Qoder + 豆包"
    const val CARD_LOGIN_HINT = "点击下方按钮配置登录"
    const val STORAGE_FALLBACK_HINT = "建议检查系统安全设置后重试。"
    const val DISCLAIMER =
        "本应用是无 WebView 版本的非官方个人工具，仅用于你自己账号的每日签到。\n\n" +
            "WorkBuddy 通过系统浏览器完成官方授权，Qoder 由你手动填写 Personal Access Token，" +
            "豆包由你手动粘贴网页会话 Cookie；凭据仅保存在本机加密存储中，不会上传到第三方服务器。" +
            "自动化操作可能违反平台服务条款，存在账号受限、临时风控或签到失败的风险。\n\n" +
            "请勿用于多账号、代签、批量注册或其他超出个人账号范围的用途。继续即表示你已知晓并自行承担风险。"
}
