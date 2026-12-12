package top.witzzz.moonbazaar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 账号存档的编解码测试：三套凭证（Worker session / 官网 zlex_token / mb_token）必须能一起存、一起读回。
 */
class AccountStoreTest {

    private fun sample() = Account(
        uid = "10001",
        username = "demo_user",
        token = "session-token-abc",
        siteToken = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
        mbAccessToken = "mb_at_demo",
        mbRefreshToken = "mb_rt_demo",
        mbExpiresAt = 1700000000L
    )

    @Test
    fun `三套 token 一起存取不丢字段`() {
        val raw = Session.encodeAccounts(listOf(sample()))
        val back = Session.decodeAccounts(raw)
        assertEquals(1, back.size)
        assertEquals(sample(), back[0])
        assertTrue(back[0].hasSiteToken)
        assertTrue(back[0].hasMbToken)
    }

    @Test
    fun `老版本 JSON 缺少新字段时降级为空串`() {
        val legacy = """[{"uid":"1","username":"old","token":"tok"}]"""
        val back = Session.decodeAccounts(legacy)
        assertEquals(1, back.size)
        assertEquals("tok", back[0].token)
        assertEquals("", back[0].siteToken)
        assertEquals("", back[0].mbAccessToken)
    }

    @Test
    fun `没有 token 也没有官网 Cookie 的条目被丢弃`() {
        val raw = """[{"uid":"1","token":"a"},{"uid":"2","token":""}]"""
        assertEquals(1, Session.decodeAccounts(raw).size)
    }

    @Test
    fun `官网 Cookie 登录的账号没有 token 也要保留`() {
        val raw = """[{"uid":"10001","token":"","cookies":"zlex_token=abc; PHPSESSID=p1","site_token":"abc"}]"""
        val back = Session.decodeAccounts(raw)
        assertEquals(1, back.size)
        assertEquals("abc", back[0].siteToken)
        assertEquals("uid:10001", back[0].key)
    }

    @Test
    fun `还没拿到 UID 时 key 用官网 token 前缀`() {
        assertEquals("site:abcdefghijkl", Account(siteToken = "abcdefghijklmnop").key)
    }

    @Test
    fun `坏 JSON 返回空列表而不是抛异常`() {
        assertTrue(Session.decodeAccounts("not-json").isEmpty())
        assertTrue(Session.decodeAccounts("").isEmpty())
    }

    @Test
    fun `key 优先用 uid，登录早期退回 token 前缀`() {
        assertEquals("uid:10001", sample().key)
        assertEquals("tok:abc123456789", Account(token = "abc123456789xyz").key)
    }
}
