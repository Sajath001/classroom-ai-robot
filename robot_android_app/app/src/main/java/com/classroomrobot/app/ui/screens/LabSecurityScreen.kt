package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.ui.components.Base64SnapshotImage
import com.classroomrobot.app.ui.components.EmptyStateCard
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun LabSecurityScreen(uiState: RobotUiState) {
    val p = LocalRobotPalette.current
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val snap = uiState.snapshot
    val tabs = listOf(
        "Alerts (${snap.notifications.size})",
        "Exam (${snap.alerts.size})",
        "Circuit (${snap.circuitDebugs.size})",
        "Lab (${snap.deliveries.size})"
    )

    Column(modifier = Modifier.fillMaxSize().testTag("alerts_screen")) {
        TabRow(
            selectedTabIndex = selectedSubTab,
            containerColor = p.navSurface,
            contentColor = p.accent
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
                    text = {
                        Text(
                            title,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selectedSubTab == idx) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier.testTag("alerts_tab_$idx")
                )
            }
        }

        when (selectedSubTab) {
            0 -> NotificationsList(uiState)
            1 -> ExamAlertsList(uiState)
            2 -> CircuitDebugList(uiState)
            else -> LabDeliveriesList(uiState)
        }
    }
}

@Composable
private fun NotificationsList(uiState: RobotUiState) {
    val p = LocalRobotPalette.current
    val list = uiState.snapshot.notifications
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (list.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Info,
                    title = "All Clear — No Critical Alerts",
                    subtitle = "Exam malpractice, E-STOP, overheating, and low-battery alerts appear here instantly."
                )
            }
        }
        items(list) { n ->
            val col = when (n.severity.uppercase()) {
                "CRITICAL" -> p.error
                "WARNING" -> p.warning
                else -> p.accent
            }
            GlossyCard(accentColor = col) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(n.severity, col, showDot = n.severity == "CRITICAL")
                    StatusPill(n.type, p.accent)
                }
                Text(n.title, fontWeight = FontWeight.Bold, color = p.textPrimary)
                Text(n.message, style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
                Text(n.timestamp, style = MaterialTheme.typography.labelSmall, color = p.textMuted)
            }
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}

@Composable
private fun ExamAlertsList(uiState: RobotUiState) {
    val p = LocalRobotPalette.current
    val alerts = uiState.snapshot.alerts
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (alerts.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Warning,
                    title = "No Exam Malpractice Alerts",
                    subtitle = "When Mode 5 (Exam Proctor) detects suspicious head turns, photo evidence appears here."
                )
            }
        }
        items(alerts) { alert ->
            GlossyCard(accentColor = p.error) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("ALERT", p.error, showDot = true)
                    StatusPill("Pan ${alert.panAngleDeg}°", p.accent)
                }
                Base64SnapshotImage(alert.thumbnailB64)
                Text(alert.cvReason, fontWeight = FontWeight.Bold, color = p.textPrimary)
                Text("AI Verification: ${alert.aiVerification}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                Text(alert.timestamp, style = MaterialTheme.typography.labelSmall, color = p.textMuted)
            }
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}

@Composable
private fun CircuitDebugList(uiState: RobotUiState) {
    val p = LocalRobotPalette.current
    val itemsList = uiState.snapshot.circuitDebugs
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (itemsList.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Build,
                    title = "No Circuit Debug Scans Yet",
                    subtitle = "Start Mode 4 (Circuit Debugger) to inspect student breadboards with Gemini Vision."
                )
            }
        }
        items(itemsList) { entry ->
            GlossyCard(accentColor = if (entry.resolved) p.success else p.warning) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("Round ${entry.round}", p.accent)
                    StatusPill(
                        if (entry.resolved) "RESOLVED" else "NEEDS FIX",
                        if (entry.resolved) p.success else p.warning
                    )
                }
                Base64SnapshotImage(entry.thumbnailB64)
                Text("Symptom: ${entry.symptom}", fontWeight = FontWeight.Bold, color = p.textPrimary)
                if (entry.safetyWarnings.isNotEmpty()) {
                    Surface(
                        color = p.error.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            entry.safetyWarnings.forEach { warn ->
                                Text("⚠ Safety: $warn", color = p.error, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (entry.issuesFound.isNotEmpty()) {
                    Text("Issues: ${entry.issuesFound.joinToString("; ")}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                }
                entry.steps.forEachIndexed { i, step ->
                    Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}

@Composable
private fun LabDeliveriesList(uiState: RobotUiState) {
    val p = LocalRobotPalette.current
    val deliveries = uiState.snapshot.deliveries
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (deliveries.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.ShoppingCart,
                    title = "No Lab Deliveries Recorded",
                    subtitle = "Component requests fulfilled in Mode 3 (Lab Assistant) are logged here."
                )
            }
        }
        items(deliveries) { d ->
            GlossyCard(accentColor = p.success) {
                StatusPill(d.status, p.success, showDot = true)
                Text("Request: ${d.requestText}", fontWeight = FontWeight.Bold, color = p.textPrimary)
                d.items.forEach { item ->
                    Text("• ${item.quantity}× ${item.name} (${item.shelf})", color = p.textPrimary)
                }
                if (d.safetyNote.isNotBlank()) {
                    Text("Safety: ${d.safetyNote}", color = p.warning, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}
