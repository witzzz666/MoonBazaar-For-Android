package top.witzzz.moonbazaar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官网只读页面的纯解析逻辑测试（不发网络请求）。
 *
 * 样例数据全部是**伪造的**：字段结构与真实响应一致，但账号、邮箱、金额、流水号都是占位值。
 */
class SiteApiParseTest {

    @Test
    fun parsesAccountCard() {
        val html = """
            <!-- 账户信息 -->
            <section class="card">
              <h2><i class="fas fa-user"></i> Account</h2>
              <div class="kv"><b>UID</b><span>10001</span></div>
              <div class="kv"><b>Username</b><span>demo_user</span></div>
              <div class="kv"><b>Email</b><span><a href="/cdn-cgi/l/email-protection" class="__cf_email__"
                data-cfemail="3b5f5e56547b5e435a564b575e15585456">[email&#160;protected]</a>
                <span class="badge ok">Verified</span> </span></div>
              <div class="kv"><b>Registered</b><span>2024-01-02 03:04:05</span></div>
            </section>
        """.trimIndent()
        val h = SiteApi.parseAccount(html)
        assertEquals("10001", h.uid)
        assertEquals("demo_user", h.username)
        assertEquals("2024-01-02 03:04:05", h.registeredAt)
        assertTrue(h.emailVerified)
        assertEquals("de**@example.com", h.emailMasked)
    }

    @Test
    fun decodesCloudflareEmail() {
        // 首字节 0x3b 是异或密钥，后面是邮箱字节
        val decoded = SiteApi.decodeCfEmail("3b5f5e56547b5e435a564b575e15585456")
        assertEquals("demo@example.com", decoded)
        assertEquals("de**@example.com", SiteApi.maskEmail(decoded))
    }

    @Test
    fun missingEmailIsEmpty() {
        val h = SiteApi.parseAccount("<div class=\"kv\"><b>UID</b><span>7</span></div>")
        assertEquals("7", h.uid)
        assertEquals("", h.emailMasked)
    }

    @Test
    fun parsesBalanceWithThousandsSeparator() {
        val html = "<div>Your Current Balance <span class=\"balance-amount\">1,234.5678 Gascoin</span></div>"
        assertEquals("1234.5678", SiteApi.parseBalance(html))
        assertEquals("0", SiteApi.parseBalance("<span class=\"balance-amount\">0 Gascoin</span>"))
        assertEquals("", SiteApi.parseBalance("<span>nothing</span>"))
    }

    @Test
    fun parsesWithdrawMethods() {
        val html = """
            <button type="button" class="tab-btn active" data-tab="tab_1" data-mid="1" data-handler="standard"> Cash </button>
            <button type="button" class="tab-btn" data-tab="tab_11" data-mid="11" data-handler="standard"> CN Exclusive </button>
            <button type="button" class="tab-btn" data-tab="tab_13" data-mid="13" data-handler="standard"> Roblox Gift Card </button>
        """.trimIndent()
        val list = SiteApi.parseMethods(html)
        assertEquals(listOf(1, 11, 13), list.map { it.id })
        assertEquals("Roblox Gift Card", list[2].name)
    }

    @Test
    fun parsesProductsFromLoadMethodHtml() {
        val html = """
            <option value="111" data-instant-stock="0"
              data-raw='{"type": "fixed", "cost": "1000.00", "min": null, "max": null, "unit": "USD", "ph": "Note(if have)", "desc": ""}'>Gift Card 10 USD</option>
            <option value="216" data-instant-stock="5"
              data-raw='{"type": "rate", "cost": "1.00", "min": 500, "max": 1000000, "unit": "Gascoin", "ph": "Wallet address", "desc": "Pay out in crypto"}'>Crypto</option>
        """.trimIndent()
        val method = SiteApi.MethodDef(13, "Gift Card")
        val list = SiteApi.parseProducts(html, method)
        assertEquals(2, list.size)
        assertEquals("111", list[0].id)
        assertEquals("Gift Card 10 USD", list[0].label)
        assertEquals("fixed", list[0].type)
        assertEquals("1000", list[0].cost)
        assertEquals("USD", list[0].unit)
        assertEquals("Note(if have)", list[0].placeholder)
        assertEquals(0, list[0].instantStock)
        assertEquals("rate", list[1].type)
        assertEquals("500", list[1].min)
        assertEquals("1000000", list[1].max)
        assertEquals("Wallet address", list[1].placeholder)
        assertEquals(5, list[1].instantStock)
    }

    @Test
    fun parsesReferralLinks() {
        val html = """
            <p>Your Custom Link <a href="https://mnb.ee?ar=demo">https://mnb.ee?ar=demo</a></p>
            <p>Your original link still works: <code>https://mnb.ee?ar=10001</code></p>
            <p>Custom Invite Code Current code: demo</p>
        """.trimIndent()
        val r = SiteApi.parseReferralLinks(html)
        assertEquals("demo", r.customCode)
        assertEquals("https://mnb.ee?ar=demo", r.customLink)
        assertEquals("https://mnb.ee?ar=10001", r.uidLink)
    }

    @Test
    fun referralLinksWithoutCustomCode() {
        val r = SiteApi.parseReferralLinks("<code>https://mnb.ee?ar=10001</code>")
        assertEquals("", r.customCode)
        assertEquals("https://mnb.ee?ar=10001", r.uidLink)
        assertEquals("", r.customLink)
    }

    @Test
    fun parsesTransactions() {
        val body = """
            {"totalCount":42,"records":[
              {"created_at":"2024-01-02 03:04:05","tx_id":"BONUS-1","type_name":"Referral Bonus",
               "robux_val":"0.0350","description":"Referral Bonus (example)","category":"referral"},
              {"created_at":"2024-01-02 03:00:00","tx_id":"WD-9","type_name":"Withdrawal",
               "robux_val":"-200.0000","description":"Demo Product","category":"withdrawal"}
            ]}
        """.trimIndent()
        val page = SiteApi.parseTransactions(body)!!
        assertEquals(42, page.total)
        assertEquals(2, page.rows.size)
        assertEquals("Referral Bonus", page.rows[0].typeName)
        assertEquals("0.035", page.rows[0].amount)
        assertTrue(page.rows[0].gain)
        assertEquals("-200", page.rows[1].amount)
        assertFalse(page.rows[1].gain)
    }

    @Test
    fun badTransactionBodyReturnsNull() {
        assertEquals(null, SiteApi.parseTransactions("<html>challenge</html>"))
        assertEquals(null, SiteApi.parseTransactions("{\"error\":\"Not logged in\"}"))
    }

    @Test
    fun stripsTagsAndEntities() {
        assertEquals("Hello world", SiteApi.stripTags("<b>Hello</b>&nbsp;world"))
        assertEquals("a & b", SiteApi.unescapeHtml("a &amp; b"))
        assertEquals("1234.5678", SiteApi.numberText("1234.5678"))
        assertEquals("0", SiteApi.numberText("0.0000"))
    }

    @Test
    fun parsesBanPage() {
        val html = """
            <div class="ban-container">
              <div class="ban-header"><h1>MoonBazaar</h1>
                <p>Your account has been suspended</p></div>
              <div class="ban-body">
                <div class="ban-info">
                  <div class="label">UID</div>
                  <div class="value">10001</div>
                  <div class="label">Username</div>
                  <div class="value">demo_user</div>
                  <div class="label">Ban Date (GMT+0)</div>
                  <div class="value">2024-01-02 03:04:05</div>
                </div>
                <div class="reason-box">
                  <div class="reason-label">Ban Reason</div>
                  <div class="reason-text">67</div>
                </div>
              </div>
            </div>
        """.trimIndent()
        val ban = SiteApi.parseBan(html)!!
        assertTrue(ban.banned)
        assertEquals("10001", ban.uid)
        assertEquals("demo_user", ban.username)
        assertEquals("67", ban.banReason)
        assertEquals("2024-01-02 03:04:05", ban.banDate)
    }

    @Test
    fun normalHomePageIsNotBan() {
        val html = """
            <section class="card">
              <div class="kv"><b>UID</b><span>10001</span></div>
              <div class="kv"><b>Username</b><span>demo_user</span></div>
            </section>
        """.trimIndent()
        assertEquals(null, SiteApi.parseBan(html))
        assertEquals(null, SiteApi.parseBan(""))
    }

    @Test
    fun banPageWithoutReasonStillDetected() {
        val html = "<div class=\"ban-container\"><p>Your account has been suspended</p></div>"
        val ban = SiteApi.parseBan(html)!!
        assertTrue(ban.banned)
        assertEquals("", ban.banReason)
        assertEquals("", ban.uid)
    }

    // ---- lottery room (read only endpoint) ----

    @Test
    fun parsesLotteryRoom() {
        val body = """
            {"success":true,
             "room":{"entry_cost":5,"max_players":36,"current_players":9,
                     "already_joined":true,
                     "participants":[{"is_me":true},{"is_me":false}]},
             "user_config":{"auto_join_enabled":true,"auto_join_amount":100},
             "is_admin":false}
        """.trimIndent()
        val room = SiteApi.parseLotteryRoom(body)!!
        assertEquals(5, room.entryCost)
        assertEquals(36, room.maxPlayers)
        assertEquals(9, room.currentPlayers)
        assertTrue(room.alreadyJoined)
        assertTrue(room.autoJoinEnabled)
        assertEquals(100, room.autoJoinAmount)
        assertFalse(room.isAdmin)
        // prize = entry_cost * current_players
        assertEquals(45, room.prizeGc)
        assertFalse(room.full)
    }

    @Test
    fun lotteryRoomFullAndDefaults() {
        val body = """{"success":true,"room":{"entry_cost":2,"max_players":3,"current_players":3}}"""
        val room = SiteApi.parseLotteryRoom(body)!!
        assertTrue(room.full)
        assertFalse(room.alreadyJoined)
        assertFalse(room.autoJoinEnabled)
        assertEquals(0, room.autoJoinAmount)
        assertEquals(6, room.prizeGc)
    }

    @Test
    fun lotteryRoomRejectsFailureAndGarbage() {
        assertEquals(null, SiteApi.parseLotteryRoom("""{"success":false,"message":"login"}"""))
        assertEquals(null, SiteApi.parseLotteryRoom("""{"success":true}"""))
        assertEquals(null, SiteApi.parseLotteryRoom("not json"))
    }

    @Test
    fun parsesLotterySpinResult() {
        val body = """
            {"success":true,"is_win":true,"amount_change":"12","new_balance":"540.5",
             "message":"you won 12 GC",
             "new_stats":{"win_rate":"31.2","lose_rate":"68.8"}}
        """.trimIndent()
        val act = SiteApi.parseLotteryAction(body)!!
        assertTrue(act.ok)
        assertTrue(act.isWin)
        assertEquals("12", act.amountChange)
        assertEquals("540.5", act.newBalance)
        assertEquals("31.2", act.winRate)
        assertEquals("68.8", act.loseRate)
    }

    @Test
    fun parsesLotteryFailure() {
        val act = SiteApi.parseLotteryAction("""{"success":false,"message":"not enough GC"}""")!!
        assertFalse(act.ok)
        assertEquals("not enough GC", act.message)
        assertFalse(act.isWin)
        assertEquals("", act.winRate)
    }
}
