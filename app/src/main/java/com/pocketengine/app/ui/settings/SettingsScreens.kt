package com.pocketengine.app.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketengine.app.AppContainer
import com.pocketengine.app.ui.BaseViewModel
import com.pocketengine.app.ui.common.AmountRow
import com.pocketengine.app.ui.common.EmptyHint
import com.pocketengine.app.ui.common.ErrorBanner
import com.pocketengine.app.ui.common.LedgerCard
import com.pocketengine.app.ui.common.LedgerDivider
import com.pocketengine.app.ui.common.OnResumeEffect
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.SectionTitle
import com.pocketengine.app.ui.theme.Accent
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.f03.Entry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    onSources: () -> Unit,
    onTags: () -> Unit,
    onDebts: () -> Unit,
    onSearch: () -> Unit,
    onBackup: () -> Unit,
    onSecurity: () -> Unit,
    onTrash: () -> Unit
) {
    val items = listOf(
        Triple("Nguồn tiền & Đối soát", "Quản lý ví, tiền mặt, số dư", onSources),
        Triple("Tag & Thống kê", "Phân loại thu chi và biểu đồ theo kỳ", onTags),
        Triple("Nợ & Cho vay", "Theo dõi công nợ, trả nợ, bù trừ", onDebts),
        Triple("Tìm kiếm tổng hợp", "Tìm không dấu mọi giao dịch, phiên, quỹ", onSearch),
        Triple("Sao lưu & Khôi phục", "Xuất JSON v4 hoặc nhập từ app cũ v2", onBackup),
        Triple("Bảo mật & PIN", "Khóa ứng dụng 6 số, tự khóa", onSecurity),
        Triple("Thùng rác", "Khôi phục giao dịch đã xóa mềm", onTrash)
    )

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Thêm") }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 0.dp) {
                    items.forEachIndexed { idx, (title, subtitle, onClick) ->
                        if (idx > 0) LedgerDivider()
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onClick)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Primary)
                            Spacer(Modifier.height(2.dp))
                            Text(subtitle, fontSize = 12.sp, color = Muted)
                        }
                    }
                }
            }
        }
    }
}

class BackupViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {
    var status by mutableStateOf<String?>(null)
        private set

    fun exportJson(onReady: (String) -> Unit) {
        background({ engine.backupExporter.export() }) { json ->
            status = "Đã tạo bản sao lưu (${json.length} ký tự)."
            onReady(json)
        }
    }

    fun restoreJson(json: String) {
        background({
            if (engine.legacyImporter.isLegacy(json)) {
                val res = engine.legacyImporter.import(json)
                "Đã nhập dữ liệu cũ v2 (${res.rowCount} dòng)."
            } else {
                val res = engine.backupRestorer.restore(json, confirmed = true)
                "Đã khôi phục ${res.restoredTables} bảng (${res.rowCount} dòng)."
            }
        }) { status = it }
    }
}

@Composable
fun BackupScreen(onBack: () -> Unit = {}) {
    val vm: BackupViewModel = viewModel { BackupViewModel(AppContainer.require().engine) }
    val context = LocalContext.current
    var pendingExport by remember { mutableStateOf<String?>(null) }

    val createFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExport
        if (uri != null && json != null) {
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
        }
        pendingExport = null
    }

    val openFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (text != null) vm.restoreJson(text)
        }
    }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Sao lưu & Khôi phục", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ErrorBanner(vm.message) { vm.clearMessage() }
            LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 16.dp) {
                Text(
                    "Xuất toàn bộ 15 bảng thành file JSON có checksum (v4), hoặc chọn file backup v4 / app cũ v2 để khôi phục.",
                    fontSize = 13.sp,
                    color = Muted
                )
            }
            Button(
                onClick = {
                    vm.exportJson { json ->
                        pendingExport = json
                        createFile.launch("pocketengine-backup.json")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Xuất file sao lưu (.json)")
            }
            OutlinedButton(
                onClick = { openFile.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Khôi phục từ file (.json)")
            }
            OutlinedButton(
                onClick = {
                    vm.exportJson { json ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        context.startActivity(Intent.createChooser(intent, "Chia sẻ bản sao lưu"))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Chia sẻ nội dung JSON")
            }
            vm.status?.let { Text(it, color = Accent, fontSize = 13.sp) }
        }
    }
}

data class SecurityState(
    val hasPin: Boolean = false,
    val biometric: Boolean = false,
    val autoLockMs: Long = 300_000L
)

class SecurityViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {
    var state by mutableStateOf(SecurityState())
        private set

    var info by mutableStateOf<String?>(null)
        private set

    init {
        refresh()
    }

    fun refresh() {
        background({
            SecurityState(
                hasPin = engine.pin.hasPin(),
                biometric = engine.pin.isBiometricEnabled(),
                autoLockMs = engine.settings.getLong(SettingsStore.AUTO_LOCK_MS, 300_000L)
            )
        }) { state = it }
    }

    fun setPin(pin: String) {
        background({ engine.pin.setPin(pin) }) {
            info = "Đã lưu PIN 6 số."
            refresh()
        }
    }

    fun disablePin() {
        background({ engine.pin.disablePin() }) {
            info = "Đã tắt khóa PIN."
            refresh()
        }
    }

    fun setBiometric(enabled: Boolean) {
        background({ engine.pin.setBiometric(enabled) }) { refresh() }
    }

    fun setAutoLock(ms: Long) {
        background({ engine.settings.set(SettingsStore.AUTO_LOCK_MS, ms.toString()) }) { refresh() }
    }
}

@Composable
fun SecurityScreen(onBack: () -> Unit = {}) {
    val vm: SecurityViewModel = viewModel { SecurityViewModel(AppContainer.require().engine) }
    val state = vm.state
    var pinInput by remember { mutableStateOf("") }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Bảo mật & PIN", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (state.hasPin) "Ứng dụng đang bật khóa PIN 6 số." else "Chưa đặt mã PIN.",
                fontWeight = FontWeight.Medium
            )
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 6) pinInput = it },
                label = { Text(if (state.hasPin) "Đổi PIN mới (6 chữ số)" else "Đặt PIN 6 chữ số") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.setPin(pinInput); pinInput = "" }) {
                    Text(if (state.hasPin) "Đổi PIN" else "Đặt PIN")
                }
                if (state.hasPin) {
                    OutlinedButton(onClick = { vm.disablePin() }) { Text("Tắt PIN") }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mở khóa sinh trắc học")
                Switch(
                    checked = state.biometric,
                    onCheckedChange = { vm.setBiometric(it) },
                    enabled = state.hasPin
                )
            }
            SectionTitle("Tự khóa khi ẩn app")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0L to "Tắt", 60_000L to "1 phút", 300_000L to "5 phút").forEach { (ms, label) ->
                    FilterChip(
                        selected = state.autoLockMs == ms,
                        onClick = { vm.setAutoLock(ms) },
                        label = { Text(label) }
                    )
                }
            }
            vm.info?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp) }
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}

class TrashViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {
    var entries by mutableStateOf<List<Entry>>(emptyList())
        private set

    init {
        refresh()
    }

    fun refresh() {
        background({ engine.entries.trash() }) { entries = it }
    }

    fun restore(id: String) {
        background({ engine.entries.restoreEntry(id) }) { refresh() }
    }
}

@Composable
fun TrashScreen(onBack: () -> Unit = {}) {
    val vm: TrashViewModel = viewModel { TrashViewModel(AppContainer.require().engine) }
    OnResumeEffect { vm.refresh() }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Thùng rác", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { ErrorBanner(vm.message) { vm.clearMessage() } }
            if (vm.entries.isEmpty()) {
                item { EmptyHint("Thùng rác trống.") }
            } else {
                item {
                    LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 0.dp) {
                        vm.entries.forEachIndexed { idx, entry ->
                            if (idx > 0) LedgerDivider()
                            AmountRow(
                                title = entry.name,
                                subtitle = entry.businessDay,
                                amount = entry.amount,
                                income = entry.kind == "income",
                                trailing = {
                                    TextButton(onClick = { vm.restore(entry.id) }) { Text("Khôi phục", color = Accent) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
