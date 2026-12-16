package com.classroomrobot.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.AmberWarn
import com.classroomrobot.app.ui.theme.CyanAccent
import com.classroomrobot.app.ui.theme.EmeraldOk
import com.classroomrobot.app.ui.theme.CrimsonAlert
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun ClassroomHubScreen(
    uiState: RobotUiState,
    onUploadSyllabus: (String, String) -> Unit,
    onDateChange: (String) -> Unit,
    onAskQuestion: (String) -> Unit,
    onBuildCsv: () -> String
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val tabs = if (uiState.userRole == UserRole.TEACHER) {
        listOf("Attendance", "Syllabus", "Tamil/EN Q&A")
    } else {
        listOf("Syllabus", "Tamil/EN Q&A")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedSubTab.coerceAtMost(tabs.lastIndex)) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
                    text = { Text(title) }
                )
            }
        }

        when (tabs.getOrElse(selectedSubTab) { "Syllabus" }) {
            "Attendance" -> AttendanceSubScreen(uiState, onDateChange, onBuildCsv)
            "Syllabus" -> SyllabusSubScreen(onUploadSyllabus)
            "Tamil/EN Q&A" -> QaHistorySubScreen(uiState, onAskQuestion)
        }
    }
}

@Composable
private fun AttendanceSubScreen(
    uiState: RobotUiState,
    onDateChange: (String) -> Unit,
    onBuildCsv: () -> String
) {
    val context = LocalContext.current
    val report = uiState.snapshot.attendance
    var dateInput by remember(uiState.selectedAttendanceDate) {
        mutableStateOf(uiState.selectedAttendanceDate)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = { dateInput = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { onDateChange(dateInput.trim()) }) {
                    Text("Load")
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Present: ${report.totalPresent}", color = EmeraldOk, fontWeight = FontWeight.Bold)
                        Text("Absent: ${report.totalAbsent}", color = CrimsonAlert, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = {
                        val csv = onBuildCsv()
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "Attendance_${report.date}.csv")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Attendance CSV"))
                    }) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export CSV")
                    }
                }
            }
        }

        items(report.present + report.absent) { rec ->
            val isPresent = rec.status.equals("PRESENT", ignoreCase = true)
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${rec.name} (${rec.studentId})", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (isPresent) "Confidence: ${(rec.confidence * 100).toInt()}% • Angle: ${rec.panAngleDeg}°"
                            else "Not detected during 180° scan",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(rec.status, if (isPresent) EmeraldOk else CrimsonAlert)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun SyllabusSubScreen(onUploadSyllabus: (String, String) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("EE301_Robotics") }
    var content by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text ->
                content = text
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Upload Course Syllabus",
                subtitle = "Gemini 2.5 Flash converts this into daily spoken lessons"
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Course / Syllabus Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("Paste syllabus modules or pick a .txt/.md file") },
                minLines = 6,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("text/plain", "text/markdown", "text/*")) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Pick File")
                }
                Button(
                    onClick = { onUploadSyllabus(title, content) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Check, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Send to Robot")
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun QaHistorySubScreen(
    uiState: RobotUiState,
    onAskQuestion: (String) -> Unit
) {
    var question by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionHeader(
                title = "Ask in தமிழ் / English / Tanglish",
                subtitle = "Robot analyzes & researches before replying in Tamil or English"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text("Type a question (e.g. PWM என்றால் என்ன?)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    if (question.isNotBlank()) {
                        onAskQuestion(question)
                        question = ""
                    }
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, null)
                }
            }
        }

        items(uiState.snapshot.qaHistory) { qa ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(if (qa.replyLang == "ta") "தமிழ்" else "EN", CyanAccent)
                        if (qa.researched) StatusPill("Researched", EmeraldOk)
                        if (qa.topic.isNotBlank()) StatusPill(qa.topic.take(22), AmberWarn)
                    }
                    Text("Q: ${qa.question}", fontWeight = FontWeight.Bold)
                    Text("A: ${qa.answer}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}
