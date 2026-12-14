package com.pocketengine.app.ui.funds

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
import com.pocketengine.app.ui.common.OnResumeEffect
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.SectionTitle
import com.pocketengine.app.ui.common.TabularStyle
import com.pocketengine.app.ui.common.TonalSummaryCard
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.Accent
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.util.Amounts
import com.pocketengine.core.util.Time

data class FundCard(
    val id: String,
    val name: String,
    val storageSourceId: String,
    val storageName: String,
    val balance: Long,
    val note: String?,
    val isArchived: Boolean
)

data class FundState(
    val funds: List<FundCard> = emptyList(),
    val sources: List<Pair<String, String>> = emptyList(),
    val defaultSourceId: String? = null,
    val totalLocked: Long = 0
)

class FundViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(FundState())
        private set

    init {
        refresh()
    }

    fun refresh() {
        background({
            val allSources = engine.sources.list()
            val sources = allSources.map { it.id to it.name }
            val names = sources.toMap()
            FundState(
                funds = engine.funds.listAll().map { view ->
                    FundCard(
                        id = view.fund.id,
                        name = view.fund.name,
                        storageSourceId = view.fund.storageSourceId,
                        storageName = names[view.fund.storageSourceId] ?: "?",
                        balance = view.balance,
                        note = view.fund.note,
                        isArchived = view.fund.isArchived
                    )
                },
                sources = sources,
                defaultSourceId = allSources.firstOrNull { !it.isSystem }?.id ?: sources.firstOrNull()?.first,
                totalLocked = engine.balance.totalLockedFund()
            )
        }, { state = it })
    }

    fun create(name: String, sourceId: String) {
        background({ engine.funds.createFund(name, sourceId); true }, { refresh() })
    }

    fun fundIn(id: String, amount: String) {
        background({ engine.funds.fundIn(id, Amounts.parse(amount), Time.today()); true }, { refresh() })
    }

    fun fundOut(id: String, amount: String) {
        background({ engine.funds.fundOut(id, Amounts.parse(amount), Time.today()); true }, { refresh() })
    }

    fun earmark(id: String, amount: String) {
        background({ engine.funds.earmark(id, Amounts.parse(amount), Time.today()); true }, { refresh() })
    }

    fun release(id: String, amount: String) {
        background({ engine.funds.release(id, Amounts.parse(amount), Time.today()); true }, { refresh() })
    }

    fun move(id: String, toSourceId: String) {
        background({ engine.funds.moveFundStorage(id, toSourceId, Time.today()); true }, { refresh() })
    }

    fun archive(id: String) {
        background({ engine.funds.archiveFund(id); true }, { refresh() })
    }
}

@Composable
fun FundScreen() {
    val viewModel: FundViewModel = viewModel { FundViewModel(AppContainer.require().engine) }
    val state = viewModel.state
    OnResumeEffect { viewModel.refresh() }
    var showCreate by remember { mutableStateOf(false) }
    var amountAction by remember { mutableStateOf<Pair<FundCard, String>?>(null) }
    var moveTarget by remember { mutableStateOf<FundCard?>(null) }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Quỹ tách biệt") },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                containerColor = Primary,
                contentColor = Color.White,
                shape = RoundedCornerShape(14.dp),
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Tạo quỹ")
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

            item {
                TonalSummaryCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Tổng tiền quỹ đang giữ", fontSize = 13.sp, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        money(state.totalLocked),
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        color = Primary,
                        style = TabularStyle
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Tiền quỹ không nằm trong tiền cá nhân khả dụng.", fontSize = 12.sp, color = Muted)
                }
            }

            item { SectionTitle("Danh sách quỹ") }
            if (state.funds.isEmpty()) {
                item { EmptyHint("Chưa có quỹ nào. Tạo quỹ để tách tiền giữ hộ.") }
            }
            items(state.funds) { fund ->
                LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            fund.name + if (fund.isArchived) " (đã lưu trữ)" else "",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Primary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            money(fund.balance),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Primary,
                            style = TabularStyle
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text("Giữ tại ${fund.storageName}", fontSize = 12.sp, color = Muted)
                    if (!fund.isArchived) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(onClick = { amountAction = fund to "fund_in" }) { Text("Nhận", color = Accent) }
                            TextButton(onClick = { amountAction = fund to "fund_out" }) { Text("Chi", color = Accent) }
                            TextButton(onClick = { amountAction = fund to "earmark" }) { Text("Trích", color = Accent) }
                            TextButton(onClick = { amountAction = fund to "release" }) { Text("Rút", color = Accent) }
                        }
                        Row {
                            TextButton(onClick = { moveTarget = fund }) { Text("Chuyển nơi giữ", color = Muted) }
                            TextButton(onClick = { viewModel.archive(fund.id) }) { Text("Lưu trữ", color = Muted) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var sourceId by remember { mutableStateOf(state.defaultSourceId ?: state.sources.firstOrNull()?.first) }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Tạo quỹ") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Tên quỹ") }, singleLine = true)
                    Text("Nguồn giữ quỹ", fontSize = 12.sp, color = Muted)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.sources) { (id, label) ->
                            FilterChip(
                                selected = sourceId == id,
                                onClick = { sourceId = id },
                                label = { Text(label) },
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    sourceId?.let { viewModel.create(name, it) }
                    showCreate = false
                }) { Text("Tạo") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Hủy") } }
        )
    }

    amountAction?.let { (fund, action) ->
        AmountDialog(
            title = when (action) {
                "fund_in" -> "Nhận tiền quỹ"
                "fund_out" -> "Chi từ quỹ"
                "earmark" -> "Trích tiền cá nhân vào quỹ"
                else -> "Rút quỹ về tiền cá nhân"
            },
            onDismiss = { amountAction = null },
            onSave = { value ->
                when (action) {
                    "fund_in" -> viewModel.fundIn(fund.id, value)
                    "fund_out" -> viewModel.fundOut(fund.id, value)
                    "earmark" -> viewModel.earmark(fund.id, value)
                    else -> viewModel.release(fund.id, value)
                }
                amountAction = null
            }
        )
    }

    moveTarget?.let { fund ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("Chuyển nơi giữ quỹ") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.sources.filter { it.first != fund.storageSourceId }.forEach { (id, label) ->
                        TextButton(onClick = {
                            viewModel.move(fund.id, id)
                            moveTarget = null
                        }) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moveTarget = null }) { Text("Đóng") } }
        )
    }
}

@Composable
private fun AmountDialog(title: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it },
                label = { Text("Số tiền") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        },
        confirmButton = { TextButton(onClick = { onSave(amount) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
