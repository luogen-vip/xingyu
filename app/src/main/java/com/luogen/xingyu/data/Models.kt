package com.luogen.xingyu.data

import kotlinx.serialization.Serializable

enum class Protocol { MATRIX, XMPP }

@Serializable
data class Account(
    val id: String,
    val protocol: Protocol,
    val server: String,
    val userId: String,
    val username: String,
    val password: String = "",
    val accessToken: String = "",
    val deviceId: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    val lastLogin: Long = 0L,
    val quickLogin: Boolean = true,
    val relayNotifications: Boolean = false,
    val status: String = "online",
    val customStatus: String = "",
    val signature: String = ""
)

@Serializable
enum class MsgType { TEXT, IMAGE, VIDEO, AUDIO, FILE, LOCATION, CARD, CALL, SYSTEM, STICKER }

@Serializable
enum class MsgState { SENDING, SENT, DELIVERED, READ, FAILED }

@Serializable
data class Message(
    val id: String = "",
    val convId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val body: String = "",
    val type: MsgType = MsgType.TEXT,
    val mediaUrl: String = "",
    val localPath: String = "",
    val fileName: String = "",
    val fileSize: Long = 0L,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val ts: Long = System.currentTimeMillis(),
    val mine: Boolean = false,
    val state: MsgState = MsgState.SENT,
    val edited: Boolean = false,
    val redacted: Boolean = false,
    val deleted: Boolean = false,
    val replyToId: String = "",
    val replyToBody: String = "",
    val replyToSender: String = "",
    val mentions: List<String> = emptyList(),
    val reactions: Map<String, List<String>> = emptyMap(),
    val callInfo: String = "",
    val callVideo: Boolean = false,
    val uploadProgress: Float = -1f
)

@Serializable
data class Conversation(
    val id: String,
    val accountId: String,
    val roomId: String,
    val peerId: String = "",
    val name: String = "",
    val avatar: String = "",
    val isGroup: Boolean = false,
    val members: Int = 0,
    val unread: Int = 0,
    val lastBody: String = "",
    val lastTs: Long = 0L,
    val lastSender: String = "",
    val muted: Boolean = false,
    val pinned: Boolean = false,
    val bubble: Int = 0,
    val background: String = "",
    val ringtone: String = "",
    val draft: String = "",
    val topic: String = "",
    val myRole: String = "member",
    val left: Boolean = false,
    val notificationSound: String = "",
    val createdAt: Long = 0L,
    val pending: Boolean = false,
    val lastEventId: String = "",
    val memberNames: List<String> = emptyList(),
    val pinnedId: String = "",
    val pinnedBody: String = ""
)

@Serializable
data class Contact(
    val accountId: String,
    val userId: String,
    val name: String,
    val avatar: String = "",
    val presence: String = "offline",
    val status: String = "",
    val signature: String = "",
    val isFriend: Boolean = false,
    val requestPending: Boolean = false,
    val blocked: Boolean = false,
    val remark: String = "",
    val group: String = "default",
    val lastSeen: Long = 0L,
    val convId: String = "",
    val customStatus: String = ""
)

@Serializable
data class Comment(
    val id: String,
    val authorId: String,
    val authorName: String,
    val avatar: String = "",
    val text: String = "",
    val ts: Long = 0L,
    val replyToName: String = "",
    val audio: String = ""
)

@Serializable
data class Moment(
    val id: String,
    val accountId: String,
    val authorId: String,
    val authorName: String,
    val authorAvatar: String = "",
    val text: String = "",
    val images: List<String> = emptyList(),
    val video: String = "",
    val ts: Long = 0L,
    val visibility: String = "friends",
    val hideFrom: List<String> = emptyList(),
    val likes: List<String> = emptyList(),
    val comments: List<Comment> = emptyList(),
    val roomId: String = "",
    val eventId: String = "",
    val mine: Boolean = false
)

@Serializable
data class MomentEvent(
    val kind: String,
    val postId: String,
    val actorId: String = "",
    val actorName: String = "",
    val text: String = "",
    val emoji: String = "",
    val ts: Long = 0L
)

data class Capabilities(
    val searchUsers: Boolean = true,
    val moments: Boolean = true,
    val groups: Boolean = true,
    val mediaUpload: Boolean = true,
    val calls: Boolean = true,
    val receipts: Boolean = true,
    val typing: Boolean = true,
    val presence: Boolean = true,
    val editMessage: Boolean = true,
    val redact: Boolean = true,
    val reactions: Boolean = true,
    val customStatus: Boolean = true,
    val webLogin: Boolean = false
)

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, ERROR, RECONNECTING }

data class ChatEvent(
    val type: String,
    val convId: String = "",
    val message: Message? = null,
    val conversation: Conversation? = null,
    val contact: Contact? = null,
    val moment: Moment? = null,
    val momentEvent: MomentEvent? = null,
    val peerId: String = "",
    val value: String = "",
    val ts: Long = System.currentTimeMillis()
)

object EventType {
    const val MESSAGE = "message"
    const val MESSAGE_UPDATE = "message_update"
    const val MESSAGE_REDACT = "message_redact"
    const val CONVERSATION = "conversation"
    const val RECEIPT = "receipt"
    const val TYPING = "typing"
    const val PRESENCE = "presence"
    const val CONTACT = "contact"
    const val FRIEND_REQUEST = "friend_request"
    const val MOMENT = "moment"
    const val MOMENT_EVENT = "moment_event"
    const val CALL_SIGNAL = "call_signal"
    const val CONNECTION = "connection"
    const val ROOM_META = "room_meta"
    const val PROFILE = "profile"
}