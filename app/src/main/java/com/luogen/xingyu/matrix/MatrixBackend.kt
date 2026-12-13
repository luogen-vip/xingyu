package com.luogen.xingyu.matrix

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
import com.luogen.xingyu.data.MomentEvent
import com.luogen.xingyu.data.MsgState
import com.luogen.xingyu.data.MsgType
import com.luogen.xingyu.data.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class MemberInfo(
    val userId: String,
    val displayName: String = "",
    val avatar: String = "",
    val membership: String = "join",
    val presence: String = "offline",
    val statusMsg: String = ""
)

class MatrixBackend : Backend {
    override val protocol = Protocol.MATRIX
    override val caps = Capabilities(searchUsers = true, moments = true, groups = true, mediaUpload = true,
        calls = true, receipts = true, typing = true, presence = true, editMessage = true, redact = true,
        reactions = true, customStatus = true, webLogin = true)
    override var listener: ((ChatEvent) -> Unit)? = null

    private var api: MatrixApi? = null
    private var account: Account? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var syncJob: Job? = null
    private var since: String = ""
    @Volatile private var active = false

    private val members = ConcurrentHashMap<String, ConcurrentHashMap<String, MemberInfo>>()
    private val roomNames = ConcurrentHashMap<String, String>()
    private val roomTopics = ConcurrentHashMap<String, String>()
    private val roomAvatars = ConcurrentHashMap<String, String>()
    private val roomJoined = ConcurrentHashMap<String, Boolean>()

    override suspend fun login(server: String, username: String, password: String, deviceName: String): LoginResult {
        val base = normalize(server)
        val client = MatrixApi(base)
        client.versions()
        client.login(username, password, deviceName)
        val display = runCatching { client.profile(client.userId) }.getOrNull()
        val acct = Account(
            id = "matrix:${client.userId}",
            protocol = Protocol.MATRIX,
            server = base,
            userId = client.userId,
            username = username.removePrefix("@").substringBefore(":"),
            password = password,
            accessToken = client.accessToken,
            deviceId = client.deviceId,
            displayName = display?.str("displayname").orEmpty().ifEmpty { username.substringBefore(':').removePrefix("@") },
            avatarUrl = display?.str("avatar_url").orEmpty(),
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
        val base = normalize(server)
        val client = MatrixApi(base)
        client.versions()
        client.register(username.lowercase().trim(), password, "XingYu Android", registrationToken)
        if (displayName.isNotBlank()) runCatching { client.setDisplayName(displayName) }
        val acct = Account(
            id = "matrix:${client.userId}",
            protocol = Protocol.MATRIX,
            server = base,
            userId = client.userId,
            username = username,
            password = password,
            accessToken = client.accessToken,
            deviceId = client.deviceId,
            displayName = displayName.ifBlank { username },
            lastLogin = System.currentTimeMillis()
        )
        return LoginResult(acct, isNewSession = true)
    }

    private fun normalize(server: String): String {
        var s = server.trim()
        if (s.isEmpty()) throw BackendException("请填写服务器地址")
        if (s.startsWith("@")) s = s.substringAfter(':')
        if (!s.startsWith("http")) s = "https://$s"
        return s.trimEnd('/')
    }

    override suspend fun connect(account: Account) {
        this.account = account
        val client = MatrixApi(account.server)
        client.accessToken = account.accessToken
        client.userId = account.userId
        client.deviceId = account.deviceId
        api = client
        active = true
        emit(ChatEvent(EventType.CONNECTION, value = "connecting"))
        syncJob?.cancel()
        syncJob = scope.launch { syncLoop() }
    }

    private suspend fun syncLoop() {
        var backoff = 1000L
        var failures = 0
        while (active && scope.isActive) {
            try {
                val res = api?.sync(since, 30000) ?: break
                backoff = 1000L
                failures = 0
                emit(ChatEvent(EventType.CONNECTION, value = "connected"))
                processSync(res)
                res["next_batch"]?.jsonPrimitive?.contentOrNull?.let { since = it }
            } catch (e: Exception) {
                if (!active) break
                failures++
                if (failures >= 4) {
                    emit(ChatEvent(EventType.CONNECTION, value = "error:${e.message ?: "网络异常"}"))
                } else {
                    emit(ChatEvent(EventType.CONNECTION, value = "reconnecting"))
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30000L)
            }
        }
    }

    private fun processSync(res: JsonObject) {
        val myId = account?.userId ?: ""
        res.obj("rooms")?.let { rooms ->
            rooms.obj("join")?.forEach { (roomId, value) ->
                val room = value.jsonObject
                processRoomState(roomId, room)
                processTimeline(roomId, room)
                processEphemeral(roomId, room)
            }
            rooms.obj("invite")?.forEach { (roomId, value) ->
                val room = value.jsonObject
                val state = room.obj("invite_state")?.arr("events") ?: JsonArray(emptyList())
                val memberEvents = state.filter { it.jsonObject.str("type") == "m.room.member" }
                val inviter = memberEvents.map { it.jsonObject }.firstOrNull {
                    it.str("state_key") != myId && it.str("sender") != myId
                }
                val name = state.filter { it.jsonObject.str("type") == "m.room.name" }
                    .map { it.jsonObject.obj("content")?.str("name").orEmpty() }.firstOrNull().orEmpty()
                val isDirect = state.any { it.jsonObject.str("type") == "m.room.member" && it.jsonObject.obj("content")?.bool("is_direct") == true }
                val conv = Conversation(
                    id = "matrix:$roomId:$myId",
                    accountId = account?.id ?: "",
                    roomId = roomId,
                    peerId = inviter?.str("sender").orEmpty(),
                    name = name.ifEmpty { inviter?.obj("content")?.str("displayname").orEmpty().ifEmpty { inviter?.str("sender").orEmpty() } },
                    isGroup = !isDirect,
                    members = 2,
                    pending = true
                )
                emit(ChatEvent(EventType.CONVERSATION, convId = conv.id, conversation = conv, value = "invite"))
                if (isDirect && inviter != null) {
                    emit(ChatEvent(EventType.FRIEND_REQUEST, peerId = inviter.str("sender"),
                        value = inviter.obj("content")?.str("displayname").orEmpty(),
                        contact = Contact(accountId = account?.id ?: "", userId = inviter.str("sender"),
                            name = inviter.obj("content")?.str("displayname").orEmpty(),
                            avatar = inviter.obj("content")?.str("avatar_url").orEmpty(), requestPending = true)))
                }
            }
            rooms.obj("leave")?.forEach { (roomId, _) ->
                emit(ChatEvent(EventType.CONVERSATION, convId = "matrix:$roomId:$myId", value = "leave"))
            }
        }
        res.obj("presence")?.let { pres ->
            pres.arr("events").forEach { ev ->
                val e = ev.jsonObject
                if (e.str("type") == "m.presence") {
                    val uid = e.str("sender")
                    emit(ChatEvent(EventType.PRESENCE, peerId = uid,
                        value = e.obj("content")?.str("presence") ?: "offline",
                        contact = Contact(accountId = account?.id ?: "", userId = uid, name = "",
                            presence = e.obj("content")?.str("presence") ?: "offline",
                            status = e.obj("content")?.str("status_msg").orEmpty())))
                }
            }
        }
        res.obj("account_data")?.let { ad ->
            ad.arr("events").forEach { ev ->
                val e = ev.jsonObject
                if (e.str("type") == "vip.luogen.profile") {
                    val c = e.obj("content") ?: return@forEach
                    emit(ChatEvent(EventType.PROFILE, value = "self", contact = Contact(
                        accountId = account?.id ?: "", userId = myId, name = c.str("name"),
                        avatar = c.str("avatar"), signature = c.str("signature"),
                        customStatus = c.str("customStatus")
                    )))
                }
            }
        }
    }

    private fun processRoomState(roomId: String, room: JsonObject) {
        val stateEvents = room.obj("state")?.arr("events") ?: JsonArray(emptyList())
        var changed = false
        stateEvents.forEach { ev ->
            val e = ev.jsonObject
            val type = e.str("type")
            val content = e.obj("content") ?: JsonObject(emptyMap())
            when (type) {
                "m.room.member" -> {
                    val uid = e.str("state_key")
                    if (uid.isNotEmpty()) {
                        val map = members.getOrPut(roomId) { ConcurrentHashMap() }
                        val prev = map[uid]
                        map[uid] = MemberInfo(
                            userId = uid,
                            displayName = content.str("displayname").ifEmpty { prev?.displayName ?: uid },
                            avatar = content.str("avatar_url").ifEmpty { prev?.avatar ?: "" },
                            membership = content.str("membership"),
                            presence = prev?.presence ?: "offline"
                        )
                        changed = true
                        if (uid != account?.userId) {
                            emit(ChatEvent(EventType.CONTACT, peerId = uid, contact = Contact(
                                accountId = account?.id ?: "", userId = uid,
                                name = content.str("displayname").ifEmpty { uid },
                                avatar = content.str("avatar_url"),
                                presence = prev?.presence ?: "offline"
                            )))
                        }
                    }
                }
                "m.room.name" -> { roomNames[roomId] = content.str("name"); changed = true }
                "m.room.topic" -> { roomTopics[roomId] = content.str("topic"); changed = true }
                "m.room.avatar" -> { roomAvatars[roomId] = content.str("url"); changed = true }
                "m.room.canonical_alias" -> { if (roomNames[roomId].isNullOrEmpty()) roomNames[roomId] = content.str("alias") }
            }
        }
        if (changed || !roomJoined.containsKey(roomId)) {
            roomJoined[roomId] = true
            emit(ChatEvent(EventType.ROOM_META, convId = "matrix:$roomId:${account?.userId}",
                conversation = buildConversation(roomId)))
        }
    }

    private fun buildConversation(roomId: String): Conversation {
        val myId = account?.userId ?: ""
        val map = members[roomId] ?: ConcurrentHashMap()
        val others = map.values.filter { it.userId != myId && it.membership == "join" }
        val isDirect = others.size <= 1
        val peer = others.firstOrNull()
        val name = if (isDirect) (peer?.displayName?.ifEmpty { peer.userId } ?: roomNames[roomId].orEmpty())
        else roomNames[roomId].orEmpty().ifEmpty { "群聊" }
        val avatar = if (isDirect) peer?.avatar.orEmpty() else roomAvatars[roomId].orEmpty()
        val myMembership = map[myId]?.membership ?: "join"
        val powerLevels = ""
        return Conversation(
            id = "matrix:$roomId:$myId",
            accountId = account?.id ?: "",
            roomId = roomId,
            peerId = peer?.userId.orEmpty(),
            name = name,
            avatar = avatar,
            isGroup = !isDirect,
            members = map.values.count { it.membership == "join" },
            topic = roomTopics[roomId].orEmpty(),
            myRole = if (powerLevels.isEmpty()) "member" else powerLevels,
            left = myMembership == "leave"
        )
    }

    private fun processTimeline(roomId: String, room: JsonObject) {
        val events = room.obj("timeline")?.arr("events") ?: JsonArray(emptyList())
        val myId = account?.userId ?: ""
        for (ev in events) {
            val e = ev.jsonObject
            val type = e.str("type")
            val eventId = e.str("event_id")
            val sender = e.str("sender")
            val content = e.obj("content") ?: JsonObject(emptyMap())
            when (type) {
                "m.room.message" -> {
                    if (content.str("msgtype") == "m.reaction") continue
                    val msg = parseMessage(roomId, eventId, sender, content, e.long("origin_server_ts"))
                    emit(ChatEvent(EventType.MESSAGE, convId = msg.convId, message = msg))
                }
                "m.room.encrypted" -> {
                    val msg = Message(
                        id = eventId, convId = "matrix:$roomId:$myId", senderId = sender,
                        senderName = members[roomId]?.get(sender)?.displayName ?: sender,
                        body = "🔒 收到一条加密消息（当前版本未启用端到端加密，无法解密）",
                        type = MsgType.SYSTEM, ts = e.long("origin_server_ts"), mine = sender == myId
                    )
                    emit(ChatEvent(EventType.MESSAGE, convId = msg.convId, message = msg))
                }
                "m.reaction" -> {
                    val relates = content.obj("m.relates_to")
                    val target = relates?.str("event_id").orEmpty()
                    val emoji = relates?.str("key").orEmpty()
                    if (target.isNotEmpty() && emoji.isNotEmpty()) {
                        emit(ChatEvent(EventType.MESSAGE_UPDATE, convId = "matrix:$roomId:$myId", value = "reaction|$target|$emoji|$sender"))
                    }
                }
                "m.room.redaction" -> {
                    val target = e.str("redacts")
                    emit(ChatEvent(EventType.MESSAGE_REDACT, convId = "matrix:$roomId:$myId", value = target))
                }
                "vip.luogen.moment" -> handleMomentEvent(roomId, eventId, sender, content, e.long("origin_server_ts"))
                "vip.luogen.moment.like" -> {
                    emit(ChatEvent(EventType.MOMENT_EVENT, value = "like", moment = Moment(
                        id = content.str("postId"), accountId = account?.id ?: "", authorId = sender,
                        authorName = sender, mine = sender == myId
                    ), momentEvent = MomentEvent("like", content.str("postId"), sender,
                        members[roomId]?.get(sender)?.displayName ?: sender, ts = e.long("origin_server_ts"))))
                }
                "vip.luogen.moment.comment" -> {
                    emit(ChatEvent(EventType.MOMENT_EVENT, value = "comment", moment = Moment(
                        id = content.str("postId"), accountId = account?.id ?: "", authorId = sender,
                        authorName = sender, mine = sender == myId
                    ), momentEvent = MomentEvent("comment", content.str("postId"), sender,
                        members[roomId]?.get(sender)?.displayName ?: sender,
                        text = content.str("text"), ts = e.long("origin_server_ts"))))
                }
                "vip.luogen.call.signal" -> {
                    val payload = content.toString()
                    emit(ChatEvent(EventType.CALL_SIGNAL, convId = "matrix:$roomId:$myId",
                        peerId = content.str("from"), value = payload))
                }
            }
        }
    }

    private fun handleMomentEvent(roomId: String, eventId: String, sender: String, content: JsonObject, ts: Long) {
        val images = content.arr("images").map { it.safeStr() }
        val moment = Moment(
            id = content.str("id").ifEmpty { eventId },
            accountId = account?.id ?: "",
            authorId = sender,
            authorName = members[roomId]?.get(sender)?.displayName ?: sender,
            authorAvatar = members[roomId]?.get(sender)?.avatar.orEmpty(),
            text = content.str("text"),
            images = images,
            video = content.str("video"),
            ts = if (ts > 0) ts else System.currentTimeMillis(),
            visibility = content.str("visibility").ifEmpty { "friends" },
            roomId = roomId,
            eventId = eventId,
            mine = sender == account?.userId
        )
        emit(ChatEvent(EventType.MOMENT, moment = moment))
    }

    private fun parseMessage(roomId: String, eventId: String, sender: String, content: JsonObject, ts: Long): Message {
        val myId = account?.userId ?: ""
        val msgtype = content.str("msgtype")
        val info = content.obj("info")
        val relates = content.obj("m.relates_to")
        val inReply = relates?.obj("m.in_reply_to")?.str("event_id").orEmpty()
        var type = when (msgtype) {
            "m.image" -> MsgType.IMAGE
            "m.video" -> MsgType.VIDEO
            "m.audio" -> MsgType.AUDIO
            "m.file" -> MsgType.FILE
            else -> MsgType.TEXT
        }
        val customType = content.str("vip.luogen.type")
        if (customType.isNotEmpty()) {
            type = when (customType) {
                "location" -> MsgType.LOCATION
                "card" -> MsgType.CARD
                "call" -> MsgType.CALL
                "sticker" -> MsgType.STICKER
                else -> type
            }
        }
        if (content.bool("vip.luogen.sticker")) type = MsgType.STICKER
        val body = content.str("body")
        val url = content.str("url").ifEmpty { content.str("vip.luogen.media") }
        val file = content.obj("file")?.str("url") ?: url
        val replyBody = content.obj("vip.luogen.reply")?.str("body").orEmpty()
        val replySender = content.obj("vip.luogen.reply")?.str("sender").orEmpty()
        val mentions = content.arr("vip.luogen.mentions").mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
        val edited = relates?.str("rel_type") == "m.replace"
        return Message(
            id = eventId,
            convId = "matrix:$roomId:$myId",
            senderId = sender,
            senderName = members[roomId]?.get(sender)?.displayName ?: sender,
            body = if (type == MsgType.LOCATION || type == MsgType.CARD) content.str("vip.luogen.text").ifEmpty { body } else body,
            type = type,
            mediaUrl = if (type == MsgType.IMAGE || type == MsgType.VIDEO || type == MsgType.AUDIO ||
                type == MsgType.FILE || type == MsgType.STICKER) file else "",
            fileName = if (type == MsgType.FILE) body else "",
            fileSize = info?.long("size") ?: 0L,
            durationMs = info?.long("duration") ?: 0L,
            width = info?.intVal("w") ?: 0,
            height = info?.intVal("h") ?: 0,
            ts = if (ts > 0) ts else System.currentTimeMillis(),
            mine = sender == myId,
            state = MsgState.SENT,
            edited = edited,
            replyToId = inReply,
            replyToBody = replyBody,
            replyToSender = replySender,
            mentions = mentions,
            callInfo = content.str("vip.luogen.callInfo"),
            callVideo = content.bool("vip.luogen.callVideo")
        )
    }

    private fun processEphemeral(roomId: String, room: JsonObject) {
        val events = room.obj("ephemeral")?.arr("events") ?: JsonArray(emptyList())
        val myId = account?.userId ?: ""
        events.forEach { ev ->
            val e = ev.jsonObject
            when (e.str("type")) {
                "m.typing" -> {
                    val ids = e.obj("content")?.arr("user_ids")?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
                        ?: emptyList()
                    val others = ids.filter { it != myId }
                    if (others.isNotEmpty()) {
                        val name = others.firstOrNull()?.let { members[roomId]?.get(it)?.displayName ?: it }.orEmpty()
                        emit(ChatEvent(EventType.TYPING, convId = "matrix:$roomId:$myId", peerId = others.first(), value = name))
                    } else {
                        emit(ChatEvent(EventType.TYPING, convId = "matrix:$roomId:$myId", value = ""))
                    }
                }
                "m.receipt" -> {
                    val content = e.obj("content") ?: return@forEach
                    content.forEach { (eventId, valObj) ->
                        val read = runCatching { valObj.jsonObject.obj("m.read") }.getOrNull() ?: return@forEach
                        read.forEach { (uid, _) ->
                            if (uid != myId) {
                                emit(ChatEvent(EventType.RECEIPT, convId = "matrix:$roomId:$myId", value = eventId, peerId = uid))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun emit(event: ChatEvent) {
        listener?.invoke(event)
    }

    override fun disconnect() {
        active = false
        syncJob?.cancel()
        syncJob = null
        emit(ChatEvent(EventType.CONNECTION, value = "disconnected"))
    }

    override fun isConnected(): Boolean = active && syncJob?.isActive == true

    override fun ssoLoginUrl(server: String, redirect: String): String =
        "${normalize(server)}/_matrix/client/v3/login/sso/redirect?redirectUrl=${java.net.URLEncoder.encode(redirect, "UTF-8")}"

    private fun requireApi(): MatrixApi = api ?: throw BackendException("尚未连接服务器")

    override suspend fun sendMessage(conv: Conversation, msg: Message): String {
        val content = buildJsonObject {
            when (msg.type) {
                MsgType.IMAGE, MsgType.STICKER -> {
                    put("msgtype", "m.image")
                    put("body", msg.fileName.ifEmpty { "image.jpg" })
                    put("url", msg.mediaUrl)
                    put("info", buildJsonObject {
                        put("w", msg.width); put("h", msg.height); put("size", msg.fileSize)
                        put("mimetype", guessMime(msg.fileName, "image/jpeg"))
                    })
                    if (msg.type == MsgType.STICKER) put("vip.luogen.sticker", true)
                }
                MsgType.VIDEO -> {
                    put("msgtype", "m.video")
                    put("body", msg.fileName.ifEmpty { "video.mp4" })
                    put("url", msg.mediaUrl)
                    put("info", buildJsonObject {
                        put("w", msg.width); put("h", msg.height); put("size", msg.fileSize)
                        put("duration", msg.durationMs)
                        put("mimetype", guessMime(msg.fileName, "video/mp4"))
                    })
                }
                MsgType.AUDIO -> {
                    put("msgtype", "m.audio")
                    put("body", msg.fileName.ifEmpty { "voice.m4a" })
                    put("url", msg.mediaUrl)
                    put("info", buildJsonObject {
                        put("duration", msg.durationMs); put("size", msg.fileSize)
                        put("mimetype", guessMime(msg.fileName, "audio/mp4"))
                    })
                }
                MsgType.FILE -> {
                    put("msgtype", "m.file")
                    put("body", msg.fileName)
                    put("filename", msg.fileName)
                    put("url", msg.mediaUrl)
                    put("info", buildJsonObject {
                        put("size", msg.fileSize); put("mimetype", guessMime(msg.fileName, "application/octet-stream"))
                    })
                }
                MsgType.LOCATION -> {
                    put("msgtype", "m.text")
                    put("body", msg.body)
                    put("vip.luogen.type", "location")
                    put("vip.luogen.text", msg.body)
                    put("geo_uri", msg.mediaUrl)
                }
                MsgType.CARD -> {
                    put("msgtype", "m.text")
                    put("body", msg.body)
                    put("vip.luogen.type", "card")
                    put("vip.luogen.text", msg.body)
                    put("vip.luogen.card", msg.mediaUrl)
                }
                MsgType.CALL -> {
                    put("msgtype", "m.text")
                    put("body", msg.body)
                    put("vip.luogen.type", "call")
                    put("vip.luogen.text", msg.body)
                    put("vip.luogen.callInfo", msg.callInfo)
                    put("vip.luogen.callVideo", msg.callVideo)
                }
                else -> {
                    put("msgtype", "m.text")
                    put("body", msg.body)
                    put("format", "org.matrix.custom.html")
                    put("formatted_body", markdownToHtml(msg.body))
                }
            }
            if (msg.replyToId.isNotEmpty()) {
                put("m.relates_to", buildJsonObject {
                    put("m.in_reply_to", buildJsonObject { put("event_id", msg.replyToId) })
                })
            }
            if (msg.mentions.isNotEmpty()) {
                put("vip.luogen.mentions", JsonArray(msg.mentions.map { JsonPrimitive(it) }))
            }
            if (msg.replyToBody.isNotEmpty()) {
                put("vip.luogen.reply", buildJsonObject {
                    put("body", msg.replyToBody); put("sender", msg.replyToSender)
                })
            }
        }
        val txn = "m${System.currentTimeMillis()}${UUID.randomUUID().toString().take(6)}"
        return requireApi().sendEvent(conv.roomId, "m.room.message", content, txn)
    }

    override suspend fun editMessage(conv: Conversation, msg: Message) {
        val content = buildJsonObject {
            put("msgtype", "m.text")
            put("body", "* ${msg.body}")
            put("m.new_content", buildJsonObject {
                put("msgtype", "m.text"); put("body", msg.body)
            })
            put("m.relates_to", buildJsonObject {
                put("rel_type", "m.replace"); put("event_id", msg.id)
            })
        }
        requireApi().sendEvent(conv.roomId, "m.room.message", content,
            "e${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    override suspend fun redactMessage(conv: Conversation, msg: Message) {
        requireApi().redact(conv.roomId, msg.id, "撤回了一条消息",
            "r${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    override suspend fun sendReaction(conv: Conversation, msg: Message, emoji: String) {
        val content = buildJsonObject {
            put("m.relates_to", buildJsonObject {
                put("rel_type", "m.annotation"); put("event_id", msg.id); put("key", emoji)
            })
        }
        requireApi().sendEvent(conv.roomId, "m.reaction", content,
            "k${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    override suspend fun sendTyping(conv: Conversation, typing: Boolean) {
        runCatching { requireApi().typing(conv.roomId, typing) }
    }

    override suspend fun markRead(conv: Conversation) {
        if (conv.lastTs == 0L) return
        runCatching {
            val eventId = conv.lastEventId
            if (eventId.isNotEmpty()) requireApi().readReceipt(conv.roomId, eventId)
        }
    }

    override suspend fun loadHistory(conv: Conversation, limit: Int): List<Message> {
        val api = requireApi()
        val res = runCatching {
            api.request("GET", "/_matrix/client/v3/rooms/${MatrixApi.enc(conv.roomId)}/messages?dir=b&limit=$limit")
        }.getOrNull() ?: return emptyList()
        val chunk = res.arr("chunk")
        val myId = account?.userId ?: ""
        val list = chunk.mapNotNull { el ->
            val e = el.jsonObject
            if (e.str("type") != "m.room.message") null
            else parseMessage(conv.roomId, e.str("event_id"), e.str("sender"),
                e.obj("content") ?: JsonObject(emptyMap()), e.long("origin_server_ts"))
        }
        return list.reversed()
    }

    override suspend fun uploadFile(file: File, mime: String, name: String, onProgress: (Float) -> Unit): String {
        onProgress(0.2f)
        val bytes = file.readBytes()
        val uri = requireApi().upload(bytes, mime, name)
        onProgress(1f)
        return uri
    }

    override suspend fun downloadFile(url: String, dest: File, onProgress: (Float) -> Unit): File {
        val api = requireApi()
        val full = api.mediaDownloadUrl(url)
        dest.parentFile?.mkdirs()
        val req = okhttp3.Request.Builder().url(full)
            .header("Authorization", "Bearer ${account?.accessToken.orEmpty()}")
            .build()
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw BackendException("下载失败：HTTP ${resp.code}")
            val body = resp.body ?: throw BackendException("下载失败：内容为空")
            dest.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        onProgress(1f)
        return dest
    }

    override fun resolveMediaUrl(value: String): String {
        val api = api ?: return value
        return api.mediaDownloadUrl(value)
    }

    override suspend fun openDm(userId: String): Conversation {
        val api = requireApi()
        val roomId = api.createRoom("", "", listOf(userId), false)
        runCatching { api.sendState(roomId, "m.room.member", buildJsonObject { put("is_direct", true) }, userId) }
        return Conversation(
            id = "matrix:$roomId:${account?.userId}",
            accountId = account?.id ?: "",
            roomId = roomId,
            peerId = userId,
            name = userId,
            createdAt = System.currentTimeMillis()
        )
    }

    override suspend fun createGroup(name: String, topic: String, invitees: List<String>, isPublic: Boolean): Conversation {
        val roomId = requireApi().createRoom(name, topic, invitees, isPublic)
        return Conversation(
            id = "matrix:$roomId:${account?.userId}",
            accountId = account?.id ?: "",
            roomId = roomId,
            name = name,
            topic = topic,
            isGroup = true,
            members = invitees.size + 1,
            myRole = "admin",
            createdAt = System.currentTimeMillis()
        )
    }

    override suspend fun joinRoom(idOrAlias: String): Conversation {
        val api = requireApi()
        var target = idOrAlias.trim()
        if (target.startsWith("https://")) {
            target = target.substringAfter("/#/").substringAfter("/#/room/")
        }
        if (target.startsWith("#")) {
            val resolved = api.resolveAlias(target)
            if (resolved.isNotEmpty()) target = resolved
        }
        val roomId = api.join(target)
        return Conversation(
            id = "matrix:$roomId:${account?.userId}",
            accountId = account?.id ?: "",
            roomId = roomId,
            name = target,
            createdAt = System.currentTimeMillis()
        )
    }

    override suspend fun invite(roomId: String, userId: String) = requireApi().invite(roomId, userId)
    override suspend fun leave(roomId: String) = requireApi().leave(roomId)
    override suspend fun kick(roomId: String, userId: String) = requireApi().kick(roomId, userId)
    override suspend fun ban(roomId: String, userId: String, banned: Boolean) = requireApi().ban(roomId, userId, banned)

    override suspend fun setRole(roomId: String, userId: String, role: String) {
        val level = when (role) {
            "admin" -> 50; "moderator" -> 50; "owner" -> 100; else -> 0
        }
        requireApi().sendState(roomId, "m.room.power_levels",
            buildJsonObject { put("users", buildJsonObject { put(userId, level) }) })
    }

    override suspend fun setRoomName(roomId: String, name: String) =
        requireApi().sendState(roomId, "m.room.name", buildJsonObject { put("name", name) })

    override suspend fun setRoomTopic(roomId: String, topic: String) =
        requireApi().sendState(roomId, "m.room.topic", buildJsonObject { put("topic", topic) })

    override suspend fun setRoomAvatar(roomId: String, file: File) {
        val mxc = uploadFile(file, "image/jpeg", "avatar.jpg") { }
        requireApi().sendState(roomId, "m.room.avatar", buildJsonObject { put("url", mxc) })
    }

    override suspend fun roomMembers(roomId: String): List<Contact> {
        val api = requireApi()
        val chunk = runCatching { api.roomMembers(roomId) }.getOrElse { JsonArray(emptyList()) }
        val result = mutableListOf<Contact>()
        chunk.forEach { el ->
            val e = el.jsonObject
            val content = e.obj("content") ?: return@forEach
            if (content.str("membership") != "join") return@forEach
            val uid = e.str("state_key")
            result.add(Contact(
                accountId = account?.id ?: "", userId = uid,
                name = content.str("displayname").ifEmpty { uid },
                avatar = content.str("avatar_url"),
                isFriend = true,
                presence = members[roomId]?.get(uid)?.presence ?: "offline"
            ))
        }
        return result
    }

    override suspend fun setDisplayName(name: String) = requireApi().setDisplayName(name)

    override suspend fun setAvatar(file: File): String {
        val mxc = uploadFile(file, "image/jpeg", "avatar.jpg") { }
        requireApi().setAvatarUrl(mxc)
        return mxc
    }

    override suspend fun setSignature(text: String) {
        requireApi().putAccountData("vip.luogen.profile", buildJsonObject {
            put("name", account?.displayName.orEmpty())
            put("avatar", account?.avatarUrl.orEmpty())
            put("signature", text)
            put("customStatus", account?.customStatus.orEmpty())
        })
    }

    override suspend fun setPresence(state: String) {
        val mapped = if (state == "invisible") "offline" else state
        runCatching { requireApi().setPresence(mapped, account?.customStatus.orEmpty()) }
    }

    override suspend fun setCustomStatus(text: String) {
        runCatching {
            requireApi().putAccountData("vip.luogen.profile", buildJsonObject {
                put("name", account?.displayName.orEmpty())
                put("avatar", account?.avatarUrl.orEmpty())
                put("signature", account?.signature.orEmpty())
                put("customStatus", text)
            })
        }
    }

    override suspend fun searchUsers(query: String): List<Contact> {
        val api = requireApi()
        val results = runCatching { api.searchUsers(query) }.getOrElse { JsonArray(emptyList()) }
        val out = mutableListOf<Contact>()
        results.forEach { el ->
            val o = el.jsonObject
            val uid = o.str("user_id")
            if (uid.isNotEmpty() && uid != account?.userId) {
                out.add(Contact(
                    accountId = account?.id ?: "", userId = uid,
                    name = o.str("display_name").ifEmpty { uid },
                    avatar = o.str("avatar_url"),
                    presence = "offline"
                ))
            }
        }
        return out
    }

    override suspend fun addFriend(userId: String, message: String) {
        val conv = openDm(userId)
        sendMessage(conv, Message(
            convId = conv.id, body = message.ifEmpty { "请求添加你为好友" },
            type = MsgType.CARD, mediaUrl = "friend_request", ts = System.currentTimeMillis(), mine = true
        ))
    }

    override suspend fun respondFriend(userId: String, accept: Boolean) {
        val conv = openDm(userId)
        sendMessage(conv, Message(
            convId = conv.id,
            body = if (accept) "已同意好友申请" else "已拒绝好友申请",
            type = MsgType.CARD, mediaUrl = if (accept) "friend_accept" else "friend_decline",
            ts = System.currentTimeMillis(), mine = true
        ))
    }

    override suspend fun removeFriend(userId: String) {
        // Matrix 无好友关系，删除本地联系人由引擎处理
    }

    override suspend fun blockUser(userId: String, blocked: Boolean) {
        runCatching {
            requireApi().putAccountData("m.ignored_user_list", buildJsonObject {
                if (blocked) put("ignored_users", buildJsonObject { put(userId, buildJsonObject { }) })
            })
        }
    }

    override suspend fun contacts(): List<Contact> {
        val api = requireApi()
        return emptyList()
    }

    private fun momentsAlias(userId: String): String {
        val local = userId.substringAfter("@").substringBefore(":")
        val domain = userId.substringAfter(":", "")
        return "#moments-$local:$domain"
    }

    override suspend fun postMoment(moment: Moment) {
        val api = requireApi()
        val me = account?.userId ?: throw BackendException("未登录")
        var roomId = moment.roomId
        if (roomId.isEmpty()) {
            val existing = runCatching { api.resolveAlias(momentsAlias(me)) }.getOrNull().orEmpty()
            roomId = if (existing.isNotEmpty()) existing else {
                val local = me.substringAfter("@").substringBefore(":")
                api.createRoom("星语动态", "vip.luogen.moments", emptyList(), true, "moments-$local")
            }
            runCatching { api.join(roomId) }
        }
        val content = buildJsonObject {
            put("id", moment.id)
            put("text", moment.text)
            put("images", JsonArray(moment.images.map { JsonPrimitive(it) }))
            put("video", moment.video)
            put("visibility", moment.visibility)
            put("hideFrom", JsonArray(moment.hideFrom.map { JsonPrimitive(it) }))
            put("ts", moment.ts)
        }
        api.sendEvent(roomId, "vip.luogen.moment", content,
            "mo${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    override suspend fun likeMoment(moment: Moment, like: Boolean) {
        if (moment.roomId.isEmpty()) return
        val content = buildJsonObject { put("postId", moment.id) }
        requireApi().sendEvent(moment.roomId, "vip.luogen.moment.like", content,
            "ml${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    override suspend fun commentMoment(moment: Moment, comment: Comment) {
        if (moment.roomId.isEmpty()) return
        val content = buildJsonObject {
            put("postId", moment.id)
            put("text", comment.text)
        }
        requireApi().sendEvent(moment.roomId, "vip.luogen.moment.comment", content,
            "mc${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    override suspend fun deleteMoment(moment: Moment) {
        if (moment.roomId.isEmpty() || moment.eventId.isEmpty()) return
        requireApi().redact(moment.roomId, moment.eventId, "删除动态",
            "md${System.currentTimeMillis()}")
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
        val content = buildJsonObject {
            put("from", account?.userId.orEmpty())
            put("target", targetUserId)
            put("callId", callId)
            put("channel", channel)
            put("payload", payload)
            put("video", video)
        }
        requireApi().sendEvent(conv.roomId, "vip.luogen.call.signal", content,
            "cs${System.currentTimeMillis()}${UUID.randomUUID().toString().take(5)}")
    }

    companion object {
        fun guessMime(name: String, fallback: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "mp4" -> "video/mp4"
                "mov" -> "video/quicktime"
                "m4a" -> "audio/mp4"
                "mp3" -> "audio/mpeg"
                "ogg", "opus" -> "audio/ogg"
                "amr" -> "audio/amr"
                "pdf" -> "application/pdf"
                "zip" -> "application/zip"
                else -> fallback
            }
        }

        fun markdownToHtml(text: String): String = text
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\n", "<br/>")
    }
}