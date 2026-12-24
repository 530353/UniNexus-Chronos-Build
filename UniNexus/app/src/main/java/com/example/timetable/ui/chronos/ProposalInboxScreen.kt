package com.example.timetable.ui.chronos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.chronos.ProposalBatch
import com.example.timetable.data.chronos.ProposalCoordinator
import com.example.timetable.data.chronos.ProposalItem
import com.example.timetable.data.chronos.RescheduleEngine
import kotlinx.coroutines.launch

/**
 * Screen 05: Proposal Buffer Inbox.
 * Shows pending reschedule proposals with expiry time, item-level breakdown,
 * atomic apply (with stale version/conflict check), and explicit dismiss (distinct from expired).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProposalInboxScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenAudit: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val coordinator = remember { ProposalCoordinator(container.database) }
    val pendingBatches by container.proposalDao.observePendingBatches().collectAsState(initial = emptyList())
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        coordinator.expireStaleProposals()
    }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper),
                title = { Text("提案緩衝區", color = ChronosColors.Ink, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
                    }
                },
                actions = {
                    TextButton(onClick = onOpenAudit) {
                        Text("變更日誌", color = ChronosColors.Sage)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (message != null) {
                Surface(
                    color = ChronosColors.AmberBg,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(message!!, color = ChronosColors.Amber, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        IconButton(onClick = { message = null }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "關閉", tint = ChronosColors.Amber)
                        }
                    }
                }
            }

            if (pendingBatches.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("目前沒有待確認的提案", color = ChronosColors.Ink, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text("延誤重排後產生的調整會暫存在這裡，不會直接覆蓋你的課表。", color = ChronosColors.InkMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(pendingBatches, key = { it.id }) { batch ->
                        ProposalBatchCard(
                            batch = batch,
                            container = container,
                            onApply = {
                                scope.launch {
                                    when (val res = coordinator.applyBatch(batch.id)) {
                                        is ProposalCoordinator.ApplyResult.Success ->
                                            message = "已套用「${batch.title}」（${res.appliedCount} 項變更），可至變更日誌撤銷。"
                                        is ProposalCoordinator.ApplyResult.Stale ->
                                            message = res.message
                                        is ProposalCoordinator.ApplyResult.Expired ->
                                            message = res.message
                                        is ProposalCoordinator.ApplyResult.NotFound ->
                                            message = res.message
                                    }
                                }
                            },
                            onDismiss = {
                                scope.launch {
                                    coordinator.dismissBatch(batch.id)
                                    message = "已略過「${batch.title}」"
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProposalBatchCard(
    batch: ProposalBatch,
    container: AppContainer,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    val items by container.proposalDao.observeItemsByBatch(batch.id).collectAsState(initial = emptyList())
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
        border = BorderStroke(1.dp, ChronosColors.Divider)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(batch.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink, modifier = Modifier.weight(1f))
                Surface(color = ChronosColors.SageLight, shape = RoundedCornerShape(8.dp)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("有效至 ${RescheduleEngine.formatHm(batch.expiresAt)}", style = MaterialTheme.typography.labelSmall, color = ChronosColors.Sage)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(batch.reason, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
            Spacer(Modifier.height(12.dp))

            items.forEach { item ->
                ProposalItemRow(item)
                Spacer(Modifier.height(6.dp))
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Text("略過", color = ChronosColors.InkMuted)
                }
                Button(
                    onClick = onApply,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage)
                ) {
                    Text("套用提案", color = ChronosColors.Card)
                }
            }
        }
    }
}

@Composable
private fun ProposalItemRow(item: ProposalItem) {
    val bg = when (item.operation) {
        "keep_locked" -> ChronosColors.LockedBadgeBg
        "defer_to_tomorrow", "skip_today" -> ChronosColors.AmberBg
        else -> ChronosColors.FreeSlotBg
    }
    val badge = when (item.operation) {
        "create" -> "新增"
        "update" -> "調整"
        "delete" -> "移除"
        "keep_locked" -> "鎖定"
        "defer_to_tomorrow" -> "順延"
        "skip_today" -> "略過"
        else -> item.operation
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (item.operation == "keep_locked") {
            Icon(Icons.Default.Lock, contentDescription = null, tint = ChronosColors.InkMuted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(badge, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = ChronosColors.Sage)
        Spacer(Modifier.width(8.dp))
        Text(item.summary, style = MaterialTheme.typography.bodySmall, color = ChronosColors.Ink, modifier = Modifier.weight(1f))
    }
}
