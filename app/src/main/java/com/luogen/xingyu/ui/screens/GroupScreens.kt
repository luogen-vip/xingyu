package com.luogen.xingyu.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.Contact
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.components.ConfirmDialog
import com.luogen.xingyu.ui.components.SectionCard
import com.luogen.xingyu.ui.components.SectionDivider
import com.luogen.xingyu.ui.components.SettingRow
import com.luogen.xingyu.ui.components.XingTopBar
import com.luogen.xingyu.ui.theme.Brand
import kotlinx.coroutines.launch

@Composable
fun CreateGroupScreen(nav: NavHostController) {
    val contacts by Engine.contacts.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val friends = contacts.filter { it.isFriend && !it.blocked }

    Column(Modifier.fillMaxSize()) {
        XingTopBar("创建群聊", onBack = { nav.popBackStack() }, actions = {
            TextButton(
                enabled = !busy && name.isNotBlank(),
                onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        runCatching {
                            Engine.createGroup(name.trim(), topic.trim(), selected.toList(), isPublic)
                        }.onSuccess { conv ->
                            Engine.openConversation(conv.id)
                            nav.popBackStack()
                            nav.navigate("chat/${Uri.encode(conv.id)}")
                        }.onFailure { error = it.message ?: "创建失败" }
                        busy = false
                    }
                }
            ) { Text(if (busy) "创建中…" else "创建", color = Brand) }
        })
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("群名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = topic,
                onValueChange = { topic = it },
                label = { Text("群公告 / 简介（可选）") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(if (isPublic) "公开群" else "私有群", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (isPublic) "任何人可通过群 ID 加入" else "仅被邀请的人可以加入",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (error.isNotEmpty()) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "邀请好友（已选 ${selected.size} 人）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (friends.isEmpty()) {
            Text(
                "还没有好友，可以先创建群聊再去群内邀请。",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(friends, key = { it.userId }) { c ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (selected.contains(c.userId)) selected - c.userId else selected + c.userId
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = selected.contains(c.userId), onCheckedChange = {
                            selected = if (it) selected + c.userId else selected - c.userId
                        })
                        Avatar(c.name, c.avatar, 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun JoinGroupScreen(nav: NavHostController) {
    var target by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        XingTopBar("加入群聊", onBack = { nav.popBackStack() })
        Column(Modifier.padding(20.dp)) {
            Text(
                "输入群 ID 或群地址。Matrix 形如 #room:server，XMPP 形如 room@conference.server。也可以粘贴邀请链接。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = target,
                onValueChange = { target = it },
                label = { Text("群 ID / 邀请链接") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                enabled = !busy && target.isNotBlank(),
                onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        runCatching { Engine.joinRoom(target.trim()) }
                            .onSuccess { conv ->
                                Engine.openConversation(conv.id)
                                nav.popBackStack()
                                nav.navigate("chat/${Uri.encode(conv.id)}")
                            }
                            .onFailure { error = it.message ?: "加入失败，请检查群 ID" }
                        busy = false
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) { Text(if (busy) "正在加入…" else "加入群聊") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(nav: NavHostController, convId: String) {
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    val account by Engine.activeAccount.collectAsStateWithLifecycle()
    val conv = conversations.firstOrNull { it.id == convId }
    var members by remember { mutableStateOf<List<Contact>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var showInvite by remember { mutableStateOf(false) }
    var showEditName by remember { mutableStateOf(false) }
    var showEditTopic by remember { mutableStateOf(false) }
    var editValue by remember { mutableStateOf("") }
    var memberMenu by remember { mutableStateOf<Contact?>(null) }
    var showLeave by remember { mutableStateOf(false) }
    var inviteId by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(convId, conv?.members) {
        val c = conv ?: return@LaunchedEffect
        Engine.roomMembers(c.roomId) { list ->
            members = list
            loading = false
        }
    }

    if (conv == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("群聊不存在") }
        return
    }

    val isOwner = conv.myRole == "owner"
    val isAdmin = conv.myRole == "admin" || isOwner

    Column(Modifier.fillMaxSize()) {
        XingTopBar("群聊信息", onBack = { nav.popBackStack() })
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Avatar(conv.name, conv.avatar, 78.dp, square = true)
                Spacer(Modifier.height(10.dp))
                Text(conv.name, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${conv.members} 位成员" + if (conv.topic.isNotEmpty()) " · ${conv.topic}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 30.dp)
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cm = Engine.appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("group", conv.roomId))
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("复制群 ID") }
                    OutlinedButton(onClick = { showInvite = true }, shape = RoundedCornerShape(10.dp)) {
                        Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("邀请")
                    }
                }
            }

            SectionCard("群设置") {
                SettingRow(Icons.Outlined.Edit, "群名称", conv.name) {
                    editValue = conv.name
                    showEditName = true
                }
                SectionDivider()
                SettingRow(Icons.Outlined.Campaign, "群公告", conv.topic.ifEmpty { "未设置" }) {
                    editValue = conv.topic
                    showEditTopic = true
                }
                if (!isAdmin) {
                    SectionDivider()
                    SettingRow(Icons.Outlined.Info, "我的身份", when (conv.myRole) {
                        "owner" -> "群主"
                        "admin" -> "管理员"
                        else -> "成员"
                    })
                }
            }

            SectionCard("群成员（${members.size}）") {
                if (loading) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("加载成员…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                members.chunked(4).forEach { row ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { m ->
                            Column(
                                modifier = Modifier
                                    .width(68.dp)
                                    .clickable { memberMenu = m },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Avatar(m.name, m.avatar, 44.dp)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    m.name + if (m.userId == account?.userId) "（我）" else "",
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (m.status == "moderator") {
                                    Text("管理员", fontSize = 9.sp, color = Brand)
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showInvite = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = Brand, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("邀请新成员", color = Brand, style = MaterialTheme.typography.bodyMedium)
                }
            }

            SectionCard {
                SettingRow(Icons.Outlined.DeleteSweep, "清空聊天记录", "") {
                    Engine.clearMessages(conv)
                }
                SectionDivider()
                SettingRow(
                    Icons.Outlined.Logout,
                    "退出群聊",
                    "",
                    tint = MaterialTheme.colorScheme.error
                ) { showLeave = true }
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    if (showEditName) {
        AlertDialog(
            onDismissRequest = { showEditName = false },
            title = { Text("修改群名称") },
            text = { OutlinedTextField(value = editValue, onValueChange = { editValue = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (editValue.isNotBlank()) Engine.setRoomName(conv, editValue.trim())
                    showEditName = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showEditName = false }) { Text("取消") } }
        )
    }
    if (showEditTopic) {
        AlertDialog(
            onDismissRequest = { showEditTopic = false },
            title = { Text("修改群公告") },
            text = { OutlinedTextField(value = editValue, onValueChange = { editValue = it }, maxLines = 4) },
            confirmButton = {
                TextButton(onClick = {
                    Engine.setRoomTopic(conv, editValue.trim())
                    showEditTopic = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showEditTopic = false }) { Text("取消") } }
        )
    }
    if (showInvite) {
        AlertDialog(
            onDismissRequest = { showInvite = false },
            title = { Text("邀请成员") },
            text = {
                Column {
                    Text(
                        "输入对方的完整 ID（如 @name:server 或 name@server），对方将收到邀请。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = inviteId,
                        onValueChange = { inviteId = it },
                        placeholder = { Text("用户 ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (inviteId.isNotBlank()) {
                        Engine.inviteTo(conv, inviteId.trim()) { }
                        inviteId = ""
                        showInvite = false
                    }
                }) { Text("邀请") }
            },
            dismissButton = { TextButton(onClick = { showInvite = false }) { Text("取消") } }
        )
    }

    memberMenu?.let { m ->
        ModalBottomSheet(onDismissRequest = { memberMenu = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                ListItem(
                    headlineContent = { Text(m.name) },
                    supportingContent = { Text(m.userId) },
                    leadingContent = { Avatar(m.name, m.avatar, 40.dp) }
                )
                HorizontalDivider()
                if (m.userId != account?.userId) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                Engine.setRole(conv, m.userId, if (m.status == "moderator") "member" else "moderator")
                                memberMenu = null
                            }
                            .padding(horizontal = 24.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(if (m.status == "moderator") "取消管理员" else "设为管理员")
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                Engine.kick(conv, m.userId)
                                members = members - m
                                memberMenu = null
                            }
                            .padding(horizontal = 24.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.PersonRemove, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("移出群聊", color = MaterialTheme.colorScheme.error)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                Engine.ban(conv, m.userId, true)
                                members = members - m
                                memberMenu = null
                            }
                            .padding(horizontal = 24.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("拉黑并移出", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                nav.navigate("editProfile")
                                memberMenu = null
                            }
                            .padding(horizontal = 24.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("编辑我的资料")
                    }
                }
            }
        }
    }

    if (showLeave) {
        var clear by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showLeave = false },
            title = { Text("退出群聊") },
            text = {
                Column {
                    Text("退出后将不再接收该群消息。")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = clear, onCheckedChange = { clear = it })
                        Text("同时清空聊天记录")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Engine.leaveGroup(conv, clear)
                    showLeave = false
                    nav.popBackStack("main", false)
                }) { Text("退出", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showLeave = false }) { Text("取消") } }
        )
    }
}
