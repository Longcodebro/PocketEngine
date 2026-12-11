package com.pocketengine.app.ui.entries

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.pocketengine.app.ui.common.AmountRow
import com.pocketengine.app.ui.common.EmptyHint
import com.pocketengine.app.ui.common.ErrorBanner
import com.pocketengine.app.ui.common.LedgerCard
import com.pocketengine.app.ui.common.LedgerDivider
import com.pocketengine.app.ui.common.OnResumeEffect
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.TabularStyle
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.ExpenseRed
import com.pocketengine.app.ui.theme.IncomeGreen
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.f03.Entry
import com.pocketengine.core.f04.DateRangePresets
import com.pocketengine.core.util.Amounts
import com.pocketengine.core.util.Time

data class EntryListState(
    val preset: String = DateRangePresets.MONTH,
    val entries: List<Entry> = emptyList(),
    val income: Long = 0,
    val expense: Long = 0
)

class EntryListViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(EntryListState())
        private set

    init {
        refresh(DateRangePresets.MONTH)
    }

    fun refresh(preset: String = state.preset) {
        background({
            val range = DateRangePresets.preset(preset)
            val totals = engine.reports.reportTotals(range.fromDay, range.toDay)
            EntryListState(
                preset = preset,
                entries = engine.entries.inRange(range.fromDay, range.toDay),
                income = totals.totalIncome,
                expense = totals.totalExpense
            )
        }, { state = it })
    }
}

private fun kindLabel(kind: String): String = when (kind) {
    "income" -> "Thu"
    "expense" -> "Chi"
    "transfer" -> "Chuyển"
    else -> kind
}

@Composable
fun EntryListScreen(
    onAddEntry: () -> Unit,
    onEditEntry: (String) -> Unit,
    onOpenSearch: () -> Unit
) {
    val viewModel: EntryListViewModel = viewModel { EntryListViewModel(AppContainer.require().engine) }
    val state = viewModel.state
    OnResumeEffect { viewModel.refresh() }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = {
            PocketTopBar(
                title = "Giao dịch",
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "Tìm kiếm", tint = Primary)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddEntry,
                containerColor = Primary,
                contentColor = Color.White,
                shape = RoundedCornerShape(14.dp),
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Thêm")
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ErrorBanner(viewModel.message) { viewModel.clearMessage() }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(DateRangePresets.all.filter { it != DateRangePresets.CUSTOM }) { preset ->
                    FilterChip(
                        selected = state.preset == preset,
                        onClick = { viewModel.refresh(preset) },
                        label = { Text(DateRangePresets.label(preset)) },
                        shape = RoundedCornerShape(8.dp)
                    )
                }
            }

            LedgerCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                padding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Thu +${money(state.income)}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IncomeGreen,
                        style = TabularStyle
                    )
                    Text(
                        "Chi -${money(state.expense)}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ExpenseRed,
                        style = TabularStyle
                    )
                    Text(
                        "${state.entries.size} mục",
                        fontSize = 12.sp,
                        color = Muted
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.entries.isEmpty()) {
                    item { EmptyHint("Chưa có giao dịch trong khoảng này.") }
                } else {
                    item {
                        LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 0.dp) {
                            state.entries.forEachIndexed { idx, entry ->
                                if (idx > 0) LedgerDivider()
                                AmountRow(
                                    title = entry.name,
                                    subtitle = "${entry.businessDay} · ${kindLabel(entry.kind)}" +
                                        if (entry.isVehicleCost) " · chi phí chạy xe" else "",
                                    amount = entry.amount,
                                    income = entry.kind == "income",
                                    neutral = entry.kind == "transfer",
                                    onClick = { onEditEntry(entry.id) }
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }
}

data class FormState(
    val kind: String = "expense",
    val name: String = "",
    val amountText: String = "",
    val sourceId: String? = null,
    val destinationId: String? = null,
    val tagId: String? = null,
    val day: String = Time.today(),
    val vehicleCost: Boolean = false,
    val photoUri: String? = null,
    val entryId: String? = null,
    val locked: Boolean = false
)

class EntryFormViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var form by mutableStateOf(FormState())
        private set

    var saved by mutableStateOf(false)
        private set

    val sources = engine.sources.list()
    val expenseTags = engine.tagService.list("expense")
    val incomeTags = engine.tagService.list("income")

    init {
        form = form.copy(sourceId = sources.firstOrNull { !it.isSystem }?.id ?: sources.firstOrNull()?.id)
    }

    fun load(entryId: String) {
        background({
            engine.entries.require(entryId)
        }, { entry ->
            form = FormState(
                kind = entry.kind,
                name = entry.name,
                amountText = entry.amount.toString(),
                sourceId = entry.sourceId,
                destinationId = entry.destinationSourceId,
                tagId = entry.tagId,
                day = entry.businessDay,
                vehicleCost = entry.isVehicleCost,
                photoUri = entry.photoUri,
                entryId = entry.id,
                locked = entry.sessionId != null || entry.debtMovementId != null
            )
        })
    }

    fun update(block: (FormState) -> FormState) {
        form = block(form)
    }

    fun save() {
        val current = form
        background({
            val amount = Amounts.parse(current.amountText)
            if (current.entryId == null) {
                engine.entries.addEntry(
                    kind = current.kind,
                    name = current.name,
                    amount = amount,
                    sourceId = current.sourceId,
                    destinationSourceId = if (current.kind == "transfer") current.destinationId else null,
                    tagId = if (current.kind == "transfer") null else current.tagId,
                    photoUri = current.photoUri,
                    businessDay = current.day,
                    isVehicleCost = current.vehicleCost
                )
            } else {
                engine.entries.updateEntry(
                    id = current.entryId,
                    kind = current.kind,
                    name = current.name,
                    amount = amount,
                    sourceId = current.sourceId,
                    destinationSourceId = if (current.kind == "transfer") current.destinationId else null,
                    tagId = if (current.kind == "transfer") null else current.tagId,
                    photoUri = current.photoUri,
                    businessDay = current.day,
                    isVehicleCost = current.vehicleCost
                )
            }
            true
        }, { saved = true })
    }

    fun delete() {
        val id = form.entryId ?: return
        background({
            engine.entries.moveEntryToTrash(id)
            true
        }, { saved = true })
    }
}

@Composable
fun EntryFormScreen(entryId: String?, onDone: () -> Unit) {
    val viewModel: EntryFormViewModel = viewModel { EntryFormViewModel(AppContainer.require().engine) }
    val form = viewModel.form
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(entryId) {
        if (entryId != null && !loaded) {
            loaded = true
            viewModel.load(entryId)
        }
    }
    LaunchedEffect(viewModel.saved) {
        if (viewModel.saved) onDone()
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.update { it.copy(photoUri = uri.toString()) }
    }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = {
            PocketTopBar(
                title = if (form.entryId == null) "Ghi giao dịch" else "Sửa giao dịch",
                onBack = onDone
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ErrorBanner(viewModel.message) { viewModel.clearMessage() }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("expense" to "Chi", "income" to "Thu", "transfer" to "Chuyển").forEach { (kind, label) ->
                    FilterChip(
                        selected = form.kind == kind,
                        onClick = { viewModel.update { it.copy(kind = kind, tagId = null) } },
                        label = { Text(label) },
                        shape = RoundedCornerShape(8.dp)
                    )
                }
            }

            LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = form.amountText,
                        onValueChange = { value -> viewModel.update { it.copy(amountText = value) } },
                        label = { Text("Số tiền (đồng)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !form.locked,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = form.name,
                        onValueChange = { value -> viewModel.update { it.copy(name = value) } },
                        label = { Text("Nội dung") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !form.locked,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = form.day,
                        onValueChange = { value -> viewModel.update { it.copy(day = value) } },
                        label = { Text("Ngày ghi sổ (yyyy-MM-dd)") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !form.locked,
                        singleLine = true
                    )
                }
            }

            LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceRow(
                        label = if (form.kind == "income") "Nguồn nhận" else "Nguồn tiền",
                        options = viewModel.sources.map { it.id to it.name },
                        selected = form.sourceId,
                        onSelect = { id -> viewModel.update { it.copy(sourceId = id) } }
                    )

                    if (form.kind == "transfer") {
                        ChoiceRow(
                            label = "Nguồn nhận",
                            options = viewModel.sources.filter { it.id != form.sourceId }.map { it.id to it.name },
                            selected = form.destinationId,
                            onSelect = { id -> viewModel.update { it.copy(destinationId = id) } }
                        )
                    } else {
                        val tags = if (form.kind == "income") viewModel.incomeTags else viewModel.expenseTags
                        ChoiceRow(
                            label = "Tag",
                            options = tags.map { it.id to it.name },
                            selected = form.tagId,
                            onSelect = { id -> viewModel.update { it.copy(tagId = id) } }
                        )
                    }
                }
            }

            if (form.kind == "expense") {
                LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 16.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Chi phí chạy xe", fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = form.vehicleCost,
                            onCheckedChange = { value -> viewModel.update { it.copy(vehicleCost = value) } }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (form.photoUri == null) "Chưa có ảnh hóa đơn" else "Đã chọn ảnh hóa đơn",
                            fontSize = 12.sp,
                            color = Muted,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) { Text("Chọn ảnh") }
                    }
                }
            }

            if (form.locked) {
                Text(
                    "Giao dịch gắn với phiên hoặc công nợ, không thể sửa tại đây.",
                    fontSize = 12.sp,
                    color = Muted
                )
            }

            Button(
                onClick = { viewModel.save() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = Color.White),
                enabled = !form.locked
            ) { Text("Lưu giao dịch", fontWeight = FontWeight.SemiBold) }

            if (form.entryId != null) {
                TextButton(
                    onClick = { viewModel.delete() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !form.locked
                ) { Text("Xóa (chuyển vào thùng rác)", color = ExpenseRed) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ChoiceRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, fontSize = 12.sp, color = Muted, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options) { (id, name) ->
                FilterChip(
                    selected = selected == id,
                    onClick = { onSelect(id) },
                    label = { Text(name) },
                    shape = RoundedCornerShape(8.dp)
                )
            }
        }
    }
}
