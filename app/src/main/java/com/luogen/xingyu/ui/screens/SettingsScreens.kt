package com.luogen.xingyu.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.luogen.xingyu.BuildConfig
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.AppSettings
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Protocol
import com.luogen.xingyu.data.Store
import com.luogen.xingyu.notify.SyncService
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.components.ConfirmDialog
import com.luogen.xingyu.ui.components.InfoTip
import com.luogen.xingyu.ui.components.SectionCard
import com.luogen.xingyu.ui.components.SectionDivider
import com.luogen.xingyu.ui.components.SettingRow
import com.luogen.xingyu.ui.components.XingTopBar
import com.luogen.xingyu.ui.theme.Brand
import com.luogen.xingyu.ui.theme.BrandDeep
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun MeScreen(nav: NavHostController) {
    val account by Engine.activeAccount.collectAsStateWithLifecycle()
    val settings by Engine.settings.collectAsStateWithLifecycle()
    var showStatus by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(Brand, BrandDeep)))
                .padding(top = 34.dp, bottom = 26.dp, start = 20.dp, end = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(
                    account?.displayName?.ifEmpty { account?.username.orEmpty() } ?: "我",
                    account?.avatarUrl.orEmpty(),
                    64.dp,
                    onClick = { nav.navigate("editProfile") }
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        account?.displayName?.ifEmpty { account?.username.orEmpty() } ?: "未登录",
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        account?.userId.orEmpty(),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF3DDC84))
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            when (account?.status) {
                                "away" -> "离开"
                                "busy" -> "忙碌"
                                "invisible" -> "隐身"
                                else -> "在线"
                            } + if (!account?.customStatus.isNullOrEmpty()) " · ${account?.customStatus}" else "",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = { nav.navigate("editProfile") }) {
                    Icon(Icons.Outlined.Edit, contentDescription = "编辑资料", tint = Color.White)
                }
            }
        }

        SectionCard {
            SettingRow(Icons.Outlined.PhotoCamera, "我的动态", "查看我发布的动态") {
                nav.navigate("main")
            }
            SectionDivider()
            SettingRow(Icons.Outlined.TagFaces, "设置状态", account?.customStatus.orEmpty()) { showStatus = true }
            SectionDivider()
            SettingRow(Icons.Outlined.SwitchAccount, "账号管理", "${Engine.accounts.value.size} 个账号") {
                nav.navigate("accounts")
            }
        }

        SectionCard {
            SettingRow(Icons.Outlined.Settings, "设置", "主题、通知、隐私、存储") { nav.navigate("settings") }
            SectionDivider()
            SettingRow(Icons.Outlined.Info, "关于星语", "版本 ${BuildConfig.VERSION_NAME}") { nav.navigate("about") }
            SectionDivider()
            SettingRow(Icons.Outlined.Gavel, "用户协议与隐私政策", "") { nav.navigate("terms") }
        }

        Text(
            "星语 · Matrix + XMPP\nDesigned & Developed by 罗根",
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 26.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }

    if (showStatus) {
        var custom by remember { mutableStateOf(account?.customStatus.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showStatus = false },
            title = { Text("设置状态") },
            text = {
                Column {
                    listOf(
                        "online" to "在线",
                        "away" to "离开",
                        "busy" to "忙碌",
                        "invisible" to "隐身"
                    ).forEach { (v, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Engine.setPresence(v)
                                    showStatus = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = account?.status == v, onClick = { Engine.setPresence(v); showStatus = false })
                            Text(label)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it },
                        label = { Text("自定义状态") },
                        placeholder = { Text("比如：在忙，稍后回复") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Engine.setCustomStatus(custom.trim())
                    showStatus = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showStatus = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    SettingRow(icon, title, subtitle, trailing = {
        Switch(checked = checked, onCheckedChange = onChange)
    })
}

@Composable
fun SettingsScreen(nav: NavHostController) {
    val settings by Engine.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cacheSize by remember { mutableStateOf(Store.cacheSize()) }
    var showTheme by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        XingTopBar("设置", onBack = { nav.popBackStack() })
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionCard("通用") {
                SettingRow(
                    Icons.Outlined.Palette,
                    "主题",
                    when (settings.theme) {
                        "light" -> "浅色"
                        "dark" -> "深色"
                        else -> "跟随系统"
                    }
                ) { showTheme = true }
                SectionDivider()
                SettingRow(
                    Icons.Outlined.Language,
                    "语言",
                    when (settings.language) {
                        "zh" -> "简体中文"
                        "en" -> "English"
                        else -> "跟随系统"
                    }
                ) { showLanguage = true }
                SectionDivider()
                SwitchRow(
                    Icons.Outlined.ColorLens,
                    "动态取色",
                    "Android 12+ 跟随壁纸配色",
                    settings.dynamicColor
                ) { Engine.updateSettings { s -> s.copy(dynamicColor = it) } }
            }

            SectionCard("通知") {
                SwitchRow(Icons.Outlined.Notifications, "消息通知", "收到新消息时提醒", settings.notificationSound) {
                    Engine.updateSettings { s -> s.copy(notificationSound = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.Vibration, "振动", "", settings.vibration) {
                    Engine.updateSettings { s -> s.copy(vibration = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.VisibilityOff, "隐藏通知内容", "通知栏只显示“新消息”", settings.hideNotificationContent) {
                    Engine.updateSettings { s -> s.copy(hideNotificationContent = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.PhotoLibrary, "动态通知", "", settings.momentsNotify) {
                    Engine.updateSettings { s -> s.copy(momentsNotify = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.Sync, "常驻后台", "前台服务保持消息实时接收", settings.foregroundService) {
                    Engine.updateSettings { s -> s.copy(foregroundService = it) }
                    if (it) SyncService.start(context) else SyncService.stop(context)
                }
                SectionDivider()
                SettingRow(Icons.Outlined.BatterySaver, "电池优化", "关闭对本应用的限制以保持接收") {
                    runCatching {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        context.startActivity(intent)
                    }
                }
            }

            SectionCard("隐私") {
                SwitchRow(Icons.Outlined.DoneAll, "已读回执", "对方能看到你已读", settings.readReceipts) {
                    Engine.updateSettings { s -> s.copy(readReceipts = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.Keyboard, "正在输入", "向对方显示输入状态", settings.typingIndicator) {
                    Engine.updateSettings { s -> s.copy(typingIndicator = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.Circle, "在线状态", "允许好友看到你的在线状态", settings.showOnlineStatus) {
                    Engine.updateSettings { s -> s.copy(showOnlineStatus = it) }
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.Download, "自动下载", "Wi-Fi 下自动下载图片与文件", settings.autoDownload) {
                    Engine.updateSettings { s -> s.copy(autoDownload = it) }
                }
            }

            SectionCard("存储") {
                SettingRow(Icons.Outlined.Folder, "已用空间", Store.formatCache(cacheSize), trailing = {
                    TextButton(onClick = { showClear = true }) { Text("清理") }
                })
                SectionDivider()
                SettingRow(Icons.Outlined.DeleteSweep, "清空所有聊天记录", "不可恢复") {
                    Engine.conversations.value.forEach { Engine.clearMessages(it) }
                }
            }

            SectionCard("关于") {
                SettingRow(Icons.Outlined.Info, "关于星语", "版本 ${BuildConfig.VERSION_NAME}") { nav.navigate("about") }
                SectionDivider()
                SettingRow(Icons.Outlined.Gavel, "用户协议", "") { nav.navigate("terms") }
                SectionDivider()
                SettingRow(Icons.Outlined.PrivacyTip, "隐私政策", "") { nav.navigate("privacy") }
            }

            Spacer(Modifier.height(30.dp))
        }
    }

    if (showTheme) {
        AlertDialog(
            onDismissRequest = { showTheme = false },
            title = { Text("主题") },
            text = {
                Column {
                    listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (v, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Engine.updateSettings { s -> s.copy(theme = v) }
                                    applyTheme(v)
                                    showTheme = false
                                }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.theme == v, onClick = {
                                Engine.updateSettings { s -> s.copy(theme = v) }
                                applyTheme(v)
                                showTheme = false
                            })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTheme = false }) { Text("关闭") } }
        )
    }

    if (showLanguage) {
        AlertDialog(
            onDismissRequest = { showLanguage = false },
            title = { Text("语言 / Language") },
            text = {
                Column {
                    listOf("system" to "跟随系统", "zh" to "简体中文", "en" to "English").forEach { (v, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Engine.updateSettings { s -> s.copy(language = v) }
                                    applyLanguage(v)
                                    showLanguage = false
                                }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.language == v, onClick = {
                                Engine.updateSettings { s -> s.copy(language = v) }
                                applyLanguage(v)
                                showLanguage = false
                            })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLanguage = false }) { Text("关闭") } }
        )
    }

    if (showClear) {
        ConfirmDialog(
            title = "清理缓存",
            message = "将删除已下载的媒体文件缓存（$cacheSize 字节），聊天记录与账号不受影响。",
            confirmText = "清理",
            onConfirm = {
                Store.clearCache()
                cacheSize = Store.cacheSize()
            },
            onDismiss = { showClear = false }
        )
    }
}

fun applyTheme(theme: String) {
    AppCompatDelegate.setDefaultNightMode(
        when (theme) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    )
}

fun applyLanguage(lang: String) {
    runCatching {
        val locales = when (lang) {
            "zh" -> androidx.core.os.LocaleListCompat.forLanguageTags("zh-CN")
            "en" -> androidx.core.os.LocaleListCompat.forLanguageTags("en")
            else -> androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSettingsScreen(nav: NavHostController, convId: String) {
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    val settings by Engine.settings.collectAsStateWithLifecycle()
    val conv = conversations.firstOrNull { it.id == convId }
    var showBubble by remember { mutableStateOf(false) }
    var showBackground by remember { mutableStateOf(false) }

    if (conv == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("会话不存在")
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        XingTopBar("聊天设置", conv.name, onBack = { nav.popBackStack() })
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionCard("聊天") {
                SwitchRow(Icons.Outlined.NotificationsOff, "消息免打扰", "", conv.muted) {
                    Engine.updateConversation(conv.copy(muted = it))
                }
                SectionDivider()
                SwitchRow(Icons.Outlined.PushPin, "置顶聊天", "", conv.pinned) {
                    Engine.updateConversation(conv.copy(pinned = it))
                }
                SectionDivider()
                SettingRow(
                    Icons.Outlined.ChatBubbleOutline,
                    "气泡样式",
                    listOf("默认", "圆润", "方正", "柔和")[conv.bubble.coerceIn(0, 3)]
                ) { showBubble = true }
                SectionDivider()
                SettingRow(Icons.Outlined.Wallpaper, "聊天背景", if (conv.background.isEmpty()) "默认" else "已设置") {
                    showBackground = true
                }
                SectionDivider()
                SettingRow(Icons.Outlined.MusicNote, "消息铃声", conv.notificationSound.ifEmpty { "默认" }) {
                    Engine.updateConversation(conv.copy(notificationSound = ""))
                }
            }
            SectionCard("记录") {
                SettingRow(Icons.Outlined.DeleteSweep, "清空聊天记录", "") {
                    Engine.clearMessages(conv)
                }
                if (conv.isGroup) {
                    SectionDivider()
                    SettingRow(Icons.Outlined.Group, "群聊信息", "${conv.members} 位成员") {
                        nav.navigate("groupInfo/${Uri.encode(conv.id)}")
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    if (showBubble) {
        AlertDialog(
            onDismissRequest = { showBubble = false },
            title = { Text("气泡样式") },
            text = {
                Column {
                    listOf("默认", "圆润", "方正", "柔和").forEachIndexed { i, label ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Engine.updateConversation(conv.copy(bubble = i))
                                    if (settings.bubble != i) Engine.updateSettings { s -> s.copy(bubble = i) }
                                    showBubble = false
                                }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = conv.bubble == i, onClick = {
                                Engine.updateConversation(conv.copy(bubble = i))
                                if (settings.bubble != i) Engine.updateSettings { s -> s.copy(bubble = i) }
                                showBubble = false
                            })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBubble = false }) { Text("关闭") } }
        )
    }

    if (showBackground) {
        val presets = listOf(
            "" to "默认",
            "color:0xFFF1F4FF" to "雾蓝",
            "color:0xFFFDF3E7" to "暖沙",
            "color:0xFFEAF7F1" to "淡青",
            "color:0xFFF7EDF6" to "浅紫",
            "color:0xFF1E2129" to "深色"
        )
        AlertDialog(
            onDismissRequest = { showBackground = false },
            title = { Text("聊天背景") },
            text = {
                Column {
                    presets.forEach { (value, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Engine.updateConversation(conv.copy(background = value))
                                    showBackground = false
                                }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (value.isEmpty()) MaterialTheme.colorScheme.surfaceVariant
                                        else Color(value.removePrefix("color:").toLong(16))
                                    )
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(label, Modifier.weight(1f))
                            if (conv.background == value) Icon(Icons.Filled.Check, contentDescription = null, tint = Brand)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBackground = false }) { Text("关闭") } }
        )
    }
}

@Composable
fun EditProfileScreen(nav: NavHostController) {
    val account by Engine.activeAccount.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(account?.displayName.orEmpty()) }
    var signature by remember { mutableStateOf(account?.signature.orEmpty()) }
    var avatarUri by remember { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) avatarUri = uri
    }

    Column(Modifier.fillMaxSize()) {
        XingTopBar("编辑资料", onBack = { nav.popBackStack() }, actions = {
            TextButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        runCatching {
                            Engine.updateProfile(name.trim(), signature.trim(), avatarUri)
                        }.onSuccess { nav.popBackStack() }
                            .onFailure { error = it.message ?: "保存失败" }
                        saving = false
                    }
                }
            ) { Text(if (saving) "保存中…" else "保存", color = Brand) }
        })
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            ) {
                val model: Any? = avatarUri ?: account?.avatarUrl?.ifEmpty { null }
                if (model != null) {
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Avatar(account?.displayName.orEmpty(), "", 96.dp)
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Brand),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("昵称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = signature,
                onValueChange = { signature = it },
                label = { Text("个性签名") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = account?.userId.orEmpty(),
                onValueChange = {},
                label = { Text("账号 ID（不可修改）") },
                readOnly = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(nav: NavHostController, userId: String, name: String) {
    val contacts by Engine.contacts.collectAsStateWithLifecycle()
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    val contact = contacts.firstOrNull { it.userId == userId }
    val conv = conversations.firstOrNull { it.peerId == userId }
    val displayName = contact?.name?.ifEmpty { name } ?: name.ifEmpty { userId.substringBefore("@") }
    val scope = rememberCoroutineScope()
    var showReport by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        XingTopBar("个人资料", onBack = { nav.popBackStack() })
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Avatar(displayName, contact?.avatar ?: conv?.avatar.orEmpty(), 88.dp)
            Spacer(Modifier.height(12.dp))
            Text(displayName, style = MaterialTheme.typography.headlineSmall)
            Text(
                userId,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!contact?.signature.isNullOrEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    contact?.signature.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            runCatching {
                                val c = Engine.openDmWith(userId)
                                Engine.openConversation(c.id)
                                nav.navigate("chat/${Uri.encode(c.id)}")
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("发消息")
                }
                if (contact == null || !contact.isFriend) {
                    OutlinedButton(
                        onClick = { Engine.addFriend(userId, "你好，我是 ${Engine.activeAccount.value?.displayName ?: ""}") },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("加为好友") }
                }
                OutlinedButton(onClick = { showReport = true }, shape = RoundedCornerShape(12.dp)) {
                    Text("更多")
                }
            }
            Spacer(Modifier.height(20.dp))
            SectionCard {
                SettingRow(Icons.Outlined.Badge, "昵称", displayName)
                SectionDivider()
                SettingRow(Icons.Outlined.Tag, "账号", userId)
                if (contact != null) {
                    SectionDivider()
                    SettingRow(
                        Icons.Outlined.Circle,
                        "在线状态",
                        when (contact.presence) {
                            "online" -> "在线"
                            "away" -> "离开"
                            "busy" -> "忙碌"
                            else -> "离线"
                        }
                    )
                    SectionDivider()
                    SettingRow(
                        if (contact.blocked) Icons.Outlined.LockOpen else Icons.Outlined.Block,
                        if (contact.blocked) "解除拉黑" else "加入黑名单"
                    ) { Engine.blockUser(userId, !contact.blocked) }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    if (showReport) {
        ModalBottomSheet(onDismissRequest = { showReport = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            Engine.removeFriend(userId)
                            showReport = false
                        }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.PersonRemove, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(12.dp))
                    Text("删除好友", color = MaterialTheme.colorScheme.error)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            Engine.blockUser(userId, true)
                            showReport = false
                        }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Block, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text("加入黑名单")
                }
            }
        }
    }
}

@Composable
fun AccountsScreen(nav: NavHostController) {
    val accounts by Engine.accounts.collectAsStateWithLifecycle()
    val active by Engine.activeAccount.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var removeFor by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        XingTopBar("账号管理", onBack = { nav.popBackStack() })
        LazyColumn(Modifier.fillMaxSize()) {
            items(accounts, key = { it.id }) { acc ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(acc.displayName.ifEmpty { acc.username }, acc.avatarUrl, 44.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(acc.displayName.ifEmpty { acc.username }, style = MaterialTheme.typography.bodyLarge)
                                    if (acc.id == active?.id) {
                                        Spacer(Modifier.width(6.dp))
                                        Text("当前", fontSize = 10.sp, color = Brand)
                                    }
                                }
                                Text(
                                    acc.userId,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (acc.id != active?.id) {
                                TextButton(onClick = {
                                    Engine.switchAccount(acc.id)
                                    SyncService.start(context)
                                }) { Text("切换") }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "转发通知",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = acc.relayNotifications,
                                onCheckedChange = { Engine.setAccountRelay(acc.id, it) },
                                modifier = Modifier.height(28.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { removeFor = acc.id }) { Text("移除", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { nav.navigate("login") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("添加账号")
                }
            }
            item { Spacer(Modifier.height(30.dp)) }
        }
    }

    removeFor?.let { id ->
        ConfirmDialog(
            title = "移除账号",
            message = "将从本机移除该账号及其聊天记录缓存，不影响服务器上的账号。",
            confirmText = "移除",
            danger = true,
            onConfirm = { Engine.removeAccount(id) },
            onDismiss = { removeFor = null }
        )
    }
}

@Composable
fun AboutScreen(nav: NavHostController) {
    Column(Modifier.fillMaxSize()) {
        XingTopBar("关于", onBack = { nav.popBackStack() })
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(36.dp))
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Brand, BrandDeep))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Forum, contentDescription = null, tint = Color.White, modifier = Modifier.size(42.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("星语", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            SectionCard {
                SettingRow(Icons.Outlined.Person, "开发者", "罗根")
                SectionDivider()
                SettingRow(Icons.Outlined.Code, "技术栈", "Kotlin · Jetpack Compose · Matrix · XMPP · WebRTC")
                SectionDivider()
                SettingRow(Icons.Outlined.Lock, "开源协议", "Smack (Apache 2.0) · WebRTC (BSD)")
            }
            InfoTip("星语是一个开源协议的第三方客户端，不隶属于 Matrix.org 基金会或任何 XMPP 服务器运营方。")
            Spacer(Modifier.height(20.dp))
            Text(
                "Designed & Developed by 罗根",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
fun TextDocScreen(nav: NavHostController, title: String, body: String) {
    Column(Modifier.fillMaxSize()) {
        XingTopBar(title, onBack = { nav.popBackStack() })
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(body, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)
        }
    }
}