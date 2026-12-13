package com.luogen.xingyu.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.components.EmptyState
import com.luogen.xingyu.ui.theme.Brand
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(nav: NavHostController) {
    val contacts by Engine.contacts.collectAsStateWithLifecycle()
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Contact?>(null) }
    var removeFor by remember { mutableStateOf<Contact?>(null) }
    val scope = rememberCoroutineScope()

    val friends = contacts.filter { it.isFriend && !it.requestPending && !it.blocked }
    val requests = contacts.filter { it.requestPending }
    val groups = conversations.filter { it.isGroup }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("联系人", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { showSearch = true }) {
                Icon(Icons.Outlined.PersonSearch, contentDescription = "搜索用户", tint = MaterialTheme.colorScheme.primary)
            }
        }

        TabRow(
            selectedTabIndex = tab,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = Brand
        ) {
            listOf(
                "好友 ${friends.size}",
                if (requests.isNotEmpty()) "申请 ${requests.size}" else "申请",
                "群聊 ${groups.size}"
            ).forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, fontSize = 13.sp) })
            }
        }

        when (tab) {
            0 -> {
                if (friends.isEmpty()) {
                    EmptyState(Icons.Outlined.PeopleOutline, "还没有好友", "点右上角搜索账号，或让朋友把你的 ID 加为好友")
                } else {
                    LazyColumn {
                        items(friends, key = { it.userId }) { c ->
                            ContactRow(c, onClick = {
                                scope.launch {
                                    runCatching {
                                        val conv = Engine.openDmWith(c.userId)
                                        Engine.openConversation(conv.id)
                                        nav.navigate("chat/${android.net.Uri.encode(conv.id)}")
                                    }
                                }
                            }, onLongClick = { menuFor = c })
                        }
                    }
                }
            }
            1 -> {
                if (requests.isEmpty()) {
                    EmptyState(Icons.Outlined.PersonAddAlt, "没有新的好友申请")
                } else {
                    LazyColumn {
                        items(requests, key = { it.userId }) { c ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Avatar(c.name, c.avatar, 44.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            c.status.ifEmpty { "请求添加你为好友" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(onClick = { Engine.respondFriend(c.userId, false) }) { Text("拒绝") }
                                    Button(
                                        onClick = { Engine.respondFriend(c.userId, true) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) { Text("同意", fontSize = 13.sp) }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                if (groups.isEmpty()) {
                    EmptyState(Icons.Outlined.Groups, "还没有群聊", "点右上角 + 创建或加入群聊")
                } else {
                    LazyColumn {
                        items(groups, key = { it.id }) { g ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        Engine.openConversation(g.id)
                                        nav.navigate("chat/${android.net.Uri.encode(g.id)}")
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(g.name, g.avatar, 46.dp, square = true)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "${g.members} 位成员" + if (g.topic.isNotEmpty()) " · ${g.topic}" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearch) {
        UserSearchDialog(nav, onDismiss = { showSearch = false })
    }

    menuFor?.let { c ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                ListItem(
                    headlineContent = { Text(c.name) },
                    supportingContent = { Text(c.userId) },
                    leadingContent = { Avatar(c.name, c.avatar, 42.dp) }
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            menuFor = null
                            nav.navigate("user/${android.net.Uri.encode(c.userId)}?name=${android.net.Uri.encode(c.name)}")
                        }
                        .padding(horizontal = 24.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Badge, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text("查看资料", style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { Engine.blockUser(c.userId, !c.blocked); menuFor = null }
                        .padding(horizontal = 24.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(if (c.blocked) "解除拉黑" else "加入黑名单", style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { removeFor = c; menuFor = null }
                        .padding(horizontal = 24.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.PersonRemove, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text("删除好友", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    removeFor?.let { c ->
        AlertDialog(
            onDismissRequest = { removeFor = null },
            title = { Text("删除好友") },
            text = { Text("确定删除「${c.name}」？聊天记录会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    Engine.removeFriend(c.userId)
                    removeFor = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removeFor = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun ContactRow(c: Contact, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Avatar(c.name, c.avatar, 46.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(
                        when (c.presence) {
                            "online" -> androidx.compose.ui.graphics.Color(0xFF3DDC84)
                            "away" -> androidx.compose.ui.graphics.Color(0xFFFFB300)
                            "busy" -> androidx.compose.ui.graphics.Color(0xFFFF6B6B)
                            else -> androidx.compose.ui.graphics.Color(0xFFB0B4C0)
                        }
                    )
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.remark.ifEmpty { c.name }, style = MaterialTheme.typography.bodyLarge)
            val sub = c.customStatus.ifEmpty { c.signature.ifEmpty { c.userId } }
            Text(
                sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (c.blocked) {
            Text("已拉黑", fontSize = 10.sp, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun UserSearchDialog(nav: NavHostController, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Contact>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var requested by remember { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("搜索用户") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("输入 ID 或昵称") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = {
                            if (query.isBlank()) return@FilledIconButton
                            loading = true
                            error = ""
                            scope.launch {
                                runCatching { Engine.searchUsers(query.trim()) }
                                    .onSuccess { results = it }
                                    .onFailure { error = it.message ?: "搜索失败" }
                                loading = false
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) { Icon(Icons.Outlined.Search, contentDescription = "搜索") }
                }
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
                }
                if (error.isNotEmpty()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
                if (!loading && results.isEmpty() && query.isNotEmpty()) {
                    Text(
                        "没有找到用户。Matrix 需要完整 ID（如 @name:server）；XMPP 需要完整 JID（如 name@server）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(results, key = { it.userId }) { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    nav.navigate("user/${android.net.Uri.encode(c.userId)}?name=${android.net.Uri.encode(c.name)}")
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(c.name, c.avatar, 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name.ifEmpty { c.userId }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(c.userId, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = {
                                    Engine.addFriend(c.userId, "你好，我是 ${Engine.activeAccount.value?.displayName ?: ""}")
                                    requested = requested + c.userId
                                },
                                enabled = !c.isFriend && !requested.contains(c.userId),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text(if (c.isFriend) "已是好友" else if (requested.contains(c.userId)) "已申请" else "加好友", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}