package com.classroomrobot.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.EnrolledStudent
import com.classroomrobot.app.model.LessonDay
import com.classroomrobot.app.model.LessonPlan
import com.classroomrobot.app.model.StudentProfile
import com.classroomrobot.app.ui.components.*
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.util.AppTtsSpeaker
import com.classroomrobot.app.util.ShareSummaryHelper
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun ClassroomHubScreen(
    uiState: RobotUiState,
    onAddStudent: (studentId: String, name: String, classYear: String, rollNo: String, department: String) -> Unit,
    onEnrollStudent: (studentId: String, name: String, classYear: String, imageB64: String?) -> Unit,
    onConfirmEnroll: () -> Unit,
    onReattemptEnroll: () -> Unit,
    onCancelEnroll: () -> Unit,
    onUploadSyllabus: (String, String) -> Unit,
    onSetNextLessonDay: (Int) -> Unit = {},
    onToggleLessonDayDone: (Int) -> Unit = {},
    onGenerateQuiz: (LessonDay, String) -> Unit = { _, _ -> },
    onClearQuiz: () -> Unit = {},
    onDateChange: (String) -> Unit,
    onAskQuestion: (String) -> Unit,
    onBuildDailyCsv: () -> String,
    onBuildMonthlyCsv: () -> String
) {
    val p = LocalRobotPalette.current
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Students", "Face ID", "Attendance", "Syllabus", "Q&A")

    Column(modifier = Modifier.fillMaxSize().testTag("classroom_screen")) {
        ScrollableTabRow(
            selectedTabIndex = selectedSubTab.coerceAtMost(tabs.lastIndex),
            containerColor = p.navSurface,
            contentColor = p.accent,
            edgePadding = 8.dp
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
                    text = {
                        Text(
                            title,
                            maxLines = 1,
                            fontWeight = if (selectedSubTab == idx) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier.testTag("class_tab_$idx")
                )
            }
        }

        when (selectedSubTab) {
            0 -> StudentsDirectorySubScreen(
                uiState = uiState,
                onAddStudent = onAddStudent,
                onOpenEnrollForStudent = { stu ->
                    selectedSubTab = 1
                    onEnrollStudent(stu.id, stu.name, stu.classYear, null)
                },
                onGoToFaceEnrollTab = { selectedSubTab = 1 }
            )
            1 -> FaceIdEnrollmentSubScreen(
                uiState = uiState,
                onEnrollStudent = onEnrollStudent,
                onConfirmEnroll = onConfirmEnroll,
                onReattemptEnroll = onReattemptEnroll,
                onCancelEnroll = onCancelEnroll
            )
            2 -> AttendanceSubScreen(uiState, onDateChange, onBuildDailyCsv, onBuildMonthlyCsv)
            3 -> SyllabusSubScreen(
                uiState = uiState,
                lessonPlan = uiState.snapshot.lessonPlan,
                onUploadSyllabus = onUploadSyllabus,
                onSetNextLessonDay = onSetNextLessonDay,
                onToggleLessonDayDone = onToggleLessonDayDone,
                onGenerateQuiz = onGenerateQuiz,
                onClearQuiz = onClearQuiz
            )
            else -> QaHistorySubScreen(uiState, onAskQuestion)
        }
    }
}

private data class StudentEnrollmentRow(
    val id: String,
    val name: String,
    val classYear: String,
    val rollNo: String,
    val department: String,
    val enrolled: EnrolledStudent?
)

private fun buildCombinedStudentRoster(
    registry: List<StudentProfile>,
    enrolled: List<EnrolledStudent>
): List<StudentEnrollmentRow> {
    val enrolledById = enrolled.associateBy { it.id.uppercase() }
    val seen = mutableSetOf<String>()
    val rows = mutableListOf<StudentEnrollmentRow>()

    registry.forEach { stu ->
        val key = stu.id.uppercase()
        seen.add(key)
        rows.add(
            StudentEnrollmentRow(
                id = stu.id,
                name = stu.name,
                classYear = stu.classYear,
                rollNo = stu.rollNo,
                department = stu.department,
                enrolled = enrolledById[key]
            )
        )
    }
    enrolled.forEach { enr ->
        val key = enr.id.uppercase()
        if (key !in seen) {
            rows.add(
                StudentEnrollmentRow(
                    id = enr.id,
                    name = enr.name,
                    classYear = enr.classYear,
                    rollNo = "",
                    department = "",
                    enrolled = enr
                )
            )
        }
    }
    return rows
}

@Composable
private fun StudentsDirectorySubScreen(
    uiState: RobotUiState,
    onAddStudent: (studentId: String, name: String, classYear: String, rollNo: String, department: String) -> Unit,
    onOpenEnrollForStudent: (StudentEnrollmentRow) -> Unit,
    onGoToFaceEnrollTab: () -> Unit
) {
    val p = LocalRobotPalette.current
    var nameInput by remember { mutableStateOf("") }
    var idInput by remember { mutableStateOf("") }
    var rollInput by remember { mutableStateOf("") }
    var deptInput by remember { mutableStateOf(uiState.currentUser?.department?.ifBlank { "ECE" } ?: "ECE") }
    var selectedYear by remember { mutableStateOf(uiState.snapshot.status.currentLocation.ifBlank { "1st Year" }) }
    var classFilter by remember { mutableStateOf("All") }
    var enrollFilter by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    val years = listOf("1st Year", "2nd Year", "3rd Year")

    val allRows = remember(uiState.snapshot.studentRegistry, uiState.snapshot.enrolledStudents) {
        buildCombinedStudentRoster(uiState.snapshot.studentRegistry, uiState.snapshot.enrolledStudents)
    }
    val filteredRows = remember(allRows, classFilter, enrollFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allRows.filter { row ->
            val matchClass = classFilter == "All" || row.classYear.equals(classFilter, ignoreCase = true)
            val matchEnroll = when (enrollFilter) {
                "Enrolled" -> row.enrolled != null
                "Not Enrolled" -> row.enrolled == null
                else -> true
            }
            val matchQuery = q.isBlank() ||
                row.name.lowercase().contains(q) ||
                row.id.lowercase().contains(q) ||
                row.rollNo.lowercase().contains(q)
            matchClass && matchEnroll && matchQuery
        }
    }
    val notEnrolledCount = allRows.count { it.enrolled == null }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("students_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Create Student Details (No Login)",
                subtitle = "Students do NOT get app accounts — details are stored for robot Face ID & attendance"
            )
            GlossyCard(accentColor = p.accent) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill("DETAILS ONLY • NO STUDENT LOGIN", p.accentDeep)
                    TextButton(onClick = onGoToFaceEnrollTab) {
                        Text("Enroll Face ID ($notEnrolledCount pending)", color = p.accent, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Student Full Name (e.g. Owshik)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("student_name_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = idInput,
                        onValueChange = { idInput = it },
                        label = { Text("Student ID (e.g. STU006)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).testTag("student_id_input")
                    )
                    OutlinedTextField(
                        value = rollInput,
                        onValueChange = { rollInput = it },
                        label = { Text("Roll No") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).testTag("student_roll_input")
                    )
                }
                OutlinedTextField(
                    value = deptInput,
                    onValueChange = { deptInput = it },
                    label = { Text("Department (e.g. ECE, CSE)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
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
                    text = "Save Student Details",
                    icon = Icons.Default.Person,
                    enabled = nameInput.isNotBlank(),
                    onClick = {
                        onAddStudent(idInput, nameInput, selectedYear, rollInput, deptInput)
                        nameInput = ""
                        idInput = ""
                        rollInput = ""
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_student_btn")
                )
            }
        }

        item {
            SectionHeader(
                title = "Student Directory (${filteredRows.size})",
                subtitle = "$notEnrolledCount waiting for Face ID enrollment"
            )
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search name, ID, or roll no") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                (listOf("All") + years).forEach { filter ->
                    FilterChip(
                        selected = classFilter == filter,
                        onClick = { classFilter = filter },
                        label = { Text(filter, maxLines = 1) }
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                listOf("All", "Enrolled", "Not Enrolled").forEach { ef ->
                    FilterChip(
                        selected = enrollFilter == ef,
                        onClick = { enrollFilter = ef },
                        label = { Text(ef, maxLines = 1) }
                    )
                }
            }
        }

        if (filteredRows.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Person,
                    title = "No Students in $classFilter",
                    subtitle = "Create a student profile above — then open Face ID to enroll their 3-angle face scan."
                )
            }
        }

        items(filteredRows, key = { it.id }) { stu ->
            val isEnrolled = stu.enrolled != null
            val accent = if (isEnrolled) p.success else p.warning
            GlossyCard(accentColor = accent, cornerRadius = 16.dp, contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconBadge(
                        icon = if (isEnrolled) Icons.Default.Check else Icons.Default.Face,
                        tint = accent,
                        size = 40.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${stu.name} (${stu.id})", fontWeight = FontWeight.Bold, color = p.textPrimary)
                        val meta = buildString {
                            append(stu.classYear)
                            if (stu.rollNo.isNotBlank()) append(" • Roll ${stu.rollNo}")
                            if (stu.department.isNotBlank()) append(" • ${stu.department}")
                        }
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                    }
                    StatusPill(if (isEnrolled) "ENROLLED" else "NOT ENROLLED", accent)
                }
                if (!isEnrolled) {
                    OutlinedButton(
                        onClick = { onOpenEnrollForStudent(stu) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Face, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Enroll Face ID with Robot Camera")
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}

@Composable
private fun FaceIdEnrollmentSubScreen(
    uiState: RobotUiState,
    onEnrollStudent: (String, String, String, String?) -> Unit,
    onConfirmEnroll: () -> Unit,
    onReattemptEnroll: () -> Unit,
    onCancelEnroll: () -> Unit
) {
    val p = LocalRobotPalette.current
    var statusFilter by remember { mutableStateOf("All") } // All | Not Enrolled | Enrolled
    var classFilter by remember { mutableStateOf("All") }
    var quickName by remember { mutableStateOf("") }
    var quickId by remember { mutableStateOf("") }
    var quickYear by remember { mutableStateOf(uiState.snapshot.status.currentLocation.ifBlank { "1st Year" }) }

    val years = listOf("1st Year", "2nd Year", "3rd Year")
    val enrollStatus = uiState.snapshot.enrollmentStatus
    val liveCamera = uiState.snapshot.liveCamera

    val allRows = remember(uiState.snapshot.studentRegistry, uiState.snapshot.enrolledStudents) {
        buildCombinedStudentRoster(uiState.snapshot.studentRegistry, uiState.snapshot.enrolledStudents)
    }
    val classFiltered = remember(allRows, classFilter) {
        if (classFilter == "All") allRows
        else allRows.filter { it.classYear.equals(classFilter, ignoreCase = true) }
    }
    val notEnrolledList = remember(classFiltered) { classFiltered.filter { it.enrolled == null } }
    val enrolledList = remember(classFiltered) { classFiltered.filter { it.enrolled != null } }

    val isSessionActive = enrollStatus.status in setOf("STARTING", "SCANNING", "CAPTURED", "REVIEW", "REATTEMPT")

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("face_enroll_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Enrollment Overview KPIs (Not Enrolled vs Enrolled)
        item {
            SectionHeader(
                title = "Face ID Enrollment Dashboard",
                subtitle = "1. Blink Straight → 2. Turn Left → 3. Turn Right → Staff OK / Reattempt"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KpiMetricTile(
                    label = "Not Enrolled",
                    value = "${notEnrolledList.size}",
                    accent = if (notEnrolledList.isNotEmpty()) p.warning else p.success,
                    sublabel = "Needs Face ID",
                    modifier = Modifier.weight(1f).testTag("kpi_not_enrolled")
                )
                KpiMetricTile(
                    label = "Enrolled",
                    value = "${enrolledList.size}",
                    accent = p.success,
                    sublabel = "3-Angle Verified",
                    modifier = Modifier.weight(1f).testTag("kpi_enrolled")
                )
            }
        }

        // 2. Live 3-Step Robot Camera Enrollment & Staff Review Card
        if (enrollStatus.status != "IDLE" && enrollStatus.name.isNotBlank()) {
            item {
                val statusColor = when (enrollStatus.status) {
                    "COMPLETED" -> p.success
                    "REVIEW" -> p.accentDeep
                    "FAILED", "EXPIRED", "CANCELLED" -> p.error
                    else -> p.warning
                }
                GlossyCard(accentColor = statusColor, modifier = Modifier.testTag("enroll_session_card")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${enrollStatus.name} (${enrollStatus.studentId})",
                                fontWeight = FontWeight.Bold,
                                color = p.textPrimary
                            )
                            Text(
                                "Attempt #${enrollStatus.attempt} • Step ${enrollStatus.step}/${enrollStatus.totalSteps}",
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textMuted
                            )
                        }
                        StatusPill(enrollStatus.status, statusColor, showDot = isSessionActive)
                    }

                    // Live Robot Camera preview while robot is in FACE_ENROLL mode
                    if (isSessionActive) {
                        if (liveCamera.frameB64.isNotBlank()) {
                            Base64SnapshotImage(liveCamera.frameB64)
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(p.accent.copy(alpha = if (p.isDark) 0.16f else 0.08f))
                                    .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                    .padding(12.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Default.Face, contentDescription = null, tint = p.accent, modifier = Modifier.size(30.dp))
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Robot Camera Open — FACE_ENROLL Mode",
                                        fontWeight = FontWeight.Bold,
                                        color = p.textPrimary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "1. Look straight & blink • 2. Turn left • 3. Turn right",
                                        color = p.textMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    StepProgressRow(
                        steps = listOf("Blink Straight", "Turn Left", "Turn Right"),
                        completedSteps = enrollStatus.capturedPoses.size,
                        activeStep = if (enrollStatus.status in setOf("STARTING", "SCANNING", "REATTEMPT")) {
                            enrollStatus.step.coerceIn(1, 3)
                        } else 0
                    )

                    Text(
                        enrollStatus.instruction,
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textPrimary,
                        modifier = Modifier.testTag("enroll_instruction_text")
                    )
                }
            }

            // Staff Review & Approval Card (3 Pose Previews + OK / Reattempt / Cancel)
            if (enrollStatus.status == "REVIEW") {
                item {
                    GlossyCard(accentColor = p.success, modifier = Modifier.testTag("enroll_review_card")) {
                        Text(
                            "Staff Check — Verify all 3 captured angles before saving:",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall,
                            color = p.accentDeep
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                "straight" to "1. Straight\n(Blink)",
                                "left" to "2. Left\nSide",
                                "right" to "3. Right\nSide"
                            ).forEach { (poseKey, label) ->
                                val previewB64 = enrollStatus.previews[poseKey].orEmpty()
                                val captured = poseKey in enrollStatus.capturedPoses
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(p.cardSurfaceElevated)
                                        .border(1.dp, (if (captured) p.success else p.borderSubtle).copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                        .padding(6.dp)
                                ) {
                                    if (previewB64.isNotBlank()) {
                                        Base64SnapshotImage(previewB64, modifier = Modifier.height(78.dp))
                                    } else {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(62.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(p.success.copy(alpha = 0.12f))
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = p.success)
                                        }
                                    }
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = p.textPrimary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            GlossyButton(
                                text = "OK — Save Face ID",
                                icon = Icons.Default.Check,
                                gradientColors = listOf(Color(0xFF15803D), Color(0xFF16A34A)),
                                contentColor = Color.White,
                                onClick = onConfirmEnroll,
                                modifier = Modifier.weight(1.2f).testTag("enroll_ok_btn")
                            )
                            OutlinedButton(
                                onClick = onReattemptEnroll,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(50.dp).testTag("enroll_reattempt_btn")
                            ) {
                                Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reattempt", fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(
                            onClick = onCancelEnroll,
                            modifier = Modifier.align(Alignment.End).testTag("enroll_cancel_btn")
                        ) {
                            Text("Cancel Enrollment", color = p.error)
                        }
                    }
                }
            }
        }

        // 3. Filter Pills (Enrollment Status + Class Year)
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("All", "Not Enrolled", "Enrolled").forEach { st ->
                    FilterChip(
                        selected = statusFilter == st,
                        onClick = { statusFilter = st },
                        label = { Text(st, maxLines = 1) },
                        modifier = Modifier.weight(1f).testTag("filter_status_${st.lowercase().replace(' ', '_')}")
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                (listOf("All") + years).forEach { yr ->
                    FilterChip(
                        selected = classFilter == yr,
                        onClick = { classFilter = yr },
                        label = { Text(yr, maxLines = 1) }
                    )
                }
            }
        }

        // 4. NOT ENROLLED STUDENTS SECTION
        if (statusFilter == "All" || statusFilter == "Not Enrolled") {
            item {
                SectionHeader(
                    title = "Not Enrolled Students (${notEnrolledList.size})",
                    subtitle = "Tap Enroll to open the robot camera and capture 3-step Face ID"
                )
            }
            if (notEnrolledList.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Check,
                        title = "All Students Enrolled!",
                        subtitle = "Every student in this filter already has a 3-angle Face ID."
                    )
                }
            }
            items(notEnrolledList, key = { "ne_${it.id}" }) { stu ->
                GlossyCard(accentColor = p.warning, cornerRadius = 16.dp, contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconBadge(icon = Icons.Default.Face, tint = p.warning, size = 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${stu.name} (${stu.id})", fontWeight = FontWeight.Bold, color = p.textPrimary)
                            val sub = buildString {
                                append(stu.classYear)
                                if (stu.rollNo.isNotBlank()) append(" • Roll ${stu.rollNo}")
                            }
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                        }
                        Button(
                            onClick = { onEnrollStudent(stu.id, stu.name, stu.classYear, null) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("enroll_btn_${stu.id}")
                        ) {
                            Text("Enroll")
                        }
                    }
                }
            }
        }

        // 5. ENROLLED STUDENTS SECTION
        if (statusFilter == "All" || statusFilter == "Enrolled") {
            item {
                SectionHeader(
                    title = "Enrolled Students (${enrolledList.size})",
                    subtitle = "Verified 3-angle Face IDs used during classroom attendance"
                )
            }
            if (enrolledList.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Face,
                        title = "No Enrolled Students Yet",
                        subtitle = "Tap Enroll on any student above to start their 3-step Face ID scan."
                    )
                }
            }
            items(enrolledList, key = { "en_${it.id}" }) { stu ->
                val enr = stu.enrolled!!
                GlossyCard(accentColor = p.success, cornerRadius = 16.dp, contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconBadge(icon = Icons.Default.Check, tint = p.success, size = 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${stu.name} (${stu.id})", fontWeight = FontWeight.Bold, color = p.textPrimary)
                            Text(
                                "${stu.classYear} • Angles: ${enr.anglesEnrolled.ifEmpty { listOf("straight") }.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { onEnrollStudent(stu.id, stu.name, stu.classYear, null) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("reenroll_btn_${stu.id}")
                        ) {
                            Text("Re-Enroll")
                        }
                    }
                    if (enr.thumbnailB64.isNotBlank()) {
                        Base64SnapshotImage(enr.thumbnailB64)
                    }
                }
            }
        }

        // 6. Quick Direct Enroll Form (optional shortcut)
        item {
            SectionHeader(
                title = "Quick Direct Face ID Enroll",
                subtitle = "Or enroll a student immediately without adding to directory first"
            )
            GlossyCard(accentColor = p.accent) {
                OutlinedTextField(
                    value = quickName,
                    onValueChange = { quickName = it },
                    label = { Text("Student Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("enroll_name_input")
                )
                OutlinedTextField(
                    value = quickId,
                    onValueChange = { quickId = it },
                    label = { Text("Student ID (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("enroll_id_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    years.forEach { yr ->
                        FilterChip(
                            selected = quickYear == yr,
                            onClick = { quickYear = yr },
                            label = { Text(yr, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                GlossyButton(
                    text = "Start 3-Step Camera Face Scan",
                    icon = Icons.Default.Face,
                    enabled = quickName.isNotBlank(),
                    onClick = {
                        onEnrollStudent(quickId, quickName, quickYear, null)
                        quickName = ""
                        quickId = ""
                    },
                    modifier = Modifier.fillMaxWidth().testTag("start_face_enroll_btn")
                )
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

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("CSV", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            val msg = ShareSummaryHelper.buildAttendanceShareText(uiState.snapshot.attendance)
                            ShareSummaryHelper.shareText(context, "Share Absentee Summary", msg)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.3f)
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("WhatsApp / SMS", maxLines = 1)
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Daily Attendance Roster",
                subtitle = if (uiState.snapshot.availableAttendanceDates.isNotEmpty())
                    "Showing ${report.date} • Tap any saved Firebase date below"
                else "Filter by YYYY-MM-DD"
            )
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
            if (uiState.snapshot.availableAttendanceDates.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    uiState.snapshot.availableAttendanceDates.take(10).forEach { savedDate ->
                        FilterChip(
                            selected = report.date == savedDate,
                            onClick = {
                                dateInput = savedDate
                                onDateChange(savedDate)
                            },
                            label = { Text(savedDate, maxLines = 1) }
                        )
                    }
                }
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
private fun SyllabusSubScreen(
    uiState: RobotUiState,
    lessonPlan: LessonPlan,
    onUploadSyllabus: (String, String) -> Unit,
    onSetNextLessonDay: (Int) -> Unit,
    onToggleLessonDayDone: (Int) -> Unit,
    onGenerateQuiz: (LessonDay, String) -> Unit,
    onClearQuiz: () -> Unit
) {
    val p = LocalRobotPalette.current
    val context = LocalContext.current
    var title by remember { mutableStateOf("EE301_Robotics") }
    var content by remember { mutableStateOf("") }
    var expandedDay by remember { mutableIntStateOf(-1) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text -> content = text }
        }
    }

    val completedCount = lessonPlan.days.count { it.completed }
    val progressFrac = if (lessonPlan.days.isNotEmpty()) {
        completedCount.toFloat() / lessonPlan.days.size.toFloat()
    } else 0f

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("syllabus_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Upload Course Syllabus",
                subtitle = "Gemini AI converts this into a day-by-day spoken lesson plan"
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
                    minLines = 4,
                    maxLines = 10,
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
                        text = "Send & Plan",
                        icon = Icons.Default.Check,
                        onClick = { onUploadSyllabus(title, content) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Day-by-Day Lesson Plan Section
        item {
            SectionHeader(
                title = "Day-by-Day Lesson Plan",
                subtitle = if (lessonPlan.courseTitle.isNotBlank()) lessonPlan.courseTitle
                else "Synced from Firebase /robot/lesson_plan"
            )
        }

        if (lessonPlan.days.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Info,
                    title = "No Lesson Plan Generated Yet",
                    subtitle = "Upload a syllabus above and tap Send & Plan to generate a day-by-day teaching schedule."
                )
            }
        } else {
            item {
                GlossyCard(accentColor = p.success, contentPadding = 14.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        KpiMetricTile(
                            label = "Total Days",
                            value = "${lessonPlan.days.size}",
                            accent = p.accent,
                            sublabel = "Scheduled",
                            modifier = Modifier.weight(1f)
                        )
                        KpiMetricTile(
                            label = "Completed",
                            value = "$completedCount/${lessonPlan.days.size}",
                            accent = p.success,
                            sublabel = "${(progressFrac * 100).toInt()}% Done",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progressFrac.coerceIn(0f, 1f) },
                        color = p.success,
                        trackColor = p.progressTrack,
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp))
                    )
                }
            }

            items(lessonPlan.days.indices.toList(), key = { "lesson_day_$it" }) { idx ->
                val day = lessonPlan.days[idx]
                val isNext = !day.completed && idx == lessonPlan.currentDayIndex
                val accent = when {
                    day.completed -> p.success
                    isNext -> p.accentDeep
                    else -> p.accent
                }
                val badgeLabel = when {
                    day.completed -> "COMPLETED"
                    isNext -> "UP NEXT"
                    else -> "PENDING"
                }

                val isExpanded = expandedDay == day.day || (expandedDay == -1 && isNext)
                GlossyCard(
                    accentColor = accent,
                    cornerRadius = 16.dp,
                    contentPadding = 14.dp,
                    modifier = Modifier.testTag("lesson_day_card_${day.day}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedDay = if (isExpanded) -2 else day.day },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${if (isExpanded) "▾" else "▸"} Day ${day.day}: ${day.topic}",
                            fontWeight = FontWeight.Bold,
                            color = p.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        StatusPill(badgeLabel, accent, showDot = isNext)
                    }

                    if (isExpanded) {
                        if (day.keyPoints.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                day.keyPoints.forEach { pt ->
                                    Text(
                                        text = "• $pt",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.textPrimary
                                    )
                                }
                            }
                        }

                        if (day.quizQuestion.isNotBlank()) {
                            Surface(
                                color = p.accentSoft.copy(alpha = if (p.isDark) 0.25f else 0.45f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Quiz: ${day.quizQuestion}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = p.accentDeep,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            if (!isNext && !day.completed) {
                                Button(
                                    onClick = { onSetNextLessonDay(idx) },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Set Next Day") }
                            }
                            OutlinedButton(
                                onClick = { onToggleLessonDayDone(idx) },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (day.completed) "Mark Pending" else "Mark Done")
                            }
                            OutlinedButton(
                                onClick = { onGenerateQuiz(day, uiState.config.languageMode) },
                                shape = RoundedCornerShape(10.dp),
                                enabled = !uiState.isGeneratingQuiz
                            ) {
                                Text(if (uiState.isGeneratingQuiz) "Generating..." else "5-Q Quiz")
                            }
                        }
                    }
                }
            }
        }

        if (uiState.quizQuestions.isNotEmpty()) {
            item {
                GlossyCard(accentColor = p.success, contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Quiz: ${uiState.quizTopic}", fontWeight = FontWeight.ExtraBold, color = p.textPrimary, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearQuiz) { Text("Close") }
                    }
                    uiState.quizQuestions.forEachIndexed { qi, qq ->
                        Text("${qi + 1}. ${qq.question}", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                        qq.options.forEachIndexed { oi, opt ->
                            val isAns = oi == qq.correctIndex
                            Text(
                                text = "   ${if (isAns) "✓" else "•"} $opt",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isAns) p.success else p.textMuted,
                                fontWeight = if (isAns) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                        if (qq.explanation.isNotBlank()) {
                            Text("   Note: ${qq.explanation}", style = MaterialTheme.typography.labelSmall, color = p.textMuted)
                        }
                        HorizontalDivider(color = p.divider)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(100.dp)) }
    }
}

@Composable
private fun QaHistorySubScreen(
    uiState: RobotUiState,
    onAskQuestion: (String) -> Unit
) {
    val p = LocalRobotPalette.current
    val context = LocalContext.current
    val tts = remember(context) { AppTtsSpeaker(context) }
    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(if (qa.replyLang == "ta") "தமிழ்" else "EN", p.accent)
                        if (qa.researched) StatusPill("Researched", p.success)
                        if (qa.topic.isNotBlank()) StatusPill(qa.topic.take(18), p.warning)
                    }
                    TextButton(
                        onClick = { tts.speak(qa.answer, qa.replyLang) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Speak", fontWeight = FontWeight.Bold, color = p.accent)
                    }
                }
                Text("Q: ${qa.question}", fontWeight = FontWeight.Bold, color = p.textPrimary)
                Text("A: ${qa.answer}", style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
            }
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}
