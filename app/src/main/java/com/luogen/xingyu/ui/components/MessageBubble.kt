package com.luogen.xingyu.ui.components

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.Conversation
import com.luogen.xingyu.data.Message
import com.luogen.xingyu.data.MsgState
import com.luogen.xingyu.data.MsgType
import com.luogen.xingyu.ui.theme.Brand
import com.luogen.xingyu.util.Files
import kotlinx.coroutines.launch
import java.io.File

private val myBubble = Color(0xFF5B6CFF)
private val otherBubbleLight = Color(0xFFFFFFFF)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageItem(
    msg: Message,
    conv: Conversation?,
    myId: String,
    onLongPress: () -> Unit,
    onMediaClick: (Message) -> Unit,
    onFileOpen: (Message) -> Unit,
    onAvatarClick: (String) -> Unit,
    onReplyClick: (String) -> Unit,
    onResend: () -> Unit
) {
    if (msg.deleted) return
    val mine = msg.mine
    val isGroup = conv?.isGroup == true
    val shapeStyle = conv?.bubble ?: 0
    val bubbleShape = when (shapeStyle) {
        1 -> RoundedCornerShape(22.dp)
        2 -> RoundedCornerShape(6.dp)
        else -> RoundedCornerShape(
            topStart = 18.dp, topEnd = 18.dp,
            bottomStart = if (mine) 18.dp else 6.dp,
            bottomEnd = if (mine) 6.dp else 18.dp
        )
    }
    val container = if (mine) myBubble else MaterialTheme.colorScheme.surface
    val contentColor = if (mine) Color.White else MaterialTheme.colorScheme.onSurface

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        if (isGroup && !mine) {
            Text(
                msg.senderName.ifEmpty { msg.senderId.substringBefore("@") },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 44.dp, bottom = 2.dp)
            )
        }
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!mine) {
                Avatar(
                    name = msg.senderName.ifEmpty { msg.senderId },
                    url = conv?.takeIf { !it.isGroup }?.avatar.orEmpty(),
                    size = 34.dp,
                    onClick = { onAvatarClick(msg.senderId) }
                )
                Spacer(Modifier.width(8.dp))
            }
            Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (msg.replyToId.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .padding(bottom = 3.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f))
                            .clickable { onReplyClick(msg.replyToId) }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .widthIn(max = 240.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Brand)
                        )
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text(
                                msg.replyToSender.ifEmpty { "回复" },
                                fontSize = 10.sp,
                                color = Brand,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                msg.replyToBody.ifEmpty { "查看原消息" },
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .clip(bubbleShape)
                        .background(container)
                        .combinedClickable(onClick = {}, onLongClick = onLongPress)
                ) {
                    if (msg.redacted) {
                        Text(
                            "此消息已撤回",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.6f)
                        )
                    } else {
                        MessageContent(
                            msg = msg,
                            contentColor = contentColor,
                            mine = mine,
                            onMediaClick = onMediaClick,
                            onFileOpen = onFileOpen,
                            onResend = onResend
                        )
                    }
                }

                if (msg.reactions.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        msg.reactions.entries.take(6).forEach { (emoji, users) ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(emoji, fontSize = 11.sp)
                                if (users.isNotEmpty()) {
                                    Spacer(Modifier.width(2.dp))
                                    Text("${users.size}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (msg.edited) {
                        Text("已编辑 ", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                    }
                    Text(
                        Files.formatTime(msg.ts),
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    if (mine) {
                        Spacer(Modifier.width(3.dp))
                        when (msg.state) {
                            MsgState.SENDING -> Icon(
                                Icons.Outlined.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                            MsgState.SENT -> Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                            MsgState.DELIVERED -> Icon(
                                Icons.Filled.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                            MsgState.READ -> Icon(
                                Icons.Filled.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = Brand
                            )
                            MsgState.FAILED -> Icon(
                                Icons.Filled.ErrorOutline,
                                contentDescription = "发送失败，点击重试",
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { onResend() },
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            if (mine) Spacer(Modifier.width(4.dp))
        }
    }
}

@Composable
private fun MessageContent(
    msg: Message,
    contentColor: Color,
    mine: Boolean,
    onMediaClick: (Message) -> Unit,
    onFileOpen: (Message) -> Unit,
    onResend: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when (msg.type) {
        MsgType.TEXT -> {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                Text(
                    msg.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = contentColor
                )
                if (msg.mentions.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        msg.mentions.joinToString(" ") { "@${it.substringBefore("@")}" },
                        fontSize = 10.sp,
                        color = contentColor.copy(alpha = 0.7f)
                    )
                }
            }
        }
        MsgType.STICKER -> {
            val model = msg.localPath.ifEmpty { Engine.backend?.resolveMediaUrl(msg.mediaUrl) ?: msg.mediaUrl }
            AsyncImage(
                model = if (model.startsWith("/")) File(model) else model,
                contentDescription = null,
                modifier = Modifier
                    .size(120.dp)
                    .clickable { onMediaClick(msg) },
                contentScale = ContentScale.Fit
            )
        }
        MsgType.IMAGE -> {
            val path = msg.localPath.ifEmpty { Engine.backend?.resolveMediaUrl(msg.mediaUrl) ?: msg.mediaUrl }
            Box(
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .heightIn(min = 90.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onMediaClick(msg) }
            ) {
                AsyncImage(
                    model = if (path.startsWith("/")) File(path) else path,
                    contentDescription = "图片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 90.dp, max = 300.dp)
                )
                if (msg.uploadProgress in 0f..0.99f) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { msg.uploadProgress },
                            modifier = Modifier.size(34.dp),
                            color = Color.White,
                            strokeWidth = 3.dp
                        )
                    }
                }
            }
            if (msg.body.isNotEmpty()) {
                Text(
                    msg.body,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor
                )
            }
        }
        MsgType.VIDEO -> {
            val path = msg.localPath.ifEmpty { Engine.backend?.resolveMediaUrl(msg.mediaUrl) ?: msg.mediaUrl }
            Box(
                modifier = Modifier
                    .width(220.dp)
                    .height(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF2B2F3A), Color(0xFF14161C))))
                    .clickable { onMediaClick(msg) },
                contentAlignment = Alignment.Center
            ) {
                if (path.startsWith("/") && File(path).exists()) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoPath(path)
                                setOnPreparedListener { it.isLooping = true; it.setVolume(0f, 0f); start() }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        if (msg.durationMs > 0) Files.formatTime(msg.durationMs) else "视频",
                        color = Color.White,
                        fontSize = 10.sp
                    )
                }
            }
        }
        MsgType.AUDIO -> AudioBubble(msg, contentColor, mine)
        MsgType.FILE -> {
            Row(
                modifier = Modifier
                    .padding(12.dp)
                    .widthIn(max = 250.dp)
                    .clickable { onFileOpen(msg) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(contentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = contentColor)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        msg.fileName.ifEmpty { "文件" },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor
                    )
                    Text(
                        Files.formatSize(msg.fileSize),
                        fontSize = 10.sp,
                        color = contentColor.copy(alpha = 0.7f)
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (msg.uploadProgress in 0f..0.99f) {
                    CircularProgressIndicator(
                        progress = { msg.uploadProgress },
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                } else {
                    Icon(Icons.Outlined.Download, contentDescription = null, tint = contentColor.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                }
            }
        }
        MsgType.LOCATION -> {
            val parts = msg.mediaUrl.removePrefix("geo:").split(",")
            Column(
                modifier = Modifier
                    .width(220.dp)
                    .clickable {
                        runCatching {
                            val uri = Uri.parse("geo:${parts.getOrNull(0)},${parts.getOrNull(1)}?q=${Uri.encode(msg.body)}")
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .background(Brush.linearGradient(listOf(Color(0xFF7BC6FF), Color(0xFF3B82F6))))
                        .padding(10.dp)
                ) {
                    Icon(Icons.Filled.Place, contentDescription = null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(30.dp))
                }
                Column(Modifier.padding(10.dp)) {
                    Text(msg.body, style = MaterialTheme.typography.bodyMedium, color = contentColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("点击查看地图", fontSize = 10.sp, color = contentColor.copy(alpha = 0.7f))
                }
            }
        }
        MsgType.CARD -> {
            val parts = msg.mediaUrl.split("|")
            Row(
                modifier = Modifier
                    .padding(12.dp)
                    .widthIn(max = 230.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(parts.getOrNull(1) ?: msg.body, parts.getOrNull(2).orEmpty(), 42.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(msg.body, style = MaterialTheme.typography.bodyMedium, color = contentColor)
                    Text("个人名片", fontSize = 10.sp, color = contentColor.copy(alpha = 0.7f))
                }
            }
        }
        MsgType.CALL -> {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (msg.callVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    msg.callInfo.ifEmpty { msg.body },
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor
                )
            }
        }
        MsgType.SYSTEM -> {
            Text(
                msg.body,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
private fun AudioBubble(msg: Message, contentColor: Color, mine: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { player?.release() }
            player = null
        }
    }

    fun start(file: File) {
        runCatching {
            player?.release()
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.setOnCompletionListener { playing = false; progress = 0f }
            mp.start()
            player = mp
            playing = true
            val dur = mp.duration.coerceAtLeast(1)
            scope.launch {
                while (playing && mp.isPlaying) {
                    progress = mp.currentPosition.toFloat() / dur
                    kotlinx.coroutines.delay(120)
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .widthIn(min = 120.dp, max = 210.dp)
            .clickable {
                if (playing) {
                    runCatching { player?.pause() }
                    playing = false
                    return@clickable
                }
                val local = msg.localPath
                if (local.isNotEmpty() && File(local).exists()) {
                    start(File(local))
                } else {
                    scope.launch {
                        val f = Engine.downloadMedia(msg.convId, msg)
                        if (f != null) start(f)
                    }
                }
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(contentColor.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(18) { i ->
                    val active = progress * 18 > i
                    Box(
                        Modifier
                            .width(2.5.dp)
                            .height((6 + (i * 7 % 12)).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(contentColor.copy(alpha = if (active) 0.95f else 0.4f))
                    )
                }
            }
            Text(
                if (msg.durationMs > 0) Files.formatTime(msg.durationMs) else "语音",
                fontSize = 10.sp,
                color = contentColor.copy(alpha = 0.75f)
            )
        }
    }
}