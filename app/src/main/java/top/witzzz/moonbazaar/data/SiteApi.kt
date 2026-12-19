package top.witzzz.moonbazaar.data

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 官网（moonbazaar.xyz）只读接口。
 *
 * Worker API 已弃用，主页 / 交易历史 / 邀请 / 提现的数据改成直接读官网页面与它的读接口：
 * - 所有请求都是 GET，绝不发送会改动账号的请求（提交提现、改密码、兑换等）；
 * - 只用官网 Cookie（`zlex_token` + `PHPSESSID`，整串存在账号存档里）鉴权；
 * - **不要**给 HTML 页面加 `Accept: text/html`，否则会被 Cloudflare 拦成挑战页。
 */
object SiteApi {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36 MoonBazaarAndroid"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // ===== 数据模型 =====

    data class SiteHome(
        val uid: String = "",
        val username: String = "",
        val emailMasked: String = "",
        val emailVerified: Boolean = true,
        val registeredAt: String = "",
        val balanceGc: String = "",
        val qualityScore: Int = 0,
        val countryCode: String = "",
        // 封号页（站点直接把 /home 渲染成封禁通知）带出来的字段
        val banned: Boolean = false,
        val banReason: String = "",
        val banDate: String = ""
    )

    data class TxRow(
        val createdAt: String = "",
        val typeName: String = "",
        val description: String = "",
        val amount: String = "0",
        val gain: Boolean = true
    )

    data class TxPage(val total: Int = 0, val rows: List<TxRow> = emptyList())

    data class Invitee(
        val id: Long = 0,
        val username: String = "",
        val createdAt: String = "",
        val totalEarned: String = "0",
        val progress: Int = 0
    )

    data class Referral(
        val items: List<Invitee> = emptyList(),
        val hasMore: Boolean = false,
        val nextCursor: String = "",
        val uidLink: String = "",
        val customCode: String = "",
        val customLink: String = ""
    )

    data class MethodDef(val id: Int, val name: String)

    data class WithdrawOverview(
        val balanceGc: String = "",
        val methods: List<MethodDef> = emptyList()
    )

    data class Product(
        val id: String = "",
        val methodId: Int = 0,
        val methodName: String = "",
        val label: String = "",
        val type: String = "fixed",   // fixed | rate
        val cost: String = "",
        val min: String = "",
        val max: String = "",
        val unit: String = "",
        val desc: String = "",
        val placeholder: String = "",
        val instantStock: Int = 0
    )

    /**
     * 运气游戏「即时幸运房间」的只读状态（`GET /lottery_play.php?action=room_info`）。
     *
     * 站点页面每 3 秒轮询同一个接口；奖池由 `currentPlayers * entryCost` 算出。
     * 加入房间 / 转盘都是 POST 且会改动账号数据，只在用户点按钮时发送，App 自身绝不主动触发。
     */
    data class LotteryRoom(
        val entryCost: Int = 0,
        val maxPlayers: Int = 0,
        val currentPlayers: Int = 0,
        val alreadyJoined: Boolean = false,
        val autoJoinEnabled: Boolean = false,
        val autoJoinAmount: Int = 0,
        val isAdmin: Boolean = false
    ) {
        val prizeGc: Int get() = entryCost * currentPlayers
        val full: Boolean get() = maxPlayers > 0 && currentPlayers >= maxPlayers
    }

    /** 一次转盘/加入房间的结果。 */
    data class LotteryAction(
        val ok: Boolean = false,
        val message: String = "",
        val isWin: Boolean = false,
        val amountChange: String = "",
        val newBalance: String = "",
        val winRate: String = "",
        val loseRate: String = ""
    )

    // ===== HTTP =====

    private fun get(url: String, cookies: String, json: Boolean): Pair<String?, String> {
        return try {
            val b = Request.Builder().url(url).header("User-Agent", UA)
            if (cookies.isNotBlank()) b.header("Cookie", cookies)
            if (json) {
                b.header("Accept", "application/json")
                b.header("X-Requested-With", "XMLHttpRequest")
            }
            client.newCall(b.get().build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    Log.w("SiteApi", "GET $url -> ${resp.code} len=${body.length}")
                    Pair(null, "官网返回 HTTP ${resp.code}")
                } else {
                    Pair(body, "")
                }
            }
        } catch (e: Exception) {
            Log.w("SiteApi", "GET $url failed: ${e.message}")
            Pair(null, "网络请求失败：${e.message}")
        }
    }

    /**
     * 表单 POST（`application/x-www-form-urlencoded`），只用于「运气游戏」这类用户主动触发的操作。
     * 只读接口一律走 [get]。
     */
    private fun postForm(
        url: String,
        cookies: String,
        fields: Map<String, String>
    ): Pair<String?, String> {
        return try {
            val form = okhttp3.FormBody.Builder()
            fields.forEach { (k, v) -> form.add(k, v) }
            val b = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "application/json")
                .header("X-Requested-With", "XMLHttpRequest")
                .post(form.build())
            if (cookies.isNotBlank()) b.header("Cookie", cookies)
            client.newCall(b.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    Log.w("SiteApi", "POST $url -> ${resp.code} len=${body.length}")
                    Pair(null, "官网返回 HTTP ${resp.code}")
                } else {
                    Pair(body, "")
                }
            }
        } catch (e: Exception) {
            Log.w("SiteApi", "POST $url failed: ${e.message}")
            Pair(null, "网络请求失败：${e.message}")
        }
    }

    // ===== 游戏（运气游戏） =====

    /** 只读：房间状态 + 自动加入设置。 */
    fun lotteryRoom(cookies: String): Pair<LotteryRoom?, String> {
        if (cookies.isBlank()) return Pair(null, "官网登录态已失效，请重新登录后再试")
        val (body, err) = get("${AppConfig.SITE_LOTTERY_API}?action=room_info", cookies, json = true)
        if (body == null) return Pair(null, err)
        val room = parseLotteryRoom(body) ?: return Pair(null, "无法解析游戏房间信息")
        Log.i("SiteApi", "lottery room ${room.currentPlayers}/${room.maxPlayers} cost=${room.entryCost}")
        return Pair(room, "")
    }

    /** `{"success":true,"room":{…},"user_config":{…},"is_admin":false}`。 */
    internal fun parseLotteryRoom(body: String): LotteryRoom? {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (!o.optBoolean("success", false)) return null
        val r = o.optJSONObject("room") ?: return null
        val cfg = o.optJSONObject("user_config")
        return LotteryRoom(
            entryCost = r.optInt("entry_cost", 0),
            maxPlayers = r.optInt("max_players", 0),
            currentPlayers = r.optInt("current_players", 0),
            alreadyJoined = r.optBoolean("already_joined", false),
            autoJoinEnabled = cfg?.optBoolean("auto_join_enabled", false) ?: false,
            autoJoinAmount = cfg?.optInt("auto_join_amount", 0) ?: 0,
            isAdmin = o.optBoolean("is_admin", false)
        )
    }

    /** 会改动账号数据：只在用户点「加入房间」时调用。 */
    fun joinLotteryRoom(cookies: String): Pair<LotteryAction?, String> = lotteryAction(cookies, "join_room")

    /** 会改动账号数据：只在用户点「转一次」时调用。 */
    fun spinLottery(cookies: String): Pair<LotteryAction?, String> = lotteryAction(cookies, "spin")

    private fun lotteryAction(cookies: String, action: String): Pair<LotteryAction?, String> {
        if (cookies.isBlank()) return Pair(null, "官网登录态已失效，请重新登录后再试")
        val (body, err) = postForm(AppConfig.SITE_LOTTERY_API, cookies, mapOf("action" to action))
        if (body == null) return Pair(null, err)
        val act = parseLotteryAction(body) ?: return Pair(null, "无法解析游戏返回")
        Log.i("SiteApi", "lottery $action ok=${act.ok} msg=${act.message}")
        return Pair(act, if (act.ok) "" else act.message.ifEmpty { "操作失败" })
    }

    internal fun parseLotteryAction(body: String): LotteryAction? {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val stats = o.optJSONObject("new_stats")
        return LotteryAction(
            ok = o.optBoolean("success", false),
            message = o.optString("message"),
            isWin = o.optBoolean("is_win", false),
            amountChange = o.optString("amount_change"),
            newBalance = o.optString("new_balance"),
            winRate = stats?.optString("win_rate").orEmpty(),
            loseRate = stats?.optString("lose_rate").orEmpty()
        )
    }

    // ===== 主页 =====

    /** 主页信息：账户页 HTML（账号资料）+ 提现页 HTML（余额）+ 问卷接口（质量分/地区）。 */
    fun home(cookies: String): Pair<SiteHome?, String> {
        if (cookies.isBlank()) return Pair(null, "官网登录态已失效，请重新登录后再试")
        val (accHtml, accErr) = get(AppConfig.SITE_ACCOUNT_URL, cookies, json = false)
        if (accHtml == null) return Pair(null, accErr)

        // 被封禁的账号：站点的 /home 直接渲染封禁通知页（没有账户资料），必须在解析资料前识别。
        parseBan(accHtml)?.let {
            Log.i("SiteApi", "home banned uid=${it.uid} reason=${it.banReason}")
            return Pair(it, "")
        }

        var home = parseAccount(accHtml)
        val (wdHtml, _) = get(AppConfig.SITE_WITHDRAW_URL, cookies, json = false)
        if (wdHtml != null) home = home.copy(balanceGc = parseBalance(wdHtml))

        val (surveyBody, _) = get(AppConfig.SITE_SURVEYS_URL, cookies, json = true)
        if (surveyBody != null) {
            val o = MoonRepository.parseSiteJson(surveyBody)
            if (o != null) {
                home = home.copy(
                    qualityScore = o.optInt("quality_score", 0),
                    countryCode = o.optString("country_code")
                )
            }
        }
        if (home.uid.isBlank() && home.username.isBlank()) {
            return Pair(null, "官网登录态已失效，请重新登录后再试")
        }
        Log.i("SiteApi", "home uid=${home.uid} gc=${home.balanceGc} q=${home.qualityScore}")
        return Pair(home, "")
    }

    // ===== 交易历史 =====

    /** 单次请求最多 100 条（站点 limit > 100 会返回 400）。 */
    private const val HISTORY_PAGE_MAX = 100

    /**
     * 交易历史。想拿超过 100 条时会自动按 100 一批翻页合并，
     * 这样调用方仍可以「先拿总数，再按总数一次拉完」。
     */
    fun transactions(cookies: String, limit: Int, offset: Int): Pair<TxPage?, String> {
        if (cookies.isBlank()) return Pair(null, "官网登录态已失效，请重新登录后再试")
        val want = limit.coerceAtLeast(1)
        val rows = mutableListOf<TxRow>()
        var total = 0
        var lastErr = ""
        while (rows.size < want) {
            val n = minOf(HISTORY_PAGE_MAX, want - rows.size)
            val url = "${AppConfig.SITE_HISTORY_API}?limit=$n&offset=${offset + rows.size}"
            val (body, err) = get(url, cookies, json = true)
            if (body == null) {
                lastErr = err.ifEmpty { "无法获取交易记录" }
                break
            }
            val page = parseTransactions(body)
            if (page == null) {
                lastErr = "无法解析交易记录"
                break
            }
            total = page.total
            if (page.rows.isEmpty()) break
            rows.addAll(page.rows)
            if (rows.size >= total) break
        }
        if (rows.isEmpty()) {
            return Pair(null, lastErr.ifEmpty { "暂无交易记录" })
        }
        return Pair(TxPage(total = if (total > 0) total else rows.size, rows = rows), "")
    }

    /** `{"totalCount":N,"records":[{"created_at":…,"type_name":…,"robux_val":"0.0350",…}]}`。 */
    internal fun parseTransactions(body: String): TxPage? {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val arr = o.optJSONArray("records") ?: return null
        val total = o.optInt("totalCount", o.optInt("total", 0))
        val rows = (0 until arr.length()).mapNotNull { i ->
            val j = arr.optJSONObject(i) ?: return@mapNotNull null
            val raw = j.optString("robux_val").ifBlank { j.optString("amount_gc") }
            val value = raw.toDoubleOrNull() ?: 0.0
            TxRow(
                createdAt = j.optString("created_at"),
                typeName = j.optString("type_name"),
                description = j.optString("description"),
                amount = numberText(raw.ifBlank { "0" }),
                gain = value >= 0
            )
        }
        return TxPage(total = if (total > 0) total else rows.size, rows = rows)
    }

    // ===== 邀请 =====

    /** 邀请列表 + 链接信息；items 会翻页取全（上限 10 页）。 */
    fun referral(cookies: String): Pair<Referral?, String> {
        if (cookies.isBlank()) return Pair(null, "官网登录态已失效，请重新登录后再试")
        val (pageHtml, pageErr) = get(AppConfig.SITE_REFER_URL, cookies, json = false)
        val links = pageHtml?.let { parseReferralLinks(it) } ?: Referral()

        val items = mutableListOf<Invitee>()
        var cursor = ""
        var hasMore = false
        var error = pageErr
        for (page in 0 until 10) {
            val url = buildString {
                append(AppConfig.SITE_REFER_LIST_API)
                if (cursor.isNotBlank()) append("&cursor=").append(cursor)
            }
            val (body, err) = get(url, cookies, json = true)
            val o = body?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (o == null) {
                if (items.isEmpty()) return Pair(null, err.ifEmpty { pageErr.ifEmpty { "无法获取邀请数据" } })
                break
            }
            val arr = o.optJSONArray("items")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val j = arr.optJSONObject(i) ?: continue
                    items.add(
                        Invitee(
                            id = j.optLong("id"),
                            username = j.optString("username"),
                            createdAt = j.optString("created_at"),
                            totalEarned = numberText(j.optString("total_earned").ifBlank { "0" }),
                            progress = j.optInt("progress", 0)
                        )
                    )
                }
            }
            hasMore = o.optBoolean("has_more", false)
            val next = o.optString("next_cursor")
            if (!hasMore || next.isBlank() || next == cursor) { cursor = next; break }
            cursor = next
            error = ""
        }
        Log.i("SiteApi", "referral items=${items.size} more=$hasMore")
        return Pair(
            Referral(
                items = items,
                hasMore = hasMore,
                nextCursor = cursor,
                uidLink = links.uidLink,
                customCode = links.customCode,
                customLink = links.customLink
            ),
            error
        )
    }

    // ===== 提现 =====

    fun withdrawOverview(cookies: String): Pair<WithdrawOverview?, String> {
        if (cookies.isBlank()) return Pair(null, "官网登录态已失效，请重新登录后再试")
        val (html, err) = get(AppConfig.SITE_WITHDRAW_URL, cookies, json = false)
        if (html == null) return Pair(null, err)
        if (html.contains("name=\"password\"") || html.contains("Sign in")) {
            return Pair(null, "官网登录态已失效，请重新登录后再试")
        }
        return Pair(WithdrawOverview(balanceGc = parseBalance(html), methods = parseMethods(html)), "")
    }

    fun withdrawProducts(cookies: String, method: MethodDef): Pair<List<Product>?, String> {
        val url = "${AppConfig.SITE_WITHDRAW_URL}?action=load_method&method_id=${method.id}"
        val (body, err) = get(url, cookies, json = true)
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return Pair(null, err.ifEmpty { "无法获取提现商品" })
        val html = o.optString("html")
        val list = parseProducts(html, method)
        return Pair(list, "")
    }

    // ===== 纯解析（单元测试覆盖） =====

    /** 官网首页的封禁页（`<div class="ban-container">`），不是封禁页则返回 null。 */
    internal fun parseBan(html: String): SiteHome? {
        if (!html.contains("ban-container") && !html.contains("has been suspended")) return null
        fun field(label: String): String {
            val m = Regex(
                "<div class=\"label\">\\s*" + Regex.escape(label) + "\\s*</div>\\s*<div class=\"value\">(.*?)</div>",
                RegexOption.DOT_MATCHES_ALL
            ).find(html) ?: return ""
            return stripTags(m.groupValues[1]).trim()
        }
        val reason = Regex("<div class=\"reason-text\">(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.let { stripTags(it.groupValues[1]).trim() }.orEmpty()
        return SiteHome(
            uid = field("UID"),
            username = field("Username"),
            banned = true,
            banReason = reason,
            banDate = field("Ban Date (GMT+0)")
        )
    }

    /** 账户页：`<div class="kv"><b>UID</b><span>…</span></div>` 这类结构。 */
    internal fun parseAccount(html: String): SiteHome {
        fun kv(key: String): String {
            val m = Regex(
                "<b>\\s*" + Regex.escape(key) + "\\s*</b>\\s*<span[^>]*>(.*?)</span>",
                RegexOption.DOT_MATCHES_ALL
            ).find(html) ?: return ""
            return stripTags(m.groupValues[1]).trim()
        }
        val cf = Regex("data-cfemail=\"([0-9a-fA-F]+)\"").find(html)?.groupValues?.get(1)
        val email = if (cf != null) maskEmail(decodeCfEmail(cf)) else ""
        val verified = html.contains("badge ok\">Verified") ||
            Regex(">\\s*Verified\\s*<").containsMatchIn(html)
        return SiteHome(
            uid = kv("UID"),
            username = kv("Username"),
            emailMasked = email,
            emailVerified = verified,
            registeredAt = kv("Registered")
        )
    }

    /** `<span class="balance-amount">1,234.5678 Gascoin</span>` → `1234.5678`。 */
    internal fun parseBalance(html: String): String {
        val m = Regex("<span class=\"balance-amount\">\\s*([^<]*)</span>").find(html)
            ?: return ""
        val raw = m.groupValues[1].replace(",", "").replace("Gascoin", "").trim()
        return numberText(raw)
    }

    /** 提现页的分类 tab：`<button … data-mid="1" …> Cash </button>`。 */
    internal fun parseMethods(html: String): List<MethodDef> {
        val out = mutableListOf<MethodDef>()
        Regex("<button[^>]*data-mid=\"(\\d+)\"[^>]*>(.*?)</button>", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).forEach { m ->
                val id = m.groupValues[1].toIntOrNull() ?: return@forEach
                val name = stripTags(m.groupValues[2]).trim()
                if (name.isNotEmpty() && out.none { it.id == id }) out.add(MethodDef(id, name))
            }
        return out
    }

    /**
     * 商品列表：每个商品是
     * `<option value="opt_111" data-instant-stock="0" data-raw='{json}'>Roblox 10 USD</option>`
     */
    internal fun parseProducts(html: String, method: MethodDef): List<Product> {
        val out = mutableListOf<Product>()
        Regex(
            "<option[^>]*value=\"([^\"]*)\"[^>]*data-instant-stock=\"(\\d+)\"[^>]*data-raw='([^']*)'[^>]*>(.*?)</option>",
            RegexOption.DOT_MATCHES_ALL
        ).findAll(html).forEach { m ->
            val value = m.groupValues[1]
            val stock = m.groupValues[2].toIntOrNull() ?: 0
            val raw = unescapeHtml(m.groupValues[3])
            val label = unescapeHtml(stripTags(m.groupValues[4])).trim()
            val j = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
            out.add(
                Product(
                    id = value.removePrefix("opt_").ifBlank { value },
                    methodId = method.id,
                    methodName = method.name,
                    label = label,
                    type = j.optString("type", "fixed"),
                    cost = numberText(j.optString("cost")),
                    min = numberText(j.optString("min")),
                    max = numberText(j.optString("max")),
                    unit = j.optString("unit"),
                    desc = j.optString("desc"),
                    placeholder = j.optString("ph"),
                    instantStock = stock
                )
            )
        }
        return out
    }

    /** 邀请页：自定义链接 / 原始链接 / 自定义码。 */
    internal fun parseReferralLinks(html: String): Referral {
        val text = unescapeHtml(stripTags(html.replace(Regex("(?s)<script.*?</script>", RegexOption.IGNORE_CASE), " ")))
        val links = Regex("https://mnb\\.ee\\?ar=([A-Za-z0-9]+)").findAll(text)
            .map { it.value }.distinct().toList()
        val code = Regex("Current code:\\s*([A-Za-z0-9]+)").find(text)?.groupValues?.get(1).orEmpty()
        val customLink = links.firstOrNull { it.removePrefix("https://mnb.ee?ar=") == code }
            ?: links.firstOrNull { !it.removePrefix("https://mnb.ee?ar=").all(Char::isDigit) }
            ?: ""
        val uidLink = links.firstOrNull { it.removePrefix("https://mnb.ee?ar=").all(Char::isDigit) }
            ?: links.lastOrNull().orEmpty()
        return Referral(uidLink = uidLink, customCode = code, customLink = customLink)
    }

    // ===== 文本工具 =====

    internal fun stripTags(s: String): String =
        unescapeHtml(s.replace(Regex("(?s)<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    internal fun unescapeHtml(s: String): String = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'")
        .replace("&#160;", " ").replace("&nbsp;", " ")

    /** Cloudflare 邮箱混淆：首字节是异或密钥。 */
    internal fun decodeCfEmail(hex: String): String {
        if (hex.length < 4) return ""
        val key = hex.substring(0, 2).toIntOrNull(16) ?: return ""
        val sb = StringBuilder()
        var i = 2
        while (i + 1 < hex.length) {
            val b = hex.substring(i, i + 2).toIntOrNull(16) ?: break
            sb.append(((b xor key) and 0xFF).toChar())
            i += 2
        }
        return sb.toString()
    }

    /** `user@example.com` → `us**@example.com`（保留前 2 位与域名）。 */
    internal fun maskEmail(email: String): String {
        val at = email.indexOf('@')
        if (at <= 0) return email
        val name = email.substring(0, at)
        val keep = when {
            name.length <= 2 -> 1
            name.length <= 4 -> 2
            else -> 2
        }
        return name.take(keep) + "*".repeat(maxOf(2, name.length - keep)) + email.substring(at)
    }

    internal fun numberText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val d = raw.trim().toDoubleOrNull() ?: return raw.trim()
        return java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()
    }
}
