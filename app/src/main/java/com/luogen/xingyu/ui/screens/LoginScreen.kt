package com.luogen.xingyu.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.core.ServerPreset
import com.luogen.xingyu.core.Servers
import com.luogen.xingyu.data.Protocol
import com.luogen.xingyu.notify.SyncService
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.theme.Brand
import com.luogen.xingyu.ui.theme.BrandDeep
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by Engine.settings.collectAsStateWithLifecycle()
    val accounts by Engine.accounts.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var protocol by remember { mutableStateOf(Protocol.MATRIX) }
    var preset by remember { mutableStateOf<ServerPreset?>(Servers.matrix.first()) }
    var customServer by remember { mutableStateOf("") }
    var useCustom by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var agree by remember { mutableStateOf(settings.acceptedTerms) }
    var showServerSheet by remember { mutableStateOf(false) }
    var showAccounts by remember { mutableStateOf(accounts.isNotEmpty()) }

    val list = if (protocol == Protocol.MATRIX) Servers.matrix else Servers.xmpp

    LaunchedEffect(protocol) {
        preset = list.firstOrNull()
        useCustom = false
    }

    fun submit() {
        error = ""
        if (!agree) {
            error = "请先阅读并同意用户协议与隐私政策"
            return
        }
        val server = if (useCustom) customServer.trim() else (preset?.address ?: "")
        if (server.isEmpty() || username.isBlank() || password.isBlank()) {
            error = "请填写服务器、账号与密码"
            return
        }
        if (register && displayName.isBlank()) {
            error = "请填写昵称"
            return
        }
        busy = true
        scope.launch {
            runCatching {
                Engine.updateSettings { s -> s.copy(acceptedTerms = true) }
                Engine.login(protocol, server, username.trim(), password, register, displayName.trim())
            }.onSuccess {
                SyncService.start(context)
                onLoggedIn()
            }.onFailure {
                error = it.message ?: "登录失败，请检查服务器与账号信息"
            }
            busy = false
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            Spacer(Modifier.height(52.dp))
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(Brand, BrandDeep))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Forum, contentDescription = null, tint = Color.White, modifier = Modifier.size(38.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("星语", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(
                "Matrix + XMPP 双协议聊天 · 由罗根打造",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(22.dp))

            if (accounts.isNotEmpty() && showAccounts) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(
                            "快捷登录",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp)
                        )
                        accounts.forEach { acc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        Engine.switchAccount(acc.id)
                                        SyncService.start(context)
                                        onLoggedIn()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(acc.displayName.ifEmpty { acc.username }, acc.avatarUrl, 42.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        acc.displayName.ifEmpty { acc.username },
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        acc.userId,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    if (acc.protocol == Protocol.MATRIX) "Matrix" else "XMPP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Brand
                                )
                            }
                        }
                        TextButton(
                            onClick = { showAccounts = false },
                            modifier = Modifier.padding(start = 8.dp)
                        ) { Text("使用其他账号") }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }

            ProtocolSwitch(protocol) { protocol = it }

            Spacer(Modifier.height(16.dp))

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showServerSheet = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Dns, contentDescription = null, tint = Brand, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (useCustom) "自定义服务器" else (preset?.name ?: "选择服务器"),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            if (useCustom) customServer.ifEmpty { "填写服务器地址" } else (preset?.note ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text("切换", style = MaterialTheme.typography.labelLarge, color = Brand)
                }
            }

            if (useCustom) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = customServer,
                    onValueChange = { customServer = it },
                    label = { Text(if (protocol == Protocol.MATRIX) "服务器地址，如 https://matrix.example.org" else "服务器域名，如 example.org") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(if (protocol == Protocol.MATRIX) "用户名（不含 @）" else "用户名 / JID") },
                leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("密码") },
                leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null
                        )
                    }
                },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            if (register) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("昵称") },
                    leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }

            if (error.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { submit() },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (register) "正在注册…" else "正在登录…")
                } else {
                    Text(if (register) "注册并登录" else "登录", fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { register = !register; error = "" }) {
                    Text(if (register) "已有账号，去登录" else "没有账号？注册一个")
                }
                val web = if (register) preset?.webRegister else preset?.webLogin
                if (!useCustom && !web.isNullOrEmpty()) {
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web))) }
                    }) { Text("网页${if (register) "注册" else "登录"}") }
                }
            }

            if (!useCustom && preset?.registrationHint?.isNotEmpty() == true) {
                Text(
                    preset?.registrationHint.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = agree, onCheckedChange = { agree = it })
                Text("我已阅读并同意", style = MaterialTheme.typography.bodySmall)
                Text(
                    "《用户协议》",
                    style = MaterialTheme.typography.bodySmall,
                    color = Brand,
                    modifier = Modifier.clickable { onOpenTerms() }
                )
                Text("和", style = MaterialTheme.typography.bodySmall)
                Text(
                    "《隐私政策》",
                    style = MaterialTheme.typography.bodySmall,
                    color = Brand,
                    modifier = Modifier.clickable { onOpenPrivacy() }
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "提示：公共服务器的人机验证、邮箱验证可能需要在网页完成；完成后回到这里用同一账号登录即可。消息经所选服务器转发，应用不收集你的聊天内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
            Spacer(Modifier.height(40.dp))
        }
    }

    if (showServerSheet) {
        ModalBottomSheet(onDismissRequest = { showServerSheet = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    if (protocol == Protocol.MATRIX) "选择 Matrix 服务器" else "选择 XMPP 服务器",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                list.forEach { p ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                preset = p
                                useCustom = false
                                showServerSheet = false
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Brand.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(p.name.take(1).uppercase(), color = Brand, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when (p.region) {
                                        "cn" -> "中国"
                                        "eu" -> "欧洲"
                                        "asia" -> "亚洲"
                                        else -> "全球"
                                    },
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                p.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (preset?.address == p.address && !useCustom) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Brand)
                        }
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            useCustom = true
                            showServerSheet = false
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = Brand)
                    Spacer(Modifier.width(12.dp))
                    Text("使用自定义服务器", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun ProtocolSwitch(current: Protocol, onChange: (Protocol) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp)
    ) {
        listOf(Protocol.MATRIX to "Matrix", Protocol.XMPP to "XMPP").forEach { (p, label) ->
            val selected = current == p
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onChange(p) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) Brand else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                    Text(
                        if (p == Protocol.MATRIX) "功能全 · 生态成熟" else "轻量 · 去中心化",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}