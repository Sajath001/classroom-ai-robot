package com.classroomrobot.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.ui.components.*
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
                    text = { Text(title, maxLines = 1, fontWeight = if (selectedSubTab == idx) FontWeight.Bold else FontWeight.Medium) },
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
    var rosterFilter by remember { mutableStateOf("All") }
    val enrollStatus = uiState.snapshot.enrollmentStatus
    val years = listOf("1st Year", "2nd Year", "3rd Year")

    val filteredStudents = remember(uiState.snapshot.enrolledStudents, rosterFilter) {
        if (rosterFilter == "All") uiState.snapshot.enrolledStudents
        else uiState.snapshot.enrolledStudents.filter { it.classYear.equals(rosterFilter, ignoreCase = true) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Real-Time 3-Step Face ID Enrollment",
                subtitle = "Guided live scan: Blink Straight → Turn Left → Turn Right"
            )
            GlossyCard(accentColor = p.accent) {
                StepProgressRow(
                    steps = listOf("Blink Straight", "Turn Left", "Turn Right"),
                    completedSteps = enrollStatus.capturedPoses.size,
                    activeStep = if (enrollStatus.status == "SCANNING") enrollStatus.step.coerceIn(1, 3) else 0
                )

                OutlinedTextField(
                    value = studentName,
                    onValueChange = { studentName = it },
                    label = { Text("Student Name (e.g. Owshik)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("enroll_name_input")
                )
                OutlinedTextField(
                    value = studentId,
                    onValueChange = { studentId = it },
                    label = { Text("Student ID (optional, e.g. STU005)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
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
                title = "Enrolled Students (${filteredStudents.size})",
                subtitle = "Filter by class year — used automatically during Attendance"
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                (listOf("All") + years).forEach { filter ->
                    FilterChip(
                        selected = rosterFilter == filter,
                        onClick = { rosterFilter = filter },
                        label = { Text(filter, maxLines = 1) }
                    )
                }
            }
        }

        if (filteredStudents.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Face,
                    title = "No Enrolled Students in $rosterFilter",
                    subtitle = "Enter a student name above and tap Start 3-Step Camera Face Scan."
                )
            }
        }

        items(filteredStudents) { stu ->
            GlossyCard(accentColor = p.success, cornerRadius = 16.dp, contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconBadge(icon = Icons.Default.Person, tint = p.success, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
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

        item { Spacer(modifier = Modifier.height(80.dp)) }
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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Rolling 1-Month Attendance Summary with Visual Bars
        item {
            SectionHeader(
                title = "Rolling 1-Month Attendance Summary",
                subtitle = if (monthly.windowStart.isNotBlank()) "${monthly.windowStart} to ${monthly.windowEnd} (auto-pruned daily)"
                else "Automatic 1-month retention window"
            )
            GlossyCard(accentColor = if (monthly.lowAttendanceCount > 0) p.warning else p.success) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiMetricTile(
                        label = "Tracked",
                        value = "${monthly.totalStudentsTracked}",
                        accent = p.accent,
                        sublabel = "Students",
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricTile(
                        label = "Below ${monthly.lowAttendanceThresholdPct.toInt()}%",
                        value = "${monthly.lowAttendanceCount}",
                        accent = if (monthly.lowAttendanceCount > 0) p.error else p.success,
                        sublabel = if (monthly.lowAttendanceCount > 0) "At Risk" else "All Good",
                        modifier = Modifier.weight(1f)
                    )
                }

                monthly.students.forEach { st ->
                    val pctColor = if (st.lowAttendance) p.error else p.success
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${st.name} (${st.classYear.ifBlank { st.studentId }})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = p.textPrimary
                            )
                            Text(
                                "${st.attendancePct}% (${st.daysPresent}/${st.totalDays})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = pctColor
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (st.attendancePct / 100.0).toFloat().coerceIn(0f, 1f) },
                            color = pctColor,
                            trackColor = p.progressTrack,
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        val csv = onBuildMonthlyCsv()
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "Monthly_Attendance_Summary.csv")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Monthly CSV"))
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Full Monthly Summary CSV")
                }
            }
        }

        // 2. Daily Attendance Lookup
        item {
            SectionHeader(title = "Daily Attendance Roster", subtitle = "Filter by YYYY-MM-DD")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = { dateInput = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onDateChange(dateInput.trim()) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(54.dp)
                ) { Text("Load") }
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
                    OutlinedButton(
                        onClick = {
                            val csv = onBuildDailyCsv()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, "Attendance_${report.date}.csv")
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            context.startActivity(Intent.createChooser(intent, "Export Daily CSV"))
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Daily CSV")
                    }
                }
            }
        }

        val dailyRows = report.present + report.absent
        if (dailyRows.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Info,
                    title = "No Daily Records for ${report.date}",
                    subtitle = "Run Mode 2 (Attendance Scan) on the robot to record today's class roster."
                )
            }
        }

        items(dailyRows) { rec ->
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

        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}

@Composable
private fun SyllabusSubScreen(onUploadSyllabus: (String, String) -> Unit) {
    val p = LocalRobotPalette.current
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
            GlossyCard(accentColor = p.accent) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Course / Syllabus Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Paste syllabus modules or pick a .txt/.md file") },
                    minLines = 6,
                    maxLines = 12,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("text/plain", "text/markdown", "text/*")) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(50.dp)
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
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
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
            GlossyCard(accentColor = p.accent) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        label = { Text("Type question (e.g. PWM என்றால் என்ன?)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (question.isNotBlank()) {
                                onAskQuestion(question)
                                question = ""
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(54.dp)
                    ) { Icon(Icons.AutoMirrored.Filled.Send, null) }
                }
            }
        }

        if (uiState.snapshot.qaHistory.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Star,
                    title = "No Q&A History Yet",
                    subtitle = "Ask a question in Tamil, Tanglish, or English above to see Gemini researched answers."
                )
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
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}
