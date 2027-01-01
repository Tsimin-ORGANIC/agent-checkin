# 无 WebView 版本可行性与实现说明

## 结论

当前 App 的签到逻辑全部由 Kotlin/OkHttp 直接请求官方 HTTP 接口完成，WebView 只承担「打开官方登录页并取得会话/令牌」这一件事。

因此“独立无 WebView APK”已经作为单独的 product flavor 实现（`nowebview`），与 WebView 版（`webview`）使用同一套签到、调度和存储代码，但不编译 WebView 登录页和 Cookie 桥接代码，项目源码不使用 `android.webkit`。三种平台的自动化程度不同：

| 平台 | WebView 版登录 | 无 WebView 版登录 | 自动化程度 |
| --- | --- | --- | --- |
| WorkBuddy | 内置 WebView 打开授权页，App 轮询 `/v2/plugin/auth/token` | 系统浏览器 / Custom Tabs 打开授权页，App 继续轮询 | 基本保持自动，体验接近 WebView 版 |
| Qoder | 网页登录后读取网页会话创建 PAT；支持手动 PAT 兜底 | 手动填写 Qoder Personal Access Token（PAT） | 手动创建一次 PAT，之后长期自动签到 |
| 豆包 | 内置 WebView 登录后读取 `doubao.com` Cookie | 手动粘贴浏览器请求头中的 Cookie | 每次 Cookie 过期（通常约 30 天）需手动更新 |

如果要求“完全原生、不经过任何浏览器，并且三个平台都能自动登录”，则**不可行**或成本/风险极高。原因是登录环节由各平台 SSO、验证码、短信验证、设备指纹和反爬机制保护，不是公开 API。

## 已实现的独立 APK

### 构建产物

GitHub Actions 同时构建两个可并存的 APK：

- WebView 版：`agent-checkin-webview-debug` / `agent-checkin-webview-release`，`applicationId = com.agentcheckin.android`
- 无 WebView 版：`agent-checkin-nowebview-debug` / `agent-checkin-nowebview-release`，`applicationId = com.agentcheckin.android.nowebview`

### 代码隔离方式

- `app/src/main`：公共签到 API、数据模型、加密存储、WorkManager 调度、界面和 ViewModel，不引用 `android.webkit`。
- `app/src/webview`：WebView 登录页、`CookieManager` 会话读取/清理、WebView 版文案。
- `app/src/nowebview`：系统浏览器授权等待页、Qoder PAT 输入页、豆包 Cookie 输入页、无 WebView 会话桥接（空实现）、无 WebView 版文案。
- 无 WebView 版使用 `androidx.browser` 启动 Custom Tabs；不使用 WebView 组件，也不声明额外的 WebView 权限。

## 分平台说明

### WorkBuddy

- 登录流程：`POST /v2/plugin/auth/state?platform=CLI` 取得 `state` 和 `authUrl`，App 轮询 `GET /v2/plugin/auth/token?state=...`，返回 token 后保存 access/refresh token。
- 授权结果由服务端按 `state` 记录，App 不依赖 WebView 的 Cookie 或 JS 回调。因此无 WebView 版把授权页交给 **Custom Tabs / 系统浏览器**，App 继续轮询，登录体验基本不变。
- 等待授权最长约 3 分钟；超时或失败后需要关闭登录页重新发起。
- 纯原生账号密码登录需要复刻腾讯登录页的验证码、SSO 和设备校验，维护成本高且容易触发风控，不建议实现。

### Qoder

- 签到流程：PAT 换取 jobToken，再调用活动接口领取奖励；全程纯 HTTP。
- 无 WebView 版不再通过网页会话自动创建 PAT，需要用户在 Qoder 客户端或网页的账号设置中创建 Personal Access Token（`pt-` 开头），粘贴到 App 中验证并加密保存。
- 纯原生自动登录（用户名密码/OAuth）没有公开的第三方登录接口，且同样受 SSO/验证码保护，不建议投入。

### 豆包

- 签到流程：App 保存 `doubao.com` 的网页会话 Cookie，之后所有查询和签到都是纯 HTTP（客户端信封参数、`SamanthaDoubao` UA）。
- 无 WebView 版的自动取 Cookie 不可行：
  - 会话 Cookie 是 `HttpOnly` 的，系统浏览器 / Custom Tabs 无法把 Cookie 交给 App；
  - 豆包没有面向此场景的公开 OAuth / PAT；
  - 原生复刻登录流程需要处理验证码、短信、设备指纹、动态签名等，风险和维护成本都很高。
- 已实现的替代方案是**手动粘贴 Cookie**：用户在浏览器登录 `doubao.com`，打开开发者工具 → Network，选择任意 `www.doubao.com` 请求，复制请求头中的 `Cookie`（可带 `Cookie:` 前缀，需包含 `sessionid` 等字段），粘贴到 App。App 先调用 `/alice/user/launch` 校验并显示账号信息，验证通过后加密保存。
- 门槛较高，而且 Cookie 通常约 30 天后过期，需要重新获取。若无法接受这一点，建议使用 WebView 版。

## 风险与限制

- 无 WebView 版与 WebView 版共享相同的非官方接口实现，平台改版、灰度或风控仍可能导致失败（豆包可能返回 `710010702`）。
- 手动 Cookie 属于敏感凭据：请只在自己的设备上粘贴，不要分享给他人；本应用只保存在本机加密存储中，不会上传到第三方服务器。
- 系统浏览器授权依赖用户在浏览器中完成登录后返回 App；若 App 在后台被系统杀死，本次登录等待会中断，需要重新发起。
- 若要求完全原生自动登录三个平台，不建议实现；投入产出比低且账号风险明显更高。
