package vn.tung.giasu

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var camera: CameraHelper
    private lateinit var speaker: Speaker
    private lateinit var session: TutorSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        prefs = Prefs(this)
        camera = CameraHelper(this, this)
        speaker = Speaker(this)
        session = TutorSession(this, prefs, camera, speaker, lifecycleScope)

        setContent {
            MaterialTheme {
                AppScreen(session, camera, prefs, ::setBlackMode)
            }
        }
    }

    /** Màn hình đen: độ sáng thấp nhất + ẩn thanh hệ thống. Màn OLED gần như không tốn điện. */
    private fun setBlackMode(on: Boolean) {
        val lp = window.attributes
        lp.screenBrightness = if (on) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStop() {
        // Bấm nút nguồn / thoát app thì dừng buổi học (Android không cho nghe ngầm ổn định)
        session.stop()
        super.onStop()
    }

    override fun onDestroy() {
        session.destroy()
        speaker.shutdown()
        super.onDestroy()
    }
}

@Composable
fun AppScreen(
    session: TutorSession,
    camera: CameraHelper,
    prefs: Prefs,
    onBlack: (Boolean) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val perms = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    var hasPerms by remember {
        mutableStateOf(perms.all {
            ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
        })
    }
    var black by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(prefs.apiKey.isBlank()) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        hasPerms = res.values.all { it }
        if (hasPerms) camera.bind()
    }

    LaunchedEffect(Unit) {
        if (hasPerms) camera.bind() else launcher.launch(perms)
    }
    LaunchedEffect(black) { onBlack(black) }

    if (black) {
        BackHandler { black = false }
        BlackScreen(session.phase) { black = false }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(12.dp)
    ) {
        Text(statusText(session.phase), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        session.lastError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        Spacer(Modifier.height(8.dp))

        Box(
            Modifier
                .fillMaxWidth()
                .weight(0.45f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (hasPerms) {
                AndroidView(
                    factory = { c -> PreviewView(c).also { camera.attachPreview(it) } },
                    onRelease = { camera.attachPreview(null) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("Cần quyền Camera và Micro", color = Color.White)
            }
        }

        Spacer(Modifier.height(8.dp))
        val listState = rememberLazyListState()
        LaunchedEffect(session.lines.size) {
            if (session.lines.isNotEmpty()) listState.animateScrollToItem(session.lines.size - 1)
        }
        LazyColumn(
            Modifier
                .weight(0.55f)
                .fillMaxWidth(),
            state = listState,
        ) {
            items(session.lines) { line ->
                Text(
                    "${line.who}: ${line.text}",
                    modifier = Modifier.padding(vertical = 3.dp),
                    fontWeight = if (line.who == "Con") FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }

        Text("Ảnh đã chụp: ${session.photoCount}", fontSize = 12.sp, color = Color.Gray)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (session.phase == Phase.IDLE) session.start() else session.stop() },
                enabled = hasPerms,
            ) { Text(if (session.phase == Phase.IDLE) "Bắt đầu" else "Dừng") }
            OutlinedButton(onClick = { black = true }) { Text("Màn hình đen") }
            OutlinedButton(onClick = { showSettings = true }) { Text("Cài đặt") }
        }
    }

    if (showSettings) SettingsDialog(prefs) { showSettings = false }
}

@Composable
private fun BlackScreen(phase: Phase, onExit: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onExit() }) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Chữ rất tối để biết app còn chạy; chạm 2 lần để thoát
        Text(
            "${statusText(phase)} · chạm 2 lần để thoát",
            color = Color(0xFF1E1E1E),
            fontSize = 11.sp,
            modifier = Modifier.padding(24.dp),
        )
    }
}

private fun statusText(p: Phase) = when (p) {
    Phase.IDLE -> "Đang dừng"
    Phase.LISTENING -> "Đang nghe…"
    Phase.THINKING -> "Đang nghĩ…"
    Phase.SPEAKING -> "Đang nói…"
}

@Composable
private fun SettingsDialog(prefs: Prefs, onClose: () -> Unit) {
    var key by remember { mutableStateOf(prefs.apiKey) }
    var name by remember { mutableStateOf(prefs.childName) }
    var model by remember { mutableStateOf(prefs.model) }
    var note by remember { mutableStateOf(prefs.note) }
    var mute by remember { mutableStateOf(prefs.muteBeep) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Cài đặt") },
        confirmButton = {
            TextButton(onClick = {
                prefs.apiKey = key
                prefs.childName = name
                prefs.model = model
                prefs.note = note
                prefs.muteBeep = mute
                onClose()
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Huỷ") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = key, onValueChange = { key = it },
                    label = { Text("Claude API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Tên của con (để Claude gọi)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Mô hình", fontWeight = FontWeight.SemiBold)
                ModelOption("Haiku: nhanh, rẻ (khuyên dùng)", model == Prefs.MODEL_FAST) { model = Prefs.MODEL_FAST }
                ModelOption("Sonnet: thông minh hơn, đắt hơn", model == Prefs.MODEL_SMART) { model = Prefs.MODEL_SMART }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("Ghi chú thêm cho Claude") },
                    placeholder = { Text("VD: tuần này con học bảng cộng có nhớ") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = mute, onCheckedChange = { mute = it })
                    Text("Tắt tiếng bíp khi nghe (giọng Claude phát theo âm lượng Báo thức)", fontSize = 13.sp)
                }
            }
        },
    )
}

@Composable
private fun ModelOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 14.sp)
    }
}
