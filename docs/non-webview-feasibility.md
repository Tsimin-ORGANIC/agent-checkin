# 无 WebView 版本可行性评估

## 结论

当前 App 的签到逻辑已经全部由 Kotlin/OkHttp 直接请求官方 HTTP 接口完成，WebView 只承担「打开官方登录页并取得会话/令牌」这一件事。

因此“无 WebView APK”是可行的，但三种平台的自动化程度不同：

| 平台 | 当前 WebView 用途 | 无 WebView 方案 | 自动化程度 | 工作量 |
| --- | --- | --- | --- | --- |
| WorkBuddy | 展示授权页，App 轮询 `/v2/plugin/auth/token` | 用系统浏览器 / Custom Tabs 打开授权页，App 继续轮询 | 基本保持自动 | 低 |
| Qoder | 网页登录后读取网页会话创建 PAT | 改用手动填写 PAT（现有入口） | 手动创建一次 PAT，之后长期自动 | 很低 |
| 豆包 | 网页登录后读取 `doubao.com` Cookie | 手动粘贴 Cookie | 每次会话过期需手动更新（约 30 天） | 中 |

如果要求“完全原生、不经过任何浏览器，并且三个平台都能自动登录”，则**不可行**或成本/风险极高。原因是登录环节由各平台 SSO、验证码、短信验证、设备指纹和反爬机制保护，不是公开 API。

## 分平台分析

### WorkBuddy

- 当前登录：`POST /v2/plugin/auth/state?platform=CLI` 取得 `state` 和 `authUrl`，在 WebView 打开 `authUrl`，同时轮询 `GET /v2/plugin/auth/token?state=...`，返回 token 后保存 access/refresh token。
- 由于授权结果由服务端按 `state` 记录，App 不依赖 WebView 的 Cookie 或 JS 回调，所以可以把登录页改到 **Custom Tabs / 系统浏览器**，App 仍轮询 token；这属于“无内嵌 WebView”，用户体验接近现状。
- 纯原生账号密码登录需要复刻腾讯登录页的验证码、SSO 和设备校验，维护成本高且容易触发风控，不建议。
- 手动 token 导入也可行，但 access token 通常有有效期，需要 refresh token，普通用户获取成本比扫码/浏览器登录高。

### Qoder

- 当前登录：WebView 登录 `qoder.com.cn` 后，通过网页会话 Cookie 调用 `POST /api/v1/me/personal-access-tokens` 创建名为「Android 自动签到」的 PAT；失败时可手动输入 PAT。
- **Qoder 已经具备完整的无 WebView 路径**：用户在 Qoder 网页/客户端创建 PAT，App 中手动填写即可。之后签到使用 PAT 换取 job token 并调用 HTTP 接口，全程不依赖 WebView。
- 纯原生自动登录（用户名密码/OAuth）没有公开的第三方登录接口，且同样受 SSO/验证码保护，不建议投入。

### 豆包

- 当前登录：WebView 登录 `doubao.com`，从 `CookieManager` 读取 `sessionid` 等会话 Cookie，之后所有查询和签到都是纯 HTTP（客户端信封参数、`SamanthaDoubao` UA）。
- 无 WebView 的自动路径几乎没有：
  - Cookie 是 `HttpOnly` 的，系统浏览器 / Custom Tabs 无法把 Cookie 交给 App；
  - 豆包没有面向此场景的公开 OAuth / PAT；
  - 原生复刻登录流程需要处理验证码、短信、设备指纹、动态签名等，风险和维护成本都很高。
- 可行替代是**手动粘贴 Cookie**：用户从浏览器开发者工具或其他 Cookie 导出工具复制请求头，粘贴到 App。App 验证后加密保存。门槛较高，而且 Cookie 约 30 天过期后需要重新导出。
- 如果豆包不是刚需，无 WebView 版本也可以不包含豆包；但既然目标包含豆包，手动 Cookie 是唯一现实的非 WebView 方案。

## 推荐方案

### 方案 A（推荐）：保留 WebView 主版本，增加“手动凭据”模式

- 默认仍使用内置 WebView，一屏完成登录，体验最好。
- 增加手动入口：
  - WorkBuddy：Custom Tabs 授权登录（或手动 token）。
  - Qoder：手动 PAT。
  - 豆包：手动粘贴 Cookie。
- 同一套签到代码和加密存储，改动集中在登录 UI 和凭据校验，风险最低。
- 适合做成同一个 APK 的设置/登录选项，或单独一个轻量 flavor。

### 方案 B：独立无 WebView APK

- 去掉 WebView 依赖和权限；
- WorkBuddy 使用 Custom Tabs 授权；
- Qoder 使用手动 PAT；
- 豆包使用手动 Cookie；
- 体积稍小，但豆包每次会话过期都需要重新导出 Cookie，日常体验明显下降。

### 方案 C：完全原生自动登录

- 需要逆向并持续跟进三个平台的登录协议、验证码和风控；
- 容易频繁失效、触发账号风险，也明显超出“个人非官方签到工具”的合理范围；
- 不建议实现。

## 待确认

如果要做无 WebView 版本，需要先确认是：

1. **作为补充模式**保留在现有 WebView 版本中；还是
2. **完全替换**现有 WebView 登录（接受 Qoder 手动 PAT、豆包手动 Cookie 的体验）；还是
3. 单独出一个不含豆包的轻量无 WebView APK。
