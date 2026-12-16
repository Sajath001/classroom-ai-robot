package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.ui.components.Base64SnapshotImage
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.AmberWarn
import com.classroomrobot.app.ui.theme.CrimsonAlert
import com.classroomrobot.app.ui.theme.CyanAccent
import com.classroomrobot.app.ui.theme.EmeraldOk
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun LabSecurityScreen(uiState: RobotUiState) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Exam Alerts", "Circuit Debug", "Lab Deliveries")

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedSubTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
                    text = { Text(title) }
                )
            }
        }

        when (selectedSubTab) {
            0 -> ExamAlertsList(uiState)
            1 -> CircuitDebugList(uiState)
            else -> LabDeliveriesList(uiState)
        }
    }
}

@Composable
private fun ExamAlertsList(uiState: RobotUiState) {
    val alerts = uiState.snapshot.alerts
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (alerts.isEmpty()) {
            item { Text("No exam malpractice alerts recorded.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(alerts) { alert ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill("ALERT", CrimsonAlert, showDot = true)
                        StatusPill("Pan ${alert.panAngleDeg}°", CyanAccent)
                    }
                    Base64SnapshotImage(alert.thumbnailB64)
                    Text(alert.cvReason, fontWeight = FontWeight.Bold)
                    Text(
                        "AI Verification: ${alert.aiVerification}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(alert.timestamp, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun CircuitDebugList(uiState: RobotUiState) {
    val itemsList = uiState.snapshot.circuitDebugs
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (itemsList.isEmpty()) {
            item { Text("No circuit debugging scans yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(itemsList) { entry ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill("Round ${entry.round}", CyanAccent)
                        StatusPill(
                            if (entry.resolved) "RESOLVED" else "NEEDS FIX",
                            if (entry.resolved) EmeraldOk else AmberWarn
                        )
                    }
                    Base64SnapshotImage(entry.thumbnailB64)
                    Text("Symptom: ${entry.symptom}", fontWeight = FontWeight.Bold)
                    if (entry.safetyWarnings.isNotEmpty()) {
                        entry.safetyWarnings.forEach { warn ->
                            Text("⚠ Safety: $warn", color = CrimsonAlert, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (entry.issuesFound.isNotEmpty()) {
                        Text("Issues: ${entry.issuesFound.joinToString("; ")}", style = MaterialTheme.typography.bodySmall)
                    }
                    entry.steps.forEachIndexed { i, step ->
                        Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun LabDeliveriesList(uiState: RobotUiState) {
    val deliveries = uiState.snapshot.deliveries
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (deliveries.isEmpty()) {
            item { Text("No lab component deliveries yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(deliveries) { d ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(d.status, EmeraldOk)
                    Text("Request: ${d.requestText}", fontWeight = FontWeight.Bold)
                    d.items.forEach { item ->
                        Text("• ${item.quantity}x ${item.name} (${item.shelf})")
                    }
                    if (d.safetyNote.isNotBlank()) {
                        Text("Safety: ${d.safetyNote}", color = AmberWarn, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}
