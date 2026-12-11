package com.pocketengine.app.ui.search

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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.pocketengine.app.ui.common.LedgerCard
import com.pocketengine.app.ui.common.LedgerDivider
import com.pocketengine.app.ui.common.PocketTopBar
import com.pocketengine.app.ui.common.StatCard
import com.pocketengine.app.ui.common.TabularStyle
import com.pocketengine.app.ui.common.money
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.ExpenseRed
import com.pocketengine.app.ui.theme.IncomeGreen
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.core.f03.ReportTotals
import com.pocketengine.core.f04.DateRangePresets
import com.pocketengine.core.f08.SearchFilters
import com.pocketengine.core.f08.SearchHit

data class SearchState(
    val query: String = "",
    val preset: String = DateRangePresets.MONTH,
    val selectedType: String? = null,
    val inTrash: Boolean = false,
    val sort: String = "newest",
    val hits: List<SearchHit> = emptyList(),
    val summary: ReportTotals = ReportTotals(0, 0, 0)
)

class SearchViewModel(engine: com.pocketengine.core.Engine) : BaseViewModel(engine) {

    var state by mutableStateOf(SearchState())
        private set

    init {
        runSearch()
    }

    fun update(
        query: String = state.query,
        preset: String = state.preset,
        selectedType: String? = state.selectedType,
        inTrash: Boolean = state.inTrash,
        sort: String = state.sort
    ) {
        state = state.copy(
            query = query,
            preset = preset,
            selectedType = selectedType,
            inTrash = inTrash,
            sort = sort
        )
        runSearch()
    }

    private fun runSearch() {
        val s = state
        background({
            val range = DateRangePresets.preset(s.preset)
            val result = engine.search.search(
                SearchFilters(
                    query = s.query,
                    types = if (s.selectedType == null) emptySet() else setOf(s.selectedType),
                    fromDay = range.fromDay,
                    toDay = range.toDay,
                    inTrash = s.inTrash,
                    sort = s.sort
                )
            )
            s.copy(hits = result.hits, summary = result.summary)
        }) { state = it }
    }
}

private val recordTypes = listOf(
    null to "Tất cả",
    "expense" to "Chi",
    "income" to "Thu",
    "transfer" to "Chuyển",
    "fund" to "Quỹ",
    "debt" to "Nợ",
    "session" to "Phiên",
    "reconcile" to "Đối soát"
)

@Composable
fun SearchScreen(onBack: () -> Unit = {}) {
    val vm: SearchViewModel = viewModel { SearchViewModel(AppContainer.require().engine) }
    val state = vm.state

    Scaffold(
        containerColor = BackgroundCanvas,
        topBar = { PocketTopBar(title = "Tìm kiếm tổng hợp", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = { vm.update(query = it) },
                    label = { Text("Tìm không dấu (vd: do xang)") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                            onClick = { vm.update(preset = preset) },
                            label = { Text(DateRangePresets.label(preset)) }
                        )
                    }
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(recordTypes) { (type, label) ->
                        FilterChip(
                            selected = state.selectedType == type,
                            onClick = { vm.update(selectedType = type) },
                            label = { Text(label) }
                        )
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.inTrash,
                        onClick = { vm.update(inTrash = !state.inTrash) },
                        label = { Text("Trong thùng rác") }
                    )
                    FilterChip(
                        selected = state.sort == "amount_desc",
                        onClick = {
                            vm.update(sort = if (state.sort == "newest") "amount_desc" else "newest")
                        },
                        label = { Text(if (state.sort == "amount_desc") "Tiền lớn nhất" else "Mới nhất") }
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatCard(
                        label = "Thu khớp",
                        value = money(state.summary.totalIncome),
                        valueColor = IncomeGreen,
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        label = "Chi khớp",
                        value = money(state.summary.totalExpense),
                        valueColor = ExpenseRed,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (vm.message != null) {
                item { Text(vm.message!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
            if (state.hits.isEmpty()) {
                item { EmptyHint("Không có kết quả phù hợp.") }
            } else {
                items(state.hits, key = { "${it.recordType}_${it.id}" }) { hit ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(hit.title, fontWeight = FontWeight.Medium)
                                Text(
                                    "${hit.typeLabel} · ${hit.businessDay}" +
                                        if (hit.subtitle.isNotBlank()) " · ${hit.subtitle}" else "",
                                    fontSize = 12.sp,
                                    color = Muted
                                )
                            }
                            Text(money(hit.amount), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
