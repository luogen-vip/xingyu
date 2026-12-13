package com.luogen.xingyu.ui.screens

import android.content.Intent
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.util.Files
import java.io.File

@Composable
fun MediaViewerScreen(nav: NavHostController, path: String) {
    val context = LocalContext.current
    var saved by remember { mutableStateOf("") }
    val lower = path.lowercase()
    val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".webm") ||
        lower.endsWith(".mkv") || lower.endsWith(".3gp") || lower.contains("video")
    val isImage = !isVideo && (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") ||
        lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".heic") || lower.contains("image"))
    val localFile = if (path.startsWith("/")) File(path) else null

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            isVideo -> {
                val model = if (localFile != null) localFile.absolutePath else path
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoPath(model)
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setOnPreparedListener { it.isLooping = false; start() }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.82f)
                        .align(Alignment.Center)
                )
            }
            isImage || localFile != null -> {
                AsyncImage(
                    model = localFile ?: path,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.85f)
                        .align(Alignment.Center)
                )
            }
            else -> {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("该文件无法预览", color = Color.White)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 44.dp, start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                runCatching {
                    val file = localFile ?: File(path)
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = if (isImage) "image/*" else "*/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "分享"))
                }
            }) {
                Icon(Icons.Filled.Share, contentDescription = "分享", tint = Color.White)
            }
            if (isImage && localFile != null && localFile.exists()) {
                IconButton(onClick = {
                    saved = if (Files.saveToGallery(context, localFile)) "已保存到相册" else "保存失败"
                }) {
                    Icon(Icons.Filled.Download, contentDescription = "保存", tint = Color.White)
                }
            }
        }

        if (saved.isNotEmpty()) {
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(20.dp),
                action = { TextButton(onClick = { saved = "" }) { Text("知道了") } }
            ) { Text(saved) }
        }

        if (isImage && localFile == null) {
            Text(
                "提示：长按图片可保存，需先下载到本地",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 40.dp)
            )
        }
    }
}