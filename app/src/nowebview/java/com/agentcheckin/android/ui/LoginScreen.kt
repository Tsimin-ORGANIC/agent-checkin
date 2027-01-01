package com.agentcheckin.android.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.agentcheckin.android.data.LoginState
import com.agentcheckin.android.data.Platform

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    login: LoginState,
    onClose: () -> Unit,
    onPageReady: (String) -> Unit,
    onJsResult: (String) -> Unit,
    onQoderContinue: () -> Unit,
    onSubmitManualPat: (String) -> Unit,
    onSubmitDoubaoCookie: (String) -> Unit
) {
    val context = LocalContext.current
    var launchedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var launchError by remember { mutableStateOf<String?>(null) }
    var credentialInput by rememberSaveable(login.platform) { mutableStateOf("") }

    fun openBrowser(url: String) {
        if (url.isBlank()) return
        try {
            val intent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            intent.launchUrl(context, Uri.parse(url))
            launchError = null
        } catch (error: Exception) {
            launchError = "无法打开系统浏览器：${error.message ?: "请检查是否安装了浏览器"}"
        }
    }

    LaunchedEffect(login.platform, login.url) {
        if (login.platform == Platform.WORKBUDDY &&
            login.url.isNotBlank() &&
            login.url != launchedUrl
        ) {
            launchedUrl = login.url
            openBrowser(login.url)
        }
    }

    BackHandler(onBack = onClose)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "${login.platform.displayName} 登录",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when (login.platform) {
                                Platform.WORKBUDDY -> "系统浏览器授权"
                                Platform.QODER -> "手动填写 Personal Access Token"
                                Platform.DOUBAO -> "手动粘贴网页会话 Cookie"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "关闭")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StatusCard(login = login, extraError = launchError)

            when (login.platform) {
                Platform.WORKBUDDY -> WorkBuddyBrowserLogin(
                    login = login,
                    onOpenBrowser = { openBrowser(login.url) }
                )

                Platform.QODER -> ManualSecretLogin(
                    login = login,
                    value = credentialInput,
                    onValueChange = { credentialInput = it },
                    onSubmit = { onSubmitManualPat(credentialInput.trim()) },
                    title = "填写 Qoder PAT",
                    description = "无 WebView 版本不会打开 Qoder 登录页。请在 Qoder 客户端或网页的账号设置中创建 Personal Access Token（以 pt- 开头），然后粘贴到下方。App 会验证令牌并立即签到，之后按北京时间自动签到。",
                    fieldLabel = "Personal Access Token",
                    placeholder = "pt-...",
                    singleLine = true,
                    submitLabel = "验证并签到"
                )

                Platform.DOUBAO -> ManualSecretLogin(
                    login = login,
                    value = credentialInput,
                    onValueChange = { credentialInput = it },
                    onSubmit = { onSubmitDoubaoCookie(credentialInput.trim()) },
                    title = "粘贴豆包网页会话 Cookie",
                    description = "无 WebView 版本不会打开豆包登录页。请先在浏览器中登录 doubao.com，打开开发者工具 → Network，选择任意 www.doubao.com 请求，复制请求头里的 Cookie 后粘贴到下方。需要包含 sessionid 等会话字段，可带 Cookie: 前缀。\n\n仅支持个人账号，工作版/企业账号可能没有每日签到活动；Cookie 通常约 30 天后失效，需要重新获取。",
                    fieldLabel = "Cookie 请求头",
                    placeholder = "sessionid=...; sessionid_ss=...; ...",
                    singleLine = false,
                    submitLabel = "验证并签到"
                )
            }

            Text(
                text = "凭据只保存在本机加密存储中，不会上传到第三方服务器。非官方个人工具，请仅用于自己的账号。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusCard(
    login: LoginState,
    extraError: String?
) {
    val text = extraError ?: login.status
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (login.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (extraError != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun WorkBuddyBrowserLogin(
    login: LoginState,
    onOpenBrowser: () -> Unit
) {
    val ended = login.status.contains("超时") ||
        login.status.contains("失败") ||
        login.status.contains("出错")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "通过系统浏览器完成授权",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "点击下方按钮后，系统浏览器会打开 WorkBuddy 官方授权页。完成登录和授权后返回本应用，App 会自动检测结果并签到。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "本版本不使用内置 WebView；等待授权最长约 3 分钟，超时或失败后请关闭此页重新开始。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onOpenBrowser,
                enabled = login.url.isNotBlank() && !login.busy && !ended,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    when {
                        login.busy || login.url.isBlank() -> "正在获取授权链接..."
                        ended -> "请关闭后重试"
                        else -> "打开浏览器授权"
                    }
                )
            }
        }
    }
}

@Composable
private fun ManualSecretLogin(
    login: LoginState,
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    title: String,
    description: String,
    fieldLabel: String,
    placeholder: String,
    singleLine: Boolean,
    submitLabel: String
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(fieldLabel) },
                placeholder = { Text(placeholder) },
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 4,
                maxLines = if (singleLine) 1 else 8,
                enabled = !login.busy,
                visualTransformation = if (visible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = if (visible) {
                    KeyboardOptions(keyboardType = KeyboardType.Text)
                } else {
                    KeyboardOptions(keyboardType = KeyboardType.Password)
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { visible = !visible }) {
                    Text(if (visible) "隐藏凭据" else "显示凭据")
                }
            }
            Button(
                onClick = onSubmit,
                enabled = !login.busy && value.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (login.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (login.busy) "正在验证..." else submitLabel)
            }
        }
    }
}
