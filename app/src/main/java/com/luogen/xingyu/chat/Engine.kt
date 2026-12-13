package com.luogen.xingyu.chat

import android.content.Context
import android.net.Uri
import com.luogen.xingyu.call.CallManager
import com.luogen.xingyu.core.Backend
import com.luogen.xingyu.core.BackendException
import com.luogen.xingyu.data.Account
import com.luogen.xingyu.data.AppSettings
import com.luogen.xingyu.data.ChatEvent
import com.luogen.xingyu.data.Comment
import com.luogen.xingyu.data.ConnState
import com.luogen.xingyu.data.Contact
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.EventType
import com.luogen.xingyu.data.Message
import com.luogen.xingyu.data.Moment
import com.luogen.xingyu.data.MomentEvent
import com.luogen.xingyu.data.MsgState
import com.luogen.xingyu.data.MsgType
import com.luogen.xingyu.data.Protocol
import com.luogen.xingyu.data.Store
import com.luogen.xingyu.matrix.MatrixBackend
import com.luogen.xingyu.notify.Notifier
import com.luogen.xingyu.xmpp.XmppBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

object Engine {
    lateinit var appContext: Context
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    private val _activeAccount = MutableStateFlow<Account?>(null)
    val activeAccount: StateFlow<Account?> = _activeAccount.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    private val _moments = MutableStateFlow<List<Moment>>(emptyList())
    val moments: StateFlow<List<Moment>> = _moments.asStateFlow()

    private val _connection = MutableStateFlow(ConnState.DISCONNECTED)
    val connection: StateFlow<ConnState> = _connection.asStateFlow()

    private val _typing = MutableStateFlow<Map<String, String>>(emptyMap())
    val typing: StateFlow<Map<String, String>> = _typing.asStateFlow()

    private val _currentConv = MutableStateFlow<String>("")
    val currentConv: StateFlow<String> = _currentConv.asStateFlow()

    private val _relayUnread = MutableStateFlow<Map<String, Int>>(emptyMap())
    val relayUnread: StateFlow<Map<String, Int>> = _relayUnread.asStateFlow()

    private val allConversations = ConcurrentHashMap<String, Conversation>()
    private val messageFlows = ConcurrentHashMap<String, MutableStateFlow<List<Message>>>()
    private val loadedConvs = ConcurrentHashMap<String, Boolean>()

    var backend: Backend? = null
        private set
    private var activeBackendAccountId: String = ""
    private var connectJob: kotlinx.coroutines.Job? = null
    private var connectGeneration = 0
    @Volatile private var lastConnectStart = 0L
    private val dirtyMessages = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    val call = CallManager()

    @Volatile private var ready = false

    fun ensureInit(context: Context) {
        if (ready) return
        synchronized(this) {
            if (!ready) init(context)
        }
    }

    fun init(context: Context) {
        if (ready) return
        ready = true
        appContext = context.applicationContext
        Store.init(context)
        _settings.value = Store.loadSettings()
        _accounts.value = Store.loadAccounts()
        Notifier.init(context)
        call.init(context)
        val lastId = _settings.value.lastAccountId
        val last = _accounts.value.firstOrNull { it.id == lastId } ?: _accounts.value.firstOrNull()
        if (last != null) {
            switchAccount(last.id)
        }
    }

    fun createBackend(protocol: Protocol): Backend {
        val b: Backend = if (protocol == Protocol.MATRIX) MatrixBackend() else XmppBackend(appContext)
        b.listener = { event -> handleEvent(event) }
        return b
    }

    suspend fun login(
        protocol: Protocol,
        server: String,
        username: String,
        password: String,
        register: Boolean,
        displayName: String
    ): Account = withContext(Dispatchers.IO) {
        val temp = createBackend(protocol)
        val result = if (register) {
            temp.register(server, username, password, displayName)
        } else {
            temp.login(server, username, password, "星语 Android")
        }
        val existing = _accounts.value.firstOrNull { it.id == result.account.id }
        val account = if (existing != null) {
            result.account.copy(
                displayName = result.account.displayName.ifEmpty { existing.displayName },
                avatarUrl = result.account.avatarUrl.ifEmpty { existing.avatarUrl },
                signature = existing.signature,
                customStatus = existing.customStatus,
                relayNotifications = existing.relayNotifications,
                lastLogin = System.currentTimeMillis()
            )
        } else result.account
        val list = _accounts.value.toMutableList()
        val idx = list.indexOfFirst { it.id == account.id }
        if (idx >= 0) list[idx] = account else list.add(account)
        _accounts.value = list
        Store.saveAccounts(list)
        updateSettings { it.copy(lastAccountId = account.id) }
        connectAccount(account)
        account
    }

    fun switchAccount(accountId: String) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        updateSettings { it.copy(lastAccountId = accountId) }
        connectAccount(account)
        _relayUnread.value = _relayUnread.value - accountId
    }

    private fun connectAccount(account: Account) {
        connectJob?.cancel()
        val generation = ++connectGeneration
        _connection.value = ConnState.CONNECTING
        lastConnectStart = System.currentTimeMillis()
        connectJob = scope.launch {
            runCatching { backend?.disconnect() }
            messageFlows.clear()
            loadedConvs.clear()
            allConversations.clear()
            _activeAccount.value = account
            _currentConv.value = ""
            _typing.value = emptyMap()
            val list = Store.loadConversations(account.id)
            list.forEach { allConversations[it.id] = it }
            _conversations.value = sort(list)
            _contacts.value = Store.loadContacts(account.id)
            _moments.value = Store.loadMoments(account.id).sortedByDescending { it.ts }
            activeBackendAccountId = account.id
            val b = createBackend(account.protocol)
            backend = b
            try {
                kotlinx.coroutines.withTimeout(45000) { b.connect(account) }
                if (generation != connectGeneration) return@launch
                _connection.value = ConnState.CONNECTED
                runCatching { b.setPresence(account.status) }
            } catch (e: Exception) {
                if (generation != connectGeneration) return@launch
                _connection.value = ConnState.ERROR
                runCatching { b.disconnect() }
            }
        }
    }

    fun reconnect() {
        val account = _activeAccount.value ?: return
        if (!activeBackendAccountId.equals(account.id)) {
            connectAccount(account)
        } else if (_connection.value != ConnState.CONNECTING) {
            connectJob?.cancel()
            val generation = ++connectGeneration
            _connection.value = ConnState.CONNECTING
            lastConnectStart = System.currentTimeMillis()
            connectJob = scope.launch {
                runCatching { backend?.disconnect() }
                try {
                    kotlinx.coroutines.withTimeout(45000) { backend?.connect(account) }
                    if (generation != connectGeneration) return@launch
                    _connection.value = ConnState.CONNECTED
                    runCatching { backend?.setPresence(account.status) }
                } catch (e: Exception) {
                    if (generation != connectGeneration) return@launch
                    _connection.value = ConnState.ERROR
                }
            }
        }
    }

    /** 回到前台时调用：只在确实没连上时重连，避免每次切换应用都打断连接 */
    fun onForeground() {
        val account = _activeAccount.value ?: return
        val state = _connection.value
        val now = System.currentTimeMillis()
        when {
            state == ConnState.CONNECTED -> Unit
            state == ConnState.CONNECTING && now - lastConnectStart < 30000 -> Unit
            else -> reconnect()
        }
    }

    /** 供前台服务看门狗调用：处理卡在 CONNECTING 的情况 */
    fun watchdogCheck() {
        val account = _activeAccount.value ?: return
        val state = _connection.value
        val now = System.currentTimeMillis()
        if (state == ConnState.CONNECTED) return
        if (state == ConnState.CONNECTING && now - lastConnectStart < 30000) return
        reconnect()
    }

    private fun sort(list: List<Conversation>): List<Conversation> =
        list.filter { !it.left }.sortedWith(compareByDescending<Conversation> { it.pinned }
            .thenByDescending { it.lastTs })

    fun messages(convId: String): StateFlow<List<Message>> {
        val flow = messageFlows.getOrPut(convId) { MutableStateFlow(emptyList()) }
        if (flow.value.isEmpty() && !loadedConvs.containsKey(convId)) {
            val disk = readDiskMessages(convId)
            if (disk.isNotEmpty()) flow.value = disk
            if (convIdAccount(convId).isNotEmpty()) loadedConvs[convId] = true
        }
        return flow
    }

    private fun readDiskMessages(convId: String): List<Message> {
        val accountId = convIdAccount(convId)
        if (accountId.isEmpty()) return emptyList()
        val disk = Store.loadMessages(accountId, convId)
        return disk.map { m ->
            if (m.state == MsgState.SENDING) m.copy(state = MsgState.FAILED) else m
        }.sortedBy { it.ts }
    }

    /** 打开会话时强制与磁盘对一次账，防止早期异步加载失败导致“历史消失” */
    fun reloadHistory(convId: String) {
        val disk = readDiskMessages(convId)
        if (disk.isEmpty()) return
        val flow = flowFor(convId)
        val memory = flow.value
        if (memory.size >= disk.size && memory.isNotEmpty()) return
        val merged = (disk + memory).distinctBy { it.id }.sortedBy { it.ts }
        flow.value = merged
        loadedConvs[convId] = true
    }

    private fun convIdAccount(convId: String): String {
        allConversations[convId]?.accountId?.let { return it }
        return allConversations.values.firstOrNull { it.id == convId }?.accountId ?: activeBackendAccountId
    }

    private fun flowFor(convId: String): MutableStateFlow<List<Message>> =
        messageFlows.getOrPut(convId) { MutableStateFlow(emptyList()) }

    private fun putMessage(convId: String, message: Message) {
        val flow = flowFor(convId)
        val list = flow.value.toMutableList()
        val idx = list.indexOfFirst { it.id == message.id }
        if (idx >= 0) list[idx] = message else list.add(message)
        flow.value = list.sortedBy { it.ts }
    }

    private fun updateMessage(convId: String, predicate: (Message) -> Boolean, change: (Message) -> Message) {
        val flow = flowFor(convId)
        val list = flow.value.map { if (predicate(it)) change(it) else it }
        flow.value = list
    }

    fun findMessage(convId: String, id: String): Message? =
        flowFor(convId).value.firstOrNull { it.id == id }

    private fun persistMessages(convId: String) {
        val accountId = convIdAccount(convId)
        if (accountId.isEmpty()) {
            dirtyMessages.add(convId)
            return
        }
        val list = flowFor(convId).value
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            scope.launch { Store.saveMessages(accountId, convId, list) }
        } else {
            Store.saveMessages(accountId, convId, list)
        }
        dirtyMessages.remove(convId)
    }

    private fun persistConversations() {
        val accountId = activeBackendAccountId
        if (accountId.isEmpty()) return
        val list = _conversations.value
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            scope.launch { Store.saveConversations(accountId, list) }
        } else {
            Store.saveConversations(accountId, list)
        }
    }

    /** 进程可能被系统回收前，把所有内存状态同步落盘 */
    fun flushNow() {
        runCatching {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                val accountId = activeBackendAccountId
                if (accountId.isEmpty()) return@runBlocking
                messageFlows.forEach { (convId, flow) ->
                    val owner = convIdAccount(convId).ifEmpty { accountId }
                    Store.saveMessages(owner, convId, flow.value)
                }
                dirtyMessages.clear()
                Store.saveConversations(accountId, _conversations.value)
                Store.saveContacts(accountId, _contacts.value)
                Store.saveMoments(accountId, _moments.value)
            }
        }
    }

    private fun handleEvent(event: ChatEvent) {
        when (event.type) {
            EventType.CONNECTION -> {
                val v = event.value
                _connection.value = when {
                    v == "connected" -> ConnState.CONNECTED
                    v == "connecting" -> ConnState.CONNECTING
                    v.startsWith("error") -> ConnState.ERROR
                    v == "reconnecting" -> ConnState.RECONNECTING
                    else -> ConnState.DISCONNECTED
                }
            }
            EventType.MESSAGE -> event.message?.let { onIncomingMessage(it) }
            EventType.MESSAGE_REDACT -> {
                updateMessage(event.convId, { it.id == event.value }) { it.copy(redacted = true, body = "") }
                persistMessages(event.convId)
            }
            EventType.MESSAGE_UPDATE -> {
                val parts = event.value.split("|")
                if (parts.size >= 4 && parts[0] == "reaction") {
                    val target = parts[1]
                    val emoji = parts[2]
                    val user = parts[3]
                    updateMessage(event.convId, { it.id == target }) { msg ->
                        val map = msg.reactions.toMutableMap()
                        val users = (map[emoji] ?: emptyList()).toMutableSet()
                        if (!users.add(user)) users.remove(user)
                        if (users.isEmpty()) map.remove(emoji) else map[emoji] = users.toList()
                        msg.copy(reactions = map)
                    }
                    persistMessages(event.convId)
                }
            }
            EventType.CONVERSATION -> event.conversation?.let { upsertConversation(it) }
            EventType.ROOM_META -> {
                event.conversation?.let { incoming ->
                    val existing = allConversations[incoming.id]
                    val merged = if (existing == null) incoming else incoming.copy(
                        unread = existing.unread, lastBody = existing.lastBody, lastTs = existing.lastTs,
                        muted = existing.muted, pinned = existing.pinned, bubble = existing.bubble,
                        background = existing.background, ringtone = existing.ringtone, draft = existing.draft,
                        lastSender = existing.lastSender, lastEventId = existing.lastEventId
                    )
                    upsertConversation(merged)
                }
            }
            EventType.TYPING -> {
                val map = _typing.value.toMutableMap()
                if (event.value.isEmpty()) map.remove(event.convId) else map[event.convId] = event.value
                _typing.value = map
                if (event.value.isNotEmpty()) {
                    scope.launch {
                        delay(7000)
                        val current = _typing.value
                        if (current[event.convId] == event.value) {
                            _typing.value = current - event.convId
                        }
                    }
                }
            }
            EventType.RECEIPT -> {
                val convId = event.convId.ifEmpty { "" }
                val targetId = event.value
                val target = flowFor(convId).value.firstOrNull { it.id == targetId }
                val ts = target?.ts ?: Long.MAX_VALUE
                updateMessage(convId, { it.mine && it.ts <= ts && it.state != MsgState.READ }) {
                    it.copy(state = MsgState.READ)
                }
                persistMessages(convId)
            }
            EventType.PRESENCE -> {
                val list = _contacts.value.map {
                    if (it.userId == event.peerId) it.copy(
                        presence = event.contact?.presence ?: event.value,
                        status = event.contact?.status ?: it.status
                    ) else it
                }
                _contacts.value = list
                val convs = _conversations.value.map {
                    if (it.peerId == event.peerId) it.copy() else it
                }
                _conversations.value = convs
                scope.launch { if (activeBackendAccountId.isNotEmpty()) Store.saveContacts(activeBackendAccountId, _contacts.value) }
            }
            EventType.CONTACT -> event.contact?.let { c ->
                if (c.userId.isEmpty()) return
                val list = _contacts.value.toMutableList()
                val idx = list.indexOfFirst { it.userId == c.userId }
                if (idx >= 0) {
                    val old = list[idx]
                    list[idx] = old.copy(
                        name = c.name.ifEmpty { old.name },
                        avatar = c.avatar.ifEmpty { old.avatar },
                        presence = c.presence.ifEmpty { old.presence },
                        status = c.status.ifEmpty { old.status },
                        isFriend = old.isFriend || c.isFriend,
                        requestPending = old.requestPending || c.requestPending,
                        customStatus = c.customStatus.ifEmpty { old.customStatus }
                    )
                } else if (c.name.isNotEmpty()) {
                    list.add(c)
                }
                _contacts.value = list
                scope.launch { if (activeBackendAccountId.isNotEmpty()) Store.saveContacts(activeBackendAccountId, list) }
            }
            EventType.FRIEND_REQUEST -> {
                val c = event.contact ?: return
                val list = _contacts.value.toMutableList()
                if (list.none { it.userId == c.userId }) {
                    list.add(c.copy(requestPending = true))
                    _contacts.value = list
                }
                Notifier.onFriendRequest(appContext, c, _settings.value)
            }
            EventType.CALL_SIGNAL -> call.onSignal(event.convId, event.value)
            EventType.MOMENT -> event.moment?.let { onMoment(it) }
            EventType.MOMENT_EVENT -> event.momentEvent?.let { onMomentEvent(it) }
            EventType.PROFILE -> event.contact?.let { c ->
                val acc = _activeAccount.value ?: return
                val updated = acc.copy(
                    displayName = c.name.ifEmpty { acc.displayName },
                    avatarUrl = c.avatar.ifEmpty { acc.avatarUrl },
                    signature = c.signature.ifEmpty { acc.signature },
                    customStatus = c.customStatus.ifEmpty { acc.customStatus }
                )
                _activeAccount.value = updated
                val list = _accounts.value.map { if (it.id == updated.id) updated else it }
                _accounts.value = list
                scope.launch { Store.saveAccounts(list) }
            }
        }
    }

    private fun upsertConversation(conv: Conversation) {
        val existing = allConversations[conv.id]
        val merged = if (existing == null) conv else conv.copy(
            unread = if (conv.lastTs > 0) existing.unread else existing.unread,
            lastBody = if (conv.lastBody.isNotEmpty()) conv.lastBody else existing.lastBody,
            lastTs = maxOf(existing.lastTs, conv.lastTs),
            lastSender = if (conv.lastSender.isNotEmpty()) conv.lastSender else existing.lastSender,
            muted = existing.muted, pinned = existing.pinned, bubble = existing.bubble,
            background = existing.background, ringtone = existing.ringtone, draft = existing.draft,
            notificationSound = existing.notificationSound,
            lastEventId = if (conv.lastEventId.isNotEmpty()) conv.lastEventId else existing.lastEventId,
            myRole = if (conv.myRole != "member") conv.myRole else existing.myRole
        )
        allConversations[conv.id] = merged
        val list = _conversations.value.toMutableList()
        val idx = list.indexOfFirst { it.id == conv.id }
        if (idx >= 0) list[idx] = merged else list.add(merged)
        _conversations.value = sort(list)
        persistConversations()
    }

    private fun onIncomingMessage(message: Message) {
        val convId = message.convId
        val conv = allConversations[convId]
        var effective = message
        if (effective.senderName.isEmpty()) {
            effective = effective.copy(senderName = effective.senderId)
        }
        putMessage(convId, effective)
        persistMessages(convId)
        val preview = when (effective.type) {
            MsgType.IMAGE -> "[图片]"
            MsgType.VIDEO -> "[视频]"
            MsgType.AUDIO -> "[语音]"
            MsgType.FILE -> "[文件] ${effective.fileName}"
            MsgType.LOCATION -> "[位置]"
            MsgType.CARD -> previewCardText(effective)
            MsgType.CALL -> effective.body
            MsgType.STICKER -> "[表情]"
            else -> effective.body
        }
        val base = conv ?: Conversation(
            id = convId, accountId = activeBackendAccountId,
            roomId = convId.substringAfter(':').substringBeforeLast(':').ifEmpty { convId },
            peerId = if (effective.senderId.startsWith("@") || effective.senderId.contains("@")) effective.senderId else "",
            name = effective.senderName, isGroup = convId.contains("conference") || convId.count { it == ':' } > 2
        )
        val isOpen = _currentConv.value == convId
        val updated = base.copy(
            lastBody = preview,
            lastTs = effective.ts,
            lastSender = effective.senderName,
            lastEventId = effective.id,
            unread = if (isOpen || base.muted) base.unread else base.unread + 1
        )
        upsertConversation(updated)
        if (!effective.mine && !isOpen && !updated.muted) {
            Notifier.onMessage(appContext, updated, effective, _settings.value)
        }
        if (isOpen && !effective.mine) {
            markRead(convId)
        }
        if (effective.mentions.contains(_activeAccount.value?.userId.orEmpty()) && !effective.mine) {
            Notifier.onMention(appContext, updated, effective, _settings.value)
        }
    }

    private fun previewCardText(m: Message): String = when (m.mediaUrl) {
        "friend_request" -> "[好友申请]"
        "friend_accept" -> "[已同意好友申请]"
        "friend_decline" -> "[已拒绝好友申请]"
        else -> "[名片]"
    }

    private fun onMoment(moment: Moment) {
        if (moment.visibility == "private" && !moment.mine) return
        if (moment.hideFrom.contains(_activeAccount.value?.userId.orEmpty())) return
        val list = _moments.value.toMutableList()
        val idx = list.indexOfFirst { it.id == moment.id }
        if (idx >= 0) list[idx] = moment else list.add(moment)
        _moments.value = list.sortedByDescending { it.ts }
        scope.launch { Store.saveMoments(activeBackendAccountId, _moments.value) }
        if (!moment.mine && _settings.value.momentsNotify) {
            Notifier.onMoment(appContext, moment, _settings.value)
        }
    }

    private fun onMomentEvent(e: MomentEvent) {
        val list = _moments.value.map { m ->
            if (m.id != e.postId) m else when (e.kind) {
                "like" -> {
                    val likes = m.likes.toMutableList()
                    if (likes.contains(e.actorId)) likes.remove(e.actorId) else likes.add(e.actorId)
                    m.copy(likes = likes)
                }
                "comment" -> m.copy(comments = m.comments + Comment(
                    id = "c${System.currentTimeMillis()}", authorId = e.actorId,
                    authorName = e.actorName.ifEmpty { e.actorId }, text = e.text, ts = e.ts
                ))
                else -> m
            }
        }
        _moments.value = list
        scope.launch { Store.saveMoments(activeBackendAccountId, list) }
    }

    fun openConversation(convId: String) {
        _currentConv.value = convId
        val conv = allConversations[convId]
        if (conv != null && conv.unread > 0) {
            val map = conv.copy(unread = 0)
            allConversations[convId] = map
            _conversations.value = sort(_conversations.value.map { if (it.id == convId) map else it })
            persistConversations()
            Notifier.cancel(appContext, convId)
        }
        markRead(convId)
    }

    fun closeConversation() {
        _currentConv.value = ""
    }

    fun markRead(convId: String) {
        val conv = allConversations[convId] ?: return
        val list = flowFor(convId).value
        val last = list.lastOrNull { !it.mine } ?: return
        val convWithEvent = conv.copy(lastEventId = last.id)
        allConversations[convId] = convWithEvent
        scope.launch { runCatching { backend?.markRead(convWithEvent) } }
        updateMessage(convId, { it.mine && it.state == MsgState.SENT }) { it.copy(state = MsgState.DELIVERED) }
    }

    fun sendText(convId: String, text: String, reply: Message? = null, mentions: List<String> = emptyList()): Message {
        val message = Message(
            id = localId(), convId = convId,
            senderId = _activeAccount.value?.userId.orEmpty(),
            senderName = _activeAccount.value?.displayName.orEmpty(),
            body = text, type = MsgType.TEXT, ts = System.currentTimeMillis(), mine = true,
            state = MsgState.SENDING,
            replyToId = reply?.id.orEmpty(), replyToBody = reply?.body.orEmpty(),
            replyToSender = reply?.senderName.orEmpty(), mentions = mentions
        )
        putMessage(convId, message)
        updateConvPreview(convId, text, message)
        dispatch(convId, message)
        return message
    }

    fun sendMediaMessage(convId: String, uri: Uri, type: MsgType, caption: String = "", reply: Message? = null, durationMs: Long = 0, fileNameOverride: String = "") {
        scope.launch {
            val ctx = appContext
            val name = fileNameOverride.ifEmpty {
                com.luogen.xingyu.util.Files.displayName(ctx, uri) ?: "file"
            }
            val mime = ctx.contentResolver.getType(uri) ?: when (type) {
                MsgType.IMAGE -> "image/jpeg"; MsgType.VIDEO -> "video/mp4"
                MsgType.AUDIO -> "audio/mp4"; else -> "application/octet-stream"
            }
            val local = com.luogen.xingyu.util.Files.copyToCache(ctx, uri, name)
            val dims = com.luogen.xingyu.util.Files.imageSize(local)
            val message = Message(
                id = localId(), convId = convId,
                senderId = _activeAccount.value?.userId.orEmpty(),
                senderName = _activeAccount.value?.displayName.orEmpty(),
                body = caption, type = type, localPath = local.absolutePath, fileName = name,
                fileSize = local.length(), width = dims.first, height = dims.second,
                durationMs = durationMs,
                ts = System.currentTimeMillis(), mine = true, state = MsgState.SENDING,
                replyToId = reply?.id.orEmpty(), replyToBody = reply?.body.orEmpty(),
                replyToSender = reply?.senderName.orEmpty(),
                uploadProgress = 0f
            )
            putMessage(convId, message)
            updateConvPreview(convId, when (type) {
                MsgType.IMAGE -> "[图片]"; MsgType.VIDEO -> "[视频]"; MsgType.AUDIO -> "[语音]"
                MsgType.STICKER -> "[表情]"; else -> "[文件] $name"
            }, message)
            dispatchWithUpload(convId, message, local, mime, name)
        }
    }

    fun sendSticker(convId: String, uri: Uri) = sendMediaMessage(convId, uri, MsgType.STICKER)

    fun sendLocation(convId: String, lat: Double, lng: Double, label: String, reply: Message? = null) {
        val message = Message(
            id = localId(), convId = convId,
            senderId = _activeAccount.value?.userId.orEmpty(),
            senderName = _activeAccount.value?.displayName.orEmpty(),
            body = label.ifEmpty { "我的位置" },
            type = MsgType.LOCATION, mediaUrl = "geo:$lat,$lng",
            ts = System.currentTimeMillis(), mine = true, state = MsgState.SENDING,
            replyToId = reply?.id.orEmpty(), replyToBody = reply?.body.orEmpty(),
            replyToSender = reply?.senderName.orEmpty()
        )
        putMessage(convId, message)
        updateConvPreview(convId, "[位置] ${message.body}", message)
        dispatch(convId, message)
    }

    fun sendCard(convId: String, contact: Contact, reply: Message? = null) {
        val payload = "${contact.userId}|${contact.name}|${contact.avatar}"
        val message = Message(
            id = localId(), convId = convId,
            senderId = _activeAccount.value?.userId.orEmpty(),
            senderName = _activeAccount.value?.displayName.orEmpty(),
            body = contact.name, type = MsgType.CARD, mediaUrl = payload,
            ts = System.currentTimeMillis(), mine = true, state = MsgState.SENDING,
            replyToId = reply?.id.orEmpty(), replyToBody = reply?.body.orEmpty(),
            replyToSender = reply?.senderName.orEmpty()
        )
        putMessage(convId, message)
        updateConvPreview(convId, "[名片] ${contact.name}", message)
        dispatch(convId, message)
    }

    fun appendCallLog(convId: String, text: String, video: Boolean, durationMs: Long) {
        val message = Message(
            id = localId(), convId = convId,
            senderId = _activeAccount.value?.userId.orEmpty(),
            senderName = _activeAccount.value?.displayName.orEmpty(),
            body = text, type = MsgType.CALL, callInfo = text, callVideo = video,
            durationMs = durationMs,
            ts = System.currentTimeMillis(), mine = true, state = MsgState.SENDING
        )
        putMessage(convId, message)
        updateConvPreview(convId, text, message)
        dispatch(convId, message)
    }

    private fun dispatch(convId: String, message: Message) {
        val conv = allConversations[convId] ?: return
        scope.launch {
            try {
                val b = backend ?: throw BackendException("未连接")
                val remoteId = b.sendMessage(conv, message)
                val updated = message.copy(id = remoteId.ifEmpty { message.id }, state = MsgState.SENT)
                replaceMessage(convId, message.id, updated)
                persistMessages(convId)
            } catch (e: Exception) {
                replaceMessage(convId, message.id, message.copy(state = MsgState.FAILED))
                persistMessages(convId)
            }
        }
    }

    private fun dispatchWithUpload(convId: String, message: Message, file: File, mime: String, name: String) {
        val conv = allConversations[convId] ?: return
        scope.launch {
            try {
                val b = backend ?: throw BackendException("未连接")
                val url = b.uploadFile(file, mime, name) { p ->
                    updateMessage(convId, { it.id == message.id }) { it.copy(uploadProgress = p) }
                }
                val ready = message.copy(mediaUrl = url, uploadProgress = -1f)
                replaceMessage(convId, message.id, ready)
                val remoteId = b.sendMessage(conv, ready)
                replaceMessage(convId, ready.id, ready.copy(id = remoteId.ifEmpty { ready.id }, state = MsgState.SENT))
                persistMessages(convId)
            } catch (e: Exception) {
                replaceMessage(convId, message.id, message.copy(state = MsgState.FAILED, uploadProgress = -1f))
                persistMessages(convId)
            }
        }
    }

    private fun replaceMessage(convId: String, oldId: String, message: Message) {
        val flow = flowFor(convId)
        val list = flow.value.toMutableList()
        val idx = list.indexOfFirst { it.id == oldId }
        if (idx >= 0) list[idx] = message else list.add(message)
        flow.value = list.sortedBy { it.ts }
    }

    private fun updateConvPreview(convId: String, preview: String, message: Message) {
        val conv = allConversations[convId] ?: return
        val updated = conv.copy(lastBody = preview, lastTs = message.ts, lastSender = message.senderName)
        allConversations[convId] = updated
        _conversations.value = sort(_conversations.value.map { if (it.id == convId) updated else it })
        persistConversations()
    }

    fun resend(convId: String, message: Message) {
        val retry = message.copy(id = localId(), state = MsgState.SENDING, ts = System.currentTimeMillis())
        replaceMessage(convId, message.id, retry)
        if (retry.localPath.isNotEmpty() && retry.mediaUrl.isEmpty()) {
            val file = File(retry.localPath)
            val mime = when (retry.type) {
                MsgType.IMAGE, MsgType.STICKER -> "image/jpeg"
                MsgType.VIDEO -> "video/mp4"
                MsgType.AUDIO -> "audio/mp4"
                else -> "application/octet-stream"
            }
            dispatchWithUpload(convId, retry, file, mime, retry.fileName)
        } else {
            dispatch(convId, retry)
        }
    }

    fun forward(convId: String, message: Message, reply: Message? = null) {
        val acc = _activeAccount.value
        val copy = message.copy(
            id = localId(), convId = convId, ts = System.currentTimeMillis(), mine = true,
            state = MsgState.SENDING,
            senderId = acc?.userId.orEmpty(), senderName = acc?.displayName.orEmpty(),
            reactions = emptyMap(), edited = false, redacted = false, deleted = false,
            uploadProgress = -1f,
            replyToId = reply?.id.orEmpty(), replyToBody = reply?.body.orEmpty(),
            replyToSender = reply?.senderName.orEmpty()
        )
        putMessage(convId, copy)
        val preview = when (copy.type) {
            MsgType.IMAGE -> "[图片]"; MsgType.VIDEO -> "[视频]"; MsgType.AUDIO -> "[语音]"
            MsgType.STICKER -> "[表情]"; MsgType.LOCATION -> "[位置] ${copy.body}"
            MsgType.CARD -> "[名片] ${copy.body}"; MsgType.FILE -> "[文件] ${copy.fileName}"
            else -> copy.body
        }
        updateConvPreview(convId, preview, copy)
        dispatch(convId, copy)
    }

    fun deleteLocal(convId: String, message: Message) {
        updateMessage(convId, { it.id == message.id }) { it.copy(deleted = true) }
        persistMessages(convId)
    }

    fun recall(convId: String, message: Message) {
        scope.launch {
            runCatching {
                backend?.redactMessage(allConversations[convId] ?: return@launch, message)
                updateMessage(convId, { it.id == message.id }) { it.copy(redacted = true, body = "") }
                persistMessages(convId)
            }
        }
    }

    fun edit(convId: String, message: Message, text: String) {
        scope.launch {
            runCatching {
                backend?.editMessage(allConversations[convId] ?: return@launch, message.copy(body = text))
                updateMessage(convId, { it.id == message.id }) { it.copy(body = text, edited = true) }
                persistMessages(convId)
            }
        }
    }

    fun react(convId: String, message: Message, emoji: String) {
        val myId = _activeAccount.value?.userId.orEmpty()
        updateMessage(convId, { it.id == message.id }) { msg ->
            val map = msg.reactions.toMutableMap()
            val users = (map[emoji] ?: emptyList()).toMutableSet()
            if (!users.add(myId)) users.remove(myId)
            if (users.isEmpty()) map.remove(emoji) else map[emoji] = users.toList()
            msg.copy(reactions = map)
        }
        scope.launch { runCatching { backend?.sendReaction(allConversations[convId] ?: return@launch, message, emoji) } }
    }

    fun setTyping(convId: String, typing: Boolean) {
        val conv = allConversations[convId] ?: return
        if (!_settings.value.typingIndicator) return
        scope.launch { runCatching { backend?.sendTyping(conv, typing) } }
    }

    suspend fun downloadMedia(convId: String, message: Message): File? = withContext(Dispatchers.IO) {
        if (message.localPath.isNotEmpty() && File(message.localPath).exists()) return@withContext File(message.localPath)
        if (message.mediaUrl.isEmpty()) return@withContext null
        val b = backend ?: return@withContext null
        val name = message.fileName.ifEmpty { "media_${message.id.hashCode()}" }
        val dest = File(Store.mediaDir(), "${System.currentTimeMillis()}_${name.replace("/", "_")}")
        runCatching {
            val file = b.downloadFile(message.mediaUrl, dest)
            updateMessage(convId, { it.id == message.id }) { it.copy(localPath = file.absolutePath) }
            persistMessages(convId)
            file
        }.getOrNull()
    }

    fun searchMessages(convId: String, query: String): List<Message> =
        flowFor(convId).value.filter { !it.redacted && it.body.contains(query, true) }

    fun upsertConversationLocal(conv: Conversation) {
        upsertConversation(conv)
    }

    fun conversation(convId: String): Conversation? = allConversations[convId]

    suspend fun openDmWith(userId: String): Conversation = withContext(Dispatchers.IO) {
        val b = backend ?: throw BackendException("未连接服务器")
        val conv = b.openDm(userId)
        val existing = allConversations.values.firstOrNull { it.roomId == conv.roomId }
        if (existing != null) existing else {
            val contact = _contacts.value.firstOrNull { it.userId == userId }
            val enriched = conv.copy(name = contact?.name?.ifEmpty { conv.name } ?: conv.name,
                avatar = contact?.avatar.orEmpty(), peerId = userId)
            upsertConversation(enriched)
            enriched
        }
    }

    suspend fun createGroup(name: String, topic: String, invitees: List<String>, isPublic: Boolean): Conversation =
        withContext(Dispatchers.IO) {
            val b = backend ?: throw BackendException("未连接服务器")
            val conv = b.createGroup(name, topic, invitees, isPublic)
            val enriched = conv.copy(name = name, topic = topic, isGroup = true)
            upsertConversation(enriched)
            enriched
        }

    suspend fun joinRoom(target: String): Conversation = withContext(Dispatchers.IO) {
        val b = backend ?: throw BackendException("未连接服务器")
        val conv = b.joinRoom(target)
        upsertConversation(conv)
        conv
    }

    fun leaveGroup(conv: Conversation, clearHistory: Boolean) {
        scope.launch {
            runCatching { backend?.leave(conv.roomId) }
            if (clearHistory) {
                Store.deleteMessages(conv.accountId, conv.id)
                flowFor(conv.id).value = emptyList()
            }
            allConversations.remove(conv.id)
            _conversations.value = sort(_conversations.value.filter { it.id != conv.id })
            persistConversations()
        }
    }

    fun deleteConversation(conv: Conversation) {
        allConversations.remove(conv.id)
        _conversations.value = sort(_conversations.value.filter { it.id != conv.id })
        Store.deleteMessages(conv.accountId, conv.id)
        messageFlows.remove(conv.id)
        persistConversations()
    }

    fun clearMessages(conv: Conversation) {
        flowFor(conv.id).value = emptyList()
        Store.saveMessages(conv.accountId, conv.id, emptyList())
        val updated = conv.copy(lastBody = "", lastTs = 0, unread = 0, lastEventId = "")
        allConversations[conv.id] = updated
        _conversations.value = sort(_conversations.value.map { if (it.id == conv.id) updated else it })
        persistConversations()
    }

    fun updateConversation(conv: Conversation) {
        allConversations[conv.id] = conv
        _conversations.value = sort(_conversations.value.map { if (it.id == conv.id) conv else it })
        persistConversations()
    }

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val updated = change(_settings.value)
        _settings.value = updated
        scope.launch { Store.saveSettings(updated) }
    }

    fun setAccountRelay(accountId: String, relay: Boolean) {
        val list = _accounts.value.map { if (it.id == accountId) it.copy(relayNotifications = relay) else it }
        _accounts.value = list
        scope.launch { Store.saveAccounts(list) }
    }

    fun logout(accountId: String) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        scope.launch {
            runCatching { if (accountId == activeBackendAccountId) backend?.disconnect() }
            if (account.protocol == Protocol.MATRIX) {
                runCatching {
                    val api = com.luogen.xingyu.matrix.MatrixApi(account.server)
                    api.accessToken = account.accessToken
                    api.logout()
                }
            }
            if (accountId == activeBackendAccountId) {
                backend = null
                _activeAccount.value = null
                _conversations.value = emptyList()
                _connection.value = ConnState.DISCONNECTED
            }
            updateSettings { it.copy(lastAccountId = "") }
        }
    }

    fun removeAccount(accountId: String) {
        val list = _accounts.value.filterNot { it.id == accountId }
        _accounts.value = list
        scope.launch {
            Store.saveAccounts(list)
            Store.deleteAccountData(accountId)
            if (accountId == activeBackendAccountId) {
                runCatching { backend?.disconnect() }
                backend = null
                _activeAccount.value = null
                _conversations.value = emptyList()
                allConversations.clear()
                messageFlows.clear()
                val next = list.firstOrNull()
                if (next != null) switchAccount(next.id)
            }
        }
    }

    suspend fun updateProfile(name: String?, signature: String?, avatarUri: Uri?) = withContext(Dispatchers.IO) {
        val b = backend ?: throw BackendException("未连接服务器")
        val acc = _activeAccount.value ?: throw BackendException("未登录")
        var updated = acc
        if (name != null && name.isNotBlank()) {
            b.setDisplayName(name)
            updated = updated.copy(displayName = name)
        }
        if (signature != null) {
            b.setSignature(signature)
            updated = updated.copy(signature = signature)
        }
        if (avatarUri != null) {
            val file = com.luogen.xingyu.util.Files.copyToCache(appContext, avatarUri, "avatar.jpg")
            val url = b.setAvatar(file)
            updated = updated.copy(avatarUrl = url)
        }
        _activeAccount.value = updated
        val list = _accounts.value.map { if (it.id == updated.id) updated else it }
        _accounts.value = list
        Store.saveAccounts(list)
        updated
    }

    fun setPresence(state: String) {
        val acc = _activeAccount.value ?: return
        val updated = acc.copy(status = state)
        _activeAccount.value = updated
        _accounts.value = _accounts.value.map { if (it.id == updated.id) updated else it }
        scope.launch {
            Store.saveAccounts(_accounts.value)
            runCatching { backend?.setPresence(state) }
        }
    }

    fun setCustomStatus(text: String) {
        val acc = _activeAccount.value ?: return
        val updated = acc.copy(customStatus = text)
        _activeAccount.value = updated
        _accounts.value = _accounts.value.map { if (it.id == updated.id) updated else it }
        scope.launch {
            Store.saveAccounts(_accounts.value)
            runCatching { backend?.setCustomStatus(text) }
        }
    }

    suspend fun searchUsers(query: String): List<Contact> = withContext(Dispatchers.IO) {
        if (query.trim().length < 2) return@withContext emptyList()
        runCatching { backend?.searchUsers(query.trim()) ?: emptyList() }.getOrElse {
            throw BackendException(it.message ?: "搜索失败")
        }
    }

    fun addFriend(userId: String, message: String) {
        scope.launch { runCatching { backend?.addFriend(userId, message) } }
    }

    fun respondFriend(userId: String, accept: Boolean) {
        scope.launch {
            runCatching { backend?.respondFriend(userId, accept) }
            val list = _contacts.value.map {
                if (it.userId == userId) it.copy(requestPending = false, isFriend = accept) else it
            }
            _contacts.value = list
            Store.saveContacts(activeBackendAccountId, list)
        }
    }

    fun removeFriend(userId: String) {
        scope.launch {
            runCatching { backend?.removeFriend(userId) }
            val list = _contacts.value.filterNot { it.userId == userId }
            _contacts.value = list
            Store.saveContacts(activeBackendAccountId, list)
        }
    }

    fun blockUser(userId: String, blocked: Boolean) {
        scope.launch {
            runCatching { backend?.blockUser(userId, blocked) }
            val list = _contacts.value.map {
                if (it.userId == userId) it.copy(blocked = blocked) else it
            }
            _contacts.value = list
            Store.saveContacts(activeBackendAccountId, list)
        }
    }

    fun roomMembers(roomId: String, callback: (List<Contact>) -> Unit) {
        scope.launch {
            val list = runCatching { backend?.roomMembers(roomId) ?: emptyList() }.getOrElse { emptyList() }
            withContext(Dispatchers.Main) { callback(list) }
        }
    }

    fun setRoomName(conv: Conversation, name: String) {
        scope.launch {
            runCatching { backend?.setRoomName(conv.roomId, name) }
            updateConversation(conv.copy(name = name))
        }
    }

    fun setRoomTopic(conv: Conversation, topic: String) {
        scope.launch {
            runCatching { backend?.setRoomTopic(conv.roomId, topic) }
            updateConversation(conv.copy(topic = topic))
        }
    }

    fun setRoomAvatar(conv: Conversation, uri: Uri) {
        scope.launch {
            runCatching {
                val file = com.luogen.xingyu.util.Files.copyToCache(appContext, uri, "room_avatar.jpg")
                backend?.setRoomAvatar(conv.roomId, file)
            }
        }
    }

    fun inviteTo(conv: Conversation, userId: String, onDone: (String?) -> Unit = {}) {
        scope.launch {
            val error = runCatching { backend?.invite(conv.roomId, userId) }.exceptionOrNull()
            withContext(Dispatchers.Main) { onDone(error?.message) }
        }
    }

    fun kick(conv: Conversation, userId: String) {
        scope.launch { runCatching { backend?.kick(conv.roomId, userId) } }
    }

    fun ban(conv: Conversation, userId: String, banned: Boolean) {
        scope.launch { runCatching { backend?.ban(conv.roomId, userId, banned) } }
    }

    fun setRole(conv: Conversation, userId: String, role: String) {
        scope.launch { runCatching { backend?.setRole(conv.roomId, userId, role) } }
    }

    fun postMoment(text: String, images: List<Uri>, video: Uri?, visibility: String, hideFrom: List<String>) {
        scope.launch {
            val acc = _activeAccount.value ?: return@launch
            val b = backend ?: return@launch
            val bUrl = b
            val uploaded = CopyOnWriteArrayList<String>()
            images.forEach { uri ->
                runCatching {
                    val file = com.luogen.xingyu.util.Files.copyToCache(appContext, uri, "moment_${System.currentTimeMillis()}.jpg")
                    val url = bUrl.uploadFile(file, "image/jpeg", file.name) { }
                    uploaded.add(url)
                }
            }
            var videoUrl = ""
            if (video != null) {
                runCatching {
                    val file = com.luogen.xingyu.util.Files.copyToCache(appContext, video, "moment_video.mp4")
                    videoUrl = bUrl.uploadFile(file, "video/mp4", file.name) { }
                }
            }
            val moment = Moment(
                id = "m${System.currentTimeMillis()}",
                accountId = acc.id, authorId = acc.userId,
                authorName = acc.displayName.ifEmpty { acc.username },
                authorAvatar = acc.avatarUrl, text = text, images = uploaded.toList(),
                video = videoUrl, ts = System.currentTimeMillis(), visibility = visibility,
                hideFrom = hideFrom, mine = true
            )
            runCatching { b.postMoment(moment) }
            onMoment(moment)
        }
    }

    fun likeMoment(moment: Moment) {
        val myId = _activeAccount.value?.userId.orEmpty()
        val liked = moment.likes.contains(myId)
        val list = _moments.value.map {
            if (it.id == moment.id) {
                it.copy(likes = if (liked) it.likes - myId else it.likes + myId)
            } else it
        }
        _moments.value = list
        scope.launch {
            Store.saveMoments(activeBackendAccountId, list)
            runCatching { backend?.likeMoment(moment, !liked) }
        }
    }

    fun commentMoment(moment: Moment, text: String) {
        val acc = _activeAccount.value ?: return
        val comment = Comment(
            id = "c${System.currentTimeMillis()}", authorId = acc.userId,
            authorName = acc.displayName.ifEmpty { acc.username }, avatar = acc.avatarUrl,
            text = text, ts = System.currentTimeMillis()
        )
        val list = _moments.value.map {
            if (it.id == moment.id) it.copy(comments = it.comments + comment) else it
        }
        _moments.value = list
        scope.launch {
            Store.saveMoments(activeBackendAccountId, list)
            runCatching { backend?.commentMoment(moment, comment) }
        }
    }

    fun deleteMoment(moment: Moment) {
        val list = _moments.value.filterNot { it.id == moment.id }
        _moments.value = list
        scope.launch {
            Store.saveMoments(activeBackendAccountId, list)
            runCatching { backend?.deleteMoment(moment) }
        }
    }

    fun loadUserMoments(userId: String, callback: (Boolean) -> Unit) {
        scope.launch {
            val b = backend ?: return@launch
            var ok = false
            if (b.protocol == Protocol.MATRIX) {
                val local = userId.substringAfter("@").substringBefore(":")
                val domain = userId.substringAfter(":", "")
                val alias = "#moments-$local:$domain"
                ok = runCatching { b.joinRoom(alias) }.isSuccess
            }
            withContext(Dispatchers.Main) { callback(ok) }
        }
    }

    suspend fun sendCallSignal(conv: Conversation, target: String, callId: String, channel: String, payload: String, video: Boolean) {
        runCatching { backend?.sendCallSignal(conv, target, callId, channel, payload, video) }
    }

    fun totalUnread(): Int = _conversations.value.sumOf { it.unread }

    private var localCounter = 0
    private fun localId(): String {
        localCounter++
        return "l${System.currentTimeMillis()}$localCounter"
    }
}