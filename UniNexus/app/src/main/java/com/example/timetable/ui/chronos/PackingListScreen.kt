package com.example.timetable.ui.chronos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.AppSettings
import com.example.timetable.data.chronos.ChronosJson
import com.example.timetable.data.chronos.PackingItem
import com.example.timetable.data.chronos.PackingListEngine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Module 1: Smart Packing Checklist screen.
 * Defaults to tomorrow's timetable so students can pack the night before.
 * Check state persists per date in Room v9 (packing_items), auto-resetting each new day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackingListScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val zone = ChronosJson.TAIPEI_ZONE
    var targetDate by remember { mutableStateOf(LocalDate.now(zone).plusDays(1)) }
    val dateStr = targetDate.toString()

    val settings by container.preferencesManager.settings.collectAsState(initial = AppSettings())
    val subjects by container.subjectDao.observeAll().collectAsState(initial = emptyList())
    val entries by container.timetableDao.observeAll().collectAsState(initial = emptyList())
    val savedItems by container.packingItemDao.observeByDate(dateStr).collectAsState(initial = emptyList())

    var newConstant by remember { mutableStateOf("") }

    val suggestions = remember(targetDate, subjects, entries, settings.dailyPackingConstants) {
        PackingListEngine.generateForDay(
            dayOfWeek = targetDate.dayOfWeek.value,
            subjects = subjects,
            timetableEntries = entries,
            dailyConstants = settings.dailyPackingConstants
        )
    }
    val checkedMap = remember(savedItems) { savedItems.associateBy { it.itemKey } }
    val doneCount = suggestions.count { checkedMap[it.key]?.isChecked == true }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper),
                title = { Text("書包攜帶清單", color = ChronosColors.Ink, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            item {
                Surface(
                    color = ChronosColors.SageLight,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { targetDate = targetDate.minusDays(1) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "前一天", tint = ChronosColors.Sage)
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                targetDate.format(DateTimeFormatter.ofPattern("yyyy/MM/dd (E)")),
                                fontWeight = FontWeight.Bold,
                                color = ChronosColors.Ink
                            )
                            Text(
                                "已勾選 $doneCount / ${suggestions.size} 項（依日期自動重置）",
                                fontSize = 11.sp,
                                color = ChronosColors.Sage
                            )
                        }
                        IconButton(onClick = { targetDate = targetDate.plusDays(1) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "後一天", tint = ChronosColors.Sage)
                        }
                    }
                }
            }

            if (suggestions.isEmpty()) {
                item {
                    Surface(
                        color = ChronosColors.Card,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ChronosColors.Divider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Backpack, contentDescription = null, tint = ChronosColors.InkMuted, modifier = Modifier.size(32.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("這天沒有排課，記得攜帶每日必帶物品即可！", fontSize = 13.sp, color = ChronosColors.InkMuted)
                        }
                    }
                }
            }

            items(suggestions, key = { "${dateStr}_${it.key}" }) { item ->
                val saved = checkedMap[item.key]
                val checked = saved?.isChecked == true
                Card(
                    onClick = {
                        scope.launch {
                            container.packingItemDao.upsert(
                                (saved ?: PackingItem(
                                    date = dateStr,
                                    itemKey = item.key,
                                    label = item.label,
                                    category = item.category,
                                    reason = item.reason
                                )).copy(
                                    isChecked = !checked,
                                    syncVersion = (saved?.syncVersion ?: 0) + 1,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (checked) ChronosColors.CardMuted else ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { next ->
                            scope.launch {
                                container.packingItemDao.upsert(
                                    (saved ?: PackingItem(
                                        date = dateStr,
                                        itemKey = item.key,
                                        label = item.label,
                                        category = item.category,
                                        reason = item.reason
                                    )).copy(
                                        isChecked = next,
                                        syncVersion = (saved?.syncVersion ?: 0) + 1,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        })
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text(item.label, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
                            Text(item.reason, fontSize = 11.sp, color = ChronosColors.InkMuted)
                        }
                        if (item.category == "constant") {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        container.preferencesManager.setDailyPackingConstants(
                                            settings.dailyPackingConstants.filterNot { it == item.label }
                                        )
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "移除常駐物品", tint = ChronosColors.InkMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Custom daily constant item editor
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newConstant,
                            onValueChange = { newConstant = it },
                            placeholder = { Text("新增每日必帶物品") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            enabled = newConstant.isNotBlank(),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = ChronosColors.Sage),
                            onClick = {
                                val trimmed = newConstant.trim()
                                newConstant = ""
                                scope.launch {
                                    val next = (settings.dailyPackingConstants + trimmed).distinct()
                                    container.preferencesManager.setDailyPackingConstants(next)
                                }
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "新增", tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
            }
        }
    }
}
