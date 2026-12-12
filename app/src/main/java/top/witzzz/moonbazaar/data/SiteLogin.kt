package top.witzzz.moonbazaar.data

/**
 * 官网登录流程的纯逻辑部分（不依赖 Android，便于单元测试）。
 *
 * 流程：打开 [AppConfig.SITE_LOGIN_URL] → 用户在站点上登录 → 站点跳回 `/home` →
 * 这里判定「已经落到 /home」→ 调用方抓 Cookie 并关闭 WebView。
 */
object SiteLogin {

    /** 登录成功后的落地页是否是官网 /home（忽略查询串与末尾斜杠）。 */
    fun isHomeUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (!u.scheme.equals("https", true)) return false
        if (!u.host.equals(AppConfig.SITE_HOST, true)) return false
        val path = u.path.orEmpty().trimEnd('/')
        return path.equals("/home", true)
    }

    /**
     * Cookie 串里是否已经带了登录态。
     *
     * 不假定 Cookie 的名字：有的账号站点下发的不是 `zlex_token`，所以只要拿到
     * 至少一对 `k=v` 就认为「站点确实发过 Cookie」，是否真的登录成功由落地页 URL 判定。
     */
    fun hasLoginCookie(cookies: String?): Boolean {
        val c = cookies?.trim().orEmpty()
        if (c.isEmpty()) return false
        return c.split(';').any { part ->
            val kv = part.trim()
            val i = kv.indexOf('=')
            i > 0 && kv.substring(i + 1).isNotBlank()
        }
    }

    /** 是否是官网（https + [AppConfig.SITE_HOST]）的地址。 */
    fun isSiteUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return u.scheme.equals("https", true) && u.host.equals(AppConfig.SITE_HOST, true)
    }

    /** 是否还停在官网登录页 / 站内登录相关路径。 */
    fun isLoginPage(url: String): Boolean {
        if (url.isBlank()) return false
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return u.path.orEmpty().lowercase().startsWith("/login")
    }

    /** 是否是登录/注册/找回密码这类「还没登录」的页面。 */
    fun isAuthPage(url: String): Boolean {
        if (url.isBlank()) return false
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val p = u.path.orEmpty().lowercase()
        return AUTH_PATHS.any { p.startsWith(it) }
    }

    private val AUTH_PATHS = listOf("/login", "/register", "/signup", "/forgot", "/reset", "/verify")

    /** 从 Cookie 串里取 `zlex_token`（没有则空串）。 */
    fun tokenOf(cookies: String): String = Session.cookieValue(cookies, "zlex_token")

    /** 从 Cookie 串里取 `PHPSESSID`（没有则空串）。 */
    fun sessionOf(cookies: String): String = Session.cookieValue(cookies, "PHPSESSID")
}
