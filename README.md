# Agent 签到

一个面向 Android 15 的非官方个人签到工具，支持 **WorkBuddy**、**Qoder** 和 **豆包**。项目同时构建两个可并存的 APK：

| 版本 | 说明 | applicationId |
| --- | --- | --- |
| **WebView 版** | 在应用内置 WebView 中完成三个平台的官方网页登录 | `com.agentcheckin.android` |
| **无 WebView 版** | 不使用内置 WebView；WorkBuddy 改用系统浏览器 / Custom Tabs 授权，Qoder 手动填写 PAT，豆包手动粘贴 Cookie | `com.agentcheckin.android.nowebview` |

两个版本共用同一套签到逻辑、定时调度、加密存储和界面：

- 登录成功后立即执行一次当日签到。
- 之后通过 WorkManager 按北京时间自动签到，打开 App 时也会补签。
- 凭证和网页会话只保存在本机；优先使用 Android Keystore 加密存储。
- 日志中的 JWT、PAT、Cookie 等敏感内容会被脱敏。

> 本项目不提供账号、不托管服务端，也不会把凭证上传到第三方服务器。自动化操作可能违反平台服务条款，存在账号受限、临时风控或签到失败的风险，请只用于自己的账号。

## 构建方式：GitHub Actions

项目不需要在本地安装 Android SDK，APK 由 GitHub Actions 构建。

### 1. 创建 GitHub 仓库并上传项目

在 GitHub 新建一个空仓库，然后在本目录执行：

```bash
git init
git add .
git commit -m "Initial Android check-in app"
git branch -M main
git remote add origin https://github.com/<你的用户名>/<仓库名>.git
git push -u origin main
```

推送后打开仓库的 **Actions** 页面，等待 `Build Android APK` 完成。

### 2. 下载 APK

构建完成后，在对应运行记录的 **Artifacts** 中下载：

- `agent-checkin-webview-debug`：WebView 版，使用 Android 调试签名，可直接安装。
- `agent-checkin-nowebview-debug`：无 WebView 版，使用 Android 调试签名，可直接安装。
- `agent-checkin-webview-release`：只有配置了签名密钥时才会生成。
- `agent-checkin-nowebview-release`：只有配置了签名密钥时才会生成。

两个版本使用不同的 `applicationId`，可以同时安装在同一台设备上。本仓库的 **Releases** 页面也会提供 `agent-checkin-webview-debug.apk` 和 `agent-checkin-nowebview-debug.apk`。Debug APK 每次在全新 CI 环境中使用临时调试签名，升级时可能需要先卸载旧包；长期使用建议配置固定的 release 签名。

工作流文件：`.github/workflows/android.yml`。它使用 JDK 17、Gradle 8.9、Android SDK 35，并分别执行 `assembleWebviewDebug` 和 `assembleNowebviewDebug`。

### 3. 可选：生成已签名的 Release APK

不配置也能用 debug APK。如果要长期使用 release 版本，先生成密钥：

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias agentcheckin \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

把 `release.jks` 转成 Base64：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks")) | Set-Content keystore.b64
```

然后在 GitHub 仓库的 **Settings → Secrets and variables → Actions** 添加：

| Secret | 内容 |
| --- | --- |
| `KEYSTORE_BASE64` | `keystore.b64` 的完整内容（单行） |
| `KEYSTORE_PASSWORD` | 生成密钥时设置的密码 |
| `KEY_ALIAS` | `agentcheckin`（或你使用的 alias） |
| `KEY_PASSWORD` | 密钥密码 |

不要把 `release.jks` 或密码提交到仓库。`.gitignore` 已排除密钥文件。

## 使用

首次打开请阅读风险提示并点击「我已了解」。之后在首页选择对应平台完成登录配置；配置成功后 App 会立即签到一次，首页也可以随时点击「立即签到」或「一键签到」。右上角设置中可以修改自动签到开关和三个平台的北京时间。

默认时间（北京时间）：

- WorkBuddy：09:00
- Qoder：10:05（每日活动通常 10:00 后开放）
- 豆包：09:30

Android 的省电策略可能延迟后台任务。若发现没有按时签到，请在系统设置中允许本应用后台运行，或手动打开 App 触发补签。

### WebView 版登录

1. **WorkBuddy**：点击「登录并签到」，在内置网页完成官方授权，App 会自动轮询登录结果并签到。
2. **Qoder**：点击「登录并签到」，在内置网页登录。App 会尝试用网页会话自动创建 PAT；失败时可点击「手动 PAT」粘贴 `pt-` 开头的令牌。
3. **豆包**：点击「登录并签到」，在豆包网页完成登录。App 会检测 `doubao.com` 网页会话 Cookie，验证后自动签到。

### 无 WebView 版登录

无 WebView 版不会加载任何内置网页，登录方式改为：

1. **WorkBuddy**：点击「登录并签到」后，App 会在系统浏览器 / Custom Tabs 中打开官方授权页，完成后返回 App 即可，App 会自动检测授权结果并签到（等待最长约 3 分钟；超时或失败请关闭页面重试）。
2. **Qoder**：点击「登录并签到」后，在 Qoder 客户端或网页的账号设置中创建 Personal Access Token（`pt-` 开头），粘贴到 App 的输入框中验证并签到。
3. **豆包**：点击「登录并签到」后，在浏览器登录 `doubao.com`，从开发者工具的 Network 请求头中复制 Cookie（需包含 `sessionid` 等会话字段，可直接粘贴带 `Cookie:` 前缀的完整请求头），粘贴到 App 的输入框中验证并签到。

### 豆包签到说明

- 仅支持**个人账号**；工作版/企业账号可能没有每日签到活动。
- App 保存 `doubao.com` 的网页会话 Cookie 后，签到请求通过活动接口完成：
  先查询活动详情与额度流水，若今日未签到再上报卡片点击并尝试一次签到；遇到 `710010702` 时按旧载荷兼容重试一次，并在判定失败前复核活动状态和流水。
- `710010702` 是平台侧临时拒绝码，通常与灰度、风控或时段限制有关，不代表参数或登录错误；可稍后重试。
- 豆包网页会话通常约 30 天过期，失效后需要重新登录或重新粘贴 Cookie。
- 纯 HTTP 调用依赖平台当前接口和客户端信封参数，平台改版后可能需要适配，不能保证长期可用。

## 安全说明

- WorkBuddy 的 access/refresh token、Qoder 的 PAT/jobToken 以及豆包网页会话 Cookie 保存在应用私有存储中。
- 正常情况下使用 `EncryptedSharedPreferences`（Android Keystore AES256）。
- 如果设备初始化加密存储失败，会退回到应用私有 SharedPreferences，并在设置页显示警告。
- 日志中的 JWT、PAT、Cookie 等敏感内容会被脱敏；最多保留 50 条。
- 退出登录只删除本机凭证；WebView 版还会清空 WebView 的 Cookie。Qoder 建议同时到账号设置中撤销为本应用创建的 PAT；豆包退出不会在服务端退出登录。
- 无 WebView 版不包含内置 WebView 登录页，项目源码不引用 `android.webkit` 或 CookieManager；它仍需要网络权限访问各平台官方 HTTPS 接口。

## 已知限制

- 这是非官方工具，平台接口或网页结构变化可能导致功能失效。
- Qoder 自动创建 PAT 依赖 WebView 登录后的网页会话，接口可能要求额外验证；无 WebView 版只能手动填写 PAT。
- 豆包网页登录可能遇到验证码、短信验证或风控；纯 HTTP 签到在部分账号/时段可能被临时拒绝。
- 无 WebView 版的豆包 Cookie 需要手动从浏览器开发者工具获取，每次约 30 天过期后需要重新获取；不熟悉开发者工具的用户建议使用 WebView 版。
- 自动签到由 WorkManager 调度，系统进入深度省电或强制停止应用时可能延迟。
- 请不要用于多账号、代签、批量注册或任何超出个人账号范围的用途。

## 无 WebView 版本说明

无 WebView 版是独立的 Android product flavor（`nowebview`），与 WebView 版（`webview`）共用 `src/main` 中的签到逻辑和界面；`src/webview` 与 `src/nowebview` 分别提供登录页面、Cookie 访问桥接和文案配置。无 WebView 版不编译 WebView 登录页和 Cookie 桥接代码，项目源码不使用 `android.webkit`，并使用 `androidx.browser` 来启动 Custom Tabs。

详细可行性和限制见 [`docs/non-webview-feasibility.md`](docs/non-webview-feasibility.md)。

## 项目结构

```
app/src/main/java/com/agentcheckin/android/
├── MainActivity.kt
├── AgentCheckinApp.kt
├── checkin/CheckinRepository.kt
├── data/                     # 设置、模型、加密存储（含豆包 Cookie）
├── network/                  # WorkBuddy / Qoder / 豆包 API
├── notification/Notifier.kt
├── ui/                       # Compose 公共界面与 ViewModel
├── util/                     # 时间、JSON、脱敏
└── work/                     # WorkManager 调度与 Worker
app/src/webview/              # WebView 版专属：WebView 登录页、Cookie 桥接、文案
app/src/nowebview/            # 无 WebView 版专属：浏览器/手动凭据登录页、文案
.github/workflows/android.yml # GitHub Actions 构建
docs/non-webview-feasibility.md # 无 WebView 版本可行性与使用限制
```
