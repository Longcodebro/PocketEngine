package com.pocketengine.app.ui.debts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketengine.app.AppContainer
import com.pocketengine.app.ui.BaseViewModel
import com.pocketengine.app.ui.common.EmptyHint
import com.pocketengine.app.ui.common.ErrorBanner
import com.pocketengine.app.ui.common.OnResumeEffect
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.SectionTitle
import com.pocketengine.app.ui.common.StatCard
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.ExpenseRed
import com.pocketengine.app.ui.theme.IncomeGreen
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.f01.MoneySource
import com.pocketengine.core.f05.CounterpartyBalance
import com.pocketengine.core.f05.Debt
import com.pocketengine.core.f05.DebtTotals
import com.pocketengine.core.util.Amounts

data class DebtState(
    val totals: DebtTotals = DebtTotals(0, 0),
    val counterparties: List<CounterpartyBalance> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val sources: List<MoneySource> = emptyList(),
    val filterDirection: String? = null,
    val statusFilter: String = "active"
)

class DebtViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(DebtState())
        private set

    init {
        refresh()
    }

    fun refresh(
        direction: String? = state.filterDirection,
        status: String = state.statusFilter
    ) {
        background({
            DebtState(
                totals = engine.debtQuery.totals(),
                counterparties = engine.debtQuery.listByCounterparty(),
                debts = engine.debtQuery.list(direction = direction, status = status),
                sources = engine.sources.list(),
                filterDirection = direction,
                statusFilter = status
            )
        }) { state = it }
    }

    fun createCounterparty(name: String) {
        background({ engine.debts.createCounterparty(name) }) { refresh() }
    }

    fun createDebt(direction: String, counterpartyId: String, amountText: String, sourceId: String?, note: String) {
        background({
            val amount = Amounts.parse(amountText)
            engine.debts.createDebt(
                direction = direction,
                counterpartyId = counterpartyId,
                amount = amount,
                sourceId = sourceId,
                note = note.trim().ifEmpty { null }
            )
        }) { refresh() }
    }

    fun recordPayment(debtId: String, amountText: String, sourceId: String) {
        background({
            val amount = Amounts.parse(amountText)
            engine.debtPayments.recordDebtPayment(debtId, amount, sourceId)
        }) { refresh() }
    }

    fun offset(counterpartyId: String, amountText: String) {
        background({
            val amount = Amounts.parse(amountText)
            engine.debtSettlement.offsetDebts(counterpartyId, amount)
        }) { refresh() }
    }

    fun writeOff(debtId: String, amountText: String) {
        background({
            val amount = Amounts.parse(amountText)
            engine.debtSettlement.writeOffDebt(debtId, amount)
        }) { refresh() }
    }

    fun cancel(debtId: String) {
        background({ engine.debtSettlement.cancelDebt(debtId) }) { refresh() }
    }
}

@Composable
fun DebtScreen(onBack: () -> Unit = {}) {
    val vm: DebtViewModel = viewModel { DebtViewModel(AppContainer.require().engine) }
    val state = vm.state
    OnResumeEffect { vm.refresh() }
    var showNewCounterparty by remember { mutableStateOf(false) }
    var showNewDebt by remember { mutableStateOf(false) }
    var payingDebt by remember { mutableStateOf<Debt?>(null) }
    var writingOffDebt by remember { mutableStateOf<Debt?>(null) }
    var offsettingCp by remember { mutableStateOf<CounterpartyBalance?>(null) }

    val cpNames = remember(state.counterparties) {
        state.counterparties.associate { it.counterpartyId to it.name }
    }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Nợ & Cho vay", onBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewDebt = true },
                containerColor = Primary,
                contentColor = androidx.compose.ui.graphics.Color.White
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Mở khoản nợ")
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
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatCard(
                        label = "Phải thu",
                        value = money(state.totals.receivable),
                        valueColor = IncomeGreen,
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        label = "Phải trả",
                        value = money(state.totals.payable),
                        valueColor = ExpenseRed,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                OutlinedButton(
                    onClick = { showNewCounterparty = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("+ Thêm đối tượng nợ")
                }
            }
            if (vm.message != null) {
                item { Text(vm.message!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
            if (state.counterparties.isNotEmpty()) {
                item { SectionTitle("Công nợ ròng theo người") }
                items(state.counterparties, key = { it.counterpartyId }) { cp ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(cp.name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Thu ${money(cp.receivable)} · Trả ${money(cp.payable)}",
                                        fontSize = 12.sp,
                                        color = Muted
                                    )
                                }
                                Text(
                                    money(cp.net),
                                    fontWeight = FontWeight.Bold,
                                    color = if (cp.net >= 0) IncomeGreen else ExpenseRed
                                )
                            }
                            if (cp.receivable > 0 && cp.payable > 0) {
                                TextButton(onClick = { offsettingCp = cp }) {
                                    Text("Bù trừ công nợ")
                                }
                            }
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.filterDirection == null,
                        onClick = { vm.refresh(direction = null) },
                        label = { Text("Tất cả") }
                    )
                    FilterChip(
                        selected = state.filterDirection == "receivable",
                        onClick = { vm.refresh(direction = "receivable") },
                        label = { Text("Cho vay") }
                    )
                    FilterChip(
                        selected = state.filterDirection == "payable",
                        onClick = { vm.refresh(direction = "payable") },
                        label = { Text("Đi vay") }
                    )
                    FilterChip(
                        selected = state.statusFilter == "settled",
                        onClick = {
                            vm.refresh(status = if (state.statusFilter == "active") "settled" else "active")
                        },
                        label = { Text(if (state.statusFilter == "active") "Đang mở" else "Đã xong") }
                    )
                }
            }
            item { SectionTitle("Danh sách khoản nợ") }
            if (state.debts.isEmpty()) {
                item { EmptyHint("Chưa có khoản nợ nào.") }
            } else {
                items(state.debts, key = { it.id }) { debt ->
                    val cpName = cpNames[debt.counterpartyId] ?: "Đối tượng"
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${if (debt.isReceivable) "Cho vay" else "Đi vay"} · $cpName",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Mở ${debt.openedDay}" + (debt.note?.let { " · $it" } ?: ""),
                                        fontSize = 12.sp,
                                        color = Muted
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        money(debt.remainingAmount),
                                        fontWeight = FontWeight.Bold,
                                        color = if (debt.isReceivable) IncomeGreen else ExpenseRed
                                    )
                                    Text("Gốc ${money(debt.originalAmount)}", fontSize = 11.sp, color = Muted)
                                }
                            }
                            if (debt.status == "active") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { payingDebt = debt }) {
                                        Text(if (debt.isReceivable) "Thu nợ" else "Trả nợ")
                                    }
                                    TextButton(onClick = { writingOffDebt = debt }) { Text("Xóa nợ") }
                                    if (debt.remainingAmount == debt.originalAmount) {
                                        TextButton(onClick = { vm.cancel(debt.id) }) { Text("Hủy") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showNewCounterparty) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCounterparty = false },
            title = { Text("Thêm đối tượng nợ") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên người / đơn vị") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.createCounterparty(name)
                    showNewCounterparty = false
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { showNewCounterparty = false }) { Text("Hủy") } }
        )
    }

    if (showNewDebt) {
        NewDebtDialog(
            counterparties = state.counterparties,
            sources = state.sources,
            onDismiss = { showNewDebt = false },
            onSave = { dir, cpId, amt, srcId, note ->
                vm.createDebt(dir, cpId, amt, srcId, note)
                showNewDebt = false
            }
        )
    }

    payingDebt?.let { debt ->
        var amount by remember { mutableStateOf(debt.remainingAmount.toString()) }
        var sourceId by remember { mutableStateOf(state.sources.firstOrNull()?.id ?: "") }
        AlertDialog(
            onDismissRequest = { payingDebt = null },
            title = { Text(if (debt.isReceivable) "Ghi nhận thu nợ" else "Ghi nhận trả nợ") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        label = { Text("Số tiền (còn ${money(debt.remainingAmount)})") }
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.sources) { src ->
                            FilterChip(
                                selected = sourceId == src.id,
                                onClick = { sourceId = src.id },
                                label = { Text(src.name) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.recordPayment(debt.id, amount, sourceId)
                    payingDebt = null
                }) { Text("Xác nhận") }
            },
            dismissButton = { TextButton(onClick = { payingDebt = null }) { Text("Hủy") } }
        )
    }

    writingOffDebt?.let { debt ->
        var amount by remember { mutableStateOf(debt.remainingAmount.toString()) }
        AlertDialog(
            onDismissRequest = { writingOffDebt = null },
            title = { Text("Xóa nợ") },
            text = {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Số tiền xóa") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.writeOff(debt.id, amount)
                    writingOffDebt = null
                }) { Text("Xác nhận") }
            },
            dismissButton = { TextButton(onClick = { writingOffDebt = null }) { Text("Hủy") } }
        )
    }

    offsettingCp?.let { cp ->
        val maxOffset = minOf(cp.receivable, cp.payable)
        var amount by remember { mutableStateOf(maxOffset.toString()) }
        AlertDialog(
            onDismissRequest = { offsettingCp = null },
            title = { Text("Bù trừ công nợ · ${cp.name}") },
            text = {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Số tiền bù trừ (tối đa ${money(maxOffset)})") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.offset(cp.counterpartyId, amount)
                    offsettingCp = null
                }) { Text("Bù trừ") }
            },
            dismissButton = { TextButton(onClick = { offsettingCp = null }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun NewDebtDialog(
    counterparties: List<CounterpartyBalance>,
    sources: List<MoneySource>,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String?, String) -> Unit
) {
    var direction by remember { mutableStateOf("receivable") }
    var cpId by remember { mutableStateOf(counterparties.firstOrNull()?.counterpartyId ?: "") }
    var sourceId by remember { mutableStateOf<String?>(sources.firstOrNull()?.id) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mở khoản nợ mới") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = direction == "receivable",
                        onClick = { direction = "receivable" },
                        label = { Text("Cho vay") }
                    )
                    FilterChip(
                        selected = direction == "payable",
                        onClick = { direction = "payable" },
                        label = { Text("Đi vay") }
                    )
                }
                if (counterparties.isEmpty()) {
                    Text("Hãy thêm đối tượng nợ trước.", color = Muted, fontSize = 13.sp)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(counterparties) { cp ->
                            FilterChip(
                                selected = cpId == cp.counterpartyId,
                                onClick = { cpId = cp.counterpartyId },
                                label = { Text(cp.name) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Số tiền") }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = sourceId == null,
                            onClick = { sourceId = null },
                            label = { Text("Không qua nguồn") }
                        )
                    }
                    items(sources) { src ->
                        FilterChip(
                            selected = sourceId == src.id,
                            onClick = { sourceId = src.id },
                            label = { Text(src.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Ghi chú") }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = cpId.isNotEmpty(),
                onClick = { onSave(direction, cpId, amount, sourceId, note) }
            ) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
