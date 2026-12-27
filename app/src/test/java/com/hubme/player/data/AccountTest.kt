package com.hubme.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** имя и аватарка аккаунта: шапка меню аккаунта, а нет её — выбранный аккаунт из списка (2026-12-11) */
class AccountTest {
    @Test fun header() {
        val a = parseAccount(J.parseToJsonElement("""{"actions":[{"openPopupAction":{"popup":{"multiPageMenuRenderer":{"header":{"activeAccountHeaderRenderer":{
            "accountName":{"simpleText":"Имя"},"channelHandle":{"simpleText":"@handle"},
            "accountPhoto":{"thumbnails":[{"url":"https://yt3.ggpht.com/a=s48"},{"url":"https://yt3.ggpht.com/a=s88"}]}}}}}}}]}"""))!!
        assertEquals("Имя", a.name); assertEquals("@handle", a.handle); assertEquals("https://yt3.ggpht.com/a=s88", a.avatar)
    }

    @Test fun listSelected() {
        val a = parseAccount(J.parseToJsonElement("""{"actions":[{"getMultiPageMenuAction":{"menu":{"multiPageMenuRenderer":{"sections":[{"accountSectionListRenderer":{"contents":[{"accountItemSectionRenderer":{"contents":[
            {"accountItem":{"accountName":{"simpleText":"Другой"},"isSelected":false,"accountPhoto":{"thumbnails":[{"url":"//yt3.ggpht.com/b"}]}}},
            {"accountItem":{"accountName":{"runs":[{"text":"Мой"}]},"isSelected":true,"channelHandle":{"simpleText":"@me"},"accountPhoto":{"thumbnails":[{"url":"//yt3.ggpht.com/c"}]}}}
        ]}}]}}]}}}}]}"""))!!
        assertEquals("Мой", a.name); assertEquals("@me", a.handle); assertEquals("https://yt3.ggpht.com/c", a.avatar)
    }

    @Test fun signedOut() = assertNull(parseAccount(J.parseToJsonElement("""{"actions":[{"openPopupAction":{"popup":{"multiPageMenuRenderer":{"sections":[]}}}}]}""")))
}
