package com.hubme.player.data

import com.hubme.player.ui.LoginActivity
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class SafetyTest {
    @Test fun `в журнале нет адресов и ссылок`() {
        val s = Journal.clean("failed to connect to rr3---sn-abc.googlevideo.com/203.0.113.9 (port 443) from /2001:db8:85a3::8a2e:370:7334 (port 40112) after 6000ms, https://r1.googlevideo.com/x?ip=203.0.113.9&sig=1")
        listOf("203.0", "2001:", "googlevideo", "sig=").forEach { assertFalse("$it в «$s»", it in s) }
        assertTrue("6000ms" in s)
        assertEquals("(адрес)", Journal.clean("2a00:1450:4001:81b::200e"))
    }
    @Test fun `время, версии и номера роликов в журнале целы`() {
        listOf("место 1:02:03 из 10:34", "yt-dlp 2026.12.12.232959", "Android 16 · 1.22 (23)", "vp09.00.51.08 1080p", "ролик aqz-KE-bpKQ: 12 с").forEach { assertEquals(it, Journal.clean(it)) }
    }
    @Test fun `окно входа — только страницы Google и YouTube`() {
        fun main(h: String) = LoginActivity.allowed("https", h, true)
        listOf("accounts.google.com", "accounts.google.kz", "accounts.google.co.uk", "accounts.google.com.tr", "accounts.youtube.com", "m.youtube.com", "consent.youtube.com", "myaccount.google.com").forEach { assertTrue(it, main(it)) }
        listOf("accounts.google.evil.com", "sites.google.com", "script.googleusercontent.com", "support.google.com", "youtube.com.evil.com", "evilyoutube.com").forEach { assertFalse(it, main(it)) }
        assertFalse(LoginActivity.allowed("http", "accounts.google.com", true))
        assertTrue(LoginActivity.allowed("https", "www.gstatic.com", false))
    }
    @Test fun `вход уходит только на youtube`() {
        assertTrue(Account.youtube("https://www.youtube.com/x".toHttpUrl()))
        listOf("http://www.youtube.com/", "https://accounts.google.com/", "https://youtube.com.evil.com/", "https://rr1.googlevideo.com/").forEach { assertFalse(it, Account.youtube(it.toHttpUrl())) }
    }
    @Test fun `обновление с кривой суммой или размером не принимаем`() {
        fun b(sha: String, size: Any) = """{"code":99,"name":"9","url":"https://x/a.apk","sha256":"$sha","size":$size}"""
        val ok = "ab".repeat(32)
        assertNotNull(Updates.parse(b(ok, 100), 35))
        assertNull(Updates.parse(b("../../files/x".padEnd(64, 'a'), 100), 35))
        assertNull(Updates.parse(b(ok, 0), 35)); assertNull(Updates.parse(b(ok, 9_000_000_000), 35))
    }
}
