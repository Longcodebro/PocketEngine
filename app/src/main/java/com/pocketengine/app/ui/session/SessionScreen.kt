package com.pocketengine.app.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.core.f06.SessionCloseResult
import com.pocketengine.core.f06.SessionOrder
import com.pocketengine.core.f06.SessionProofRow
import com.pocketengine.core.f06.WorkSession
import com.pocketengine.core.util.Amounts
import com.pocketengine.core.util.Time

data class SessionState(
    val active: WorkSession? = null,
    val activeSources: List<SessionProofRow> = emptyList(),
    val orders: List<SessionOrder> = emptyList(),
    val allSources: List<Pair<String, String>> = emptyList(),
    val history: List<WorkSession> = emptyList(),
    val pendingHub: List<WorkSession> = emptyList(),
    val lastClose: SessionCloseResult? = null,
    val summaryRealized: Long = 0,
    val hubExpected: Long = 0,
    val parttimeExpected: Long = 0
)

class SessionViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(SessionState())
        private set

    init {
        refresh()
    }

    fun refresh() {
        background({
            val active = engine.sessions.active()
            val summary = active?.let { engine.sessionReport.sessionSummary(it.id) }
            SessionState(
                active = active,
                activeSources = active?.let { engine.sessions.liveProof(it.id) } ?: emptyList(),
                orders = active?.let { engine.sessionOrders.orders(it.id) } ?: emptyList(),
                allSources = engine.sources.list().map { it.id to it.name },
                history = engine.sessions.completed(10),
                pendingHub = engine.hub.pendingHubSessions(),
                lastClose = null,
                summaryRealized = summary?.realizedIncome ?: 0,
                hubExpected = summary?.hubPendingIncome ?: 0,
                parttimeExpected = summary?.parttimeExpected ?: 0
            )
        }, { state = it.copy(lastClose = state.lastClose) })
    }

    fun start(sourceIds: List<String>) {
        background({ engine.sessions.startSession(sourceIds); true }, { refresh() })
    }

    fun addOrder(type: String, fee: String, count: String, ref: String) {
        val sessionId = state.active?.id ?: return
        background({
            engine.sessionOrders.addSessionOrder(
                sessionId, type, Amounts.parse(fee), ref.ifBlank { null },
                count.toLongOrNull()?.coerceIn(1, 5) ?: 1L
            )
            true
        }, { refresh() })
    }

    fun addDuring(kind: String, name: String, amount: String, sourceId: String, vehicle: Boolean) {
        val sessionId = state.active?.id ?: return
        background({
            engine.sessionOrders.addDuringSessionEntry(
                sessionId = sessionId,
                kind = kind,
                name = name,
                amount = Amounts.parse(amount),
                sourceId = sourceId,
                businessDay = Time.today(),
                isVehicleCost = vehicle
            )
            true
        }, { refresh() })
    }

    fun close(actuals: Map<String, String>, hubExpected: String?) {
        val sessionId = state.active?.id ?: return
        background({
            val parsed = actuals.mapValues { (_, value) -> Amounts.parseSigned(value) }
            val result = engine.sessionClose.closeSession(
                sessionId,
                parsed,
                hubExpected?.takeIf { it.isNotBlank() }?.let { Amounts.parse(it) }
            )
            result
        }, { result ->
            state = state.copy(lastClose = result)
            refresh()
        })
    }

    fun cancelSession() {
        val sessionId = state.active?.id ?: return
        background({ engine.sessions.cancelActiveSession(sessionId, "người dùng hủy"); true }, { refresh() })
    }

    fun confirmHub(sessionId: String, amount: String) {
        background({ engine.hub.confirmHub(sessionId, Amounts.parse(amount)); true }, { refresh() })
    }

    fun cancelHub(sessionId: String) {
        background({ engine.hub.cancelHub(sessionId); true }, { refresh() })
    }

    fun clearCloseResult() {
        state = state.copy(lastClose = null)
    }
}

@Composable
fun SessionScreen(onOpenHub: () -> Unit) {
    val viewModel: SessionViewModel = viewModel { SessionViewModel(AppContainer.require().engine) }
    val state = viewModel.state
    OnResumeEffect { viewModel.refresh() }
    var showStart by remember { mutableStateOf(false) }
    var showOrder by remember { mutableStateOf(false) }
    var showDuring by remember { mutableStateOf(false) }
    var showClose by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Phiên SPF & Ca Hub") }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { ErrorBanner(viewModel.message) { viewModel.clearMessage() } }

            if (state.active == null) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Chưa có phiên làm việc", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text("Ví SPF luôn được thêm vào phiên.", fontSize = 12.sp, color = Muted)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { showStart = true }) { Text("Bắt đầu phiên SPF") }
                        }
                    }
                }
            } else {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Đang chạy · ${state.active.startedAt.take(16)}", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text("Bảng đối chứng live", fontSize = 12.sp, color = Muted)
                            state.activeSources.forEach { row ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text(row.sourceName, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                    Text(money(row.appBalance), fontSize = 13.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { showOrder = true }) { Text("Thêm đơn") }
                                TextButton(onClick = { showDuring = true }) { Text("Ghi bổ sung") }
                                TextButton(onClick = { showClose = true }) { Text("Chốt phiên") }
                            }
                            TextButton(onClick = { viewModel.cancelSession() }) {
                                Text("Hủy phiên", color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                item { SectionTitle("Nhật ký đơn") }
                if (state.orders.isEmpty()) {
                    item { EmptyHint("Chưa có đơn nào.") }
                }
                items(state.orders) { order ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${order.orderType} · ${order.orderRef ?: "đơn"} (${order.orderCount})",
                                modifier = Modifier.weight(1f),
                                fontSize = 13.sp
                            )
                            Text(money(order.expectedFee), fontSize = 13.sp)
                        }
                    }
                }
            }

            state.lastClose?.let { result ->
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Kết quả chốt phiên", fontWeight = FontWeight.SemiBold)
                            Text("Thu nhập thực nhận: ${money(result.realizedIncome)}", fontSize = 13.sp)
                            Text("Tiền công Part-time dự kiến: ${money(result.parttimeExpected)}", fontSize = 13.sp)
                            Text("Chênh lệch (tip/hụt): ${money(result.parttimeVariance)}", fontSize = 13.sp)
                            Text("Tiền ca Hub chờ: ${money(result.hubPending)}", fontSize = 13.sp)
                            TextButton(onClick = { viewModel.clearCloseResult() }) { Text("Đóng") }
                        }
                    }
                }
            }

            item { SectionTitle("Tiền ca Hub chờ nhận", action = "Làm mới", onAction = onOpenHub) }
            if (state.pendingHub.isEmpty()) {
                item { EmptyHint("Không có ca Hub nào chờ.") }
            }
            items(state.pendingHub) { session ->
                var amount by remember { mutableStateOf(session.hubExpectedAmount?.toString() ?: "") }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Ca ${session.startedAt.take(16)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Ước tính ${money(session.hubExpectedAmount ?: 0)}", fontSize = 12.sp, color = Muted)
                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it },
                            label = { Text("Số tiền thực nhận") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row {
                            TextButton(onClick = { viewModel.confirmHub(session.id, amount) }) { Text("Xác nhận") }
                            if (session.hubStatus == "confirmed") {
                                TextButton(onClick = { viewModel.cancelHub(session.id) }) { Text("Hủy ca") }
                            }
                        }
                    }
                }
            }

            item { SectionTitle("Lịch sử phiên") }
            if (state.history.isEmpty()) {
                item { EmptyHint("Chưa có phiên đã chốt.") }
            }
            items(state.history) { session ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(
                            "${session.startedAt.take(16)} · ${session.status}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Hub: ${session.hubStatus}" +
                                (session.hubConfirmedAmount?.let { " · ${money(it)}" } ?: ""),
                            fontSize = 11.sp,
                            color = Muted
                        )
                    }
                }
            }
        }
    }

    if (showStart) {
        var selected by remember { mutableStateOf(setOf<String>()) }
        AlertDialog(
            onDismissRequest = { showStart = false },
            title = { Text("Chọn nguồn cho phiên") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Ví SPF luôn được theo dõi.", fontSize = 12.sp, color = Muted)
                    state.allSources.forEach { (id, name) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, modifier = Modifier.weight(1f))
                            Switch(
                                checked = selected.contains(id),
                                onCheckedChange = { on ->
                                    selected = if (on) selected + id else selected - id
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.start(selected.toList())
                    showStart = false
                }) { Text("Bắt đầu") }
            },
            dismissButton = { TextButton(onClick = { showStart = false }) { Text("Hủy") } }
        )
    }

    if (showOrder) {
        var type by remember { mutableStateOf("parttime") }
        var fee by remember { mutableStateOf("") }
        var count by remember { mutableStateOf("1") }
        var ref by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showOrder = false },
            title = { Text("Thêm đơn / nhóm đơn") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = type == "hub", onClick = { type = "hub" }, label = { Text("Hub") })
                        FilterChip(selected = type == "parttime", onClick = { type = "parttime" }, label = { Text("Part-time") })
                    }
                    OutlinedTextField(value = fee, onValueChange = { fee = it }, label = { Text("Tiền công dự kiến") })
                    OutlinedTextField(value = count, onValueChange = { count = it }, label = { Text("Số đơn (1-5)") })
                    OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Mã đơn / ghi chú") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.addOrder(type, fee, count, ref)
                    showOrder = false
                }) { Text("Thêm") }
            },
            dismissButton = { TextButton(onClick = { showOrder = false }) { Text("Hủy") } }
        )
    }

    if (showDuring) {
        var kind by remember { mutableStateOf("expense") }
        var name by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var sourceId by remember { mutableStateOf(state.activeSources.firstOrNull()?.sourceId) }
        var vehicle by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDuring = false },
            title = { Text("Ghi bổ sung chi / thu trong phiên") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = kind == "expense", onClick = { kind = "expense" }, label = { Text("Chi") })
                        FilterChip(selected = kind == "income", onClick = { kind = "income" }, label = { Text("Thu") })
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nội dung") })
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Số tiền") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.activeSources.forEach { row ->
                            FilterChip(
                                selected = sourceId == row.sourceId,
                                onClick = { sourceId = row.sourceId },
                                label = { Text(row.sourceName) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Chi phí chạy xe", modifier = Modifier.weight(1f))
                        Switch(checked = vehicle, onCheckedChange = { vehicle = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    sourceId?.let { viewModel.addDuring(kind, name, amount, it, vehicle) }
                    showDuring = false
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { showDuring = false }) { Text("Hủy") } }
        )
    }

    if (showClose) {
        val actuals = remember { mutableStateMapOf<String, String>() }
        var hubExpected by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showClose = false },
            title = { Text("Chốt phiên & đối chứng") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.activeSources.forEach { row ->
                        Text("${row.sourceName} · app ${money(row.appBalance)}", fontSize = 12.sp, color = Muted)
                        OutlinedTextField(
                            value = actuals[row.sourceId] ?: row.appBalance.toString(),
                            onValueChange = { actuals[row.sourceId] = it },
                            label = { Text("Số dư thực tế") }
                        )
                    }
                    OutlinedTextField(
                        value = hubExpected,
                        onValueChange = { hubExpected = it },
                        label = { Text("Tiền ca Hub ước tính (bỏ trống nếu không có)") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.close(actuals.toMap(), hubExpected)
                    showClose = false
                }) { Text("Chốt phiên") }
            },
            dismissButton = { TextButton(onClick = { showClose = false }) { Text("Hủy") } }
        )
    }
}
