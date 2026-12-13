package com.luogen.xingyu.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.Contact
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Message
import com.luogen.xingyu.data.MsgState
import com.luogen.xingyu.data.MsgType
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.components.ConfirmDialog
import com.luogen.xingyu.ui.components.MessageItem
import com.luogen.xingyu.ui.theme.Brand
import com.luogen.xingyu.util.AudioRecorder
import com.luogen.xingyu.util.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(nav: NavHostController, convId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    val conv = conversations.firstOrNull { it.id == convId }
    val messages by Engine.messages(convId).collectAsStateWithLifecycle()
    val typingMap by Engine.typing.collectAsStateWithLifecycle()
    val account by Engine.activeAccount.collectAsStateWithLifecycle()
    val myId = account?.userId.orEmpty()

    val listState = rememberLazyListState()
    var input by remember { mutableStateOf(conv?.draft.orEmpty()) }
    var replyTo by remember { mutableStateOf<Message?>(null) }
    var showAttach by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var actionFor by remember { mutableStateOf<Message?>(null) }
    var editFor by remember { mutableStateOf<Message?>(null) }
    var editText by remember { mutableStateOf("") }
    var forwardFor by remember { mutableStateOf<Message?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showClear by remember { mutableStateOf(false) }
    var showStickerPicker by remember { mutableStateOf(false) }
    var showCardPicker by remember { mutableStateOf(false) }
    var showMentionPicker by remember { mutableStateOf(false) }
    var members by remember { mutableStateOf<List<Contact>>(emptyList()) }
    var recording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    val recorder = remember { AudioRecorder(context) }

    val latestInput by rememberUpdatedState(input)
    LaunchedEffect(convId) {
        Engine.openConversation(convId)
        Engine.reloadHistory(convId)
        conv?.let { input = it.draft }
    }
    DisposableEffect(convId) {
        onDispose {
            Engine.closeConversation()
            Engine.setTyping(convId, false)
            val c = Engine.conversation(convId)
            if (c != null) Engine.updateConversation(c.copy(draft = latestInput))
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(messages.size - 1) }
        }
    }
    LaunchedEffect(Unit) {
        conv?.let { Engine.markRead(convId) }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Engine.sendMediaMessage(convId, uri, MsgType.IMAGE, reply = replyTo)
        replyTo = null
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Engine.sendMediaMessage(convId, uri, MsgType.VIDEO, reply = replyTo)
        replyTo = null
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Engine.sendMediaMessage(convId, uri, MsgType.FILE, reply = replyTo)
        replyTo = null
    }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null && f.exists()) {
            Engine.sendMediaMessage(convId, Uri.fromFile(f), MsgType.IMAGE, reply = replyTo)
        }
        replyTo = null
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    val stickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) Engine.sendSticker(convId, uri)
        replyTo = null
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
                val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (loc != null) {
                    Engine.sendLocation(convId, loc.latitude, loc.longitude, "我的位置", replyTo)
                }
            }
            replyTo = null
        }
    }

    if (conv == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("会话不存在或已删除", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { nav.popBackStack() }) { Text("返回") }
            }
        }
        return
    }

    val typingText = when {
        typingMap[convId] == null -> ""
        conv.isGroup -> "${typingMap[convId]} 正在输入…"
        else -> "正在输入…"
    }
    val subtitle = when {
        typingText.isNotEmpty() -> typingText
        conv.isGroup -> "${conv.members} 位成员" + if (conv.topic.isNotEmpty()) " · ${conv.topic}" else ""
        else -> {
            val contact = Engine.contacts.value.firstOrNull { it.userId == conv.peerId }
            when (contact?.presence) {
                "online" -> "在线"
                "away" -> "离开"
                "busy" -> "忙碌"
                else -> contact?.customStatus?.ifEmpty { "离线" } ?: ""
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Avatar(conv.name, conv.avatar, 38.dp, square = conv.isGroup, onClick = {
                    if (conv.isGroup) nav.navigate("groupInfo/${Uri.encode(conv.id)}")
                    else nav.navigate("user/${Uri.encode(conv.peerId)}?name=${Uri.encode(conv.name)}")
                })
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(conv.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (typingText.isNotEmpty()) Brand else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = {
                    if (conv.isGroup) {
                        Engine.roomMembers(conv.roomId) { list ->
                            members = list
                            scope.launch {
                                val peers = list.map { it.userId }.filter { it != myId }
                                val names = list.associate { it.userId to it.name }
                                Engine.call.startCall(conv, false, peers, names)
                            }
                        }
                    } else {
                        Engine.call.startCall(conv, false, listOf(conv.peerId), mapOf(conv.peerId to conv.name))
                    }
                }) { Icon(Icons.Outlined.Call, contentDescription = "语音通话") }
                IconButton(onClick = {
                    if (conv.isGroup) {
                        Engine.roomMembers(conv.roomId) { list ->
                            members = list
                            scope.launch {
                                val peers = list.map { it.userId }.filter { it != myId }
                                val names = list.associate { it.userId to it.name }
                                Engine.call.startCall(conv, true, peers, names)
                            }
                        }
                    } else {
                        Engine.call.startCall(conv, true, listOf(conv.peerId), mapOf(conv.peerId to conv.name))
                    }
                }) { Icon(Icons.Outlined.Videocam, contentDescription = "视频通话") }
                Box {
                    IconButton(onClick = { showMore = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                        DropdownMenuItem(
                            text = { Text("搜索聊天记录") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            onClick = { showMore = false; showSearch = true }
                        )
                        DropdownMenuItem(
                            text = { Text("聊天设置") },
                            leadingIcon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                            onClick = { showMore = false; nav.navigate("chatSettings/${Uri.encode(conv.id)}") }
                        )
                        if (conv.isGroup) {
                            DropdownMenuItem(
                                text = { Text("群聊信息") },
                                leadingIcon = { Icon(Icons.Outlined.Group, contentDescription = null) },
                                onClick = { showMore = false; nav.navigate("groupInfo/${Uri.encode(conv.id)}") }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("对方资料") },
                                leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                                onClick = {
                                    showMore = false
                                    nav.navigate("user/${Uri.encode(conv.peerId)}?name=${Uri.encode(conv.name)}")
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("清空聊天记录") },
                            leadingIcon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
                            onClick = { showMore = false; showClear = true }
                        )
                    }
                }
            }
        }

        if (conv.pinnedBody.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brand.copy(alpha = 0.08f))
                    .clickable {
                        scope.launch {
                            val idx = messages.indexOfFirst { it.id == conv.pinnedId }
                            if (idx >= 0) listState.animateScrollToItem(idx)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.PushPin, contentDescription = null, tint = Brand, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    conv.pinnedBody,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { Engine.updateConversation(conv.copy(pinnedId = "", pinnedBody = "")) }) {
                    Text("取消", fontSize = 11.sp)
                }
            }
        }

        val chatBg = conv.background
        val bgModifier = if (chatBg.startsWith("color:")) {
            Modifier.background(Color(android.graphics.Color.parseColor("#" + chatBg.removePrefix("color:").removePrefix("0x").takeLast(6))))
        } else Modifier.background(MaterialTheme.colorScheme.background)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(bgModifier)
        ) {
            if (messages.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Avatar(conv.name, conv.avatar, 64.dp, square = conv.isGroup)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "开始和 ${conv.name} 聊天吧",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    item { Spacer(Modifier.height(8.dp)) }
                    itemsIndexed(messages, key = { _, m -> m.id + m.ts }) { index, msg ->
                        val prev = messages.getOrNull(index - 1)
                        val showDate = prev == null ||
                            (msg.ts - prev.ts) > 5 * 60 * 1000 ||
                            !sameDay(msg.ts, prev.ts)
                        if (showDate) {
                            Text(
                                Files.dayLabel(msg.ts) + " " + Files.formatTime(msg.ts),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        MessageItem(
                            msg = msg,
                            conv = conv,
                            myId = myId,
                            onLongPress = { actionFor = msg },
                            onMediaClick = { m ->
                                val path = if (m.localPath.isNotEmpty()) m.localPath
                                else (Engine.backend?.resolveMediaUrl(m.mediaUrl) ?: m.mediaUrl)
                                nav.navigate("media/${Uri.encode(path)}")
                            },
                            onFileOpen = { m ->
                                scope.launch {
                                    val f = if (m.localPath.isNotEmpty() && File(m.localPath).exists()) File(m.localPath)
                                    else Engine.downloadMedia(convId, m)
                                    if (f != null) {
                                        runCatching {
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                context.packageName + ".fileprovider",
                                                f
                                            )
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(uri, mimeOf(m))
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(intent)
                                        }
                                    }
                                }
                            },
                            onAvatarClick = { id ->
                                if (id.isNotEmpty()) nav.navigate("user/${Uri.encode(id)}?name=")
                            },
                            onReplyClick = { id ->
                                val idx = messages.indexOfFirst { it.id == id }
                                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                            },
                            onResend = { Engine.resend(convId, msg) }
                        )
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }

        if (replyTo != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(28.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Brand)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "回复 ${replyTo?.senderName?.ifEmpty { "消息" }}",
                        fontSize = 10.sp,
                        color = Brand
                    )
                    Text(
                        replyTo?.body.orEmpty().ifEmpty { "[非文本消息]" },
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { replyTo = null }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column {
                if (recording) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = null, tint = Brand, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("正在录音 ${recordSeconds}s，松开发送，上滑取消", fontSize = 12.sp, color = Brand)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    IconButton(onClick = { showAttach = true }) {
                        Icon(Icons.Filled.AddCircleOutline, contentDescription = "附件", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { v ->
                            val hadAt = input.endsWith("@")
                            input = v
                            Engine.setTyping(convId, v.isNotEmpty())
                            if (!hadAt && v.endsWith("@") && conv.isGroup) {
                                Engine.roomMembers(conv.roomId) { list -> members = list }
                                showMentionPicker = true
                            }
                        },
                        placeholder = { Text("发消息…") },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(max = 120.dp),
                        shape = RoundedCornerShape(20.dp),
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.width(6.dp))
                    if (input.isNotBlank()) {
                        FilledIconButton(
                            onClick = {
                                val text = input.trim()
                                if (text.isEmpty()) return@FilledIconButton
                                val mentions = if (conv.isGroup) members.filter {
                                    text.contains("@${it.name}") || text.contains("@${it.userId.substringBefore("@")}")
                                }.map { it.userId } else emptyList()
                                Engine.sendText(convId, text, replyTo, mentions)
                                input = ""
                                replyTo = null
                                Engine.setTyping(convId, false)
                            },
                            modifier = Modifier.size(42.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送") }
                    } else {
                        FilledIconButton(
                            onClick = { permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) },
                            modifier = Modifier
                                .size(42.dp)
                                .pointerInput(convId) {
                                    detectTapGestures(onPress = {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!granted) {
                                            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                            return@detectTapGestures
                                        }
                                        runCatching { recorder.start() }
                                        recording = true
                                        recordSeconds = 0
                                        val ticker = scope.launch {
                                            while (recording) {
                                                delay(1000)
                                                recordSeconds++
                                                if (recordSeconds >= 60) break
                                            }
                                        }
                                        val released = tryAwaitRelease()
                                        recording = false
                                        ticker.cancel()
                                        val res = recorder.stop()
                                        if (res != null && res.second > 700) {
                                            Engine.sendMediaMessage(
                                                convId, Uri.fromFile(res.first), MsgType.AUDIO,
                                                reply = replyTo, durationMs = res.second
                                            )
                                        } else {
                                            runCatching { res?.first?.delete() }
                                        }
                                        replyTo = null
                                    })
                                }
                        ) { Icon(Icons.Filled.Mic, contentDescription = "按住说话") }
                    }
                }
            }
        }
    }

    if (actionFor != null) {
        val m = actionFor!!
        ModalBottomSheet(onDismissRequest = { actionFor = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf("👍", "❤️", "😂", "😮", "😢", "🎉").forEach { e ->
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable {
                                    Engine.react(convId, m, e)
                                    actionFor = null
                                },
                            contentAlignment = Alignment.Center
                        ) { Text(e, fontSize = 18.sp) }
                    }
                }
                HorizontalDivider()
                SheetItem(Icons.Outlined.Reply, "回复") { replyTo = m; actionFor = null }
                if (m.type == MsgType.TEXT && !m.redacted) {
                    SheetItem(Icons.Outlined.ContentCopy, "复制") {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("message", m.body))
                        actionFor = null
                    }
                    if (m.mine) {
                        SheetItem(Icons.Outlined.Edit, "编辑") {
                            editFor = m; editText = m.body; actionFor = null
                        }
                    }
                }
                SheetItem(Icons.Outlined.Forward, "转发") { forwardFor = m; actionFor = null }
                SheetItem(Icons.Outlined.PushPin, if (conv.pinnedId == m.id) "取消置顶" else "置顶消息") {
                    Engine.updateConversation(
                        if (conv.pinnedId == m.id) conv.copy(pinnedId = "", pinnedBody = "")
                        else conv.copy(pinnedId = m.id, pinnedBody = previewOf(m))
                    )
                    actionFor = null
                }
                if (m.mine && !m.redacted && System.currentTimeMillis() - m.ts < 2 * 60 * 1000) {
                    SheetItem(Icons.Outlined.Undo, "撤回消息", danger = true) {
                        Engine.recall(convId, m); actionFor = null
                    }
                }
                SheetItem(Icons.Outlined.DeleteOutline, "删除", danger = true) {
                    Engine.deleteLocal(convId, m); actionFor = null
                }
            }
        }
    }

    if (editFor != null) {
        AlertDialog(
            onDismissRequest = { editFor = null },
            title = { Text("编辑消息") },
            text = {
                OutlinedTextField(value = editText, onValueChange = { editText = it }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    val m = editFor
                    if (m != null && editText.isNotBlank()) Engine.edit(convId, m, editText.trim())
                    editFor = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editFor = null }) { Text("取消") } }
        )
    }

    if (forwardFor != null) {
        ForwardDialog(
            onDismiss = { forwardFor = null },
            onPick = { target ->
                val m = forwardFor
                if (m != null) Engine.forward(target.id, m)
                forwardFor = null
                scope.launch {
                    kotlinx.coroutines.delay(150)
                    nav.navigate("chat/${Uri.encode(target.id)}")
                }
            }
        )
    }

    if (showSearch) {
        val results = if (searchQuery.isBlank()) emptyList() else Engine.searchMessages(convId, searchQuery)
        AlertDialog(
            onDismissRequest = { showSearch = false },
            title = { Text("搜索聊天记录") },
            text = {
                Column {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("输入关键词") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    if (searchQuery.isNotBlank() && results.isEmpty()) {
                        Text("没有找到相关消息", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        itemsIndexed(results) { _, r ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSearch = false
                                        val idx = messages.indexOfFirst { it.id == r.id }
                                        if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(r.senderName.ifEmpty { "我" }, fontSize = 11.sp, color = Brand)
                                Text(r.body, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(Files.formatFull(r.ts), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSearch = false }) { Text("关闭") } }
        )
    }

    if (showClear) {
        ConfirmDialog(
            title = "清空聊天记录",
            message = "将删除本机会话中的所有消息，不可恢复。",
            confirmText = "清空",
            danger = true,
            onConfirm = { Engine.clearMessages(conv) },
            onDismiss = { showClear = false }
        )
    }

    if (showAttach) {
        ModalBottomSheet(onDismissRequest = { showAttach = false }) {
            Column(Modifier.padding(bottom = 28.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    AttachItem(Icons.Outlined.PhotoLibrary, "相册") {
                        showAttach = false
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    AttachItem(Icons.Outlined.PhotoCamera, "拍摄") {
                        showAttach = false
                        val f = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
                        cameraFile = f
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                        cameraLauncher.launch(uri)
                    }
                    AttachItem(Icons.Outlined.Videocam, "视频") {
                        showAttach = false
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    AttachItem(Icons.Outlined.Folder, "文件") {
                        showAttach = false
                        filePicker.launch(arrayOf("*/*"))
                    }
                    AttachItem(Icons.Outlined.Place, "位置") {
                        showAttach = false
                        locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                    AttachItem(Icons.Outlined.EmojiEmotions, "表情") {
                        showAttach = false
                        showStickerPicker = true
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    AttachItem(Icons.Outlined.ContactPage, "名片") {
                        showAttach = false
                        showCardPicker = true
                    }
                    Spacer(Modifier.width(64.dp))
                    Spacer(Modifier.width(64.dp))
                }
            }
        }
    }

    LaunchedEffect(showStickerPicker) {
        if (showStickerPicker) {
            showStickerPicker = false
            stickerPicker.launch("image/*")
        }
    }

    if (showCardPicker) {
        val contacts by Engine.contacts.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { showCardPicker = false },
            title = { Text("选择名片") },
            text = {
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    itemsIndexed(contacts) { _, c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Engine.sendCard(convId, c, replyTo)
                                    showCardPicker = false
                                    replyTo = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(c.name, c.avatar, 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(c.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCardPicker = false }) { Text("关闭") } }
        )
    }

    if (showMentionPicker) {
        AlertDialog(
            onDismissRequest = { showMentionPicker = false },
            title = { Text("选择要提醒的成员") },
            text = {
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    itemsIndexed(members) { _, mem ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    input = input.trimEnd('@') + "@${mem.name} "
                                    showMentionPicker = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(mem.name, mem.avatar, 32.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(mem.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMentionPicker = false }) { Text("关闭") } }
        )
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
        ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
}

private fun previewOf(m: Message): String = when (m.type) {
    MsgType.IMAGE -> "[图片]"
    MsgType.VIDEO -> "[视频]"
    MsgType.AUDIO -> "[语音]"
    MsgType.FILE -> "[文件] ${m.fileName}"
    MsgType.LOCATION -> "[位置] ${m.body}"
    MsgType.CARD -> "[名片] ${m.body}"
    else -> m.body
}

private fun mimeOf(m: Message): String = when (m.type) {
    MsgType.IMAGE, MsgType.STICKER -> "image/*"
    MsgType.VIDEO -> "video/*"
    MsgType.AUDIO -> "audio/*"
    else -> "*/*"
}

@Composable
private fun SheetItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AttachItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Brand, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ForwardDialog(onDismiss: () -> Unit, onPick: (Conversation) -> Unit) {
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("转发到") },
        text = {
            if (conversations.isEmpty()) {
                Text("暂无会话")
            } else {
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    itemsIndexed(conversations) { _, c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(c) }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(c.name, c.avatar, 34.dp, square = c.isGroup)
                            Spacer(Modifier.width(10.dp))
                            Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}