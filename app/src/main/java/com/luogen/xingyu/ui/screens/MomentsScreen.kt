package com.luogen.xingyu.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.data.Moment
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.components.EmptyState
import com.luogen.xingyu.ui.theme.Brand
import com.luogen.xingyu.util.Files
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MomentsScreen(nav: NavHostController) {
    val moments by Engine.moments.collectAsStateWithLifecycle()
    val account by Engine.activeAccount.collectAsStateWithLifecycle()
    var commentFor by remember { mutableStateOf<Moment?>(null) }
    var commentText by remember { mutableStateOf("") }
    var deleteFor by remember { mutableStateOf<Moment?>(null) }
    var menuFor by remember { mutableStateOf<Moment?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(Brush.linearGradient(listOf(Brand, Color(0xFF8C97FF))))
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            "动态",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Avatar(
                            account?.displayName?.ifEmpty { account?.username.orEmpty() } ?: "我",
                            account?.avatarUrl.orEmpty(),
                            56.dp
                        )
                    }
                }
            }
            if (moments.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Outlined.PhotoLibrary,
                        "还没有动态",
                        "点右下角按钮发布第一条动态，好友都能看到"
                    )
                }
            } else {
                items(moments, key = { it.id }) { m ->
                    MomentCard(
                        moment = m,
                        myId = account?.userId.orEmpty(),
                        onLike = { Engine.likeMoment(m) },
                        onComment = { commentFor = m },
                        onDelete = { deleteFor = m },
                        onMenu = { menuFor = m },
                        onAvatar = {
                            nav.navigate("user/${Uri.encode(m.authorId)}?name=${Uri.encode(m.authorName)}")
                        },
                        onImage = { url ->
                            nav.navigate("media/${Uri.encode(url)}")
                        }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }

        FloatingActionButton(
            onClick = { nav.navigate("postMoment") },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            containerColor = Brand,
            contentColor = Color.White
        ) {
            Icon(Icons.Filled.Edit, contentDescription = "发布动态")
        }
    }

    if (commentFor != null) {
        AlertDialog(
            onDismissRequest = { commentFor = null },
            title = { Text("评论") },
            text = {
                OutlinedTextField(
                    value = commentText,
                    onValueChange = { commentText = it },
                    placeholder = { Text("说点什么…") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val m = commentFor
                    if (m != null && commentText.isNotBlank()) Engine.commentMoment(m, commentText.trim())
                    commentText = ""
                    commentFor = null
                }) { Text("发送") }
            },
            dismissButton = { TextButton(onClick = { commentFor = null; commentText = "" }) { Text("取消") } }
        )
    }

    deleteFor?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("删除动态") },
            text = { Text("删除后不可恢复，确定删除这条动态？") },
            confirmButton = {
                TextButton(onClick = { Engine.deleteMoment(m); deleteFor = null }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("取消") } }
        )
    }

    menuFor?.let { m ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { deleteFor = m; menuFor = null }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(12.dp))
                    Text("删除动态", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun MomentCard(
    moment: Moment,
    myId: String,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onDelete: () -> Unit,
    onMenu: () -> Unit,
    onAvatar: () -> Unit,
    onImage: (String) -> Unit
) {
    val liked = moment.likes.contains(myId)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Avatar(moment.authorName, moment.authorAvatar, 42.dp, onClick = onAvatar)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(moment.authorName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (moment.text.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(moment.text, style = MaterialTheme.typography.bodyLarge)
                }
                if (moment.images.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val urls = moment.images.map { if (it.startsWith("http")) it else (Engine.backend?.resolveMediaUrl(it) ?: it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        urls.take(3).forEach { url ->
                            AsyncImage(
                                model = if (url.startsWith("/")) File(url) else url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .size(if (urls.size == 1) 200.dp else 96.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onImage(url) }
                            )
                        }
                    }
                }
                if (moment.video.isNotEmpty()) {
                    val url = if (moment.video.startsWith("http")) Engine.backend?.resolveMediaUrl(moment.video) ?: moment.video else moment.video
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF23262F))
                            .clickable { onImage(url) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        Files.relativeTime(moment.ts),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    if (moment.mine) {
                        Text(
                            "删除",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onDelete)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    } else {
                        IconButton(onClick = onMenu, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.MoreHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onLike() }
                    ) {
                        Icon(
                            if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "赞",
                            tint = if (liked) Color(0xFFFF4D6D) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            if (moment.likes.isEmpty()) "赞" else moment.likes.size.toString(),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onComment() }
                    ) {
                        Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = "评论", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(3.dp))
                        Text(
                            if (moment.comments.isEmpty()) "评论" else moment.comments.size.toString(),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (moment.likes.isNotEmpty() || moment.comments.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(8.dp)
                    ) {
                        if (moment.likes.isNotEmpty()) {
                            Text(
                                "❤️ " + moment.likes.joinToString("、") { it.substringBefore("@") },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        moment.comments.forEach { c ->
                            Row(Modifier.padding(top = 2.dp)) {
                                Text(
                                    "${c.authorName}：",
                                    fontSize = 11.sp,
                                    color = Brand,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(c.text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MomentPostScreen(nav: NavHostController) {
    var text by remember { mutableStateOf("") }
    var images by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var video by remember { mutableStateOf<Uri?>(null) }
    var visibility by remember { mutableStateOf("friends") }
    var publishing by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9)) { uris ->
        images = (images + uris).take(9)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) video = uri
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("发布动态") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        enabled = !publishing && (text.isNotBlank() || images.isNotEmpty() || video != null),
                        onClick = {
                            publishing = true
                            Engine.postMoment(text.trim(), images, video, visibility, emptyList())
                            nav.popBackStack()
                        }
                    ) { Text(if (publishing) "发布中…" else "发布", color = Brand) }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("这一刻的想法…") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp),
                maxLines = 8
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                images.forEach { uri ->
                    Box {
                        AsyncImage(
                            model = uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                                .clickable { images = images - uri },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                }
                if (images.size < 9 && video == null) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "添加图片", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (video != null) {
                Row(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = null, tint = Brand)
                    Spacer(Modifier.width(8.dp))
                    Text("已选择视频", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { video = null }) { Text("移除") }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("图片")
                }
                OutlinedButton(onClick = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }) {
                    Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("视频")
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("谁可以看", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "public" to "公开",
                    "friends" to "好友",
                    "private" to "仅自己"
                ).forEach { (v, label) ->
                    FilterChip(
                        selected = visibility == v,
                        onClick = { visibility = v },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}