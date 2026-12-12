package top.witzzz.moonbazaar.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 官网登录落点与 Cookie 判定的纯逻辑测试（不联网）。 */
class SiteLoginTest {

    @Test
    fun homeUrlAccepted() {
        assertTrue(SiteLogin.isHomeUrl("https://moonbazaar.xyz/home"))
        assertTrue(SiteLogin.isHomeUrl("https://moonbazaar.xyz/home/"))
        assertTrue(SiteLogin.isHomeUrl("https://moonbazaar.xyz/home?account=1"))
    }

    @Test
    fun otherPageRejected() {
        assertFalse(SiteLogin.isHomeUrl("https://moonbazaar.xyz/login"))
        assertFalse(SiteLogin.isHomeUrl("https://moonbazaar.xyz/home/history"))
        assertFalse(SiteLogin.isHomeUrl("https://moonbazaar.xyz/homer"))
        assertFalse(SiteLogin.isHomeUrl("https://example.com/home"))
        assertFalse(SiteLogin.isHomeUrl("http://moonbazaar.xyz/home"))
        assertFalse(SiteLogin.isHomeUrl(""))
        assertFalse(SiteLogin.isHomeUrl("not a url"))
    }

    @Test
    fun loginCookieDetected() {
        assertTrue(SiteLogin.hasLoginCookie("zlex_token=abc123; PHPSESSID=xyz"))
        // 有的账号站点下发的不是 zlex_token，只要站点发过 Cookie 就要认
        assertTrue(SiteLogin.hasLoginCookie("PHPSESSID=xyz"))
        assertTrue(SiteLogin.hasLoginCookie("mnb_session=abc"))
        assertFalse(SiteLogin.hasLoginCookie("zlex_token="))
        assertFalse(SiteLogin.hasLoginCookie("PHPSESSID=; zlex_token="))
        assertFalse(SiteLogin.hasLoginCookie(null))
        assertFalse(SiteLogin.hasLoginCookie(""))
        assertFalse(SiteLogin.hasLoginCookie("not-a-cookie"))
    }

    @Test
    fun authPagesDetected() {
        assertTrue(SiteLogin.isAuthPage("https://moonbazaar.xyz/login"))
        assertTrue(SiteLogin.isAuthPage("https://moonbazaar.xyz/register"))
        assertTrue(SiteLogin.isAuthPage("https://moonbazaar.xyz/forgot-password"))
        assertFalse(SiteLogin.isAuthPage("https://moonbazaar.xyz/home"))
        assertFalse(SiteLogin.isAuthPage("https://moonbazaar.xyz/home/history"))
        assertFalse(SiteLogin.isAuthPage(""))
    }

    @Test
    fun siteAndLoginPageDetected() {
        assertTrue(SiteLogin.isSiteUrl("https://moonbazaar.xyz/home"))
        assertTrue(SiteLogin.isSiteUrl("https://moonbazaar.xyz/login?next=/home"))
        assertFalse(SiteLogin.isSiteUrl("https://id.zlexq.com/login"))
        assertFalse(SiteLogin.isSiteUrl("http://moonbazaar.xyz/home"))

        assertTrue(SiteLogin.isLoginPage("https://moonbazaar.xyz/login"))
        assertTrue(SiteLogin.isLoginPage("https://moonbazaar.xyz/login?next=%2Fhome"))
        assertFalse(SiteLogin.isLoginPage("https://moonbazaar.xyz/home"))
        assertFalse(SiteLogin.isLoginPage("https://moonbazaar.xyz/home/login"))
    }

    @Test
    fun cookieFieldsParsed() {
        val c = "theme=dark; zlex_token=abc123; PHPSESSID=p1; lang=zh"
        assertTrue(SiteLogin.tokenOf(c) == "abc123")
        assertTrue(SiteLogin.sessionOf(c) == "p1")
        assertTrue(SiteLogin.tokenOf("PHPSESSID=p1").isEmpty())
        assertTrue(SiteLogin.sessionOf("zlex_token=abc123").isEmpty())
    }
}
