package com.luogen.xingyu.xmpp

import android.content.Context
import com.luogen.xingyu.core.Backend
import com.luogen.xingyu.core.BackendException
import com.luogen.xingyu.core.LoginResult
import com.luogen.xingyu.data.Account
import com.luogen.xingyu.data.Capabilities
import com.luogen.xingyu.data.ChatEvent
import com.luogen.xingyu.data.Comment
import com.luogen.xingyu.data.Contact
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.EventType
import com.luogen.xingyu.data.Message
import com.luogen.xingyu.data.Moment
import com.luogen.xingyu.data.MsgState
import com.luogen.xingyu.data.MsgType
import com.luogen.xingyu.data.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.jivesoftware.smack.ConnectionConfiguration
import org.jivesoftware.smack.ConnectionListener
import org.jivesoftware.smack.ReconnectionManager
import org.jivesoftware.smack.SmackException
import org.jivesoftware.smack.XMPPConnection
import org.jivesoftware.smack.packet.Message as XmppMessage
import org.jivesoftware.smack.packet.Presence as XmppPresence
import org.jivesoftware.smack.packet.StandardExtensionElement
import org.jivesoftware.smack.packet.Stanza
import org.jivesoftware.smack.roster.Roster
import org.jivesoftware.smack.roster.RosterEntry
import org.jivesoftware.smack.roster.RosterListener
import org.jivesoftware.smack.tcp.XMPPTCPConnection
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration
import org.jivesoftware.smack.chat2.ChatManager
import org.jivesoftware.smack.chat2.IncomingChatMessageListener
import org.jivesoftware.smack.filter.StanzaTypeFilter
import org.jivesoftware.smackx.chatstates.ChatState
import org.jivesoftware.smackx.chatstates.ChatStateManager
import org.jivesoftware.smackx.httpfileupload.HttpFileUploadManager
import org.jivesoftware.smackx.iqregister.AccountManager as XmppAccountManager
import org.jivesoftware.smackx.muc.MultiUserChat
import org.jivesoftware.smackx.muc.MultiUserChatManager
import org.jivesoftware.smackx.muc.Occupant
import org.jivesoftware.smackx.receipts.DeliveryReceipt
import org.jivesoftware.smackx.receipts.DeliveryReceiptManager
import org.jivesoftware.smackx.disco.ServiceDiscoveryManager
import org.jxmpp.jid.impl.JidCreate
import org.jxmpp.jid.parts.Resourcepart
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class XmppBackend(private val context: Context) : Backend {
    override val protocol = Protocol.XMPP
    override var caps = Capabilities(
        searchUsers = false, moments = true, groups = true, mediaUpload = false,
        calls = true, receipts = true, typing = true, presence = true, editMessage = true,
        redact = false, reactions = true, customStatus = true, webLogin = false
    )
    override var listener: ((ChatEvent) -> Unit)? = null

    private var connection: XMPPTCPConnection? = null
    private var account: Account? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val joinedRooms = ConcurrentHashMap<String, MultiUserChat>()
    private val roomNames = ConcurrentHashMap<String, String>()
    @Volatile private var connected = false
    private var uploadManager: HttpFileUploadManager? = null
    private var momentsMuc: MultiUserChat? = null
    private val http = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    init {
        runCatching { org.jivesoftware.smack.SmackConfiguration.setDefaultReplyTimeout(20000) }
    }

    private fun normalize(server: String): String =
        server.trim().removePrefix("xmpp://").removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore(':')

    override suspend fun login(server: String, username: String, password: String, deviceName: String): LoginResult {
        val domain = normalize(server)
        if (domain.isEmpty()) throw BackendException("请填写服务器域名")
        val user = username.substringBefore('@').trim()
        if (user.isEmpty()) throw BackendException("请填写用户名")
        val conn = buildConnection(domain, user + "@" + domain)
        tryConnect(conn)
        try {
            conn.login(user, password)
        } catch (e: Exception) {
            runCatching { conn.disconnect() }
            throw mapError(e)
        }
        val jid = conn.user.asEntityBareJidIfPossible().toString()
        runCatching { conn.disconnect() }
        val acct = Account(
            id = "xmpp:$jid",
            protocol = Protocol.XMPP,
            server = domain,
            userId = jid,
            username = user,
            password = password,
            accessToken = "",
            deviceId = "",
            displayName = user,
            lastLogin = System.currentTimeMillis()
        )
        return LoginResult(acct)
    }

    override suspend fun register(
        server: String,
        username: String,
        password: String,
        displayName: String,
        registrationToken: String
    ): LoginResult {
        val domain = normalize(server)
        val user = username.substringBefore('@').trim().lowercase()
        if (user.isEmpty()) throw BackendException("请填写用户名")
        val conn = buildConnection(domain, null)
        tryConnect(conn)
        try {
            val am = XmppAccountManager.getInstance(conn)
            if (!am.supportsAccountCreation()) {
                throw BackendException("该服务器不支持应用内注册，请使用网页注册入口")
            }
            am.sensitiveOperationOverInsecureConnection(true)
            am.createAccount(org.jxmpp.jid.parts.Localpart.from(user), password)
        } catch (e: BackendException) {
            runCatching { conn.disconnect() }
            throw e
        } catch (e: Exception) {
            runCatching { conn.disconnect() }
            throw mapError(e)
        }
        runCatching { conn.login(user, password) }
        runCatching { conn.disconnect() }
        val jid = "$user@$domain"
        return LoginResult(
            Account(
                id = "xmpp:$jid", protocol = Protocol.XMPP, server = domain, userId = jid,
                username = user, password = password, displayName = displayName.ifBlank { user },
                lastLogin = System.currentTimeMillis()
            ),
            isNewSession = true
        )
    }

    private fun buildConnection(domain: String, jid: String?): XMPPTCPConnection {
        val builder = XMPPTCPConnectionConfiguration.builder()
            .setXmppDomain(domain)
            .setPort(5222)
            .setConnectTimeout(20000)
            .setSecurityMode(ConnectionConfiguration.SecurityMode.required)
            .setCompressionEnabled(true)
            .setSendPresence(true)
            .setResource("XingYu")
        val conf = builder.build()
        return XMPPTCPConnection(conf)
    }

    private fun tryConnect(conn: XMPPTCPConnection) {
        try {
            conn.connect()
        } catch (e: Exception) {
            throw mapError(e)
        }
    }

    private fun mapError(e: Exception): BackendException {
        val msg = e.message ?: ""
        return when {
            msg.contains("not-authorized", true) || msg.contains("authentication", true) ->
                BackendException("用户名或密码错误")
            msg.contains("conflict", true) -> BackendException("该账号已在其他设备登录，请稍后重试")
            msg.contains("timeout", true) || e is java.net.SocketTimeoutException ->
                BackendException("连接超时，该服务器在当前网络下可能无法访问")
            msg.contains("UnknownHost", true) -> BackendException("服务器地址不存在或域名解析失败")
            msg.contains("SSL", true) || msg.contains("certificate", true) ->
                BackendException("服务器证书校验失败：$msg")
            msg.contains("host-unknown", true) -> BackendException("服务器不识别该域名")
            msg.contains("service-unavailable", true) -> BackendException("服务器不支持该功能")
            msg.contains("policy-violation", true) -> BackendException("服务器策略拒绝了该操作")
            msg.contains("registration", true) -> BackendException("该服务器不支持应用内注册，请使用网页注册")
            else -> BackendException(if (msg.isBlank()) "连接失败，请更换服务器或检查网络" else "连接失败：$msg")
        }
    }

    override suspend fun connect(account: Account) {
        this.account = account
        val conn = buildConnection(account.server, account.userId)
        connection = conn
        conn.addConnectionListener(object : ConnectionListener {
            override fun connected(connection: XMPPConnection) {
                connected = true
                emit(ChatEvent(EventType.CONNECTION, value = "connected"))
            }

            override fun connectionClosed() {
                connected = false
                emit(ChatEvent(EventType.CONNECTION, value = "disconnected"))
            }

            override fun connectionClosedOnError(e: Exception?) {
                connected = false
                emit(ChatEvent(EventType.CONNECTION, value = "error:${e?.message ?: "连接中断"}"))
            }

            override fun authenticated(connection: XMPPConnection, resumed: Boolean) {
                connected = true
                emit(ChatEvent(EventType.CONNECTION, value = "connected"))
                if (featuresReady) {
                    runCatching { refreshRoster() }
                }
            }
        })
        runCatching {
            val rm = org.jivesoftware.smack.ReconnectionManager.getInstanceFor(conn)
            rm.enableAutomaticReconnection()
            rm.setReconnectionPolicy(org.jivesoftware.smack.ReconnectionManager.ReconnectionPolicy.RANDOM_INCREASING_DELAY)
            rm.addReconnectionListener(object : org.jivesoftware.smack.ReconnectionListener {
                override fun reconnectingIn(seconds: Int) {
                    emit(ChatEvent(EventType.CONNECTION, value = "reconnecting"))
                }

                override fun reconnectionFailed(e: Exception) {
                    connected = false
                    emit(ChatEvent(EventType.CONNECTION, value = "error:${e.message}"))
                }
            })
        }
        emit(ChatEvent(EventType.CONNECTION, value = "connecting"))
        try {
            conn.connect()
            conn.login(account.userId.substringBefore('@'), account.password)
            connected = true
            emit(ChatEvent(EventType.CONNECTION, value = "connected"))
        } catch (e: Exception) {
            emit(ChatEvent(EventType.CONNECTION, value = "error:${mapError(e).message}"))
            throw mapError(e)
        }
        setupFeatures(conn)
        featuresReady = true
    }

    @Volatile private var featuresReady = false

    private fun setupFeatures(conn: XMPPTCPConnection) {
        runCatching { ReconnectionManager.getInstanceFor(conn).enableAutomaticReconnection() }
        // XEP-0199 心跳，避免服务器/NAT 因长时间无流量掐断连接
        runCatching {
            val ping = org.jivesoftware.smackx.ping.PingManager.getInstanceFor(conn)
            ping.setPingInterval(45)
            ping.registerPingFailedListener {
                emit(ChatEvent(EventType.CONNECTION, value = "reconnecting"))
                runCatching { conn.disconnect() }
            }
        }
        val roster = Roster.getInstanceFor(conn)
        roster.subscriptionMode = Roster.SubscriptionMode.manual
        runCatching {
            roster.addRosterListener(object : RosterListener {
                override fun entriesAdded(addresses: Collection<org.jxmpp.jid.Jid>) {
                    refreshRoster()
                }

                override fun entriesUpdated(addresses: Collection<org.jxmpp.jid.Jid>) {
                    refreshRoster()
                }

                override fun entriesDeleted(addresses: Collection<org.jxmpp.jid.Jid>) {
                    refreshRoster()
                }

                override fun presenceChanged(presence: XmppPresence) {
                    val from = presence.from ?: return
                    val jid = from.asEntityBareJidIfPossible()?.toString() ?: return
                    val state = when {
                        presence.type == XmppPresence.Type.unavailable -> "offline"
                        presence.mode == XmppPresence.Mode.away -> "away"
                        presence.mode == XmppPresence.Mode.dnd -> "dnd"
                        presence.mode == XmppPresence.Mode.xa -> "away"
                        else -> "online"
                    }
                    emit(ChatEvent(EventType.PRESENCE, peerId = jid, value = state,
                        contact = Contact(accountId = account?.id ?: "", userId = jid, name = jid,
                            presence = state, status = presence.status.orEmpty(), isFriend = true)))
                }
            })
        }

        val chatManager = ChatManager.getInstanceFor(conn)
        chatManager.addIncomingListener(IncomingChatMessageListener { from, message, _ ->
            handleDirectMessage(from.asEntityBareJidIfPossible()?.toString().orEmpty(), message)
        })

        conn.addAsyncStanzaListener({ stanza ->
            if (stanza is XmppPresence && stanza.type == XmppPresence.Type.subscribe) {
                val jid = stanza.from?.asEntityBareJidIfPossible()?.toString() ?: return@addAsyncStanzaListener
                emit(ChatEvent(EventType.FRIEND_REQUEST, peerId = jid, value = stanza.status.orEmpty(),
                    contact = Contact(accountId = account?.id ?: "", userId = jid, name = jid,
                        requestPending = true)))
            }
        }, StanzaTypeFilter(XmppPresence::class.java))

        runCatching {
            val dm = DeliveryReceiptManager.getInstanceFor(conn)
            dm.setAutoReceiptMode(DeliveryReceiptManager.AutoReceiptMode.always)
            dm.addReceiptReceivedListener { fromJid, toJid, receiptId, _ ->
                val jid = fromJid?.asEntityBareJidIfPossible()?.toString().orEmpty()
                emit(ChatEvent(EventType.RECEIPT, convId = "xmpp:$jid", value = receiptId, peerId = jid))
            }
        }

        val upload = runCatching { HttpFileUploadManager.getInstanceFor(conn) }.getOrNull()
        uploadManager = upload
        var supported = false
        if (upload != null) {
            supported = runCatching { upload.discoverUploadService() }.getOrDefault(false)
        }
        caps = caps.copy(mediaUpload = supported)

        runCatching { refreshRoster() }
        runCatching { conn.sendStanza(XmppPresence(XmppPresence.Type.available)) }
        runCatching { joinMomentsRoom() }
    }

    private fun refreshRoster() {
        val conn = connection ?: return
        val roster = Roster.getInstanceFor(conn)
        val list = mutableListOf<Contact>()
        roster.entries.forEach { entry ->
            val jid = entry.jid.toString()
            val presence = runCatching { roster.getPresence(entry.jid) }.getOrNull()
            val state = when {
                presence == null || !presence.isAvailable -> "offline"
                presence.mode == XmppPresence.Mode.away || presence.mode == XmppPresence.Mode.xa -> "away"
                presence.mode == XmppPresence.Mode.dnd -> "dnd"
                else -> "online"
            }
            list.add(Contact(
                accountId = account?.id ?: "", userId = jid,
                name = entry.name?.ifBlank { jid.substringBefore('@') } ?: jid.substringBefore('@'),
                presence = state,
                status = presence?.status.orEmpty(),
                isFriend = entry.type == org.jivesoftware.smack.roster.packet.RosterPacket.ItemType.both ||
                    entry.type == org.jivesoftware.smack.roster.packet.RosterPacket.ItemType.to,
                group = entry.groups.firstOrNull()?.name ?: "default"
            ))
            emit(ChatEvent(EventType.CONTACT, peerId = jid, contact = list.last()))
        }
        emit(ChatEvent(EventType.CONTACT, value = "roster_refreshed"))
    }

    private fun handleDirectMessage(fromJid: String, message: XmppMessage) {
        if (fromJid.isEmpty()) return
        if (message.body == null && message.extensions.isEmpty()) return
        val meta = findMeta(message)
        val displayed = message.getExtensionElement("displayed", NS_DISPLAYED)
        if (displayed != null) {
            val id = (displayed as? StandardExtensionElement)?.getAttributeValue("id").orEmpty()
            emit(ChatEvent(EventType.RECEIPT, convId = "xmpp:$fromJid", value = id, peerId = fromJid))
            return
        }
        val callExt = message.getExtensionElement("call", NS_CALL)
        if (callExt != null && callExt is StandardExtensionElement) {
            val payload = callExt.getAttributeValue("json").orEmpty()
            emit(ChatEvent(EventType.CALL_SIGNAL, convId = "xmpp:$fromJid", peerId = fromJid, value = payload))
            return
        }
        if (message.body.isNullOrEmpty() && meta == null) return
        val sent = parseXmppMessage(fromJid, message, meta)
        emit(ChatEvent(EventType.MESSAGE, convId = sent.convId, message = sent))
    }

    private fun findMeta(message: XmppMessage): StandardExtensionElement? {
        val ext = message.getExtensionElement("meta", NS_META) ?: return null
        return ext as? StandardExtensionElement
    }

    private fun parseXmppMessage(fromJid: String, message: XmppMessage, meta: StandardExtensionElement?): Message {
        val ts = runCatching {
            org.jivesoftware.smackx.delay.DelayInformationManager.getDelayInformation(message)?.stamp?.time
        }.getOrNull() ?: System.currentTimeMillis()
        val type = when (meta?.getAttributeValue("type")) {
            "image" -> MsgType.IMAGE
            "video" -> MsgType.VIDEO
            "audio" -> MsgType.AUDIO
            "file" -> MsgType.FILE
            "location" -> MsgType.LOCATION
            "card" -> MsgType.CARD
            "call" -> MsgType.CALL
            "sticker" -> MsgType.STICKER
            else -> MsgType.TEXT
        }
        val id = message.stanzaId ?: UUID.randomUUID().toString()
        return Message(
            id = id,
            convId = "xmpp:$fromJid",
            senderId = fromJid,
            senderName = fromJid.substringBefore('@'),
            body = meta?.getAttributeValue("text") ?: message.body.orEmpty(),
            type = type,
            mediaUrl = meta?.getAttributeValue("url").orEmpty(),
            fileName = meta?.getAttributeValue("name").orEmpty(),
            fileSize = meta?.getAttributeValue("size")?.toLongOrNull() ?: 0L,
            width = meta?.getAttributeValue("w")?.toIntOrNull() ?: 0,
            height = meta?.getAttributeValue("h")?.toIntOrNull() ?: 0,
            durationMs = meta?.getAttributeValue("dur")?.toLongOrNull() ?: 0L,
            ts = ts,
            mine = false,
            state = MsgState.SENT,
            replyToId = meta?.getAttributeValue("replyId").orEmpty(),
            replyToBody = meta?.getAttributeValue("replyBody").orEmpty(),
            replyToSender = meta?.getAttributeValue("replySender").orEmpty(),
            mentions = meta?.getAttributeValue("mentions")?.split(",")?.filter { it.isNotEmpty() } ?: emptyList(),
            callInfo = meta?.getAttributeValue("callInfo").orEmpty(),
            callVideo = meta?.getAttributeValue("video") == "true"
        )
    }

    private fun handleMucMessage(roomJid: String, message: XmppMessage, muc: MultiUserChat) {
        if (message.body == null && message.extensions.isEmpty()) return
        val nick = message.from?.resourceOrNull?.toString().orEmpty()
        val myNick = account?.username.orEmpty()
        if (nick == myNick && message.stanzaId != null) {
            // 自己发送的群消息回显，忽略以避免重复
            return
        }
        val momentExt = message.getExtensionElement("moment", NS_MOMENT)
        if (momentExt is StandardExtensionElement) {
            val payload = momentExt.getAttributeValue("json") ?: return
            runCatching {
                val obj = json.parseToJsonElement(payload).jsonObject
                val m = Moment(
                    id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return,
                    accountId = account?.id ?: "",
                    authorId = obj["authorId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    authorName = obj["authorName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    authorAvatar = obj["authorAvatar"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    images = obj["images"]?.let { arr ->
                        runCatching { arr.jsonObject }.getOrNull()?.let { emptyList() } ?: emptyList()
                    } ?: emptyList(),
                    ts = obj["ts"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: System.currentTimeMillis(),
                    roomId = roomJid,
                    mine = obj["authorId"]?.jsonPrimitive?.contentOrNull == account?.userId
                )
                emit(ChatEvent(EventType.MOMENT, moment = m))
            }
            return
        }
        val likeExt = message.getExtensionElement("like", NS_MOMENT)
        if (likeExt is StandardExtensionElement) {
            val postId = likeExt.getAttributeValue("postId").orEmpty()
            emit(ChatEvent(EventType.MOMENT_EVENT, value = "like", moment = Moment(
                id = postId, accountId = account?.id ?: "", authorId = nick, authorName = nick
            )))
            return
        }
        val commentExt = message.getExtensionElement("comment", NS_MOMENT)
        if (commentExt is StandardExtensionElement) {
            val postId = commentExt.getAttributeValue("postId").orEmpty()
            emit(ChatEvent(EventType.MOMENT_EVENT, value = "comment",
                moment = Moment(id = postId, accountId = account?.id ?: "", authorId = nick, authorName = nick),
                momentEvent = com.luogen.xingyu.data.MomentEvent("comment", postId, nick, nick,
                    text = commentExt.getAttributeValue("text").orEmpty(), ts = System.currentTimeMillis())))
            return
        }
        val callExt = message.getExtensionElement("call", NS_CALL)
        if (callExt is StandardExtensionElement) {
            val target = callExt.getAttributeValue("target").orEmpty()
            val myJid = account?.userId.orEmpty()
            val myNick = account?.username.orEmpty()
            if (target.isNotEmpty() && target != myJid && target != myNick) return
            val payload = callExt.getAttributeValue("json").orEmpty()
            emit(ChatEvent(EventType.CALL_SIGNAL, convId = "xmpp:$roomJid", peerId = nick, value = payload))
            return
        }
        val meta = findMeta(message)
        if (message.body.isNullOrEmpty() && meta == null) return
        val id = message.stanzaId ?: UUID.randomUUID().toString()
        val type = when (meta?.getAttributeValue("type")) {
            "image" -> MsgType.IMAGE
            "video" -> MsgType.VIDEO
            "audio" -> MsgType.AUDIO
            "file" -> MsgType.FILE
            "location" -> MsgType.LOCATION
            "card" -> MsgType.CARD
            "call" -> MsgType.CALL
            "sticker" -> MsgType.STICKER
            else -> MsgType.TEXT
        }
        val msg = Message(
            id = id,
            convId = "xmpp:$roomJid",
            senderId = nick,
            senderName = nick,
            body = meta?.getAttributeValue("text") ?: message.body.orEmpty(),
            type = type,
            mediaUrl = meta?.getAttributeValue("url").orEmpty(),
            fileName = meta?.getAttributeValue("name").orEmpty(),
            fileSize = meta?.getAttributeValue("size")?.toLongOrNull() ?: 0L,
            width = meta?.getAttributeValue("w")?.toIntOrNull() ?: 0,
            height = meta?.getAttributeValue("h")?.toIntOrNull() ?: 0,
            durationMs = meta?.getAttributeValue("dur")?.toLongOrNull() ?: 0L,
            ts = System.currentTimeMillis(),
            mine = false,
            replyToId = meta?.getAttributeValue("replyId").orEmpty(),
            replyToBody = meta?.getAttributeValue("replyBody").orEmpty(),
            replyToSender = meta?.getAttributeValue("replySender").orEmpty(),
            mentions = meta?.getAttributeValue("mentions")?.split(",")?.filter { it.isNotEmpty() } ?: emptyList(),
            callInfo = meta?.getAttributeValue("callInfo").orEmpty(),
            callVideo = meta?.getAttributeValue("video") == "true"
        )
        emit(ChatEvent(EventType.MESSAGE, convId = msg.convId, message = msg))
    }

    private fun joinMomentsRoom() {
        val conn = connection ?: return
        val domain = account?.server ?: return
        val jidStr = "moments@conference.$domain"
        runCatching {
            val jid = JidCreate.entityBareFrom(jidStr)
            val muc = MultiUserChatManager.getInstanceFor(conn).getMultiUserChat(jid)
            muc.join(Resourcepart.from(account?.username ?: "me"))
            momentsMuc = muc
            muc.addMessageListener { message -> handleMucMessage(jidStr, message, muc) }
        }
    }

    private fun emit(event: ChatEvent) {
        listener?.invoke(event)
    }

    override fun disconnect() {
        connected = false
        featuresReady = false
        runCatching { connection?.disconnect() }
        connection = null
        emit(ChatEvent(EventType.CONNECTION, value = "disconnected"))
    }

    override fun isConnected(): Boolean = connected && connection?.isConnected == true

    override suspend fun sendMessage(conv: Conversation, msg: Message): String {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val stanzaId = if (msg.id.isNotEmpty()) msg.id else UUID.randomUUID().toString()
        val xmppMessage = XmppMessage()
        xmppMessage.stanzaId = stanzaId
        xmppMessage.body = when (msg.type) {
            MsgType.IMAGE, MsgType.STICKER -> msg.fileName.ifEmpty { "[图片]" }
            MsgType.VIDEO -> msg.fileName.ifEmpty { "[视频]" }
            MsgType.AUDIO -> msg.fileName.ifEmpty { "[语音]" }
            MsgType.FILE -> msg.fileName.ifEmpty { "[文件]" }
            else -> msg.body
        }
        val meta = StandardExtensionElement.builder("meta", NS_META)
            .addAttribute("type", when (msg.type) {
                MsgType.IMAGE -> "image"; MsgType.VIDEO -> "video"; MsgType.AUDIO -> "audio"
                MsgType.FILE -> "file"; MsgType.LOCATION -> "location"; MsgType.CARD -> "card"
                MsgType.CALL -> "call"; MsgType.STICKER -> "sticker"; else -> "text"
            })
            .addAttribute("text", msg.body)
            .addAttribute("url", msg.mediaUrl)
            .addAttribute("name", msg.fileName)
            .addAttribute("size", msg.fileSize.toString())
            .addAttribute("w", msg.width.toString())
            .addAttribute("h", msg.height.toString())
            .addAttribute("dur", msg.durationMs.toString())
            .addAttribute("replyId", msg.replyToId)
            .addAttribute("replyBody", msg.replyToBody.take(120))
            .addAttribute("replySender", msg.replyToSender)
            .addAttribute("mentions", msg.mentions.joinToString(","))
            .addAttribute("callInfo", msg.callInfo)
            .addAttribute("video", msg.callVideo.toString())
            .build()
        xmppMessage.addExtension(meta)
        if (msg.replyToId.isNotEmpty()) {
            xmppMessage.addExtension(
                StandardExtensionElement.builder("reply", "urn:xmpp:reply:0")
                    .addAttribute("id", msg.replyToId).build()
            )
        }
        if (conv.isGroup) {
            val muc = joinedRooms[conv.roomId] ?: runCatching {
                val jid = JidCreate.entityBareFrom(conv.roomId)
                val m = MultiUserChatManager.getInstanceFor(conn).getMultiUserChat(jid)
                m.join(Resourcepart.from(account?.username ?: "me"))
                m.addMessageListener { message -> handleMucMessage(conv.roomId, message, m) }
                joinedRooms[conv.roomId] = m
                m
            }.getOrElse { throw BackendException("加入群聊失败：${it.message}") }
            xmppMessage.type = XmppMessage.Type.groupchat
            xmppMessage.to = JidCreate.entityBareFrom(conv.roomId)
            conn.sendStanza(xmppMessage)
        } else {
            val jid = JidCreate.entityBareFrom(conv.roomId)
            xmppMessage.type = XmppMessage.Type.chat
            xmppMessage.to = jid
            ChatManager.getInstanceFor(conn).chatWith(jid).send(xmppMessage)
        }
        return stanzaId
    }

    override suspend fun editMessage(conv: Conversation, msg: Message) {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val edit = XmppMessage()
        edit.body = msg.body
        edit.stanzaId = UUID.randomUUID().toString()
        edit.addExtension(StandardExtensionElement.builder("replace", "urn:xmpp:message-correct:0")
            .addAttribute("id", msg.id).build())
        edit.addExtension(findMetaOf(msg))
        if (conv.isGroup) {
            edit.type = XmppMessage.Type.groupchat
            edit.to = JidCreate.entityBareFrom(conv.roomId)
            conn.sendStanza(edit)
        } else {
            edit.type = XmppMessage.Type.chat
            edit.to = JidCreate.entityBareFrom(conv.roomId)
            ChatManager.getInstanceFor(conn).chatWith(JidCreate.entityBareFrom(conv.roomId)).send(edit)
        }
    }

    private fun findMetaOf(msg: Message): StandardExtensionElement =
        StandardExtensionElement.builder("meta", NS_META)
            .addAttribute("type", "text")
            .addAttribute("text", msg.body)
            .addAttribute("edited", "true")
            .build()

    override suspend fun redactMessage(conv: Conversation, msg: Message) {
        throw BackendException("当前 XMPP 服务器不支持撤回消息")
    }

    override suspend fun sendReaction(conv: Conversation, msg: Message, emoji: String) {
        val payload = """{"postId":"${msg.id}","emoji":"$emoji"}"""
        val conn = connection ?: return
        val m = XmppMessage()
        m.body = "reaction"
        m.addExtension(StandardExtensionElement.builder("reaction", NS_META)
            .addAttribute("json", payload).build())
        m.type = if (conv.isGroup) XmppMessage.Type.groupchat else XmppMessage.Type.chat
        m.to = JidCreate.entityBareFrom(conv.roomId)
        conn.sendStanza(m)
    }

    override suspend fun sendTyping(conv: Conversation, typing: Boolean) {
        val conn = connection ?: return
        runCatching {
            if (conv.isGroup) {
                val muc = joinedRooms[conv.roomId] ?: return
                val state = if (typing) ChatState.composing else ChatState.active
                val message = XmppMessage()
                message.type = XmppMessage.Type.groupchat
                message.to = JidCreate.entityBareFrom(conv.roomId)
                message.addExtension(org.jivesoftware.smackx.chatstates.packet.ChatStateExtension(state))
                conn.sendStanza(message)
            } else {
                val chat = ChatManager.getInstanceFor(conn).chatWith(JidCreate.entityBareFrom(conv.roomId))
                ChatStateManager.getInstance(conn).setCurrentState(
                    if (typing) ChatState.composing else ChatState.active, chat
                )
            }
        }
    }

    override suspend fun markRead(conv: Conversation) {
        if (conv.lastEventId.isEmpty()) return
        val conn = connection ?: return
        runCatching {
            val m = XmppMessage()
            m.stanzaId = UUID.randomUUID().toString()
            m.addExtension(StandardExtensionElement.builder("displayed", NS_DISPLAYED)
                .addAttribute("id", conv.lastEventId).build())
            m.type = if (conv.isGroup) XmppMessage.Type.groupchat else XmppMessage.Type.chat
            m.to = JidCreate.entityBareFrom(conv.roomId)
            conn.sendStanza(m)
        }
    }

    override suspend fun loadHistory(conv: Conversation, limit: Int): List<Message> = emptyList()

    override suspend fun uploadFile(file: File, mime: String, name: String, onProgress: (Float) -> Unit): String {
        val upload = uploadManager ?: throw BackendException("当前服务器未提供文件上传服务（XEP-0363）")
        if (!upload.isUploadServiceDiscovered) {
            val ok = runCatching { upload.discoverUploadService() }.getOrDefault(false)
            if (!ok) throw BackendException("当前服务器不支持文件上传，请更换服务器")
        }
        onProgress(0.1f)
        val slot = upload.requestSlot(name, file.length())
        val putUrl = slot.putUrl.toString()
        onProgress(0.3f)
        val req = Request.Builder().url(putUrl)
            .put(file.asRequestBody(mime.toMediaType()))
            .apply { slot.headers.forEach { (k, v) -> header(k, v) } }
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw BackendException("上传失败：HTTP ${resp.code}")
        }
        onProgress(1f)
        return slot.getUrl.toString()
    }

    override suspend fun downloadFile(url: String, dest: File, onProgress: (Float) -> Unit): File {
        dest.parentFile?.mkdirs()
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw BackendException("下载失败：HTTP ${resp.code}")
            val body = resp.body ?: throw BackendException("下载失败：内容为空")
            dest.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        onProgress(1f)
        return dest
    }

    override fun resolveMediaUrl(value: String): String = value

    override suspend fun openDm(userId: String): Conversation = Conversation(
        id = "xmpp:$userId",
        accountId = account?.id ?: "",
        roomId = userId,
        peerId = userId,
        name = userId.substringBefore('@'),
        createdAt = System.currentTimeMillis()
    )

    override suspend fun createGroup(name: String, topic: String, invitees: List<String>, isPublic: Boolean): Conversation {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val domain = account?.server ?: throw BackendException("未登录")
        val roomName = "xingyu-" + System.currentTimeMillis().toString(36)
        val jidStr = "$roomName@conference.$domain"
        val jid = JidCreate.entityBareFrom(jidStr)
        val muc = MultiUserChatManager.getInstanceFor(conn).getMultiUserChat(jid)
        val nick = account?.username ?: "me"
        val handle = muc.create(Resourcepart.from(nick))
        if (handle != null) {
            val fillable = muc.getConfigurationForm().getFillableForm()
            runCatching { fillable.setAnswer("muc#roomconfig_roomname", name) }
            runCatching { fillable.setAnswer("muc#roomconfig_roomdesc", topic) }
            runCatching { fillable.setAnswer("muc#roomconfig_persistentroom", "1") }
            runCatching { fillable.setAnswer("muc#roomconfig_publicroom", if (isPublic) "1" else "0") }
            runCatching { fillable.setAnswer("muc#roomconfig_membersonly", if (isPublic) "0" else "1") }
            muc.sendConfigurationForm(fillable)
        } else {
            runCatching { handle?.makeInstant() }
        }
        joinedRooms[jidStr] = muc
        muc.addMessageListener { message -> handleMucMessage(jidStr, message, muc) }
        invitees.forEach { invitee ->
            runCatching { muc.invite(JidCreate.entityBareFrom(invitee), "邀请你加入 $name") }
        }
        roomNames[jidStr] = name
        return Conversation(
            id = "xmpp:$jidStr",
            accountId = account?.id ?: "",
            roomId = jidStr,
            name = name,
            topic = topic,
            isGroup = true,
            members = invitees.size + 1,
            myRole = "owner",
            createdAt = System.currentTimeMillis()
        )
    }

    override suspend fun joinRoom(idOrAlias: String): Conversation {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val jidStr = idOrAlias.trim().removePrefix("xmpp:")
        val jid = JidCreate.entityBareFrom(jidStr)
        val muc = MultiUserChatManager.getInstanceFor(conn).getMultiUserChat(jid)
        if (!muc.isJoined) muc.join(Resourcepart.from(account?.username ?: "me"))
        joinedRooms[jidStr] = muc
        muc.addMessageListener { message -> handleMucMessage(jidStr, message, muc) }
        val name = runCatching { muc.subject }.getOrNull().orEmpty()
        return Conversation(
            id = "xmpp:$jidStr",
            accountId = account?.id ?: "",
            roomId = jidStr,
            name = name.ifEmpty { jidStr.substringBefore('@') },
            isGroup = true,
            createdAt = System.currentTimeMillis()
        )
    }

    override suspend fun invite(roomId: String, userId: String) {
        val muc = joinedRooms[roomId] ?: return
        muc.invite(JidCreate.entityBareFrom(userId), "邀请你加入群聊")
    }

    override suspend fun leave(roomId: String) {
        val muc = joinedRooms.remove(roomId) ?: return
        runCatching { muc.leave() }
    }

    override suspend fun kick(roomId: String, userId: String) {
        val muc = joinedRooms[roomId] ?: return
        runCatching { muc.kickParticipant(Resourcepart.from(userId), "被管理员移出群聊") }
    }

    override suspend fun ban(roomId: String, userId: String, banned: Boolean) {
        val muc = joinedRooms[roomId] ?: return
        if (banned) runCatching { muc.banUser(JidCreate.entityBareFrom(userId), "被管理员封禁") }
        else runCatching { muc.banUser(JidCreate.entityBareFrom(userId), null) }
    }

    override suspend fun setRole(roomId: String, userId: String, role: String) {
        val muc = joinedRooms[roomId] ?: return
        runCatching {
            if (role == "admin" || role == "moderator") muc.grantModerator(Resourcepart.from(userId))
        }
    }

    override suspend fun setRoomName(roomId: String, name: String) {
        val muc = joinedRooms[roomId] ?: return
        runCatching {
            val form = muc.configurationForm.getFillableForm()
            form.setAnswer("muc#roomconfig_roomname", name)
            muc.sendConfigurationForm(form)
        }
        roomNames[roomId] = name
    }

    override suspend fun setRoomTopic(roomId: String, topic: String) {
        val muc = joinedRooms[roomId] ?: return
        runCatching { muc.changeSubject(topic) }
    }

    override suspend fun setRoomAvatar(roomId: String, file: File) {
        throw BackendException("当前服务器不支持群头像上传")
    }

    override suspend fun roomMembers(roomId: String): List<Contact> {
        val muc = joinedRooms[roomId] ?: return emptyList()
        return muc.occupants.mapNotNull { fullJid ->
            val occupant: Occupant = muc.getOccupant(fullJid) ?: return@mapNotNull null
            Contact(
                accountId = account?.id ?: "",
                userId = occupant.jid?.asEntityBareJidIfPossible()?.toString() ?: occupant.nick.toString(),
                name = occupant.nick.toString(),
                presence = "online",
                isFriend = true,
                status = if (occupant.role == org.jivesoftware.smackx.muc.MUCRole.moderator) "moderator" else "member"
            )
        }
    }

    override suspend fun setDisplayName(name: String) {
        val conn = connection ?: return
        runCatching {
            val vcard = org.jivesoftware.smackx.vcardtemp.VCardManager.getInstanceFor(conn).loadVCard()
            vcard.nickName = name
            org.jivesoftware.smackx.vcardtemp.VCardManager.getInstanceFor(conn).saveVCard(vcard)
        }
    }

    override suspend fun setAvatar(file: File): String {
        val conn = connection ?: return ""
        val vcardManager = org.jivesoftware.smackx.vcardtemp.VCardManager.getInstanceFor(conn)
        val vcard = vcardManager.loadVCard()
        vcard.setAvatar(file.readBytes(), "image/jpeg")
        vcardManager.saveVCard(vcard)
        return file.absolutePath
    }

    override suspend fun setSignature(text: String) {
        val conn = connection ?: return
        runCatching {
            val vcardManager = org.jivesoftware.smackx.vcardtemp.VCardManager.getInstanceFor(conn)
            val vcard = vcardManager.loadVCard()
            vcard.setField("NOTE", text)
            vcardManager.saveVCard(vcard)
        }
    }

    override suspend fun setPresence(state: String) {
        val conn = connection ?: return
        val presence = XmppPresence(XmppPresence.Type.available)
        when (state) {
            "away" -> presence.mode = XmppPresence.Mode.away
            "dnd" -> presence.mode = XmppPresence.Mode.dnd
            "invisible" -> presence.mode = XmppPresence.Mode.xa
            else -> presence.mode = XmppPresence.Mode.available
        }
        runCatching { conn.sendStanza(presence) }
    }

    override suspend fun setCustomStatus(text: String) {
        val conn = connection ?: return
        val presence = XmppPresence(XmppPresence.Type.available)
        presence.status = text
        runCatching { conn.sendStanza(presence) }
    }

    override suspend fun searchUsers(query: String): List<Contact> = emptyList()

    override suspend fun addFriend(userId: String, message: String) {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val jid = JidCreate.entityBareFrom(userId.trim())
        val presence = XmppPresence(XmppPresence.Type.subscribe)
        presence.to = jid
        presence.status = message
        conn.sendStanza(presence)
        val roster = Roster.getInstanceFor(conn)
        if (roster.getEntry(jid) == null) roster.createEntry(jid, null, emptyArray())
    }

    override suspend fun respondFriend(userId: String, accept: Boolean) {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val jid = JidCreate.entityBareFrom(userId.trim())
        val type = if (accept) XmppPresence.Type.subscribed else XmppPresence.Type.unsubscribed
        val presence = XmppPresence(type)
        presence.to = jid
        conn.sendStanza(presence)
        if (accept) {
            val roster = Roster.getInstanceFor(conn)
            if (roster.getEntry(jid) == null) roster.createEntry(jid, null, emptyArray())
        }
    }

    override suspend fun removeFriend(userId: String) {
        val conn = connection ?: return
        runCatching {
            val roster = Roster.getInstanceFor(conn)
            val jid = JidCreate.entityBareFrom(userId)
            roster.getEntry(jid)?.let { roster.removeEntry(it) }
        }
    }

    override suspend fun blockUser(userId: String, blocked: Boolean) {
        val conn = connection ?: return
        runCatching {
            val manager = org.jivesoftware.smackx.blocking.BlockingCommandManager.getInstanceFor(conn)
            if (blocked) manager.blockContacts(listOf(JidCreate.entityBareFrom(userId)))
            else manager.unblockContacts(listOf(JidCreate.entityBareFrom(userId)))
        }
    }

    override suspend fun contacts(): List<Contact> {
        val conn = connection ?: return emptyList()
        val roster = Roster.getInstanceFor(conn)
        return roster.entries.map { entry: RosterEntry ->
            Contact(accountId = account?.id ?: "", userId = entry.jid.toString(),
                name = entry.name ?: entry.jid.toString().substringBefore('@'), isFriend = true)
        }
    }

    override suspend fun postMoment(moment: Moment) {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val muc = momentsMuc ?: run {
            joinMomentsRoom()
            momentsMuc
        } ?: throw BackendException("动态频道不可用，该服务器缺少群组服务")
        val payload = buildJsonObject {
            put("id", moment.id)
            put("authorId", account?.userId.orEmpty())
            put("authorName", account?.displayName ?: account?.username.orEmpty())
            put("text", moment.text)
            put("ts", moment.ts)
            put("visibility", moment.visibility)
        }.toString()
        val message = XmppMessage()
        message.type = XmppMessage.Type.groupchat
        message.to = muc.room
        message.body = moment.text.ifEmpty { "[动态]" }
        message.addExtension(StandardExtensionElement.builder("moment", NS_MOMENT)
            .addAttribute("json", payload).build())
        conn.sendStanza(message)
    }

    override suspend fun likeMoment(moment: Moment, like: Boolean) {
        val conn = connection ?: return
        val muc = momentsMuc ?: return
        val message = XmppMessage()
        message.type = XmppMessage.Type.groupchat
        message.to = muc.room
        message.body = "like"
        message.addExtension(StandardExtensionElement.builder("like", NS_MOMENT)
            .addAttribute("postId", moment.id).build())
        conn.sendStanza(message)
    }

    override suspend fun commentMoment(moment: Moment, comment: Comment) {
        val conn = connection ?: return
        val muc = momentsMuc ?: return
        val message = XmppMessage()
        message.type = XmppMessage.Type.groupchat
        message.to = muc.room
        message.body = comment.text
        message.addExtension(StandardExtensionElement.builder("comment", NS_MOMENT)
            .addAttribute("postId", moment.id)
            .addAttribute("text", comment.text).build())
        conn.sendStanza(message)
    }

    override suspend fun deleteMoment(moment: Moment) {
        throw BackendException("当前协议不支持删除已发布的动态")
    }

    override suspend fun loadMoments(): List<Moment> = emptyList()

    override suspend fun sendCallSignal(
        conv: Conversation,
        targetUserId: String,
        callId: String,
        channel: String,
        payload: String,
        video: Boolean
    ) {
        val conn = connection ?: throw BackendException("尚未连接服务器")
        val jsonStr = buildJsonObject {
            put("from", account?.userId.orEmpty())
            put("fromName", account?.displayName ?: account?.username.orEmpty())
            put("target", targetUserId)
            put("callId", callId)
            put("channel", channel)
            put("payload", payload)
            put("video", video)
        }.toString()
        val message = XmppMessage()
        if (conv.isGroup) {
            message.type = XmppMessage.Type.groupchat
            message.to = JidCreate.entityBareFrom(conv.roomId)
        } else {
            message.type = XmppMessage.Type.chat
            message.to = JidCreate.entityBareFrom(conv.roomId)
        }
        message.body = null
        message.addExtension(StandardExtensionElement.builder("call", NS_CALL)
            .addAttribute("json", jsonStr)
            .addAttribute("target", targetUserId).build())
        conn.sendStanza(message)
    }

    companion object {
        const val NS_META = "vip.luogen:meta"
        const val NS_CALL = "vip.luogen:call"
        const val NS_MOMENT = "vip.luogen:moment"
        const val NS_DISPLAYED = "vip.luogen:displayed"
    }
}