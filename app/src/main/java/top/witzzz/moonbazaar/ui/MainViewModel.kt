package top.witzzz.moonbazaar.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.witzzz.moonbazaar.data.Account
import top.witzzz.moonbazaar.data.MbTokenStore
import top.witzzz.moonbazaar.data.MoonRepository
import top.witzzz.moonbazaar.data.Session
import top.witzzz.moonbazaar.data.SiteApi
import top.witzzz.moonbazaar.data.SiteRefresh

// 登录/会话
sealed class AuthUi {
    data object Unknown : AuthUi()
    data object LoggedOut : AuthUi()
    data object LoggedIn : AuthUi()
}

// 账号信息 (GET /proxy/account/status)
data class AccountInfo(
    val uid: String = "",
    val username: String = "",
    val emailMasked: String = "",
    val emailVerified: Boolean = true,
    val status: String = "",
    val registeredAt: String = "",
    val isBanned: Boolean = false,
    val banReason: String = ""
)

// 首页 hero
data class HomeUi(
    val loading: Boolean = false,
    val gc: String = "—",
    val account: AccountInfo = AccountInfo(),
    val qualityScore: Int = 0,
    val loadingStage: HomeLoadingStage = HomeLoadingStage.SESSION
)

enum class HomeLoadingStage { SESSION, ACCOUNT, RETRY }

data class BanState(val banned: Boolean = false, val reason: String = "", val date: String = "")

// 交易流水一条（金额保留原始小数，不做取整）
data class TransactionRecord(
    val createdAt: String = "",
    val typeName: String = "",
    val description: String = "",
    val amountText: String = "0",
    val isGain: Boolean = true
) {
    /** 展示用：正数补 "+"，负数原样（本身带 "-"）。 */
    val displayAmount: String
        get() = if (isGain && !amountText.startsWith("+")) "+$amountText" else amountText
}

// Withdraw 商品卡
data class WithdrawProduct(
    val id: Long,
    val methodZh: String,
    val labelZh: String,
    val categoryZh: String,
    val descZh: String,
    val unitZh: String,
    val deliveryFieldZh: String,
    val pricingType: String,          // fixed | rate
    val fixedCostGc: String,          // 空串则按 rate
    val gcPerUnit: String,
    val minimumAmount: String,
    val maximumAmount: String,
    val apiOk: Boolean,
    val rawText: String
) {
    val bodyText: String get() = rawText
}

// 问卷一条
data class SurveyItem(
    val provider: String = "",      // 展示用：提供商全名（provider_full，如 "CPX Research"）
    val providerKey: String = "",   // 原始 provider 字段（如 "cpx"），用于 provider_status 过滤
    val surveyId: String = "",
    val reward: String = "0",   // 单位 GC
    val loi: String = "",       // 问卷时长
    val url: String = "",
    val score: Int = -1,          // 推荐数（0–100，站点给 score；-1 表示没有该数据）
    val ratingAvg: Double = -1.0, // 好评（0–5 星，站点给 rating_avg；-1 表示没有）
    val ratingCount: Int = 0,     // 好评数（评分人数，站点给 rating_count）
    val payoutValue: Double = 0.0,// 排序用的数值金额
    val loiValue: Int = 0         // 排序用的数值时长
) {
    /** 是否有推荐数可展示（目前 prime / cpx 有）。 */
    val hasScore: Boolean get() = score >= 0
    /** 是否有好评可展示（评分人数为 0 且分数为 0 时视为没有）。 */
    val hasRating: Boolean get() = ratingAvg > 0.0 || ratingCount > 0
    /** 是否展示「推荐 / 好评」这行（站点只在 prime / cpx 上提供）。 */
    val showsMeta: Boolean get() = providerKey.equals("prime", true) || providerKey.equals("cpx", true)
}

/** 问卷排序方式（提供商筛选优先，排序只作用于筛选后的列表）。 */
enum class SurveySort(val label: String) {
    DEFAULT("默认"),
    MATCH("推荐"),
    PAYOUT("金额"),
    LOI("耗时"),
    RATING("好评")
}

/** 可筛选的提供商（按用户给定顺序；显示名用数据里的 provider_full）。 */
val SURVEY_PROVIDERS: List<String> = listOf(
    "prime", "zlexq", "cpx", "cherries", "biobrain", "theoremreach", "marketxcel"
)

/**
 * 筛选 + 排序：**先按提供商筛选（优先级最高）**，再在结果内排序。
 *
 * 金额 / 推荐 / 好评按**从高到低**；耗时按**从低到高**（时长短的排前面，更容易先做）。
 * 缺失该字段的问卷（如非 prime/cpx 没有 rating_avg）排在最后，不影响其它项。
 */
fun filterAndSortSurveys(
    list: List<SurveyItem>,
    providerKey: String,
    sort: SurveySort
): List<SurveyItem> {
    val filtered = if (providerKey.isBlank() || providerKey == "all") list
    else list.filter { it.providerKey.equals(providerKey, ignoreCase = true) }
    return when (sort) {
        SurveySort.DEFAULT -> filtered
        SurveySort.PAYOUT -> filtered.sortedByDescending { it.payoutValue }
        SurveySort.LOI -> filtered.sortedBy { it.loiValue }
        SurveySort.MATCH -> filtered.sortedByDescending { it.score }
        SurveySort.RATING -> filtered.sortedByDescending { it.ratingAvg }
    }
}

// 主要问卷页面状态
data class SurveysUiState(
    val loading: Boolean = false,
    val message: String = "",
    val countryCode: String = "",
    val qualityScore: Int = 0,
    val surveys: List<SurveyItem> = emptyList(),
    val providerKey: String = "all",
    val sort: SurveySort = SurveySort.DEFAULT
) {
    /** 筛选 + 排序后的最终展示列表。 */
    val shown: List<SurveyItem> get() = filterAndSortSurveys(surveys, providerKey, sort)

    /** 每个提供商有多少份问卷。 */
    fun countOf(key: String): Int =
        if (key == "all") surveys.size
        else surveys.count { it.providerKey.equals(key, ignoreCase = true) }
}

/**
 * 启动时向 Worker 申请的 MoonBazaar 官方 token（GET /home/mb_token）。
 *
 * 这里只记录「拿没拿到、什么时候过期」这类可展示信息，
 * token 本体放在 [top.witzzz.moonbazaar.data.MbTokenStore] 内存里，不进 UI 状态、不落盘。
 */
data class MbTokenUi(
    val loading: Boolean = false,
    val ok: Boolean = false,
    val uid: String = "",
    val expiresAt: Long = 0L,
    val expired: Boolean = false,
    val hasRefresh: Boolean = false,
    val scopeCount: Int = 0,
    val message: String = ""
)

class MainViewModel : ViewModel() {

    private val _auth = MutableStateFlow<AuthUi>(AuthUi.Unknown)
    val auth: StateFlow<AuthUi> = _auth.asStateFlow()
    private val _authNote = MutableStateFlow("")
    val authNote: StateFlow<String> = _authNote.asStateFlow()

    private val _home = MutableStateFlow(HomeUi())
    val home: StateFlow<HomeUi> = _home.asStateFlow()

    private val _ban = MutableStateFlow<BanState>(BanState())
    val ban: StateFlow<BanState> = _ban.asStateFlow()

    private val _lottery = MutableStateFlow(LotteryUi())
    val lottery: StateFlow<LotteryUi> = _lottery.asStateFlow()

    // ---- 多账号 ----
    val accounts: StateFlow<List<Account>> = Session.accounts
    val currentKey: StateFlow<String?> = Session.currentKey

    // ==================================================================
    // 账号作用域
    //
    // 切换账号 / 登出时：取消上一个账号的在途请求，并递增世代号。
    // 每个请求在发起时快照「世代号 + 令牌」，网络返回后先校验世代号，
    // 只有仍属于当前账号的响应才允许写入界面状态。
    //
    // 为什么不能只靠取消：OkHttp 的 execute() 是阻塞调用，不响应协程取消，
    // 取消后协程体仍会继续执行到下一个挂起点，所以必须再校验一次世代号。
    // ==================================================================
    private var accountGeneration = 0L
    private val accountJobs = mutableListOf<Job>()

    /** 当前作用域对应的账号令牌，用于发现「账号在别处被改掉」的情况。 */
    private var scopeToken: String? = null

    /**
     * 当前作用域对应的账号主键。
     *
     * 官网 Cookie 登录的账号没有 Worker token（[scopeToken] 恒为 null），
     * 只比 token 会漏掉「两个 Cookie 账号互相切换」的情况，所以还要比主键。
     */
    private var scopeKey: String? = null

    /** 使当前账号作用域失效：取消在途请求，并让它们的响应无法再写入界面。 */
    private fun invalidateAccountScope() {
        accountJobs.forEach { it.cancel() }
        accountJobs.clear()
        accountGeneration++
        scopeToken = currentToken()
        scopeKey = Session.currentKey.value
    }

    private fun isCurrentScope(generation: Long): Boolean = generation == accountGeneration

    /** 当前账号的令牌；未登录（空 / 全空白）时返回 null。 */
    private fun currentToken(): String? = Session.tokenValue?.takeIf { it.isNotBlank() }

    /**
     * 每个账号相关请求的入口：返回该请求应绑定的令牌（未登录返回 null）。
     *
     * 若发现当前令牌与作用域记录的令牌不一致，说明账号在**别处**被改过
     * （例如已有账号上「添加账号」成功后 `Session.addAndSelect` 直接切了当前账号），
     * 此时先作废旧作用域，保证旧账号的在途响应不会写进新账号的界面。
     */
    private fun beginAccountRequest(): String? {
        val token = currentToken()
        if (token != scopeToken || Session.currentKey.value != scopeKey) invalidateAccountScope()
        return token
    }

    /** 当前是否有账号（官网 Cookie 登录的账号没有 token，但同样算已登录）。 */
    private fun hasAccount(): Boolean = Session.currentKey.value != null

    /**
     * 账号已变更后的统一收尾：作废旧作用域、清空界面，并按当前是否仍有账号决定重新拉取还是置为登出。
     * @param note 切换过程中的提示文案
     */
    private fun applyAccountChange(note: String) {
        invalidateAccountScope()
        clearAccountUiState(note)
        if (Session.currentKey.value != null) {
            _auth.value = AuthUi.Unknown
            refreshAuthState()
            reloadAll()
        } else {
            _auth.value = AuthUi.LoggedOut
        }
    }

    /** 在账号作用域内发起请求，回调参数为发起时的世代号。 */
    private fun launchInAccountScope(block: suspend (Long) -> Unit) {
        accountJobs.removeAll { it.isCompleted }
        val generation = accountGeneration
        accountJobs += viewModelScope.launch(Dispatchers.IO) { block(generation) }
    }

    // ---- transactions (paginated) ----
    data class TxUi(
        val loading: Boolean = false,
        val records: List<TransactionRecord> = emptyList(),
        val total: Int = 0,
        val limit: Int = 25,
        val hasMore: Boolean = false,
        val message: String = ""
    )

    private val _tx = MutableStateFlow(TxUi())
    val tx: StateFlow<TxUi> = _tx.asStateFlow()

    // ---- redeem ----
    private val _redeem = MutableStateFlow(RedemptionUiState())
    val redeem: StateFlow<RedemptionUiState> = _redeem.asStateFlow()

    // ---- referral ----
    private val _referral = MutableStateFlow(ReferralUiState())
    val referral: StateFlow<ReferralUiState> = _referral.asStateFlow()

    // ---- withdraw products ----
    private val _products = MutableStateFlow<List<WithdrawProduct>>(emptyList())
    val products: StateFlow<List<WithdrawProduct>> = _products.asStateFlow()

    private val _withdrawMsg = MutableStateFlow<String>("")
    val withdrawMsg: StateFlow<String> = _withdrawMsg.asStateFlow()

    // ---- surveys ----
    private val _surveys = MutableStateFlow(SurveysUiState())
    val surveys: StateFlow<SurveysUiState> = _surveys.asStateFlow()

    // ---- MoonBazaar token（每次启动申请一次） ----
    private val _mbToken = MutableStateFlow(MbTokenUi())
    val mbToken: StateFlow<MbTokenUi> = _mbToken.asStateFlow()

    init {
        refreshAuthState()
        loadHome()
        loadSurveys()
        loadTransactions(0)
        loadReferral()
        loadProducts()
        fetchMbToken()
    }

    // ===== 会话 =====
    fun refreshAuthState() {
        val token = beginAccountRequest()
        // Worker API 已弃用：登录态直接看官网 Cookie 在不在。
        val cookie = siteCookieOf(Session.accountFor(token))
        if (cookie.isBlank()) {
            _auth.value = AuthUi.LoggedOut
            _authNote.value = "会话无效，请登录"
            return
        }
        _auth.value = AuthUi.LoggedIn
        _authNote.value = "已登录"
    }

    // ===== MoonBazaar token =====

    /**
     * 启动时向 Worker 申请 MoonBazaar 官方 token（`GET /home/mb_token`）。
     *
     * - 每次 App 启动（ViewModel 创建）都会调用一次；登录 / 切换账号后 [reloadAll] 也会再调用，
     *   保证内存里的 token 始终属于当前账号。
     * - 只放内存（[MbTokenStore]），不写 SharedPreferences、不打印明文。
     * - 失败（会话过期 / 尚未完成 OAuth）只记录提示，不打断其它页面的加载。
     */
    fun fetchMbToken() {
        val token = beginAccountRequest()
        if (token == null) {
            _mbToken.value = MbTokenUi()
            MbTokenStore.clear()
            return
        }
        _mbToken.value = _mbToken.value.copy(loading = true)
        launchInAccountScope { generation ->
            val (t, err) = MoonRepository.mbToken(token)
            if (!isCurrentScope(generation)) return@launchInAccountScope
            if (t == null) {
                MbTokenStore.clear()
                _mbToken.value = MbTokenUi(
                    loading = false,
                    message = err.ifEmpty { "获取 MoonBazaar Token 失败" }
                )
                Log.w("MbToken", "fetch failed: ${err.take(200)}")
                return@launchInAccountScope
            }
            MbTokenStore.update(t)
            // 与 session token / 官网 zlex_token 一起按账号存档，重启后仍能对得上
            Session.updateMbToken(
                accessToken = t.accessToken,
                refreshToken = t.refreshToken,
                expiresAt = t.expiresAt,
                sessionToken = token
            )
            _mbToken.value = MbTokenUi(
                loading = false,
                ok = true,
                uid = t.uid,
                expiresAt = t.expiresAt,
                expired = t.expired,
                hasRefresh = t.refreshToken.isNotBlank(),
                scopeCount = t.scopeCount,
                message = if (t.expired) "Token 已过期" else "已获取"
            )
            // 只记录元信息，绝不打印 token 本身
            Log.i("MbToken", "ok uid=${t.uid} scope=${t.scopeCount} " +
                "expired=${t.expired} refresh=${t.refreshToken.isNotBlank()}")
        }
    }

    /** 清空所有与账号相关的界面数据（切换账号 / 登出时必须调用，否则会残留上一个账号的信息）。 */
    private fun clearAccountUiState(note: String) {        _home.value = HomeUi()
        _ban.value = BanState()
        _lottery.value = LotteryUi()
        stopAutoSpin()
        clearAutoSpinLog()
        _tx.value = TxUi()
        _redeem.value = RedemptionUiState()
        _referral.value = ReferralUiState()
        _products.value = emptyList()
        _withdrawMsg.value = ""
        _surveys.value = SurveysUiState()
        _mbToken.value = MbTokenUi()
        MbTokenStore.clear()
        _authNote.value = note
    }

    /** 重新拉取当前账号的全部数据。 */
    fun reloadAll() {
        loadHome()
        loadSurveys()
        loadTransactions(0)
        loadReferral()
        loadProducts()
        fetchMbToken()
    }

    /** 退出当前账号：吊销服务端 session 并移除本地该账号；若还有其它账号则自动切过去。 */
    fun logout() {
        val key = Session.currentKey.value
        val token = Session.tokenValue
        // 先让旧账号的在途请求全部失效，再发起吊销请求
        invalidateAccountScope()
        launchInAccountScope { generation ->
            MoonRepository.logout(token)     // 用该账号自己的令牌尽力吊销 Worker session
            if (key != null) Session.removeByKey(key) else Session.clear()
            // 期间用户可能已经切到别的账号：本地已移除，但界面交给新的账号作用域负责
            if (!isCurrentScope(generation)) return@launchInAccountScope
            applyAccountChange("未登录")
        }
    }

    /** 切换到指定账号（uid key）。 */
    fun switchAccount(key: String) {
        if (key == Session.currentKey.value) return
        Session.selectByKey(key)
        // 切换后立刻作废旧账号的在途请求，避免旧响应覆盖新账号界面
        applyAccountChange("正在切换账号…")
    }

    /** 移除指定账号；若移除的是当前账号会自动切换到其它账号。 */
    fun removeAccount(key: String) {
        val wasCurrent = key == Session.currentKey.value
        Session.removeByKey(key)
        if (!wasCurrent) return
        applyAccountChange("已移除该账号")
    }

    // ===== 首页 =====
    fun loadHome() {
        val token = beginAccountRequest()
        if (!hasAccount()) return
        _home.value = _home.value.copy(loading = true, loadingStage = HomeLoadingStage.SESSION)
        launchInAccountScope { generation ->
            // 官网只读：账户页 HTML（资料）+ 提现页 HTML（余额）+ 问卷接口（质量分/地区）
            SiteRefresh.refreshIfStale()
            if (!isCurrentScope(generation)) return@launchInAccountScope
            _home.value = _home.value.copy(loadingStage = HomeLoadingStage.ACCOUNT)
            var acct = Session.accountFor(token)
            var r = SiteApi.home(siteCookieOf(acct))
            if (r.first == null) {
                if (!isCurrentScope(generation)) return@launchInAccountScope
                _home.value = _home.value.copy(loadingStage = HomeLoadingStage.RETRY)
                SiteRefresh.refresh(minGapMs = 0L)
                acct = Session.accountFor(token)
                r = SiteApi.home(siteCookieOf(acct))
            }
            if (!isCurrentScope(generation)) return@launchInAccountScope
            val h = r.first
            if (h == null) {
                _home.value = HomeUi(loading = false, gc = "—")
                _authNote.value = r.second.ifEmpty { "无法读取官网数据" }
                return@launchInAccountScope
            }
            val info = AccountInfo(
                uid = h.uid,
                username = h.username,
                emailMasked = h.emailMasked,
                emailVerified = h.emailVerified,
                status = if (h.banned) "已封禁" else "active",
                registeredAt = h.registeredAt
            )
            if (h.banned) {
                // 封号：站点把 /home 渲染成封禁通知，其它只读接口对封禁号也没有意义，直接停下。
                if (info.uid.isNotBlank()) Session.identify(token, info.uid, info.username)
                _ban.value = BanState(banned = true, reason = h.banReason, date = h.banDate)
                _home.value = HomeUi(loading = false, gc = "—", account = info)
                _tx.value = TxUi()
                _referral.value = ReferralUiState()
                _products.value = emptyList()
                _surveys.value = SurveysUiState(
                    message = "账号已封禁" + if (h.banReason.isBlank()) "" else "：${h.banReason}"
                )
                _authNote.value = "账号已被封禁"
                return@launchInAccountScope
            }
            _ban.value = BanState()
            _home.value = HomeUi(
                loading = false,
                // 主页只显示整数 GC（舍弃小数），与网页端「可用余额」一致
                gc = h.balanceGc.substringBefore('.').ifEmpty { "0" },
                account = info,
                qualityScore = h.qualityScore
            )
            _authNote.value = "已登录"
            if (info.uid.isNotBlank()) Session.identify(token, info.uid, info.username)
        }
    }

    // ===== 交易流水（动态 limit：先探测 total，再按总数拉取） =====
    // 单次请求条数安全上限：total 超过它时回退为多页加载，避免被上游拒绝或卡顿。
    private val txCap = 500
    private val refCap = 500

    /**
     * @param offset 偏移。传 0 表示「刷新」：先用 limit=1 探测请求拿到 total，
     *               再用 limit=min(total, txCap) 拉取记录。
     */
    fun loadTransactions(offset: Int = 0) {
        val token = beginAccountRequest()
        if (!hasAccount()) return
        if (_ban.value.banned) return
        val cur = _tx.value
        if (offset > 0 && (cur.loading || !cur.hasMore)) return
        _tx.value = cur.copy(
            loading = true,
            message = if (offset == 0) "正在获取记录总数…" else cur.message
        )
        launchInAccountScope { generation ->
            SiteRefresh.refreshIfStale()
            var acct = Session.accountFor(token)
            // ① 探测请求：拿总数
            var total = cur.total
            if (offset == 0) {
                val (probe, probeErr) = SiteApi.transactions(siteCookieOf(acct), limit = 1, offset = 0)
                if (!isCurrentScope(generation)) return@launchInAccountScope
                if (probe == null) {
                    _tx.value = TxUi(loading = false, message = probeErr.ifEmpty { "无法获取交易记录" })
                    return@launchInAccountScope
                }
                total = probe.total
                if (total <= 0) {
                    _tx.value = TxUi(loading = false, total = 0, hasMore = false, message = "暂无交易记录")
                    return@launchInAccountScope
                }
            }

            // ② 正式请求：limit = min(total, 上限)；翻页时沿用同一页大小
            val pageSize = if (offset == 0) minOf(total, txCap) else cur.limit
            var (page, err) = SiteApi.transactions(siteCookieOf(acct), limit = pageSize, offset = offset)
            if (page == null) {
                SiteRefresh.refresh(minGapMs = 0L)
                acct = Session.accountFor(token)
                val retry = SiteApi.transactions(siteCookieOf(acct), limit = pageSize, offset = offset)
                page = retry.first
                err = retry.second
            }
            if (!isCurrentScope(generation)) return@launchInAccountScope
            if (page == null) {
                _tx.value = cur.copy(loading = false, message = err.ifEmpty { "暂无交易数据" })
                return@launchInAccountScope
            }
            val list = page.rows.map {
                TransactionRecord(
                    createdAt = it.createdAt,
                    typeName = it.typeName,
                    description = it.description,
                    amountText = it.amount.ifEmpty { "0" },
                    isGain = it.gain
                )
            }
            val combined = if (offset == 0) list else cur.records + list
            _tx.value = TxUi(
                loading = false,
                records = combined,
                total = total,
                limit = pageSize,
                hasMore = combined.size < total,
                message = "共 $total 条记录"
            )
        }
    }

    // ===== redeem =====
    /**
     * 兑换码：Worker API 已弃用，且兑换属于**写接口**，App 不代发请求，
     * 只提示去官网兑换页完成。
     */
    fun redeem(code: String) {
        _redeem.value = RedemptionUiState(
            done = true,
            okHttp = false,
            note = "请在官网兑换码页面完成兑换（App 只读取数据，不代发写请求）",
            body = if (code.isBlank()) "" else "要兑换的码：$code"
        )
    }

    fun resetRedeem() {
        _redeem.value = RedemptionUiState()
    }

    // ===== referral =====
    fun loadReferral() {
        val token = beginAccountRequest()
        if (!hasAccount()) return
        if (_ban.value.banned) return
        _referral.value = _referral.value.copy(loading = true)
        launchInAccountScope { generation ->
            SiteRefresh.refreshIfStale()
            var acct = Session.accountFor(token)
            var r = SiteApi.referral(siteCookieOf(acct))
            if (r.first == null) {
                SiteRefresh.refresh(minGapMs = 0L)
                acct = Session.accountFor(token)
                r = SiteApi.referral(siteCookieOf(acct))
            }
            if (!isCurrentScope(generation)) return@launchInAccountScope
            val data = r.first
            if (data == null) {
                _referral.value = ReferralUiState(
                    loading = false,
                    message = r.second.ifEmpty { "无法获取邀请数据" })
                return@launchInAccountScope
            }
            // 佣金按站点规则「被邀请人收益的 5%」估算；用 BigDecimal 避免浮点尾巴
            val earned = data.items.fold(java.math.BigDecimal.ZERO) { acc, i ->
                acc + (i.totalEarned.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO)
            }
            val commission = earned.multiply(java.math.BigDecimal("0.05"))
                .setScale(2, java.math.RoundingMode.DOWN)
                .stripTrailingZeros().toPlainString()
            _referral.value = ReferralUiState(
                loading = false,
                message = if (data.hasMore) "仅显示前 ${data.items.size} 位邀请人" else "",
                totalInvites = data.items.size,
                commissionEarnedGc = commission.ifEmpty { "0" },
                invites = data.items.map {
                    InviteeRow(
                        id = it.id,
                        username = it.username,
                        createdAt = it.createdAt,
                        totalEarnedGc = it.totalEarned,
                        progress = it.progress
                    )
                },
                uidLink = data.uidLink,
                customCode = data.customCode,
                customLink = data.customLink
            )
        }
    }

    // ===== 主要问卷 =====
    // ===== surveys =====

    /** 切换提供商筛选（"all" 表示全部）。 */
    fun setSurveyProvider(key: String) {
        _surveys.value = _surveys.value.copy(providerKey = key)
    }

    /** 切换排序方式（金额 / 耗时 / 推荐 / 好评，从高到低）。 */
    fun setSurveySort(sort: SurveySort) {
        _surveys.value = _surveys.value.copy(sort = sort)
    }

    /**
     * 取某账号的官网 Cookie 串：优先用保存的完整 Cookie（不假定里面有 zlex_token），
     * 老账号没有完整串时退回 `zlex_token` / `PHPSESSID` 能拼出的部分。
     */
    private fun siteCookieOf(acct: Account?): String {
        val raw = acct?.cookies.orEmpty()
        if (raw.isNotBlank()) return raw
        val t = acct?.siteToken.orEmpty()
        val s = acct?.siteSession.orEmpty()
        return when {
            t.isNotBlank() && s.isNotBlank() -> "zlex_token=$t; PHPSESSID=$s"
            t.isNotBlank() -> "zlex_token=$t"
            s.isNotBlank() -> "PHPSESSID=$s"
            else -> ""
        }
    }

    fun loadSurveys() {
        val token = beginAccountRequest()
        if (!hasAccount()) return
        if (_ban.value.banned) {
            _surveys.value = SurveysUiState(
                message = _ban.value.reason.ifEmpty { "账号已封禁，无法查看问卷" })
            return
        }
        _surveys.value = _surveys.value.copy(loading = true, message = "")
        launchInAccountScope { generation ->
            // 只走官网直连 get_surveys.php（站点完整 Cookie，与网页端同源数据）；
            // 失败就报错，不回退 Worker 代理。
            val used = "site"
            var data: JSONObject? = null
            var err = ""
            // 官网凭证每小时轮换：陈旧就先访问 /home 换一份，再请求。
            SiteRefresh.refreshIfStale()
            var acct = Session.accountFor(token)
            var r = MoonRepository.siteSurveys(siteCookieOf(acct))
            if (r.first == null) {
                Log.w("SiteSurveys", "retry after refresh: ${r.second}")
                SiteRefresh.refresh(minGapMs = 0L)
                acct = Session.accountFor(token)
                r = MoonRepository.siteSurveys(siteCookieOf(acct))
            }
            data = r.first
            err = r.second
            if (!isCurrentScope(generation)) return@launchInAccountScope
            // 官网直连：{status:"success", country_code, cpx_enabled, …, data:[…]}
            val env = data?.optJSONObject("data") ?: data
            val items = env?.optJSONArray("surveys") ?: data?.optJSONArray("data")
            if (env == null) {
                _surveys.value = SurveysUiState(loading = false,
                    message = err.ifEmpty { "无法获取问卷" })
                return@launchInAccountScope
            }
            Log.i("SiteSurveys", "loaded via $used, count=${items?.length() ?: 0}")

            val country = env.optString("country_code")
            val quality = env.optInt("quality_score", 0)

            // provider_status: { "cpx": true, … } —— 为 false 的提供商问卷不显示；
            // 官网直连则用扁平开关 cpx_enabled / prime_enabled / theoremreach_enabled …
            val statusObj = env.optJSONObject("provider_status")
            fun providerEnabled(p: String): Boolean {
                if (p.isBlank()) return true
                if (statusObj != null) {
                    val keys = statusObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k.equals(p, ignoreCase = true)) return statusObj.optBoolean(k, true)
                    }
                    return true   // 未列出的提供商不隐藏
                }
                return env.optBoolean("${p}_enabled", true)
            }

            val arr = items
            val list = mutableListOf<SurveyItem>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val j = arr.optJSONObject(i) ?: continue
                    // 过滤用原始 key（provider_status 里的键，如 "cpx"）
                    val providerKey = j.optString("provider")
                    if (!providerEnabled(providerKey)) continue                    // 展示用全名：provider_full（如 "CPX Research"），缺失时回退原始值
                    val providerName = j.optString("provider_full").ifBlank { providerKey }
                    // 真实字段：id / payout / loi / score / match / rating_avg / rating_count / link
                    val payout = if (j.has("payout")) j.opt("payout") else j.opt("reward")
                    val payoutValue = when (val v = payout) {
                        is Number -> v.toDouble()
                        is String -> v.toDoubleOrNull() ?: 0.0
                        else -> 0.0
                    }
                    val loiValue = when (val v = j.opt("loi")) {
                        is Number -> v.toInt()
                        is String -> v.toDoubleOrNull()?.toInt() ?: 0
                        else -> 0
                    }
                    list.add(
                        SurveyItem(
                            provider = providerName,
                            providerKey = providerKey,
                            surveyId = if (j.has("id")) j.opt("id")?.toString().orEmpty()
                            else j.opt("survey_id")?.toString().orEmpty(),
                            reward = numberText(payout).ifEmpty { "0" },
                            loi = numberText(j.opt("loi")),
                            url = j.optString("link").ifBlank { j.optString("url") },
                            score = if (j.has("score")) j.optInt("score", -1) else -1,
                            ratingAvg = if (j.has("rating_avg")) j.optDouble("rating_avg", -1.0) else -1.0,
                            ratingCount = if (j.has("rating_count")) j.optInt("rating_count", 0) else 0,
                            payoutValue = payoutValue,
                            loiValue = loiValue
                        )
                    )
                }
            }
            val prev = _surveys.value
            _surveys.value = SurveysUiState(
                loading = false,
                message = if (list.isEmpty()) "当前没有可做的问卷" else "共 ${list.size} 份可做问卷",
                countryCode = country,
                qualityScore = quality,
                surveys = list,
                // 刷新后保留用户选择的筛选/排序；提供商已不存在则回退到「全部」
                providerKey = if (prev.providerKey == "all" ||
                    list.any { it.providerKey.equals(prev.providerKey, ignoreCase = true) }
                ) prev.providerKey else "all",
                sort = prev.sort
            )
        }
    }

    // ===== withdraw products =====
    fun loadProducts() {
        val token = beginAccountRequest()
        if (!hasAccount()) return
        if (_ban.value.banned) return
        launchInAccountScope { generation ->
            _withdrawMsg.value = "加载中…"
            SiteRefresh.refreshIfStale()
            var acct = Session.accountFor(token)
            var r = SiteApi.withdrawOverview(siteCookieOf(acct))
            if (r.first == null) {
                SiteRefresh.refresh(minGapMs = 0L)
                acct = Session.accountFor(token)
                r = SiteApi.withdrawOverview(siteCookieOf(acct))
            }
            if (!isCurrentScope(generation)) return@launchInAccountScope
            val overview = r.first
            if (overview == null) {
                _products.value = emptyList()
                _withdrawMsg.value = r.second.ifEmpty { "无提现产品" }
                return@launchInAccountScope
            }
            val out = mutableListOf<WithdrawProduct>()
            // 每个分类的商品都是懒加载的，这里逐个读取（全是 GET，不会改变账号数据）
            for (m in overview.methods) {
                val (list, _) = SiteApi.withdrawProducts(siteCookieOf(acct), m)
                list?.forEach { p ->
                    out.add(
                        WithdrawProduct(
                            id = p.id.toLongOrNull() ?: 0L,
                            methodZh = m.name,
                            labelZh = p.label,
                            categoryZh = m.name,
                            descZh = p.desc,
                            unitZh = p.unit,
                            deliveryFieldZh = p.placeholder,
                            pricingType = p.type,
                            fixedCostGc = if (p.type == "rate") "" else p.cost,
                            gcPerUnit = if (p.type == "rate") p.cost else "",
                            minimumAmount = p.min,
                            maximumAmount = p.max,
                            apiOk = p.instantStock > 0 || p.type == "rate",
                            rawText = buildString {
                                append(p.label)
                                if (p.cost.isNotBlank()) append(" · ").append(p.cost)
                                if (p.unit.isNotBlank()) append(' ').append(p.unit)
                                if (p.min.isNotBlank()) append(" · 最少 ").append(p.min)
                                if (p.max.isNotBlank()) append(" · 最多 ").append(p.max)
                                if (p.desc.isNotBlank()) append(" · ").append(p.desc)
                            }
                        )
                    )
                }
            }
            _products.value = out
            _withdrawMsg.value = buildString {
                if (overview.balanceGc.isNotBlank()) append("可用余额 ").append(overview.balanceGc).append(" GC · ")
                append(if (out.isEmpty()) "（暂无可用提现产品）" else "共 ${out.size} 个提现商品")
            }
        }
    }

    // ===== 游戏（运气游戏，只读轮询） =====

    /** 读「即时幸运房间」状态；[silent] 为 true 时不显示 loading（3 秒轮询用）。 */
    fun loadLottery(silent: Boolean = false) {
        val token = beginAccountRequest()
        if (!hasAccount()) return
        if (_ban.value.banned) return
        if (!silent) _lottery.value = _lottery.value.copy(loading = true, error = "")
        launchInAccountScope { generation ->
            var acct = Session.accountFor(token)
            var r = SiteApi.lotteryRoom(siteCookieOf(acct))
            if (r.first == null) {
                SiteRefresh.refresh(minGapMs = 0L)
                acct = Session.accountFor(token)
                r = SiteApi.lotteryRoom(siteCookieOf(acct))
            }
            if (!isCurrentScope(generation)) return@launchInAccountScope
            val room = r.first
            _lottery.value = if (room == null) {
                _lottery.value.copy(loading = false, error = r.second.ifEmpty { "无法读取游戏房间" })
            } else {
                _lottery.value.copy(loading = false, room = room, error = "")
            }
        }
    }

    /** 会改动账号：用户点「加入房间」才调用。 */
    fun joinLotteryRoom() {
        val token = beginAccountRequest()
        if (!hasAccount() || _ban.value.banned) return
        _lottery.value = _lottery.value.copy(joining = true, error = "", roomNotice = "")
        launchInAccountScope { generation ->
            val acct = Session.accountFor(token)
            val (act, err) = SiteApi.joinLotteryRoom(siteCookieOf(acct))
            if (!isCurrentScope(generation)) return@launchInAccountScope
            _lottery.value = _lottery.value.copy(
                joining = false,
                roomNotice = act?.message.orEmpty(),
                error = if (act == null) err else ""
            )
            loadLottery(silent = true)
        }
    }

    /** 会改动账号：用户点「转一次」才调用。 */
    fun spinLottery() {
        val token = beginAccountRequest()
        if (!hasAccount() || _ban.value.banned) return
        _lottery.value = _lottery.value.copy(spinning = true, error = "", spinNotice = "")
        launchInAccountScope { generation ->
            val acct = Session.accountFor(token)
            val (act, err) = SiteApi.spinLottery(siteCookieOf(acct))
            if (!isCurrentScope(generation)) return@launchInAccountScope
            val text = when {
                act == null -> ""
                act.ok -> buildString {
                    append(act.message)
                    // 官网文案里通常已经带了金额，重复时就不再追加
                    val amount = act.amountChange.trimStart('-', '+')
                    val already = amount.isNotBlank() && act.message.contains(amount)
                    if (act.amountChange.isNotBlank() && !already) {
                        append("　")
                        append(if (act.isWin) "+" else "").append(act.amountChange)
                        append(" GC")
                    }
                    if (act.winRate.isNotBlank() || act.loseRate.isNotBlank()) {
                        append("\n胜率 ").append(act.winRate.ifEmpty { "—" })
                        append(" · 负率 ").append(act.loseRate.ifEmpty { "—" })
                    }
                }
                else -> act.message
            }
            _lottery.value = _lottery.value.copy(
                spinning = false,
                spinNotice = text,
                lastWin = act?.takeIf { it.ok }?.isWin,
                error = if (act == null) err else ""
            )
            loadLottery(silent = true)
        }
    }

    // ---- 自动抽奖（多线程反复调用 spin，只有用户点了「开始」才会跑）
    private val _autoSpin = MutableStateFlow(AutoSpinUi())
    val autoSpin: StateFlow<AutoSpinUi> = _autoSpin.asStateFlow()

    private var autoSpinJob: Job? = null
    private val autoSpinQueue = java.util.ArrayDeque<AutoSpinLine>()
    private var autoSpins = 0
    private var autoWins = 0
    private var autoLosses = 0
    private var autoNet = 0.0
    private var autoBalance = ""
    @Volatile private var autoIntervalMs = 0
    @Volatile private var autoStopProfit = 0.0
    @Volatile private var autoStopLoss = 0.0

    fun startAutoSpin(
        threads: Int,
        mode: String,
        safe: Boolean = false,
        intervalMs: Int = 0,
        stopProfit: Double = 0.0,
        stopLoss: Double = 0.0
    ) {
        if (_autoSpin.value.running) return
        val n = threads.coerceIn(1, 128)
        autoIntervalMs = if (safe) intervalMs.coerceIn(0, 60_000) else 0
        autoStopProfit = if (safe) stopProfit.coerceAtLeast(0.0) else 0.0
        autoStopLoss = if (safe) stopLoss.coerceAtLeast(0.0) else 0.0
        synchronized(autoSpinQueue) {
            autoSpinQueue.clear()
            autoSpins = 0; autoWins = 0; autoLosses = 0; autoNet = 0.0; autoBalance = ""
        }
        _autoSpin.value = AutoSpinUi(
            running = true, threads = n, mode = mode, safe = safe,
            intervalMs = autoIntervalMs
        )
        autoSpinJob = viewModelScope.launch(Dispatchers.IO) {
            val publisher = launch {
                while (isActive) {
                    delay(200L)
                    publishAutoSpin()
                }
            }
            try {
                supervisorScope {
                    repeat(n) { index -> launch { autoSpinWorker(index) } }
                }
            } finally {
                publisher.cancel()
                publishAutoSpin()
                _autoSpin.value = _autoSpin.value.copy(running = false)
                autoSpinJob = null
            }
        }
    }

    fun stopAutoSpin() {
        _autoSpin.value = _autoSpin.value.copy(running = false)
        autoSpinJob?.cancel()
        autoSpinJob = null
    }

    fun clearAutoSpinLog() {
        synchronized(autoSpinQueue) { autoSpinQueue.clear() }
        _autoSpin.value = _autoSpin.value.copy(lines = emptyList())
    }

    private suspend fun autoSpinWorker(index: Int) {
        while (currentCoroutineContext().isActive) {
            if (!_autoSpin.value.running) return
            val acct = Session.accountFor(null) ?: return
            val cookie = siteCookieOf(acct)
            if (cookie.isBlank()) {
                pushAutoLine(AutoSpinLine(timeText(), "#${index + 1} 没有可用的官网 Cookie"))
                return
            }
            val (act, err) = SiteApi.spinLottery(cookie)
            if (act == null) {
                pushAutoLine(AutoSpinLine(timeText(), "#${index + 1} 请求失败：$err"))
                delay(1500L)
                continue
            }
            val delta = act.amountChange.replace(",", "").toDoubleOrNull() ?: 0.0
            var stopReason = ""
            synchronized(autoSpinQueue) {
                autoSpins++
                autoNet += delta
                if (act.ok && act.isWin) autoWins++ else if (act.ok) autoLosses++
                if (act.newBalance.isNotBlank()) autoBalance = act.newBalance
                // 安全模式：达到净盈利 / 净亏损阈值就停手
                if (autoStopProfit > 0.0 && autoNet >= autoStopProfit) {
                    stopReason = "已赚到 ${bigText(autoStopProfit)} GC，自动停止"
                } else if (autoStopLoss > 0.0 && autoNet <= -autoStopLoss) {
                    stopReason = "已亏到 ${bigText(autoStopLoss)} GC，自动停止"
                }
            }
            val sign = if (delta > 0) "+" else ""
            val head = if (act.ok) (if (act.isWin) "赢" else "输") else "失败"
            val amount = if (act.amountChange.isNotBlank()) " $sign${act.amountChange} GC" else ""
            pushAutoLine(
                AutoSpinLine(
                    timeText(),
                    "#${index + 1} $head$amount" + if (act.ok) "" else " ${act.message}",
                    act.ok
                )
            )
            if (stopReason.isNotEmpty()) {
                pushAutoLine(AutoSpinLine(timeText(), stopReason))
                _autoSpin.value = _autoSpin.value.copy(running = false, stopReason = stopReason)
                autoSpinJob?.cancel()
                return
            }
            if (autoIntervalMs > 0) delay(autoIntervalMs.toLong())
        }
    }

    private fun bigText(v: Double): String =
        java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

    private fun pushAutoLine(line: AutoSpinLine) {
        synchronized(autoSpinQueue) {
            autoSpinQueue.addLast(line)
            while (autoSpinQueue.size > 400) autoSpinQueue.removeFirst()
        }
    }

    private fun publishAutoSpin() {
        val snapshot: List<AutoSpinLine>
        val spins: Int
        val wins: Int
        val losses: Int
        val net: String
        val balance: String
        synchronized(autoSpinQueue) {
            snapshot = autoSpinQueue.toList()
            spins = autoSpins; wins = autoWins; losses = autoLosses; balance = autoBalance
            net = java.math.BigDecimal.valueOf(autoNet)
                .setScale(2, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString()
        }
        _autoSpin.value = _autoSpin.value.copy(
            spins = spins, wins = wins, losses = losses, netGc = net,
            balance = balance, lines = snapshot
        )
    }

    private fun timeText(): String =
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    /**
     * 提交提现：Worker API 已弃用，而且官网提交属于**写接口**，App 不会自动发送。
     * 这里只给出提示与官网入口，由用户自己在网页里完成。
     */
    fun submitWithdrawal(product: WithdrawProduct?, amount: String, delivery: String, note: String) {
        _withdrawMsg.value = if (product == null) {
            "请先选择提现商品。"
        } else {
            "请在官网提现页完成提现（App 只读取数据，不代发提现请求）：${product.labelZh}"
        }
    }

    fun clearWithdrawMsg() { _withdrawMsg.value = "" }

    // 文本双语对象取中文
    private fun text(o: JSONObject?, key: String): String {
        o ?: return ""
        val v = o.opt(key)
        return when (v) {
            is String -> v
            is JSONObject -> v.optString("zh").ifEmpty { v.optString("en") }
            else -> o.optString(key)
        }
    }

    private fun numStr(o: JSONObject?, key: String): String {
        o ?: return ""
        return numberText(o.opt(key))
    }

    /** 数值转字符串：保留原始小数（整数不补 .0），不用取整。 */
    private fun numberText(v: Any?): String = when (v) {
        null -> ""
        is Double -> if (v.isNaN() || v.isInfinite()) v.toString()
        else java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
        else -> v.toString()
    }

    // ===== small JSON helpers (root or data aware) =====
    private fun findVal(o: JSONObject?, vararg keys: String): Any? {
        o ?: return null
        for (k in keys) if (o.has(k)) { val v = o.opt(k); if (v != null && v !== JSONObject.NULL) return v }
        o.optJSONObject("data")?.let { d ->
            for (k in keys) if (d.has(k)) { val v = d.opt(k); if (v != null && v !== JSONObject.NULL) return v }
        }
        return null
    }

    private fun findStr(o: JSONObject?, vararg keys: String): String? =
        findVal(o, *keys)?.toString()

    fun pickString(o: JSONObject, vararg keys: String): String = findStr(o, *keys) ?: ""
}

data class RedemptionUiState(
    val submitting: Boolean = false,
    val done: Boolean = false,
    val okHttp: Boolean = false,
    val confirmationUrl: String = "",
    val error: String = "",
    val note: String = "",
    val body: String = ""
)

// 邀请明细一行
data class InviteeRow(
    val id: Long = 0,
    val username: String = "",
    val createdAt: String = "",
    val isBanned: Boolean = false,
    val totalEarnedGc: String = "0",
    val milestoneAwarded: Boolean = false,
    val progress: Int = 0
)

data class ReferralUiState(
    val loading: Boolean = false,
    val message: String = "",
    val totalInvites: Int = 0,
    val commissionEarnedGc: String = "0",
    val invites: List<InviteeRow> = emptyList(),
    val uidLink: String = "",       // 数值邀请链接（必有）
    val customCode: String = "",    // 自定义邀请码（可能未设置）
    val customLink: String = ""     // 自定义链接（可能未设置）
)

// 游戏页（运气游戏房间状态 + 最近一次转盘结果）
data class LotteryUi(
    val loading: Boolean = false,
    val joining: Boolean = false,
    val spinning: Boolean = false,
    val room: SiteApi.LotteryRoom? = null,
    val roomNotice: String = "",   // 加入房间的结果，显示在房间卡片里
    val spinNotice: String = "",   // 转盘结果，显示在命运转盘卡片里
    val error: String = "",
    val lastWin: Boolean? = null
)
