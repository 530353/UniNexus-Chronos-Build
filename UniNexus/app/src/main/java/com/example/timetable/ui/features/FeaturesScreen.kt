package com.example.timetable.ui.features

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timetable.ui.navigation.Screen

private data class Feature(val screen: Screen, val description: String, val icon: ImageVector)

private val learningFeatures = listOf(
    Feature(Screen.Focus, "自訂時長、暫停與專注紀錄", Icons.Default.Timer),
    Feature(Screen.Homework, "待交作業、完成進度與提醒", Icons.Default.CheckCircle),
    Feature(Screen.SelfStudy, "記錄自主學習與讀書時間", Icons.AutoMirrored.Filled.MenuBook)
)

private val extraFeatures = com.example.timetable.data.LearningKind.entries.map {
    Feature(Screen.Learning(it), it.description, Icons.AutoMirrored.Filled.MenuBook)
}

private val managementFeatures = listOf(
    Feature(Screen.Periods, "調整各節上下課時間", Icons.Default.Schedule)
)

@Composable
fun FeaturesScreen(onOpen: (Screen) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(bottom = 8.dp)) {
                Text("學習工具箱", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(4.dp))
                Text("課業與日常工具，都在這裡。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("學習管理", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        items(extraFeatures + learningFeatures, key = { it.screen.route }) { feature ->
            FeatureCard(feature, onOpen)
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("課程與設定", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp))
        }
        items(managementFeatures, key = { it.screen.route }) { feature ->
            FeatureCard(feature, onOpen)
        }
    }
}

@Composable
private fun FeatureCard(feature: Feature, onOpen: (Screen) -> Unit) {
    Card(
        onClick = { onOpen(feature.screen) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(Modifier.padding(14.dp)) {
            Icon(feature.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(10.dp))
            Text(feature.screen.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(feature.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
