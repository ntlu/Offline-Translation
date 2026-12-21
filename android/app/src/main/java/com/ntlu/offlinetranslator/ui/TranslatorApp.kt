package com.ntlu.offlinetranslator.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.core.content.ContextCompat
import com.ntlu.offlinetranslator.model.DownloadStatus
import com.ntlu.offlinetranslator.model.Language
import com.ntlu.offlinetranslator.model.ModelInstallState

private val BgShell = Color(0xFF141417)
private val BgCard = Color(0xFF1C1C21)
private val BgInput = Color(0xFF232329)
private val BorderCol = Color(0xFF2C2C34)
private val TextMain = Color(0xFFF4F4F5)
private val TextMuted = Color(0xFFA1A1AA)
private val GreenAccent = Color(0xFF4ADE80)
private val GreenBg = Color(0x2922C55E)
private val BlueAccent = Color(0xFF7DD3FC)
private val BlueBg = Color(0x2938BDF8)
private val RedAccent = Color(0xFFEF4444)

@Composable
fun TranslatorApp(vm: TranslatorViewModel) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 1 && state.models.isEmpty() && !state.isLoadingManifest) {
            vm.loadManifest()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) vm.toggleRecording()
        else Toast.makeText(context, "Cần cấp quyền Micro để dùng tính năng giọng nói", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        containerColor = BgShell,
        topBar = { AppHeader() },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF101013), tonalElevation = 0.dp) {
                val tabs = listOf(
                    Triple("Translate", Icons.Default.Translate, 0),
                    Triple("Models", Icons.Default.CloudDownload, 1),
                    Triple("History", Icons.Default.History, 2),
                    Triple("Settings", Icons.Default.Settings, 3),
                )
                tabs.forEach { (label, icon, idx) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = Color.White,
                            unselectedIconColor = Color(0xFF8B8B96),
                            unselectedTextColor = Color(0xFF8B8B96),
                            indicatorColor = Color(0xFF23232B),
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (selectedTab) {
                0 -> TranslateScreen(
                    state = state,
                    vm = vm,
                    onMicClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) vm.toggleRecording()
                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("translation", state.outputText))
                        Toast.makeText(context, "Đã sao chép bản dịch", Toast.LENGTH_SHORT).show()
                    }
                )
                1 -> ModelsScreen(state = state, vm = vm)
                2 -> HistoryAndDictScreen(state = state, vm = vm)
                3 -> SettingsScreen(state = state, vm = vm)
            }
        }
    }
}

@Composable
private fun AppHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xFF16324F), Color(0xFF142840))))
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Translate, contentDescription = null, tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Translator", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Offline Translation", color = Color(0xFFB6C7DC), fontSize = 12.sp)
                }
            }
            Surface(
                color = Color(0x4016A34A),
                shape = CircleShape,
                border = BorderStroke(1.dp, Color(0x594ADE80))
            ) {
                Text(
                    "OFFLINE",
                    color = GreenAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Dịch thuật mọi lúc, mọi nơi – không cần Internet.", color = Color(0xFFC5D5E8), fontSize = 12.5.sp)
    }
}

@Composable
private fun TranslateScreen(
    state: UiState,
    vm: TranslatorViewModel,
    onMicClick: () -> Unit,
    onCopy: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("Ngôn ngữ dịch", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))

        // Hàng chọn ngôn ngữ với nút đảo chiều ở CHÍNH GIỮA
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LanguagePicker(
                label = "Ngôn ngữ nguồn",
                selected = state.srcLang,
                onSelect = vm::setSourceLang,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = vm::swapLanguages,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF23232B))
                    .border(1.dp, Color(0xFF383844), CircleShape)
            ) {
                Icon(Icons.Default.SwapHoriz, contentDescription = "Đảo ngôn ngữ", tint = TextMain)
            }
            LanguagePicker(
                label = "Ngôn ngữ đích",
                selected = state.tgtLang,
                onSelect = vm::setTargetLang,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(14.dp))

        // Card Input (tích hợp nút Mic ngay trong card)
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderCol),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Nội dung cần dịch", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    PillBadge("Input", Color(0xFF2C2C34), Color(0xFFD4D4D8))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.inputText,
                    onValueChange = vm::setInputText,
                    placeholder = { Text("Nhập hoặc bấm Mic để nói...", color = TextMuted) },
                    minLines = 3,
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BgInput,
                        unfocusedContainerColor = BgInput,
                        focusedBorderColor = Color(0xFF52525B),
                        unfocusedBorderColor = Color(0xFF33333D),
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.sttHint.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(state.sttHint, color = BlueAccent, fontSize = 11.5.sp)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${state.inputText.length} ký tự", color = TextMuted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = onMicClick,
                            color = if (state.isRecording) RedAccent.copy(alpha = 0.22f) else Color(0xFF23232B),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, if (state.isRecording) RedAccent else Color(0xFF383844))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (state.isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = "Mic",
                                    tint = if (state.isRecording) Color(0xFFFECACA) else TextMain,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    if (state.isRecording) "Dừng" else "Mic",
                                    color = if (state.isRecording) Color(0xFFFECACA) else TextMain,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        TextButton(onClick = { vm.speak(isTarget = false) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Đọc", color = TextMuted, fontSize = 12.5.sp)
                        }
                        TextButton(onClick = vm::clearInput, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Xóa", color = TextMuted, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Nút DỊCH trắng nổi bật
        Button(
            onClick = vm::translate,
            enabled = !state.isTranslating,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF4F4F5), contentColor = Color(0xFF09090B)),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (state.isTranslating) "ĐANG DỊCH..." else "DỊCH", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
        }

        Spacer(Modifier.height(12.dp))

        // Card Output nền đen tuyền
        Surface(
            color = BgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderCol),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Kết quả dịch", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    val (badgeText, badgeBg, badgeFg) = when (state.outputSource) {
                        "dictionary" -> Triple("Từ điển", GreenBg, GreenAccent)
                        "ai" -> Triple("AI Output", BlueBg, BlueAccent)
                        else -> Triple("Output", GreenBg, GreenAccent)
                    }
                    PillBadge(badgeText, badgeBg, badgeFg)
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 88.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(1.dp, Color(0xFF222228), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = state.outputText.ifBlank { "Bản dịch sẽ hiển thị ở đây..." },
                        color = if (state.outputText.isBlank()) TextMuted else Color.White,
                        fontSize = 16.sp,
                        lineHeight = 23.sp
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        state.outputMeta,
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onCopy,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color(0xFF353540)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextMain, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Copy", color = TextMain, fontSize = 12.5.sp)
                        }
                        Button(
                            onClick = { vm.speak(isTarget = true) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF4F4F5), contentColor = Color(0xFF09090B)),
                            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Loa đọc", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguagePicker(
    label: String,
    selected: Language,
    onSelect: (Language) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(label, color = TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Box {
            Surface(
                color = BgCard,
                shape = CircleShape,
                border = BorderStroke(1.dp, BorderCol),
                modifier = Modifier.fillMaxWidth().clickable { expanded = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${selected.flag} ${selected.displayName}",
                        color = TextMain,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = BgCard) {
                Language.entries.forEach { lang ->
                    DropdownMenuItem(
                        text = { Text("${lang.flag} ${lang.displayName}", color = TextMain) },
                        onClick = {
                            onSelect(lang)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelsScreen(state: UiState, vm: TranslatorViewModel) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Quản lý gói Model Offline", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Đã cài: ${"%.1f".format(state.totalInstalledMb)} MB trên thiết bị", color = TextMuted, fontSize = 12.sp)
            }
            OutlinedButton(onClick = vm::loadManifest, shape = CircleShape) {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = TextMain, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Tải lại", color = TextMain, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))

        if (state.isLoadingManifest) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GreenAccent)
            }
        } else if (state.manifestError != null) {
            Surface(color = BgCard, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Không tải được danh sách từ GitHub Releases", color = RedAccent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(state.manifestError, color = TextMuted, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.models, key = { it.info.id }) { item ->
                    ModelPackageCard(item, onDownload = { vm.downloadModel(item.info.id) }, onDelete = { vm.deleteModel(item.info.id) })
                }
            }
        }
    }
}

@Composable
private fun ModelPackageCard(item: ModelInstallState, onDownload: () -> Unit, onDelete: () -> Unit) {
    Surface(
        color = BgCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderCol),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.info.id, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        "${item.info.type.uppercase()} · ${item.info.languages.joinToString("/").uppercase()} · ${item.info.sizeMb} MB",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                when (item.status) {
                    DownloadStatus.INSTALLED -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillBadge("Đã cài", GreenBg, GreenAccent)
                            IconButton(onClick = onDelete) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa", tint = TextMuted)
                            }
                        }
                    }
                    DownloadStatus.DOWNLOADING, DownloadStatus.VERIFYING, DownloadStatus.EXTRACTING -> {
                        val stText = when (item.status) {
                            DownloadStatus.VERIFYING -> "Kiểm tra SHA..."
                            DownloadStatus.EXTRACTING -> "Giải nén..."
                            else -> "${(item.progress * 100).toInt()}%"
                        }
                        PillBadge(stText, BlueBg, BlueAccent)
                    }
                    else -> {
                        Button(
                            onClick = onDownload,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF4F4F5), contentColor = Color(0xFF09090B)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Tải về", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.VERIFYING || item.status == DownloadStatus.EXTRACTING) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { item.progress },
                    color = GreenAccent,
                    trackColor = Color(0xFF2C2C34),
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                )
            }
            if (item.errorMessage != null) {
                Spacer(Modifier.height(6.dp))
                Text(item.errorMessage, color = RedAccent, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun HistoryAndDictScreen(state: UiState, vm: TranslatorViewModel) {
    var vi by remember { mutableStateOf("") }
    var km by remember { mutableStateOf("") }
    var en by remember { mutableStateOf("") }
    var zh by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Từ điển SQLite Offline", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Surface(color = BgCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderCol)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = vi, onValueChange = { vi = it }, label = { Text("Tiếng Việt") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = km, onValueChange = { km = it }, label = { Text("ភាសាខ្មែរ (Khmer)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = en, onValueChange = { en = it }, label = { Text("English") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = zh, onValueChange = { zh = it }, label = { Text("中文") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Button(
                        onClick = {
                            vm.addDictionaryEntry(vi, en, zh, km)
                            vi = ""; km = ""; en = ""; zh = ""
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF4F4F5), contentColor = Color(0xFF09090B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("+ Lưu vào Từ điển SQLite", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.dictQuery,
                onValueChange = vm::searchDictionary,
                placeholder = { Text("Tìm trong ${state.dictEntries.size} mục từ điển...", color = TextMuted) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        items(state.dictEntries, key = { it.id }) { e ->
            Surface(color = BgCard, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderCol)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${e.vi} → ${e.km}", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("${e.en} · ${e.zh}", color = TextMuted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { vm.deleteDictionaryEntry(e.id) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa", tint = TextMuted)
                    }
                }
            }
        }

        if (state.history.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Lịch sử dịch gần đây", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = vm::clearHistory) { Text("Xóa hết", color = TextMuted) }
                }
            }
            items(state.history, key = { "h_${it.id}" }) { h ->
                Surface(color = Color(0xFF101014), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, BorderCol)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text("${h.srcLang.uppercase()} → ${h.tgtLang.uppercase()}: ${h.sourceText}", color = TextMain, fontSize = 13.sp)
                        Text(h.translatedText, color = GreenAccent, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(state: UiState, vm: TranslatorViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Cài đặt ứng dụng Offline", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Surface(color = BgCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderCol)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Ưu tiên Từ điển SQLite trước AI", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Khắc phục lỗi dịch câu ngắn và chuẩn hóa thuật ngữ.", color = TextMuted, fontSize = 12.sp)
                }
                Switch(checked = state.useDictionaryFirst, onCheckedChange = vm::setUseDictionaryFirst)
            }
        }

        // Thẻ kiểm tra & cập nhật phiên bản APK mới nhất từ GitHub Releases
        Surface(color = BgCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderCol)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Phiên bản ứng dụng", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Hiện tại: v${state.appVersion}", color = TextMuted, fontSize = 12.sp)
                    }
                    PillBadge("v${state.appVersion}", GreenBg, GreenAccent)
                }

                if (state.updateStatusText.isNotBlank()) {
                    Text(state.updateStatusText, color = BlueAccent, fontSize = 12.5.sp)
                }

                if (state.isDownloadingApk) {
                    LinearProgressIndicator(
                        progress = { state.apkDownloadProgress },
                        color = GreenAccent,
                        trackColor = Color(0xFF2C2C34),
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = vm::checkAppUpdate,
                        enabled = !state.isCheckingUpdate && !state.isDownloadingApk,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF4F4F5), contentColor = Color(0xFF09090B)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.isCheckingUpdate) "Đang kiểm tra..." else "Kiểm tra bản mới",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }

                    if (state.latestRelease?.hasNewerVersion == true && !state.isDownloadingApk) {
                        Button(
                            onClick = vm::downloadAndInstallUpdate,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = GreenAccent, contentColor = Color(0xFF052E16)),
                        ) {
                            Text("Cập nhật", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        Surface(color = BgCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderCol)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Nguồn tải gói Model (GitHub Releases)", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(state.manifestUrl, color = BlueAccent, fontSize = 12.sp)
                Text("Dung lượng đã lưu trên máy: ${"%.1f".format(state.totalInstalledMb)} MB", color = TextMuted, fontSize = 12.sp)
                Text("Thư mục lưu: filesDir/models/ (100% riêng tư, tự xóa khi gỡ app)", color = TextMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PillBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = CircleShape) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}
