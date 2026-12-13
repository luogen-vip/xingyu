package com.luogen.xingyu.core

import com.luogen.xingyu.data.Protocol

data class ServerPreset(
    val protocol: Protocol,
    val name: String,
    val address: String,
    val region: String,
    val note: String,
    val webRegister: String = "",
    val webLogin: String = "",
    val registrationHint: String = "",
    val trusted: Boolean = true
)

object Servers {
    val matrix = listOf(
        ServerPreset(
            Protocol.MATRIX, "matrix.org", "https://matrix.org", "global",
            "最大的公共服务器，账号通用性最好",
            "https://app.element.io/#/register", "https://app.element.io/#/login",
            "若注册需要人机验证，可在网页完成后再回到应用登录"
        ),
        ServerPreset(
            Protocol.MATRIX, "envs.net", "https://matrix.envs.net", "eu",
            "欧洲公益节点，注册无需邮箱",
            "https://matrix.envs.net/", "",
            ""
        ),
        ServerPreset(
            Protocol.MATRIX, "tchncs.de", "https://matrix.tchncs.de", "eu",
            "德国老牌节点，支持网页注册",
            "https://matrix.tchncs.de/", "https://matrix.tchncs.de/",
            ""
        ),
        ServerPreset(
            Protocol.MATRIX, "fedora.im", "https://fedora.im", "global",
            "Fedora 社区节点，稳定",
            "https://fedora.im/", "https://fedora.im/",
            ""
        ),
        ServerPreset(
            Protocol.MATRIX, "nitro.chat", "https://nitro.chat", "eu",
            "轻量社区节点",
            "https://nitro.chat/", "https://nitro.chat/",
            ""
        ),
        ServerPreset(
            Protocol.MATRIX, "kde.org", "https://kde.org", "global",
            "KDE 社区节点",
            "https://kde.org/", "https://kde.org/",
            ""
        )
    )

    val xmpp = listOf(
        ServerPreset(
            Protocol.XMPP, "xmpp.jp", "xmpp.jp", "asia",
            "日本公共节点，支持应用内注册",
            "https://xmpp.jp/webreg/", "",
            "支持应用内直接注册"
        ),
        ServerPreset(
            Protocol.XMPP, "jabber.de", "jabber.de", "eu",
            "德国公共节点，支持应用内注册",
            "https://www.jabber.de/registrieren", "",
            "支持应用内直接注册"
        ),
        ServerPreset(
            Protocol.XMPP, "404.city", "404.city", "eu",
            "公共节点，支持应用内注册",
            "https://404.city/", "",
            "支持应用内直接注册"
        ),
        ServerPreset(
            Protocol.XMPP, "jabber.at", "jabber.at", "eu",
            "奥地利节点，需网页注册",
            "https://jabber.at/register/", "https://web.jabber.at/",
            "需在网页完成注册，再回应用登录"
        ),
        ServerPreset(
            Protocol.XMPP, "conversations.im", "conversations.im", "eu",
            "老牌公共节点",
            "https://account.conversations.im/register/", "https://account.conversations.im/",
            "需在网页完成注册"
        ),
        ServerPreset(
            Protocol.XMPP, "jabber.ru", "jabber.ru", "eu",
            "俄语区大型节点，需网页注册",
            "https://jabber.ru/register", "https://jabber.ru/",
            "需在网页完成注册"
        )
    )

    fun forProtocol(protocol: Protocol): List<ServerPreset> =
        if (protocol == Protocol.MATRIX) matrix else xmpp

    fun first(protocol: Protocol): ServerPreset = forProtocol(protocol).first()
}