package com.luogen.xingyu.core

import com.luogen.xingyu.data.Account
import com.luogen.xingyu.data.Capabilities
import com.luogen.xingyu.data.ChatEvent
import com.luogen.xingyu.data.Contact
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Message
import com.luogen.xingyu.data.Moment
import com.luogen.xingyu.data.Protocol
import java.io.File

class BackendException(message: String, val code: Int = 0) : Exception(message)

data class LoginResult(val account: Account, val isNewSession: Boolean = false)

interface Backend {
    val protocol: Protocol
    val caps: Capabilities
    var listener: ((ChatEvent) -> Unit)?

    suspend fun login(server: String, username: String, password: String, deviceName: String): LoginResult
    suspend fun register(
        server: String,
        username: String,
        password: String,
        displayName: String,
        registrationToken: String = ""
    ): LoginResult

    suspend fun connect(account: Account)
    fun disconnect()
    fun isConnected(): Boolean
    fun ssoLoginUrl(server: String, redirect: String): String = ""

    suspend fun sendMessage(conv: Conversation, msg: Message): String
    suspend fun editMessage(conv: Conversation, msg: Message)
    suspend fun redactMessage(conv: Conversation, msg: Message)
    suspend fun sendReaction(conv: Conversation, msg: Message, emoji: String)
    suspend fun sendTyping(conv: Conversation, typing: Boolean)
    suspend fun markRead(conv: Conversation)
    suspend fun loadHistory(conv: Conversation, limit: Int = 50): List<Message>

    suspend fun uploadFile(file: File, mime: String, name: String, onProgress: (Float) -> Unit): String
    suspend fun downloadFile(url: String, dest: File, onProgress: (Float) -> Unit = {}): File
    fun resolveMediaUrl(value: String): String

    suspend fun openDm(userId: String): Conversation
    suspend fun createGroup(name: String, topic: String, invitees: List<String>, isPublic: Boolean): Conversation
    suspend fun joinRoom(idOrAlias: String): Conversation
    suspend fun invite(roomId: String, userId: String)
    suspend fun leave(roomId: String)
    suspend fun kick(roomId: String, userId: String)
    suspend fun ban(roomId: String, userId: String, banned: Boolean)
    suspend fun setRole(roomId: String, userId: String, role: String)
    suspend fun setRoomName(roomId: String, name: String)
    suspend fun setRoomTopic(roomId: String, topic: String)
    suspend fun setRoomAvatar(roomId: String, file: File)
    suspend fun roomMembers(roomId: String): List<Contact>

    suspend fun setDisplayName(name: String)
    suspend fun setAvatar(file: File): String
    suspend fun setSignature(text: String)
    suspend fun setPresence(state: String)
    suspend fun setCustomStatus(text: String)

    suspend fun searchUsers(query: String): List<Contact>
    suspend fun addFriend(userId: String, message: String)
    suspend fun respondFriend(userId: String, accept: Boolean)
    suspend fun removeFriend(userId: String)
    suspend fun blockUser(userId: String, blocked: Boolean)
    suspend fun muteUser(userId: String, muted: Boolean) {}
    suspend fun contacts(): List<Contact>

    suspend fun postMoment(moment: Moment)
    suspend fun likeMoment(moment: Moment, like: Boolean)
    suspend fun commentMoment(moment: Moment, comment: com.luogen.xingyu.data.Comment)
    suspend fun deleteMoment(moment: Moment)
    suspend fun loadMoments(): List<Moment>

    /** 通话信令：channel = ring/offer/answer/ice/hangup/join/leave */
    suspend fun sendCallSignal(conv: Conversation, targetUserId: String, callId: String, channel: String, payload: String, video: Boolean)
}