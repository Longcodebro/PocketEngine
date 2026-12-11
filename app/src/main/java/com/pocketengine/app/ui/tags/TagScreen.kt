package com.pocketengine.app.ui.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketengine.app.AppContainer
import com.pocketengine.app.ui.BaseViewModel
import com.pocketengine.app.ui.common.EmptyHint
import com.pocketengine.app.ui.common.ErrorBanner
import com.pocketengine.app.ui.common.LedgerCard
import com.pocketengine.app.ui.common.OnResumeEffect
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.SectionTitle
import com.pocketengine.app.ui.common.StatCard
import com.pocketengine.app.ui.common.TabularStyle
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.Accent
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.f04.DateRangePresets
import com.pocketengine.core.f04.Tag
import com.pocketengine.core.f04.TagStat

data class TagState(
    val flow: String = "expense",
    val preset: String = DateRangePresets.MONTH,
    val tags: List<Tag> = emptyList(),
    val stats: List<TagStat> = emptyList(),
    val total: Long = 0
)

class TagViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(TagState())
        private set

    init {
        refresh()
    }

    fun refresh(flow: String = state.flow, preset: String = state.preset) {
        background({
            val range = DateRangePresets.preset(preset)
            val tags = engine.tagService.list(flow)
            val statsResult = engine.tagStats.tagStats(flow, range.fromDay, range.toDay)
            TagState(flow, preset, tags, statsResult.stats, statsResult.total)
        }) { state = it }
    }

    fun create(name: String, color: String) {
        background({ engine.tagService.createTag(name, state.flow, color) }) { refresh() }
    }

    fun update(id: String, name: String, color: String) {
        background({ engine.tagService.updateTag(id, name, color) }) { refresh() }
    }

    fun archive(id: String) {
        background({ engine.tagService.archiveTag(id) }) { refresh() }
    }
}

private val presetColors = listOf("#0E7C66", "#3B82F6", "#D97706", "#DC2626", "#7C3AED", "#DB2777")

@Composable
fun TagScreen(onBack: () -> Unit = {}) {
    val vm: TagViewModel = viewModel { TagViewModel(AppContainer.require().engine) }
    val state = vm.state
    OnResumeEffect { vm.refresh() }
    var showCreate by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Tag?>(null) }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Tag & Thống kê", onBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                containerColor = Primary,
                contentColor = Color.White
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Tạo tag")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.flow == "expense",
                        onClick = { vm.refresh(flow = "expense") },
                        label = { Text("Chi tiêu") }
                    )
                    FilterChip(
                        selected = state.flow == "income",
                        onClick = { vm.refresh(flow = "income") },
                        label = { Text("Thu nhập") }
                    )
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(
                        DateRangePresets.TODAY,
                        DateRangePresets.LAST_7D,
                        DateRangePresets.LAST_14D,
                        DateRangePresets.MONTH,
                        DateRangePresets.LAST_MONTH
                    )) { preset ->
                        FilterChip(
                            selected = state.preset == preset,
                            onClick = { vm.refresh(preset = preset) },
                            label = { Text(DateRangePresets.label(preset)) }
                        )
                    }
                }
            }
            item {
                StatCard(
                    label = "Tổng ${if (state.flow == "expense") "chi" else "thu"} (${DateRangePresets.label(state.preset)})",
                    value = money(state.total),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (vm.message != null) {
                item { Text(vm.message!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
            item { SectionTitle("Thống kê theo tag") }
            if (state.stats.isEmpty()) {
                item { EmptyHint("Chưa có giao dịch trong kỳ này.") }
            } else {
                items(state.stats, key = { it.groupId }) { stat ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ColorDot(stat.color)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stat.name, fontWeight = FontWeight.Medium)
                                Text("${stat.count} giao dịch", fontSize = 12.sp, color = Muted)
                            }
                            Text(money(stat.total), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            item { SectionTitle("Danh sách tag") }
            items(state.tags, key = { it.id }) { tag ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ColorDot(tag.color)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tag.name, fontWeight = FontWeight.Medium)
                            if (tag.isDefault) Text("Mặc định hệ thống", fontSize = 11.sp, color = Muted)
                        }
                        if (!tag.isDefault) {
                            TextButton(onClick = { editing = tag }) { Text("Sửa") }
                            TextButton(onClick = { vm.archive(tag.id) }) { Text("Lưu trữ") }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showCreate) {
        TagDialog(
            title = "Tạo tag mới",
            initialName = "",
            initialColor = presetColors.first(),
            onDismiss = { showCreate = false },
            onSave = { n, c -> vm.create(n, c); showCreate = false }
        )
    }

    editing?.let { tag ->
        TagDialog(
            title = "Sửa tag",
            initialName = tag.name,
            initialColor = tag.color,
            onDismiss = { editing = null },
            onSave = { n, c -> vm.update(tag.id, n, c); editing = null }
        )
    }
}

@Composable
private fun ColorDot(hex: String) {
    val color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Muted)
    Box(
        Modifier
            .size(14.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun TagDialog(
    title: String,
    initialName: String,
    initialColor: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên tag") }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presetColors.forEach { hex ->
                        FilterChip(
                            selected = color.equals(hex, ignoreCase = true),
                            onClick = { color = hex },
                            label = { ColorDot(hex) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, color) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
