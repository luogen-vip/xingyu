package com.luogen.xingyu.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luogen.xingyu.chat.Engine
import com.luogen.xingyu.ui.components.Avatar
import com.luogen.xingyu.ui.theme.Brand
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable
fun CallOverlay() {
    val state by Engine.call.state.collectAsStateWithLifecycle()
    if (!state.active) return
    val context = LocalContext.current
    var seconds by remember { mutableLongStateOf(0L) }
    var speaker by remember { mutableStateOf(state.speakerOn) }
    var muted by remember { mutableStateOf(state.muted) }
    var cameraOff by remember { mutableStateOf(state.cameraOff) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        val need = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            need += Manifest.permission.RECORD_AUDIO
        }
        if (state.video && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            need += Manifest.permission.CAMERA
        }
        if (need.isNotEmpty()) permLauncher.launch(need.toTypedArray())
    }

    LaunchedEffect(state.connected, state.startedAt) {
        while (state.active) {
            delay(500)
            seconds = if (state.startedAt > 0) (System.currentTimeMillis() - state.startedAt) / 1000 else 0
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF14161C), Color(0xFF232838))))
    ) {
        // 远端画面
        if (state.video) {
            val remotes = state.participants.filter { it.userId != state.selfId }
            if (remotes.size <= 1) {
                val remote = remotes.firstOrNull()
                if (remote != null) {
                    RemoteRenderer(remote.userId, Modifier.fillMaxSize())
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(top = 80.dp, bottom = 160.dp, start = 8.dp, end = 8.dp)
                ) {
                    remotes.chunked(2).forEach { pair ->
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { p ->
                                Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 3.dp)) {
                                    RemoteRenderer(
                                        p.userId,
                                        Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(14.dp))
                                    )
                                    Text(
                                        p.name,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.4f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // 本地小窗
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 60.dp, end = 16.dp)
                    .size(width = 108.dp, height = 150.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
            ) {
                if (!cameraOff && Engine.call.eglBase != null) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceViewRenderer(ctx).apply {
                                init(Engine.call.eglBase?.eglBaseContext, null)
                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                setEnableHardwareScaler(true)
                                setMirror(true)
                                Engine.call.attachLocalRenderer(this)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.VideocamOff, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 70.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!state.video) {
                Avatar(state.convName.ifEmpty { "通话" }, "", 92.dp)
                Spacer(Modifier.height(16.dp))
            }
            Text(
                state.convName.ifEmpty { "通话" },
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    state.incoming && !state.connected -> if (state.video) "邀请你视频通话…" else "邀请你语音通话…"
                    state.connected -> Engine.call.formatDuration(seconds * 1000)
                    state.connecting -> "正在接通…"
                    else -> "正在呼叫…"
                },
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 14.sp
            )
            if (state.participants.size > 1) {
                Spacer(Modifier.height(8.dp))
                Text(
                    state.participants.joinToString("、") { it.name }.take(60),
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state.error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(state.error, color = Color(0xFFFF8A8A), fontSize = 12.sp)
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.incoming && !state.connected) {
                CallControl(Icons.Filled.CallEnd, "拒绝", Color(0xFFFF4D4F)) { Engine.call.decline() }
                CallControl(Icons.Filled.Call, "接听", Color(0xFF3DBE6B)) { Engine.call.answer() }
            } else {
                CallControl(
                    if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                    if (muted) "取消静音" else "静音",
                    if (muted) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.18f)
                ) { muted = Engine.call.toggleMute() }
                if (state.video) {
                    CallControl(
                        if (cameraOff) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                        if (cameraOff) "打开相机" else "关闭相机",
                        if (cameraOff) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.18f)
                    ) { cameraOff = Engine.call.toggleCamera() }
                    CallControl(Icons.Filled.Cameraswitch, "切换", Color.White.copy(alpha = 0.18f)) {
                        Engine.call.switchCamera()
                    }
                }
                CallControl(
                    if (speaker) Icons.Filled.VolumeUp else Icons.Filled.VolumeDown,
                    if (speaker) "听筒" else "免提",
                    if (speaker) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.18f)
                ) { speaker = Engine.call.toggleSpeaker() }
                CallControl(Icons.Filled.CallEnd, "挂断", Color(0xFFFF4D4F)) { Engine.call.hangup() }
            }
        }
    }
}

@Composable
private fun RemoteRenderer(userId: String, modifier: Modifier) {
    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(Engine.call.eglBase?.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                Engine.call.attachRemoteRenderer(userId, this)
            }
        },
        modifier = modifier
    )
}

@Composable
private fun CallControl(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    background: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(background),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = onClick) {
                Icon(icon, contentDescription = label, tint = Color.White)
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
    }
}