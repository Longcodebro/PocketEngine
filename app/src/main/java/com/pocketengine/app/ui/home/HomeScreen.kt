package com.pocketengine.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import com.pocketengine.app.ui.common.StatCard
import com.pocketengine.app.ui.common.TabularStyle
import com.pocketengine.app.ui.common.TonalSummaryCard
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.ExpenseRed
import com.pocketengine.app.ui.theme.IncomeGreen
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.f03.Entry
import com.pocketengine.core.util.Time

data class HomeSourceView(
    val id: String,
    val name: String,
    val physical: Long,
    val locked: Long,
    val spendable: Long,
    val isSystem: Boolean
)

data class HomeState(
    val totalPersonal: Long = 0,
    val totalFunds: Long = 0,
    val receivable: Long = 0,
    val payable: Long = 0,
    val netWorth: Long = 0,
    val todayIncome: Long = 0,
    val todayExpense: Long = 0,
    val sources: List<HomeSourceView> = emptyList(),
    val recent: List<Entry> = emptyList(),
    val activeSessionId: String? = null,
    val hubPending: Int = 0
)

class HomeViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(HomeState())
        private set

    init {
        refresh()
    }

    fun refresh() {
        background({ build() }, { state = it })
    }

    private fun build(): HomeState {
        val today = Time.today()
        val totals = engine.reports.todayTotals(today)
        val debts = engine.debtQuery.totals()
        val sources = engine.sources.list().map { source ->
            HomeSourceView(
                id = source.id,
                name = source.name,
                physical = engine.balance.physical(source.id),
                locked = engine.balance.lockedFund(source.id),
                spendable = engine.balance.personalSpendable(source.id),
                isSystem = source.isSystem
            )
        }
        return HomeState(
            totalPersonal = engine.balance.totalPersonalCash(),
            totalFunds = engine.balance.totalLockedFund(),
            receivable = debts.receivable,
            payable = debts.payable,
            netWorth = engine.debtQuery.netWorth(),
            todayIncome = totals.totalIncome,
            todayExpense = totals.totalExpense,
            sources = sources,
            recent = engine.entries.recent(15),
            activeSessionId = engine.sessions.active()?.id,
            hubPending = engine.hub.pendingHubSessions().size
        )
    }
}

private fun kindLabel(kind: String): String = when (kind) {
    "income" -> "Thu"
    "expense" -> "Chi"
    "transfer" -> "Chuyển"
    else -> kind
}

@Composable
fun HomeScreen(
    onAddEntry: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSession: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onEditEntry: (String) -> Unit = {}
) {
    val viewModel: HomeViewModel = viewModel { HomeViewModel(AppContainer.require().engine) }
    val state = viewModel.state
    OnResumeEffect { viewModel.refresh() }

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = {
            PocketTopBar(
                title = "Tổng quan",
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
                Icon(Icons.Filled.Add, contentDescription = "Ghi giao dịch")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ErrorBanner(viewModel.message) { viewModel.clearMessage() }
            }

            item {
                TonalSummaryCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Tiền cá nhân khả dụng", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        money(state.totalPersonal),
                        color = Primary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularStyle
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Quỹ giữ hộ ${money(state.totalFunds)}  ·  Tài sản ròng ${money(state.netWorth)}",
                        color = Muted,
                        fontSize = 12.sp,
                        style = TabularStyle
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(
                        label = "Thu hôm nay",
                        value = "+${money(state.todayIncome)}",
                        valueColor = IncomeGreen,
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        label = "Chi hôm nay",
                        value = "-${money(state.todayExpense)}",
                        valueColor = ExpenseRed,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (state.activeSessionId != null || state.hubPending > 0) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.activeSessionId != null) {
                            AssistChip(onClick = onOpenSession, label = { Text("Phiên SPF đang chạy") })
                        }
                        if (state.hubPending > 0) {
                            AssistChip(onClick = onOpenSession, label = { Text("Ca Hub chờ xác nhận (${state.hubPending})") })
                        }
                    }
                }
            }

            item { SectionTitle("Nguồn tiền", action = "Quản lý", onAction = onOpenSources) }
            if (state.sources.isEmpty()) {
                item { EmptyHint("Chưa có nguồn tiền nào.") }
            } else {
                item {
                    LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 0.dp) {
                        state.sources.forEachIndexed { idx, source ->
                            if (idx > 0) LedgerDivider()
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(source.name, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Primary, modifier = Modifier.weight(1f))
                                    Text(money(source.physical), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Primary, style = TabularStyle)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "Khả dụng ${money(source.spendable)}" +
                                        if (source.locked != 0L) "  ·  Khóa quỹ ${money(source.locked)}" else "",
                                    fontSize = 12.sp,
                                    color = Muted,
                                    style = TabularStyle
                                )
                            }
                        }
                    }
                }
            }

            item { SectionTitle("Hoạt động gần đây") }
            if (state.recent.isEmpty()) {
                item { EmptyHint("Chưa có giao dịch nào.") }
            } else {
                item {
                    LedgerCard(modifier = Modifier.fillMaxWidth(), padding = 0.dp) {
                        state.recent.forEachIndexed { idx, entry ->
                            if (idx > 0) LedgerDivider()
                            AmountRow(
                                title = entry.name,
                                subtitle = "${entry.businessDay} · ${kindLabel(entry.kind)}",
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
