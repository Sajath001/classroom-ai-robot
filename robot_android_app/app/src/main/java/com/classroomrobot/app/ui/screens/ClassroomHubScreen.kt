package com.classroomrobot.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.DEFAULT_CLASSROOM_LOCATIONS
import com.classroomrobot.app.ui.components.Base64SnapshotImage
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun ClassroomHubScreen(
    uiState: RobotUiState,
    onEnrollStudent: (studentId: String, name: String, classYear: String, imageB64: String?) -> Unit,
    onUploadSyllabus: (String, String) -> Unit,
    onDateChange: (String) -> Unit,
    onAskQuestion: (String) -> Unit,
    onBuildDailyCsv: () -> String,
    onBuildMonthlyCsv: () -> String
) {
    val p = LocalRobotPalette.current
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Face ID", "Attendance", "Syllabus", "Q&A")

    Column(modifier = Modifier.fillMaxSize().testTag("classroom_screen")) {
        TabRow(
            selectedTabIndex = selectedSubTab.coerceAtMost(tabs.lastIndex),
            containerColor = p.navSurface,
            contentColor = p.accent
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
                    text = { Text(title, maxLines = 1) },
                    modifier = Modifier.testTag("class_tab_$idx")
                )
            }
        }

        when (selectedSubTab) {
            0 -> FaceIdEnrollmentSubScreen(uiState, onEnrollStudent)
            1 -> AttendanceSubScreen(uiState, onDateChange, onBuildDailyCsv, onBuildMonthlyCsv)
            2 -> SyllabusSubScreen(onUploadSyllabus)
            else -> QaHistorySubScreen(uiState, onAskQuestion)
        }
    }
}

@Composable
private fun FaceIdEnrollmentSubScreen(
    uiState: RobotUiState,
    onEnrollStudent: (String, String, String, String?) -> Unit
) {
    val p = LocalRobotPalette.current
    var studentName by remember { mutableStateOf("") }
    var studentId by remember { mutableStateOf("") }
    var selectedYear by remember { mutableStateOf(uiState.snapshot.status.currentLocation.ifBlank { "1st Year" }) }
    val enrollStatus = uiState.snapshot.enrollmentStatus
    val years = listOf("1st Year", "2nd Year", "3rd Year")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Real-Time 3-Step Face ID Enrollment",
                subtitle = "Step 1: Blink Straight → Step 2: Turn Left → Step 3: Turn Right"
            )
            GlossyCard(accentColor = p.accent) {
                OutlinedTextField(
                    value = studentName,
                    onValueChange = { studentName = it },
                    label = { Text("Student Name (e.g. Owshik)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("enroll_name_input")
                )
                OutlinedTextField(
                    value = studentId,
                    onValueChange = { studentId = it },
                    label = { Text("Student ID (optional, e.g. STU005)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("enroll_id_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    years.forEach { yr ->
                        FilterChip(
                            selected = selectedYear == yr,
                            onClick = { selectedYear = yr },
                            label = { Text(yr, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                GlossyButton(
                    text = "Start 3-Step Camera Face Scan",
                    icon = Icons.Default.Face,
                    enabled = studentName.isNotBlank(),
                    onClick = {
                        onEnrollStudent(studentId, studentName, selectedYear, null)
                        studentName = ""
                        studentId = ""
                    },
                    modifier = Modifier.fillMaxWidth().testTag("start_face_enroll_btn")
                )
            }
        }

        if (enrollStatus.status != "IDLE" && enrollStatus.name.isNotBlank()) {
            item {
                val statusColor = when (enrollStatus.status) {
                    "COMPLETED" -> p.success
                    "FAILED" -> p.error
                    else -> p.warning
                }
                GlossyCard(accentColor = statusColor) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Enrollment: ${enrollStatus.name} (${enrollStatus.step}/${enrollStatus.totalSteps})",
                            fontWeight = FontWeight.Bold,
                            color = p.textPrimary
                        )
                        StatusPill(enrollStatus.status, statusColor, showDot = enrollStatus.status == "SCANNING")
                    }
                    Text(enrollStatus.instruction, style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
                    if (enrollStatus.capturedPoses.isNotEmpty()) {
                        Text(
                            "Captured angles: ${enrollStatus.capturedPoses.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textMuted
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Enrolled Students (${uiState.snapshot.enrolledStudents.size})",
                subtitle = "Stored with multi-angle templates for accurate class-wise attendance"
            )
        }

        items(uiState.snapshot.enrolledStudents) { stu ->
            GlossyCard(accentColor = p.success, cornerRadius = 14.dp, contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${stu.name} (${stu.id})", fontWeight = FontWeight.Bold, color = p.textPrimary)
                        Text(
                            "Class: ${stu.classYear} • Angles: ${stu.anglesEnrolled.ifEmpty { listOf("straight") }.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textMuted
                        )
                    }
                    StatusPill("${stu.anglesEnrolled.size.coerceAtLeast(1)}x", p.accent)
                }
                if (stu.thumbnailB64.isNotBlank()) {
                    Base64SnapshotImage(stu.thumbnailB64)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(76.dp)) }
    }
}

@Composable
private fun AttendanceSubScreen(
    uiState: RobotUiState,
    onDateChange: (String) -> Unit,
    onBuildDailyCsv: () -> String,
    onBuildMonthlyCsv: () -> String
) {
    val p = LocalRobotPalette.current
    val context = LocalContext.current
    val report = uiState.snapshot.attendance
    val monthly = uiState.snapshot.monthlySummary
    var dateInput by remember(uiState.selectedAttendanceDate) { mutableStateOf(uiState.selectedAttendanceDate) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Rolling 1-Month Attendance % Summary Card
        item {
            SectionHeader(
                title = "Rolling 1-Month Attendance Summary",
                subtitle = if (monthly.windowStart.isNotBlank()) "${monthly.windowStart} to ${monthly.windowEnd} (auto-pruned daily)"
                else "Automatic 1-month retention window"
            )
            GlossyCard(accentColor = if (monthly.lowAttendanceCount > 0) p.warning else p.success) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Tracked: ${monthly.totalStudentsTracked} students", fontWeight = FontWeight.Bold, color = p.textPrimary)
                        Text(
                            "Below ${monthly.lowAttendanceThresholdPct.toInt()}%: ${monthly.lowAttendanceCount}",
                            color = if (monthly.lowAttendanceCount > 0) p.error else p.success,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(onClick = {
                        val csv = onBuildMonthlyCsv()
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "Monthly_Attendance_Summary.csv")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Monthly CSV"))
                    }) {
                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Monthly CSV")
                    }
                }
                monthly.students.forEach { st ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${st.name} (${st.classYear.ifBlank { st.studentId }})",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textPrimary
                        )
                        StatusPill(
                            label = "${st.attendancePct}% (${st.daysPresent}/${st.totalDays})",
                            color = if (st.lowAttendance) p.error else p.success
                        )
                    }
                }
            }
        }

        // Daily Attendance Lookup
        item {
            SectionHeader(title = "Daily Attendance Roster", subtitle = "Filter by YYYY-MM-DD")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = { dateInput = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { onDateChange(dateInput.trim()) }) { Text("Load") }
            }
        }

        item {
            GlossyCard(accentColor = p.accent, contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Present: ${report.totalPresent}", color = p.success, fontWeight = FontWeight.Bold)
                        Text("Absent: ${report.totalAbsent}", color = p.error, fontWeight = FontWeight.Bold)
                        if (report.location.isNotBlank()) {
                            Text("Class: ${report.location}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                        }
                    }
                    OutlinedButton(onClick = {
                        val csv = onBuildDailyCsv()
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "Attendance_${report.date}.csv")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Daily CSV"))
                    }) {
                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Daily CSV")
                    }
                }
            }
        }

        items(report.present + report.absent) { rec ->
            val isPresent = rec.status.equals("PRESENT", ignoreCase = true)
            GlossyCard(accentColor = if (isPresent) p.success else p.error, cornerRadius = 14.dp, contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${rec.name} (${rec.studentId})", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                        Text(
                            if (isPresent) "Confidence: ${(rec.confidence * 100).toInt()}% • Angle: ${rec.panAngleDeg}°"
                            else "Not detected during 180° scan",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textMuted
                        )
                    }
                    StatusPill(rec.status, if (isPresent) p.success else p.error)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(76.dp)) }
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
            }.getOrNull()?.let { text -> content = text }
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
                GlossyButton(
                    text = "Send to Robot",
                    icon = Icons.Default.Check,
                    onClick = { onUploadSyllabus(title, content) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item { Spacer(modifier = Modifier.height(76.dp)) }
    }
}

@Composable
private fun QaHistorySubScreen(
    uiState: RobotUiState,
    onAskQuestion: (String) -> Unit
) {
    val p = LocalRobotPalette.current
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
                }) { Icon(Icons.AutoMirrored.Filled.Send, null) }
            }
        }

        items(uiState.snapshot.qaHistory) { qa ->
            GlossyCard(accentColor = if (qa.replyLang == "ta") p.accentDeep else p.accent) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(if (qa.replyLang == "ta") "தமிழ்" else "EN", p.accent)
                    if (qa.researched) StatusPill("Researched", p.success)
                    if (qa.topic.isNotBlank()) StatusPill(qa.topic.take(22), p.warning)
                }
                Text("Q: ${qa.question}", fontWeight = FontWeight.Bold, color = p.textPrimary)
                Text("A: ${qa.answer}", style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
            }
        }
        item { Spacer(modifier = Modifier.height(76.dp)) }
    }
}
