package com.agentcheckin.android.network

import android.webkit.CookieManager
import com.agentcheckin.android.data.AccountInfo
import com.agentcheckin.android.data.CheckinResult
import com.agentcheckin.android.data.Platform
import com.agentcheckin.android.data.SecureStore
import com.agentcheckin.android.util.JsonUtils
import com.agentcheckin.android.util.Redact
import com.agentcheckin.android.util.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID

class DoubaoApi(
    private val store: SecureStore
) {
    suspend fun sessionCookieFingerprint(): String? {
        val cookie = webCookie()
        if (cookie.isNullOrBlank()) return null
        val sessionPairs = cookie.split(";")
            .map { it.trim() }
            .filter { part ->
                val name = part.substringBefore("=").trim()
                val value = part.substringAfter("=", "").trim()
                name in SESSION_COOKIE_NAMES && value.isNotEmpty()
            }
            .sorted()
        return if (sessionPairs.isEmpty()) {
            null
        } else {
            sessionPairs.joinToString(";").hashCode().toString()
        }
    }

    suspend fun saveSessionFromCookies(): AccountInfo = withContext(Dispatchers.IO) {
        val cookie = webCookie()
        if (!hasSessionCookie(cookie)) {
            throw ApiException("未找到豆包登录会话，请先在页面完成登录")
        }
        val launch = post(cookie!!, LAUNCH_PATH, JSONObject())
        if (launch.authFailed()) {
            throw ApiException("豆包登录会话无效或已过期，请重新登录")
        }
        if (!launch.isOk()) {
            throw ApiException(describe("豆包登录校验失败", launch))
        }
        val account = parseAccount(launch.data)
        store.doubaoCookie = cookie
        store.doubaoUid = account.uid
        store.doubaoLabel = account.label
        account
    }

    suspend fun checkin(): CheckinResult = withContext(Dispatchers.IO) {
        val cookie = store.doubaoCookie
        if (cookie.isNullOrBlank()) return@withContext needsLogin()
        try {
            val launch = post(cookie, LAUNCH_PATH, JSONObject())
            if (launch.authFailed()) return@withContext needsLogin()
            if (!launch.isOk()) {
                return@withContext failure(describe("豆包账号信息获取失败", launch))
            }
            val account = parseAccount(launch.data)
            if (!account.label.isNullOrBlank()) store.doubaoLabel = account.label
            if (!account.uid.isNullOrBlank()) store.doubaoUid = account.uid

            val group = extractCampaignGroup(launch.data) ?: CAMPAIGN_GROUP
            val detailPath = if (group == CAMPAIGN_GROUP) DETAIL_PATH else LIST_PATH
            val detail = post(cookie, detailPath, JSONObject().put("campaign_group_code", group))
            if (detail.authFailed()) return@withContext needsLogin()
            if (detail.effectiveCode() == CODE_SIGNIN_CLOSED) {
                return@withContext failure(
                    "豆包当前账号暂时无法参与签到活动（710010702），可能是灰度、风控或活动限制"
                )
            }
            if (!detail.isOk()) {
                return@withContext failure(describe("豆包活动详情查询失败", detail))
            }
            val state = findDailyCheckin(detail.data)
                ?: return@withContext failure(
                    "豆包当前账号没有可用的每日签到活动（仅个人账号支持，工作版/企业账号可能没有）"
                )
            if (state.checkedInToday) {
                return@withContext CheckinResult(
                    platform = Platform.DOUBAO,
                    success = true,
                    alreadyDone = true,
                    message = "豆包今日已签到" + state.summary(),
                    streak = state.continuousDays
                )
            }

            when (val record = lookupTodayRecord(cookie)) {
                is RecordLookup.AuthFailed -> return@withContext needsLogin()
                is RecordLookup.Found -> {
                    return@withContext CheckinResult(
                        platform = Platform.DOUBAO,
                        success = true,
                        alreadyDone = true,
                        message = "豆包今日已签到" + state.summary(),
                        reward = record.amount,
                        streak = state.continuousDays
                    )
                }
                RecordLookup.None -> Unit
            }

            reportClick(cookie, group)

            var closed: DoubaoResponse? = null
            var failureResponse: DoubaoResponse? = null
            val payloads = listOf(
                JSONObject().put("scene", group),
                JSONObject()
                    .put("scene", group)
                    .put(
                        "biz_params",
                        JSONObject()
                            .put("campaign_code", "daily_signin")
                            .put("campaign_group_code", group)
                    )
            )
            for (payload in payloads) {
                val response = post(cookie, CHECKIN_PATH, payload)
                if (response.authFailed()) return@withContext needsLogin()
                if (response.isOk()) {
                    val data = response.data
                    val checkedIn = boolValue(data, "checked_in")
                    val checkedInToday = boolValue(data, "checked_in_today")
                    val idempotent = boolValue(data, "idempotent")
                    if (checkedIn || checkedInToday || idempotent) {
                        val reward = intValue(data, "reward_amount", "amount", "credit")
                        val already = !checkedIn && !checkedInToday && idempotent
                        return@withContext CheckinResult(
                            platform = Platform.DOUBAO,
                            success = true,
                            alreadyDone = already,
                            message = if (already) {
                                "豆包今日已签到" + state.summary()
                            } else {
                                "豆包签到成功" +
                                    (reward?.takeIf { it > 0 }?.let { "，+$it 积分" } ?: "") +
                                    state.summary()
                            },
                            reward = reward,
                            streak = state.continuousDays
                        )
                    }
                    val proof = verifySigned(cookie, group)
                    if (proof != null) {
                        return@withContext proof.toResult(state)
                    }
                    return@withContext failure("豆包签到接口返回成功，但未确认今日签到状态，请稍后重试")
                }
                if (response.effectiveCode() == CODE_SIGNIN_CLOSED) {
                    closed = response
                    continue
                }
                failureResponse = response
                break
            }

            if (failureResponse != null) {
                return@withContext failure(describe("豆包签到失败", failureResponse))
            }
            if (closed == null) {
                return@withContext failure("豆包签到失败：接口未返回结果")
            }

            val proof = verifySigned(cookie, group)
            if (proof != null) {
                return@withContext proof.toResult(state)
            }
            val trace = closed.traceId?.let { "；trace=$it" }.orEmpty()
            failure(
                "豆包签到被平台临时拒绝（710010702），可能是灰度、风控或时段限制，请稍后重试" +
                    state.summary() + trace
            )
        } catch (error: CancellationException) {
            throw error
        }
    }

    private suspend fun webCookie(): String? {
        return withContext(Dispatchers.Main.immediate) {
            val manager = CookieManager.getInstance()
            manager.flush()
            val pairs = LinkedHashMap<String, String>()
            for (url in COOKIE_URLS) {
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
    }

    private fun hasSessionCookie(cookie: String?): Boolean {
        if (cookie.isNullOrBlank()) return false
        return cookie.split(";").any { part ->
            val trimmed = part.trim()
            val name = trimmed.substringBefore("=", "").trim()
            val value = trimmed.substringAfter("=", "").trim()
            name in SESSION_COOKIE_NAMES && value.isNotEmpty()
        }
    }

    private fun post(cookie: String, path: String, payload: JSONObject): DoubaoResponse {
        val result = Http.post(
            buildUrl(path),
            payload.toString(),
            mapOf(
                "Accept" to "application/json, text/plain, */*",
                "Accept-Language" to "zh-CN",
                "Origin" to SITE,
                "Referer" to REFERER,
                "User-Agent" to USER_AGENT,
                "Agw-Js-Conv" to "str"
            ),
            cookie
        )
        val root = JsonUtils.parseObject(result.body)
        val code = root?.let { codeValue(it, "code", "status_code") } ?: -1
        val data = root?.optJSONObject("data")
        val trace = result.headers["x-tt-logid"]?.takeIf { it.isNotBlank() }
            ?: result.headers["x-tt-trace-id"]?.takeIf { it.isNotBlank() }
        return DoubaoResponse(
            path = path,
            httpCode = result.code,
            code = code,
            message = extractMessage(root),
            data = data,
            bizError = data?.optJSONObject("biz_error"),
            traceId = trace
        )
    }

    private fun buildUrl(path: String): String {
        val params = linkedMapOf(
            "version_code" to VERSION_CODE,
            "language" to "zh",
            "device_platform" to "web",
            "doubao_device_platform" to "web",
            "aid" to AID,
            "real_aid" to AID,
            "pkg_type" to "release_version",
            "pc_version" to CLIENT_VERSION,
            "doubao_pc_version" to DOUBAO_PC_VERSION,
            "region" to "CN",
            "sys_region" to "CN",
            "samantha_web" to "1",
            "web_platform" to "desktop",
            "use-olympus-account" to "1",
            "runtime_version" to DOUBAO_PC_VERSION,
            "runtime" to "web",
            "web_tab_id" to UUID.randomUUID().toString()
        )
        val query = params.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }
        return "$SITE$path?$query"
    }

    private fun extractMessage(root: JSONObject?): String {
        if (root == null) return ""
        val direct = jsonText(root, "msg", "message", "error_msg", "error_message")
        if (!direct.isNullOrBlank()) return direct
        val detail = root.optJSONObject("error_detail") ?: root.optJSONObject("error")
        return jsonText(detail, "message", "msg", "error_msg", "error_message", "detail").orEmpty()
    }

    private fun parseAccount(data: JSONObject?): AccountInfo {
        if (data == null) return AccountInfo()
        val profiles = listOfNotNull(
            data.optJSONObject("user"),
            data.optJSONObject("user_info"),
            data.optJSONObject("profile"),
            data.optJSONObject("user_profile"),
            data
        )
        var label: String? = null
        var uid: String? = null
        for (profile in profiles) {
            if (label == null) {
                label = jsonText(
                    profile,
                    "nickname",
                    "nick_name",
                    "nickName",
                    "display_name",
                    "displayName",
                    "username",
                    "user_name",
                    "userName",
                    "public_uid",
                    "publicUid"
                )
            }
            if (uid == null) {
                uid = jsonText(profile, "public_uid", "publicUid", "uid", "user_id", "userId")
            }
        }
        return AccountInfo(label, uid)
    }

    private fun extractCampaignGroup(data: JSONObject?): String? {
        if (data == null) return null
        val info = data.optJSONObject("ug_campaign_info")
        val direct = info?.let { jsonText(it, "campaign_group_code") }
        if (!direct.isNullOrBlank()) return direct
        val campaigns = data.optJSONArray("campaigns")
        if (campaigns != null) {
            for (index in 0 until campaigns.length()) {
                val item = campaigns.optJSONObject(index) ?: continue
                val code = jsonText(item, "campaign_group_code", "code")
                if (!code.isNullOrBlank()) return code
            }
        }
        return null
    }

    private fun findDailyCheckin(root: JSONObject?): DailyState? {
        if (root == null) return null
        var result: DailyState? = null
        fun walk(node: Any?, depth: Int) {
            if (result != null || node == null || depth > 8) return
            when (node) {
                is JSONObject -> {
                    if (jsonText(node, "campaign_code") == "daily_signin") {
                        val raw = node.optJSONObject("daily_checkin")
                        result = if (raw == null) {
                            DailyState(checkedInToday = false)
                        } else {
                            DailyState(
                                checkedInToday = boolValue(raw, "checked_in_today"),
                                continuousDays = intValue(raw, "continuous_days"),
                                totalDays = intValue(raw, "total_days"),
                                lastCheckinDate = jsonText(raw, "last_checkin_date").orEmpty()
                            )
                        }
                        if (result != null) return
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val value = node.opt(keys.next())
                        if (value is JSONObject || value is JSONArray) {
                            walk(value, depth + 1)
                        }
                    }
                }
                is JSONArray -> {
                    for (index in 0 until node.length()) {
                        val value = node.opt(index)
                        if (value is JSONObject || value is JSONArray) {
                            walk(value, depth + 1)
                        }
                    }
                }
            }
        }
        walk(root, 0)
        return result
    }

    private fun lookupTodayRecord(cookie: String): RecordLookup {
        return try {
            val response = post(
                cookie,
                RECORDS_PATH,
                JSONObject().put("page_size", 100)
            )
            if (response.authFailed()) return RecordLookup.AuthFailed
            if (!response.isOk()) return RecordLookup.None
            val records = response.data?.optJSONArray("records") ?: return RecordLookup.None
            for (index in 0 until records.length()) {
                val item = records.optJSONObject(index) ?: continue
                if (jsonText(item, "task_code") != "daily_signin") continue
                val stamp = longValue(item, "create_time_ms") ?: continue
                if (!isTodayBeijing(stamp)) continue
                return RecordLookup.Found(intValue(item, "amount"))
            }
            RecordLookup.None
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            RecordLookup.None
        }
    }

    private fun isTodayBeijing(rawStamp: Long): Boolean {
        val millis = if (rawStamp in 1_000_000_000L..9_999_999_999L) {
            rawStamp * 1000L
        } else {
            rawStamp
        }
        return try {
            Instant.ofEpochMilli(millis).atZone(TimeUtils.zone).toLocalDate() ==
                TimeUtils.now().toLocalDate()
        } catch (_: Exception) {
            false
        }
    }

    private fun reportClick(cookie: String, group: String) {
        runCatching {
            post(
                cookie,
                REPORT_PATH,
                JSONObject()
                    .put("event_type", "click")
                    .put("biz_event_name", "daily_signin")
                    .put(
                        "biz_params",
                        JSONObject()
                            .put("campaign_code", "daily_signin")
                            .put("campaign_group_code", group)
                    )
                    .put(
                        "card_event",
                        JSONObject()
                            .put("card_group_id", "")
                            .put("campaign_code", "daily_signin")
                    )
            )
        }
    }

    private fun verifySigned(cookie: String, group: String): SignedProof? {
        val detailPath = if (group == CAMPAIGN_GROUP) DETAIL_PATH else LIST_PATH
        val detail = runCatching {
            post(cookie, detailPath, JSONObject().put("campaign_group_code", group))
        }.getOrNull()
        if (detail != null && detail.isOk()) {
            val state = findDailyCheckin(detail.data)
            if (state?.checkedInToday == true) {
                return SignedProof(state, null)
            }
        }
        val record = lookupTodayRecord(cookie)
        if (record is RecordLookup.Found) {
            return SignedProof(null, record.amount)
        }
        return null
    }

    private fun SignedProof.toResult(fallback: DailyState): CheckinResult {
        val summary = state?.summary() ?: fallback.summary()
        val amount = reward
        return CheckinResult(
            platform = Platform.DOUBAO,
            success = true,
            alreadyDone = true,
            message = "豆包今日已签到" + summary +
                (amount?.takeIf { it > 0 }?.let { "，+$it 积分" } ?: ""),
            reward = amount,
            streak = state?.continuousDays ?: fallback.continuousDays
        )
    }

    private fun needsLogin(): CheckinResult {
        store.clearDoubaoSession()
        return CheckinResult(
            platform = Platform.DOUBAO,
            success = false,
            needsLogin = true,
            message = "豆包登录已失效，请重新登录"
        )
    }

    private fun failure(message: String): CheckinResult {
        return CheckinResult(
            platform = Platform.DOUBAO,
            success = false,
            message = Redact.text(message)
        )
    }

    private fun describe(prefix: String, response: DoubaoResponse): String {
        val message = response.effectiveMessage()
        val code = response.effectiveCode()
        if (code == CODE_RATE_LIMITED || response.httpCode == 429) {
            return "$prefix：请求过于频繁或触发限流，请稍后重试" +
                if (code != -1) "（code=$code）" else ""
        }
        val detail = when {
            message.isNotBlank() && code != -1 -> "$message（code=$code）"
            message.isNotBlank() -> message
            code != -1 -> "code=$code，HTTP ${response.httpCode}"
            else -> "HTTP ${response.httpCode}"
        }
        return "$prefix：$detail"
    }

    private data class DailyState(
        val checkedInToday: Boolean,
        val continuousDays: Int? = null,
        val totalDays: Int? = null,
        val lastCheckinDate: String = ""
    ) {
        fun summary(): String {
            val parts = mutableListOf<String>()
            continuousDays?.takeIf { it > 0 }?.let { parts.add("连续 $it 天") }
            totalDays?.takeIf { it > 0 }?.let { parts.add("累计 $it 天") }
            return if (parts.isEmpty()) "" else "（${parts.joinToString("，")}）"
        }
    }

    private data class SignedProof(
        val state: DailyState?,
        val reward: Int?
    )

    private sealed interface RecordLookup {
        data object None : RecordLookup
        data object AuthFailed : RecordLookup
        data class Found(val amount: Int?) : RecordLookup
    }

    private data class DoubaoResponse(
        val path: String,
        val httpCode: Int,
        val code: Int,
        val message: String,
        val data: JSONObject?,
        val bizError: JSONObject?,
        val traceId: String?
    ) {
        fun bizCode(): Int? {
            val err = bizError ?: return null
            val value = codeValue(err, "code", "status_code")
            return if (value == -1) null else value
        }

        fun effectiveCode(): Int {
            val biz = bizCode()
            return if ((code == 0 || code == 200) && biz != null && biz != 0) biz else code
        }

        fun effectiveMessage(): String {
            val parts = mutableListOf<String>()
            if (message.isNotBlank()) parts.add(message)
            val bizText = jsonText(bizError, "message", "msg")
            if (!bizText.isNullOrBlank() && bizText != message) parts.add(bizText)
            return parts.joinToString("；")
        }

        fun bizFailed(): Boolean {
            val err = bizError ?: return false
            val biz = bizCode()
            return if (biz != null) biz != 0 else true
        }

        fun isOk(): Boolean {
            val codeOk = code == 0 || (code == 200 && path.startsWith("/alice/ug/"))
            return httpCode in 200..299 && codeOk && !bizFailed()
        }

        fun authFailed(): Boolean {
            if (httpCode == 401 || httpCode == 403) return true
            val effective = effectiveCode()
            if (effective == 710012001) return true
            if (effective in 10001..10003) return true
            val text = effectiveMessage().lowercase()
            return text.contains("not logged in") ||
                text.contains("未登录") ||
                text.contains("登录态失效") ||
                text.contains("登录失效") ||
                text.contains("登录已过期")
        }
    }

    companion object {
        const val LOGIN_URL = "https://www.doubao.com/chat/"

        private const val SITE = "https://www.doubao.com"
        private const val REFERER = "$SITE/pc/agent-explore"
        private const val CAMPAIGN_GROUP = "pc_incentive_task_mvp_v3"
        private const val LAUNCH_PATH = "/alice/user/launch"
        private const val DETAIL_PATH = "/alice/ug/campaign/v3/detail/"
        private const val LIST_PATH = "/alice/ug/campaign/list/"
        private const val RECORDS_PATH = "/alice/ug/campaign/quota/records/"
        private const val REPORT_PATH = "/alice/ug/campaign/landing/report"
        private const val CHECKIN_PATH = "/alice/ug/campaign/landing/checkin"
        private const val CODE_SIGNIN_CLOSED = 710010702
        private const val CODE_RATE_LIMITED = 710022004

        private const val AID = "497858"
        private const val VERSION_CODE = "20800"
        private const val CLIENT_VERSION = "2.33.3"
        private const val DOUBAO_PC_VERSION = "5.76.11"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36 " +
                "SamanthaDoubao/$CLIENT_VERSION"

        private val COOKIE_URLS = listOf(
            SITE,
            "$SITE/",
            "$SITE/chat/",
            REFERER
        )

        private val SESSION_COOKIE_NAMES = setOf(
            "sessionid",
            "sessionid_ss",
            "sid_tt",
            "sid_guard",
            "sid_ucp_v1"
        )
    }
}

private fun jsonText(obj: JSONObject?, vararg keys: String): String? {
    if (obj == null) return null
    for (key in keys) {
        if (!obj.has(key) || obj.isNull(key)) continue
        val value = obj.opt(key) ?: continue
        val text = when (value) {
            is String -> value.trim()
            is Number -> value.toString()
            else -> ""
        }
        if (text.isNotEmpty() && text != "null") return text
    }
    return null
}

private fun codeValue(obj: JSONObject, vararg keys: String): Int {
    for (key in keys) {
        if (!obj.has(key) || obj.isNull(key)) continue
        val raw = obj.opt(key) ?: continue
        val parsed = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
        if (parsed != null) return parsed
    }
    return -1
}

private fun intValue(obj: JSONObject?, vararg keys: String): Int? {
    if (obj == null) return null
    for (key in keys) {
        if (!obj.has(key) || obj.isNull(key)) continue
        val raw = obj.opt(key) ?: continue
        val parsed = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
        if (parsed != null) return parsed
    }
    return null
}

private fun longValue(obj: JSONObject?, vararg keys: String): Long? {
    if (obj == null) return null
    for (key in keys) {
        if (!obj.has(key) || obj.isNull(key)) continue
        val raw = obj.opt(key) ?: continue
        val parsed = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        if (parsed != null) return parsed
    }
    return null
}

private fun boolValue(obj: JSONObject?, vararg keys: String): Boolean {
    if (obj == null) return false
    for (key in keys) {
        if (!obj.has(key) || obj.isNull(key)) continue
        val raw = obj.opt(key) ?: continue
        when (raw) {
            is Boolean -> return raw
            is Number -> return raw.toInt() != 0
            is String -> {
                val text = raw.trim().lowercase()
                if (text == "true" || text == "1") return true
                if (text == "false" || text == "0") return false
            }
        }
    }
    return false
}
