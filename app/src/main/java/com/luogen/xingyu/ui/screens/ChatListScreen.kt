package com.luogen.xingyu.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.ConnState
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Store
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.components.ConfirmDialog
import com.luogen.xingyu.ui.components.EmptyState
import com.luogen.xingyu.ui.components.UnreadBadge
import com.luogen.xingyu.util.Files
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(nav: NavHostController) {
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    val conn by Engine.connection.collectAsStateWithLifecycle()
    val account by Engine.activeAccount.collectAsStateWithLifecycle()
    val typing by Engine.typing.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Conversation?>(null) }
    var deleteFor by remember { mutableStateOf<Conversation?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showAddFriend by remember { mutableStateOf(false) }
    var showStartChat by remember { mutableStateOf(false) }

    val filtered = conversations.filter {
        query.isEmpty() || it.name.contains(query, true) || it.lastBody.contains(query, true)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("星语", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    val (dotColor, label) = when (conn) {
                        ConnState.CONNECTED -> Color(0xFF3DDC84) to "在线"
                        ConnState.CONNECTING, ConnState.RECONNECTING -> Color(0xFFFFA726) to "连接中"
                        ConnState.ERROR -> MaterialTheme.colorScheme.error to "连接失败"
                        else -> Color(0xFF9AA0AE) to "离线"
                    }
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(dotColor))
                    Spacer(Modifier.width(4.dp))
                    Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    account?.let { "${it.displayName.ifEmpty { it.username }} · ${if (it.protocol.name == "MATRIX") "Matrix" else "XMPP"}" }
                        ?: "未登录",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { searchMode = !searchMode; if (!searchMode) query = "" }) {
                Icon(if (searchMode) Icons.Filled.Close else Icons.Outlined.Search, contentDescription = "搜索")
            }
            Box {
                IconButton(onClick = { showAddMenu = true }) {
                    Icon(Icons.Filled.AddCircleOutline, contentDescription = "新建", tint = MaterialTheme.colorScheme.primary)
                }
                DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("发起聊天") },
                        leadingIcon = { Icon(Icons.Outlined.Chat, contentDescription = null) },
                        onClick = { showAddMenu = false; showStartChat = true }
                    )
                    DropdownMenuItem(
                        text = { Text("创建群聊") },
                        leadingIcon = { Icon(Icons.Outlined.GroupAdd, contentDescription = null) },
                        onClick = { showAddMenu = false; nav.navigate("createGroup") }
                    )
                    DropdownMenuItem(
                        text = { Text("加入群聊") },
                        leadingIcon = { Icon(Icons.Outlined.Login, contentDescription = null) },
                        onClick = { showAddMenu = false; nav.navigate("joinGroup") }
                    )
                    DropdownMenuItem(
                        text = { Text("添加好友") },
                        leadingIcon = { Icon(Icons.Outlined.PersonAdd, contentDescription = null) },
                        onClick = { showAddMenu = false; showAddFriend = true }
                    )
                }
            }
        }

        if (showAddFriend) {
            UserSearchDialog(nav) { showAddFriend = false }
        }

        if (searchMode) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索聊天、消息内容") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp)
            )
        }

        if (conversations.isEmpty()) {
            EmptyState(
                Icons.Outlined.Forum,
                "还没有会话",
                "点右上角 + 发起聊天、创建群聊，或到联系人里添加好友"
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(filtered, key = { it.id }) { conv ->
                    ConversationRow(
                        conv = conv,
                        typingText = typing[conv.id].orEmpty(),
                        onClick = {
                            Engine.openConversation(conv.id)
                            nav.navigate("chat/${android.net.Uri.encode(conv.id)}")
                        },
                        onLongClick = { menuFor = conv }
                    )
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }

    menuFor?.let { conv ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.padding(bottom = 20.dp)) {
                ListItem(
                    headlineContent = { Text(conv.name) },
                    supportingContent = { Text(if (conv.isGroup) "群聊" else "单聊") },
                    leadingContent = { Avatar(conv.name, conv.avatar, 40.dp) }
                )
                HorizontalDivider()
                SheetAction(if (conv.pinned) Icons.Outlined.PushPin else Icons.Outlined.PushPin, if (conv.pinned) "取消置顶" else "置顶聊天") {
                    Engine.updateConversation(conv.copy(pinned = !conv.pinned))
                    menuFor = null
                }
                SheetAction(if (conv.muted) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, if (conv.muted) "开启消息提醒" else "消息免打扰") {
                    Engine.updateConversation(conv.copy(muted = !conv.muted))
                    menuFor = null
                }
                SheetAction(Icons.Outlined.MarkChatRead, "标为已读") {
                    Engine.markRead(conv.id)
                    menuFor = null
                }
                SheetAction(Icons.Outlined.DeleteOutline, "删除会话", danger = true) {
                    menuFor = null
                    deleteFor = conv
                }
            }
        }
    }

    deleteFor?.let { conv ->
        ConfirmDialog(
            title = "删除会话",
            message = "将删除「${conv.name}」的本地聊天记录，不会影响对方。",
            confirmText = "删除",
            danger = true,
            onConfirm = { Engine.deleteConversation(conv) },
            onDismiss = { deleteFor = null }
        )
    }

    if (showStartChat) {
        StartChatDialog(onDismiss = { showStartChat = false }, onStart = { uid ->
            showStartChat = false
            Engine.scope.launch {
                runCatching {
                    val conv = Engine.openDmWith(uid)
                    Engine.openConversation(conv.id)
                    nav.navigate("chat/${android.net.Uri.encode(conv.id)}")
                }
            }
        })
    }
}

@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    conv: Conversation,
    typingText: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (conv.pinned) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Avatar(
                name = conv.name,
                url = conv.avatar,
                size = 50.dp,
                square = conv.isGroup
            )
            if (conv.unread > 0 && conv.muted) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(9.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xFF9AA0AE))
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    conv.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (conv.pinned) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Outlined.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    if (conv.lastTs > 0) Files.relativeTime(conv.lastTs) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val preview = when {
                    typingText.isNotEmpty() -> "正在输入…"
                    conv.draft.isNotEmpty() -> "[草稿] ${conv.draft}"
                    conv.lastSender.isNotEmpty() && conv.isGroup -> "${conv.lastSender}：${conv.lastBody}"
                    else -> conv.lastBody
                }
                Text(
                    preview.ifEmpty { "暂无消息" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (typingText.isNotEmpty()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (conv.muted && conv.unread > 0) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Outlined.NotificationsOff,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(6.dp))
                UnreadBadge(conv.unread, conv.muted)
            }
        }
    }
}

@Composable
private fun StartChatDialog(onDismiss: () -> Unit, onStart: (String) -> Unit) {
    var uid by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发起聊天") },
        text = {
            Column {
                Text(
                    "输入对方的完整 ID，例如 @luogen:matrix.org 或 luogen@xmpp.jp",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = uid,
                    onValueChange = { uid = it },
                    placeholder = { Text("用户 ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (uid.isNotBlank()) onStart(uid.trim()) }) { Text("开始聊天") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}