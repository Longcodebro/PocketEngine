package com.pocketengine.app.ui.sources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketengine.app.AppContainer
import com.pocketengine.app.ui.BaseViewModel
import com.pocketengine.app.ui.common.EmptyHint
import com.pocketengine.app.ui.common.ErrorBanner
import com.pocketengine.app.ui.common.LedgerCard
import com.pocketengine.app.ui.common.LedgerDivider
import com.pocketengine.app.ui.common.OnResumeEffect
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.SectionTitle
import com.pocketengine.app.ui.common.TabularStyle
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.Accent
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.f07.BalanceAdjustment
import com.pocketengine.core.util.Amounts

data class SourceCard(
    val id: String,
    val name: String,
    val type: String,
    val physical: Long,
    val locked: Long,
    val allowNegative: Boolean,
    val isSystem: Boolean,
    val isArchived: Boolean
)

data class SourceState(
    val sources: List<SourceCard> = emptyList(),
    val history: List<Pair<BalanceAdjustment, String>> = emptyList()
)

class SourceViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(SourceState())
        private set

    init {
        refresh()
    }

    fun refresh() {
        background({
            val sources = engine.sources.list(includeArchived = true).map { source ->
                SourceCard(
                    id = source.id,
                    name = source.name,
                    type = source.type,
                    physical = engine.balance.physical(source.id),
                    locked = engine.balance.lockedFund(source.id),
                    allowNegative = source.allowNegative,
                    isSystem = source.isSystem,
                    isArchived = source.isArchived
                )
            }
            val names = sources.associate { it.id to it.name }
            SourceState(
                sources = sources,
                history = engine.reconcileHistory.latest(20).map { it to (names[it.sourceId] ?: "") }
            )
        }, { state = it })
    }

    fun create(name: String, type: String, initial: String, allowNegative: Boolean) {
        background({
            engine.sources.createSource(name, type, Amounts.parseSigned(initial), allowNegative)
            true
        }, { refresh() })
    }

    fun update(id: String, name: String, allowNegative: Boolean) {
        background({
            engine.sources.updateSource(id, name, allowNegative)
            true
        }, { refresh() })
    }

    fun archive(id: String) {
        background({ engine.sources.archiveSource(id); true }, { refresh() })
    }

    fun restore(id: String) {
        background({ engine.sources.restoreSource(id); true }, { refresh() })
    }

    fun reconcile(id: String, actualText: String, note: String) {
        background({
            engine.reconcile.reconcileBalance(id, Amounts.parseSigned(actualText), note.ifBlank { null })
            true
        }, { refresh() })
    }
}

private fun sourceTypeLabel(type: String): String = when (type) {
    "system_spf" -> "Ví hệ thống SPF"
    "cash" -> "Tiền mặt"
    "bank" -> "Ngân hàng"
    "ewallet" -> "Ví điện tử"
    "deposit" -> "Tiết kiệm"
    else -> type
}

@Composable
fun SourceScreen(onBack: () -> Unit = {}) {
    val viewModel: SourceViewModel = viewModel { SourceViewModel(AppContainer.require().engine) }
    val state = viewModel.state
    OnResumeEffect { viewModel.refresh() }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SourceCard?>(null) }
    var reconciling by remember { mutableStateOf<SourceCard?>(null) }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Nguồn tiền & Đối soát", onBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = Primary,
                contentColor = Color.White,
                shape = RoundedCornerShape(14.dp),
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Thêm nguồn")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { ErrorBanner(viewModel.message) { viewModel.clearMessage() } }

            items(state.sources) { source ->
                LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            source.name + if (source.isArchived) " (đã ẩn)" else "",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Primary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            money(source.physical),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Primary,
                            style = TabularStyle
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${sourceTypeLabel(source.type)}  ·  khả dụng ${money(source.physical - source.locked)}" +
                            if (source.locked != 0L) "  ·  quỹ ${money(source.locked)}" else "",
                        fontSize = 12.sp,
                        color = Muted,
                        style = TabularStyle
                    )
                    if (!source.isSystem && !source.isArchived) {
                        Row {
                            TextButton(onClick = { editing = source }) { Text("Sửa", color = Accent) }
                            TextButton(onClick = { reconciling = source }) { Text("Đối soát", color = Accent) }
                            TextButton(onClick = { viewModel.archive(source.id) }) { Text("Ẩn", color = Muted) }
                        }
                    } else if (source.isArchived) {
                        TextButton(onClick = { viewModel.restore(source.id) }) { Text("Khôi phục", color = Accent) }
                    }
                }
            }

            item { SectionTitle("Lịch sử đối soát") }
            if (state.history.isEmpty()) {
                item { EmptyHint("Chưa có lần đối soát nào.") }
            } else {
                item {
                    LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 0.dp) {
                        state.history.forEachIndexed { idx, (adjustment, name) ->
                            if (idx > 0) LedgerDivider()
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Text(name, fontSize = 12.sp, color = Muted)
                                Text(
                                    "${money(adjustment.previousBalance)} → ${money(adjustment.actualBalance)}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Primary,
                                    style = TabularStyle
                                )
                                Text(
                                    adjustment.note ?: adjustment.createdAt.take(19),
                                    fontSize = 11.sp,
                                    color = Muted
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showAdd) {
        AddSourceDialog(onDismiss = { showAdd = false }, onSave = { name, type, initial, allow ->
            viewModel.create(name, type, initial, allow)
            showAdd = false
        })
    }
    editing?.let { source ->
        EditSourceDialog(
            source = source,
            onDismiss = { editing = null },
            onSave = { name, allow ->
                viewModel.update(source.id, name, allow)
                editing = null
            }
        )
    }
    reconciling?.let { source ->
        ReconcileDialog(
            source = source,
            onDismiss = { reconciling = null },
            onSave = { actual, note ->
                viewModel.reconcile(source.id, actual, note)
                reconciling = null
            }
        )
    }
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("cash") }
    var initial by remember { mutableStateOf("0") }
    var allowNegative by remember { mutableStateOf(false) }
    val types = listOf("cash" to "Tiền mặt", "bank" to "Ngân hàng", "ewallet" to "Ví điện tử", "deposit" to "Tiết kiệm")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thêm nguồn tiền") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Tên nguồn") }, singleLine = true)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(types) { (value, label) ->
                        FilterChip(
                            selected = type == value,
                            onClick = { type = value },
                            label = { Text(label) },
                            shape = RoundedCornerShape(8.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = initial,
                    onValueChange = { initial = it },
                    label = { Text("Số dư ban đầu") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Cho phép số dư âm", modifier = Modifier.weight(1f))
                    Switch(checked = allowNegative, onCheckedChange = { allowNegative = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, type, initial, allowNegative) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

@Composable
private fun EditSourceDialog(source: SourceCard, onDismiss: () -> Unit, onSave: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf(source.name) }
    var allowNegative by remember { mutableStateOf(source.allowNegative) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sửa nguồn tiền") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Tên nguồn") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Cho phép số dư âm", modifier = Modifier.weight(1f))
                    Switch(checked = allowNegative, onCheckedChange = { allowNegative = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, allowNegative) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

@Composable
private fun ReconcileDialog(source: SourceCard, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var actual by remember { mutableStateOf(source.physical.toString()) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đối soát ${source.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Thao tác này không tạo khoản thu hoặc chi và sẽ lưu vào lịch sử đối soát.",
                    fontSize = 12.sp,
                    color = Muted
                )
                OutlinedTextField(
                    value = actual,
                    onValueChange = { actual = it },
                    label = { Text("Số dư thực tế") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Ghi chú") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(actual, note) }) { Text("Đối soát") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
