package com.luogen.xingyu.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.ConnState
import com.luogen.xingyu.notify.SyncService
import com.luogen.xingyu.ui.components.UnreadBadge
import com.luogen.xingyu.ui.screens.*
import com.luogen.xingyu.ui.theme.Brand
import com.luogen.xingyu.ui.theme.XingYuTheme

object NotificationRouter {
    val convId = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}

class MainActivity : ComponentActivity() {
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        Engine.ensureInit(this)
        setContent {
            XingYuTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    XingYuRoot()
                }
            }
        }
        handleCallIntent(intent)
        intent?.getStringExtra("convId")?.let { NotificationRouter.convId.value = it }
    }

    override fun onStart() {
        super.onStart()
        runCatching { Engine.ensureInit(this) }
        runCatching { Engine.onForeground() }
        runCatching { SyncService.start(this) }
    }

    override fun onStop() {
        runCatching { Engine.flushNow() }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCallIntent(intent)
        intent.getStringExtra("convId")?.let { NotificationRouter.convId.value = it }
    }

    private fun handleCallIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == "com.luogen.xingyu.ACCEPT_CALL") {
            runCatching { Engine.call.answer() }
        } else if (action == "com.luogen.xingyu.DECLINE_CALL") {
            runCatching { Engine.call.decline() }
        }
    }
}

@Composable
private fun XingYuRoot() {
    val nav = rememberNavController()
    val accounts by Engine.accounts.collectAsStateWithLifecycle()
    val settings by Engine.settings.collectAsStateWithLifecycle()
    val callState by Engine.call.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val start = remember {
        if (accounts.isNotEmpty() && settings.acceptedTerms) "main" else "login"
    }

    LaunchedEffect(accounts.isNotEmpty()) {
        if (accounts.isNotEmpty()) SyncService.start(context)
    }

    LaunchedEffect(Unit) {
        NotificationRouter.convId.collect { id ->
            if (!id.isNullOrEmpty()) {
                NotificationRouter.convId.value = null
                if (accounts.isNotEmpty()) {
                    Engine.openConversation(id)
                    nav.navigate("chat/${android.net.Uri.encode(id)}")
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = start) {
            composable("login") {
                LoginScreen(
                    onLoggedIn = {
                        nav.navigate("main") {
                            popUpTo("login") { inclusive = true }
                        }
                    },
                    onOpenTerms = { nav.navigate("terms") },
                    onOpenPrivacy = { nav.navigate("privacy") }
                )
            }
            composable("main") { MainShell(nav) }
            composable("chat/{convId}") { entry ->
                val convId = entry.arguments?.getString("convId").orEmpty()
                ConversationScreen(nav, convId)
            }
            composable("settings") { SettingsScreen(nav) }
            composable("chatSettings/{convId}") { entry ->
                ChatSettingsScreen(nav, entry.arguments?.getString("convId").orEmpty())
            }
            composable("editProfile") { EditProfileScreen(nav) }
            composable("user/{userId}?name={name}") { entry ->
                UserProfileScreen(
                    nav,
                    entry.arguments?.getString("userId").orEmpty(),
                    entry.arguments?.getString("name").orEmpty()
                )
            }
            composable("createGroup") { CreateGroupScreen(nav) }
            composable("joinGroup") { JoinGroupScreen(nav) }
            composable("groupInfo/{convId}") { entry ->
                GroupInfoScreen(nav, entry.arguments?.getString("convId").orEmpty())
            }
            composable("postMoment") { MomentPostScreen(nav) }
            composable("accounts") { AccountsScreen(nav) }
            composable("about") { AboutScreen(nav) }
            composable("terms") { TextDocScreen(nav, "用户协议", TERMS) }
            composable("privacy") { TextDocScreen(nav, "隐私政策", PRIVACY) }
            composable("media/{path}") { entry ->
                MediaViewerScreen(nav, android.net.Uri.decode(entry.arguments?.getString("path").orEmpty()))
            }
        }

        CallOverlay()
    }
}

@Composable
private fun MainShell(nav: NavHostController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val conversations by Engine.conversations.collectAsStateWithLifecycle()
    val conn by Engine.connection.collectAsStateWithLifecycle()
    val unread = conversations.sumOf { it.unread }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = {
                        BadgedBox(badge = { UnreadBadge(unread) }) {
                            Icon(
                                if (tab == 0) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null
                            )
                        }
                    },
                    label = { Text("消息") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(if (tab == 1) Icons.Filled.People else Icons.Outlined.PeopleOutline, contentDescription = null) },
                    label = { Text("联系人") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(if (tab == 2) Icons.Filled.Explore else Icons.Outlined.Explore, contentDescription = null) },
                    label = { Text("发现") }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(if (tab == 3) Icons.Filled.Person else Icons.Outlined.PersonOutline, contentDescription = null) },
                    label = { Text("我的") }
                )
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            AnimatedVisibility(visible = conn != ConnState.CONNECTED) {
                ConnectionBanner(conn)
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> ChatListScreen(nav)
                    1 -> ContactsScreen(nav)
                    2 -> MomentsScreen(nav)
                    else -> MeScreen(nav)
                }
            }
        }
    }
}

@Composable
private fun ConnectionBanner(state: ConnState) {
    val (text, color) = when (state) {
        ConnState.CONNECTING -> "正在连接服务器…" to Color(0xFFFFA726)
        ConnState.RECONNECTING -> "网络中断，正在自动重连…" to Color(0xFFFFA726)
        ConnState.ERROR -> "连接失败，点击重试" to MaterialTheme.colorScheme.error
        ConnState.DISCONNECTED -> "已断开连接，点击重连" to MaterialTheme.colorScheme.onSurfaceVariant
        else -> return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.12f))
            .clickable { Engine.reconnect() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
        Spacer(Modifier.weight(1f))
        Text("重连", style = MaterialTheme.typography.labelSmall, color = color)
    }
}

val TERMS = """
星语用户协议

一、服务说明
星语是一款基于 Matrix 与 XMPP 开放协议的即时通讯客户端。应用本身不提供服务器，聊天数据经由你选择并登录的第三方服务器传输与存储。请遵守所选服务器及其所在地区的法律法规与社区规范。

二、账号与安全
你的账号由所选服务器签发，密码仅保存在本机用于自动登录，不会上传到任何第三方。请妥善保管账号密码，因密码泄露造成的损失由用户自行承担。

三、使用规范
你承诺不利用本应用从事任何违法活动，不发送法律法规禁止的内容，不骚扰、诈骗、传播恶意软件或侵犯他人合法权益。对于违规内容，服务器管理员有权进行处理。

四、内容与责任
你对通过本应用发送的内容负责。应用按"现状"提供，不对第三方服务器的可用性、稳定性、数据持久性作出承诺。

五、协议变更
我们可能不时更新本协议，更新后会在应用内展示。继续使用即视为接受更新后的条款。

六、联系我们
开发者：罗根
""".trimIndent()

val PRIVACY = """
星语隐私政策

一、我们收集什么
星语不设自有服务器、不接入统计 SDK、不收集设备标识。本地仅保存：你登录的账号信息（服务器、用户名、令牌或密码）、聊天记录缓存、好友与动态缓存、应用设置。

二、数据存放在哪里
上述数据全部保存在你手机的应用私有目录内（/data/data/com.luogen.xingyu）。卸载应用即随之删除。聊天内容会经你选择的 Matrix/XMPP 服务器转发，其存储策略由该服务器决定。

三、权限说明
- 网络：连接聊天服务器
- 麦克风：录制语音消息与语音通话
- 相机：拍摄照片、视频通话
- 存储/媒体：选择并发送图片、视频、文件，保存图片到相册
- 通知：接收新消息提醒；前台服务用于保持长连接
- 位置（可选）：发送位置消息，仅在你主动点击时读取
- 开机自启：重启后恢复消息接收

四、第三方
应用使用 Matrix 客户端-服务器 API 与 XMPP 协议与服务器通信。服务器运营方可能是第三方，请阅读其隐私政策。

五、你的权利
你可以随时在设置中清除缓存、删除聊天记录、退出或删除账号。删除账号会清除本机所有相关数据。

六、联系方式
开发者：罗根
""".trimIndent()