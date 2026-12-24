package com.example.timetable.ui.chronos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.chronos.AuditLog
import com.example.timetable.data.chronos.ChronosJson
import com.example.timetable.data.chronos.ProposalCoordinator
import kotlinx.coroutines.launch

/**
 * Screen 06: Change Audit Log with conflict-aware Undo Preview (PartialUndo).
 * Distinguishes proposal_accepted, proposal_dismissed, proposal_expired, batch_undone, and partial_undo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditLogScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val coordinator = remember { ProposalCoordinator(container.database) }
    val logs by container.auditLogDao.observeAll().collectAsState(initial = emptyList())
    var undoPreview by remember { mutableStateOf<ProposalCoordinator.UndoPreview?>(null) }
    var snackMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper),
                title = { Text("變更日誌", color = ChronosColors.Ink, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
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
            if (snackMessage != null) {
                Surface(
                    color = ChronosColors.SageLight,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Text(snackMessage!!, color = ChronosColors.Sage, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }

            if (logs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.History, contentDescription = null, tint = ChronosColors.InkMuted, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("尚無變更紀錄", color = ChronosColors.Ink, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text("所有套用、略過、逾期與撤銷動作都會完整記錄於此。", color = ChronosColors.InkMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(logs, key = { it.id }) { log ->
                        AuditLogCard(
                            log = log,
                            onRequestUndo = {
                                scope.launch {
                                    undoPreview = coordinator.previewUndo(log.id)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    val preview = undoPreview
    if (preview != null) {
        AlertDialog(
            containerColor = ChronosColors.Card,
            onDismissRequest = { undoPreview = null },
            title = { Text("撤銷變更預覽", color = ChronosColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preview.auditLog.summary, style = MaterialTheme.typography.bodyMedium, color = ChronosColors.Ink)
                    if (preview.hasAnyConflict) {
                        Surface(color = ChronosColors.AmberBg, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                "偵測到部分行程在套用後曾被修改。預設將保留較新的編輯（部分撤銷）。",
                                color = ChronosColors.Amber,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    preview.items.forEach { item ->
                        val status = if (item.hasConflict) "保留新版" else "將還原"
                        Text("• ${item.entry.title}（$status）${item.conflictReason?.let { "\n  $it" } ?: ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.hasConflict) ChronosColors.Amber else ChronosColors.InkMuted)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                    onClick = {
                        val id = preview.auditLog.id
                        undoPreview = null
                        scope.launch {
                            snackMessage = when (val res = coordinator.executeUndo(id)) {
                                is ProposalCoordinator.UndoResult.FullUndo -> "已撤銷變更（還原 ${res.revertedCount} 項）"
                                is ProposalCoordinator.UndoResult.PartialUndo -> "部分撤銷完成：還原 ${res.revertedCount} 項，保留 ${res.keptNewerCount} 項較新編輯"
                                is ProposalCoordinator.UndoResult.AlreadyUndone -> res.message
                                is ProposalCoordinator.UndoResult.NotFound -> res.message
                            }
                        }
                    }
                ) {
                    Text(if (preview.hasAnyConflict) "執行部分撤銷" else "確認撤銷")
                }
            },
            dismissButton = {
                TextButton(onClick = { undoPreview = null }) {
                    Text("取消", color = ChronosColors.InkMuted)
                }
            }
        )
    }
}

@Composable
private fun AuditLogCard(
    log: AuditLog,
    onRequestUndo: () -> Unit
) {
    val (badgeLabel, badgeBg, badgeFg) = when (log.action) {
        "proposal_accepted" -> Triple("已套用", ChronosColors.SageLight, ChronosColors.Sage)
        "proposal_dismissed" -> Triple("已略過", ChronosColors.LockedBadgeBg, ChronosColors.InkMuted)
        "proposal_expired" -> Triple("已逾期", ChronosColors.AmberBg, ChronosColors.Amber)
        "batch_undone" -> Triple("已撤銷", ChronosColors.DangerBg, ChronosColors.Danger)
        "partial_undo" -> Triple("部分撤銷", ChronosColors.AmberBg, ChronosColors.Amber)
        else -> Triple(log.action, ChronosColors.LockedBadgeBg, ChronosColors.InkMuted)
    }
    val canUndo = log.action == "proposal_accepted" && log.undoneAt == null

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
        border = BorderStroke(1.dp, ChronosColors.Divider)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                    Text(badgeLabel, color = badgeFg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(
                    ChronosJson.formatRfc3339(log.createdAt).substring(11, 16),
                    style = MaterialTheme.typography.labelSmall,
                    color = ChronosColors.InkMuted
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(log.summary, style = MaterialTheme.typography.bodyMedium, color = ChronosColors.Ink)
            if (canUndo) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRequestUndo,
                    border = BorderStroke(1.dp, ChronosColors.Sage)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("撤銷這次變更", color = ChronosColors.Sage)
                }
            }
        }
    }
}
