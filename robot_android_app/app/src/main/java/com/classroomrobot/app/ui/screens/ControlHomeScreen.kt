package com.classroomrobot.app.ui.screens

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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.model.*
import com.classroomrobot.app.ui.components.*
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun ControlHomeScreen(
    uiState: RobotUiState,
    onTriggerMode: (RobotMode) -> Unit,
    onSelectLocation: (String) -> Unit,
    onSelectLanguage: (LanguageMode) -> Unit,
    onAssignWork: (title: String, className: String, mode: RobotMode, assignedStaff: String, timeSlot: String, instructions: String) -> Unit,
    onStartAssignment: (WorkAssignment) -> Unit,
    onCompleteAssignment: (WorkAssignment) -> Unit,
    onCancelAssignment: (WorkAssignment) -> Unit,
    onBookClass: (className: String, subject: String, timeSlot: String, mode: RobotMode) -> Unit,
    onStartBooking: (ClassBooking) -> Unit,
    onCompleteBooking: (ClassBooking) -> Unit,
    onCancelBooking: (ClassBooking) -> Unit,
    onSaveTimetable: (day: String, time: String, location: String, subject: String, mode: RobotMode) -> Unit = { _, _, _, _, _ -> },
    onDeleteTimetable: (String) -> Unit = {},
    onRefresh: () -> Unit = {}
) {
    val p = LocalRobotPalette.current
    val status = uiState.snapshot.status
    val ack = uiState.snapshot.commandAck
    val bookings = uiState.snapshot.bookings
    val assignments = uiState.snapshot.assignments
    val staffUsers = remember(uiState.snapshot.managedUsers) {
        uiState.snapshot.managedUsers.filter { it.role == "staff" && it.active }
    }
    val currentUser = uiState.currentUser
    val activeBooking = bookings.firstOrNull { it.status == "IN_PROGRESS" }
    val nextBooked = bookings.firstOrNull { it.status == "BOOKED" }

    var assignTitleInput by remember { mutableStateOf("") }
    var assignClassInput by remember { mutableStateOf(status.currentLocation.ifBlank { "1st Year" }) }
    var assignMode by remember { mutableStateOf(RobotMode.TUTOR) }
    var assignStaffInput by remember { mutableStateOf("") }
    var assignSlotInput by remember { mutableStateOf("09:30 - 10:20") }
    var assignNotesInput by remember { mutableStateOf("") }

    var classNameInput by remember { mutableStateOf("") }
    var subjectInput by remember { mutableStateOf("") }
    var timeSlotInput by remember { mutableStateOf("10:30 - 11:20") }
    var bookingMode by remember { mutableStateOf(RobotMode.TUTOR) }

    val quickSlots = listOf("09:30 - 10:20", "10:30 - 11:20", "11:30 - 12:20", "02:00 - 03:00")

    val launchableModes = listOf(
        Triple(RobotMode.TUTOR, Icons.Default.Info, p.accent),
        Triple(RobotMode.ATTENDANCE, Icons.Default.Face, p.success),
        Triple(RobotMode.LAB_ASSISTANT, Icons.Default.ShoppingCart, p.warning),
        Triple(RobotMode.CIRCUIT_DEBUG, Icons.Default.Build, p.accentDeep),
        Triple(RobotMode.EXAM_PROCTOR, Icons.Default.Warning, p.error)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("home_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Hero Telemetry & Pi 5 Health Card
        item {
            val availabilityLabel = when {
                status.motors.estopActive -> "E-STOP LOCKED"
                status.state.equals("FACE_ENROLL", ignoreCase = true) -> "FACE ENROLLING"
                activeBooking != null -> "IN CLASS"
                nextBooked != null -> "BOOKED"
                else -> "AVAILABLE"
            }
            val availabilityColor = when (availabilityLabel) {
                "E-STOP LOCKED" -> p.error
                "FACE ENROLLING" -> p.accentDeep
                "IN CLASS" -> p.warning
                "BOOKED" -> p.accent
                else -> p.success
            }

            GlossyCard(accentColor = availabilityColor, contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = when {
                            status.online -> "ROBOT ONLINE"
                            uiState.firebaseConnected -> "DB LIVE • STANDBY"
                            else -> "OFFLINE"
                        },
                        color = when {
                            status.online -> p.success
                            uiState.firebaseConnected -> p.accent
                            else -> p.error
                        },
                        showDot = true
                    )
                    StatusPill(label = availabilityLabel, color = availabilityColor, showDot = true)
                    StatusPill(
                        label = if (status.simulationMode) "PC SIM" else "PI 5",
                        color = p.accent
                    )
                }

                Text(
                    text = "Location: ${status.currentLocation}",
                    style = MaterialTheme.typography.titleLarge,
                    color = p.textPrimary,
                    modifier = Modifier.testTag("current_location_text")
                )

                if (activeBooking != null) {
                    Surface(
                        color = p.warning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Active Class: ${activeBooking.className} • ${activeBooking.subject}",
                                fontWeight = FontWeight.Bold,
                                color = p.warning
                            )
                            Text(
                                text = "${activeBooking.staffName} (${activeBooking.department}) • ${activeBooking.timeSlot}",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textPrimary
                            )
                        }
                    }
                }

                // 2x2 KPI Telemetry Grid
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiMetricTile(
                        label = "Active Mode",
                        value = status.state,
                        accent = p.accent,
                        sublabel = "Head ${status.headState.state}",
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricTile(
                        label = "Pi 5 CPU",
                        value = if (status.system.cpuTempC > 0) "${status.system.cpuTempC.roundToInt()}°C" else "--",
                        accent = if (status.system.overheating) p.error else p.success,
                        sublabel = "RAM ${status.system.ramPct.roundToInt()}%",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiMetricTile(
                        label = "12V Battery",
                        value = status.battery.batteryPct?.let { "${it.roundToInt()}%" } ?: "--",
                        accent = if (status.battery.lowBattery) p.error else p.success,
                        sublabel = status.battery.voltage?.let { "${it}V" } ?: "Not connected",
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricTile(
                        label = "Wi-Fi Signal",
                        value = status.system.wifiSignalPct?.let { "$it%" } ?: "--",
                        accent = p.accentDeep,
                        sublabel = status.system.wifiRssiDbm?.let { "$it dBm" } ?: "Cloud Sync",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    KpiMetricTile(
                        label = "Drive & Servos",
                        value = status.controls.driveDirection,
                        accent = if (status.controls.driveDirection == "STOPPED") p.textMuted else p.success,
                        sublabel = "Pan ${status.controls.panAngleDeg.roundToInt()}° • Chin ${status.controls.chinState}",
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricTile(
                        label = "Last Control",
                        value = status.controls.lastAction,
                        accent = p.accent,
                        sublabel = "Obstacle ${if (status.controls.obstacleAvoidance) "ON" else "OFF"}",
                        modifier = Modifier.weight(1f)
                    )
                }

                if (ack.mode.isNotBlank()) {
                    Text(
                        text = "Last ACK: ${ack.mode} (${ack.status})",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.textMuted
                    )
                }
            }
        }

        // 2. 1-Tap Classroom Location Switcher
        item {
            SectionHeader(
                title = "Robot Classroom Location",
                subtitle = "Updates /robot/location & filters class-wise attendance"
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                status.availableClasses.forEach { loc ->
                    val selected = status.currentLocation.equals(loc, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectLocation(loc) },
                        label = { Text(loc, maxLines = 1) },
                        modifier = Modifier.testTag("loc_chip_$loc")
                    )
                }
            }
        }

        // 2b. Admin-Only: Assign Robot Work
        if (uiState.userRole == UserRole.ADMIN) {
            item {
                SectionHeader(
                    title = "Assign Robot Work (Admin)",
                    subtitle = "Dispatch classroom, lab, or exam tasks to robot & staff"
                )
                GlossyCard(accentColor = p.accentDeep) {
                    OutlinedTextField(
                        value = assignTitleInput,
                        onValueChange = { assignTitleInput = it },
                        label = { Text("Task Title (e.g. 2nd Year Morning Attendance)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("assign_title_input")
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        status.availableClasses.forEach { loc ->
                            FilterChip(
                                selected = assignClassInput == loc,
                                onClick = { assignClassInput = loc },
                                label = { Text(loc, maxLines = 1) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            RobotMode.TUTOR to "Tutor",
                            RobotMode.ATTENDANCE to "Attend",
                            RobotMode.LAB_ASSISTANT to "Lab",
                            RobotMode.CIRCUIT_DEBUG to "Circuit",
                            RobotMode.EXAM_PROCTOR to "Exam"
                        ).forEach { (m, shortLabel) ->
                            FilterChip(
                                selected = assignMode == m,
                                onClick = { assignMode = m },
                                label = { Text(shortLabel, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = assignStaffInput,
                            onValueChange = { assignStaffInput = it },
                            label = { Text("Assign to Staff") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.2f).testTag("assign_staff_input")
                        )
                        OutlinedTextField(
                            value = assignSlotInput,
                            onValueChange = { assignSlotInput = it },
                            label = { Text("Time Slot") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (staffUsers.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            staffUsers.forEach { st ->
                                AssistChip(
                                    onClick = { assignStaffInput = st.name },
                                    label = { Text(st.name, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = assignNotesInput,
                        onValueChange = { assignNotesInput = it },
                        label = { Text("Instructions (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlossyButton(
                        text = "Assign Robot Work",
                        icon = Icons.Default.Add,
                        enabled = assignTitleInput.isNotBlank(),
                        onClick = {
                            onAssignWork(
                                assignTitleInput,
                                assignClassInput,
                                assignMode,
                                assignStaffInput,
                                assignSlotInput,
                                assignNotesInput
                            )
                            assignTitleInput = ""
                            assignNotesInput = ""
                        },
                        modifier = Modifier.fillMaxWidth().testTag("assign_work_btn")
                    )
                }
            }
        }

        // 2c. Assigned Robot Work Queue (Visible to Admin & Staff)
        if (assignments.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Assigned Robot Work (${assignments.size})",
                    subtitle = "Tasks dispatched by Admin for execution"
                )
            }
            items(assignments) { asgn ->
                val pillColor = when (asgn.status) {
                    "IN_PROGRESS" -> p.warning
                    "ASSIGNED" -> p.accentDeep
                    "COMPLETED" -> p.success
                    else -> p.error
                }
                GlossyCard(accentColor = pillColor) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(asgn.title, fontWeight = FontWeight.Bold, color = p.textPrimary, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        StatusPill(asgn.status, pillColor, showDot = asgn.status == "IN_PROGRESS")
                    }
                    Text(
                        "${asgn.className} • ${asgn.mode}${if (asgn.timeSlot.isNotBlank()) " • ${asgn.timeSlot}" else ""}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textPrimary
                    )
                    if (asgn.assignedStaff.isNotBlank()) {
                        Text(
                            "Assigned to: ${asgn.assignedStaff}${if (asgn.createdBy.isNotBlank()) " (by ${asgn.createdBy})" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.textMuted
                        )
                    }
                    if (asgn.instructions.isNotBlank()) {
                        Text(asgn.instructions, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                    }
                    if (asgn.status == "ASSIGNED" || asgn.status == "IN_PROGRESS") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (asgn.status == "ASSIGNED") {
                                Button(onClick = { onStartAssignment(asgn) }) { Text("Start Task") }
                            }
                            OutlinedButton(onClick = { onCompleteAssignment(asgn) }) { Text("Complete") }
                            if (uiState.userRole == UserRole.ADMIN) {
                                TextButton(onClick = { onCancelAssignment(asgn) }) {
                                    Text("Cancel", color = p.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Book Robot for Class
        item {
            SectionHeader(
                title = "Book Robot for Class",
                subtitle = "Reserve a slot so other staff see it marked BOOKED"
            )
            GlossyCard(accentColor = p.accent) {
                OutlinedTextField(
                    value = classNameInput,
                    onValueChange = { classNameInput = it },
                    label = { Text("Class / Room (e.g. 2nd Year Room 102)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("booking_class_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subjectInput,
                        onValueChange = { subjectInput = it },
                        label = { Text("Subject / Topic") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1.3f).testTag("booking_subject_input")
                    )
                    OutlinedTextField(
                        value = timeSlotInput,
                        onValueChange = { timeSlotInput = it },
                        label = { Text("Time Slot") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    quickSlots.forEach { slot ->
                        AssistChip(
                            onClick = { timeSlotInput = slot },
                            label = { Text(slot, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        RobotMode.TUTOR to "Tutor",
                        RobotMode.ATTENDANCE to "Attend",
                        RobotMode.CIRCUIT_DEBUG to "Circuit",
                        RobotMode.EXAM_PROCTOR to "Exam"
                    ).forEach { (m, shortLabel) ->
                        FilterChip(
                            selected = bookingMode == m,
                            onClick = { bookingMode = m },
                            label = { Text(shortLabel, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                GlossyButton(
                    text = "Mark Robot as Booked",
                    icon = Icons.Default.Check,
                    onClick = {
                        onBookClass(classNameInput, subjectInput, timeSlotInput, bookingMode)
                        classNameInput = ""
                        subjectInput = ""
                    },
                    modifier = Modifier.fillMaxWidth().testTag("book_robot_btn")
                )
            }
        }

        // 4. Class Bookings Queue
        if (bookings.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Class Bookings & Schedule",
                    subtitle = if (uiState.userRole == UserRole.ADMIN) "Admin can start, release, or override any booking"
                    else "Staff can manage their own bookings"
                )
            }
            items(bookings) { bk ->
                val canManage = uiState.userRole == UserRole.ADMIN || bk.staffId == currentUser?.userId
                val pillColor = when (bk.status) {
                    "IN_PROGRESS" -> p.warning
                    "BOOKED" -> p.accent
                    "COMPLETED" -> p.success
                    else -> p.error
                }
                GlossyCard(accentColor = pillColor) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${bk.className} • ${bk.timeSlot}", fontWeight = FontWeight.Bold, color = p.textPrimary)
                        StatusPill(bk.status, pillColor, showDot = bk.status == "IN_PROGRESS")
                    }
                    Text("${bk.subject} (${bk.mode})", style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
                    Text("Booked by: ${bk.staffName} (${bk.department})", style = MaterialTheme.typography.bodySmall, color = p.textMuted)

                    if (canManage && (bk.status == "BOOKED" || bk.status == "IN_PROGRESS")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (bk.status == "BOOKED") {
                                Button(onClick = { onStartBooking(bk) }) { Text("Start Class") }
                            }
                            OutlinedButton(onClick = { onCompleteBooking(bk) }) { Text("Release") }
                            TextButton(onClick = { onCancelBooking(bk) }) {
                                Text(
                                    if (uiState.userRole == UserRole.ADMIN && bk.staffId != currentUser?.userId) "Admin Override" else "Cancel",
                                    color = p.error
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Bilingual Language Mode
        item {
            SectionHeader(
                title = "Voice Language Mode",
                subtitle = if (uiState.userRole == UserRole.ADMIN) "Controls Tamil / English speech & Gemini research"
                else "Active language mode (Admin configurable)"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                LanguageMode.entries.forEach { lm ->
                    val selected = status.languageMode.equals(lm.wireValue, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectLanguage(lm) },
                        label = { Text(lm.label, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 6. All 5 Autonomous Robot Modes
        item {
            SectionHeader(
                title = "Autonomous Robot Modes",
                subtitle = "Tap Start to switch state or Stop to return to IDLE"
            )
        }

        items(launchableModes) { (mode, icon, accent) ->
            val isRunning = status.state.equals(mode.wireValue, ignoreCase = true)
            ModeLaunchCard(
                mode = mode,
                icon = icon,
                accent = accent,
                isRunning = isRunning,
                onStart = { onTriggerMode(mode) },
                onStop = { onTriggerMode(RobotMode.IDLE) }
            )
        }

        // Virtual Corridor Map
        item {
            SectionHeader(
                title = "Campus Corridor Map",
                subtitle = "Live Pocket position & obstacle clearances"
            )
            GlossyCard(accentColor = p.accent, contentPadding = 14.dp) {
                val rooms = listOf("1st Year", "2nd Year", "3rd Year", "Electronics Lab")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rooms.forEach { room ->
                        val here = status.currentLocation.equals(room, ignoreCase = true)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (here) p.accent.copy(alpha = 0.16f) else p.progressTrack.copy(alpha = 0.45f))
                                .border(
                                    width = if (here) 1.5.dp else 1.dp,
                                    color = if (here) p.accent else p.borderSubtle,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectLocation(room) }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Text(
                                text = if (here) "ROBOT" else "ROOM",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (here) p.accent else p.textMuted
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = room.replace("Electronics ", ""),
                                fontSize = 11.sp,
                                fontWeight = if (here) FontWeight.Bold else FontWeight.Medium,
                                color = p.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Text(
                        "Obstacles: L ${(uiState.snapshot.liveCamera.leftClearance * 100).toInt()}% • C ${(uiState.snapshot.liveCamera.centerClearance * 100).toInt()}% • R ${(uiState.snapshot.liveCamera.rightClearance * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.textMuted
                    )
                    TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                        Text("Sync Now", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.accent)
                    }
                }
            }
        }

        // Monthly Analytics Chart
        item {
            SectionHeader(
                title = "Monthly Analytics",
                subtitle = "Attendance trend & active class activity"
            )
            GlossyCard(accentColor = p.success, contentPadding = 14.dp) {
                val summary = uiState.snapshot.monthlySummary
                val avgPct = if (summary.students.isEmpty()) 0f else summary.students.map { it.attendancePct.toFloat() }.average().toFloat()
                Text(
                    "Class Average Attendance: ${avgPct.toInt()}% (${summary.students.size} students tracked)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textPrimary
                )
                LinearProgressIndicator(
                    progress = { (avgPct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp)),
                    color = p.success,
                    trackColor = p.progressTrack
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Bookings: ${bookings.size}", style = MaterialTheme.typography.labelSmall, color = p.textMuted)
                    Text("Assignments: ${assignments.size}", style = MaterialTheme.typography.labelSmall, color = p.textMuted)
                    Text("Q&A Logs: ${uiState.snapshot.qaHistory.size}", style = MaterialTheme.typography.labelSmall, color = p.textMuted)
                }
            }
        }

        // Weekly Timetable Auto-Schedule
        item {
            var ttDay by remember { mutableStateOf("Mon") }
            var ttTime by remember { mutableStateOf("09:30") }
            var ttRoom by remember { mutableStateOf(status.currentLocation.ifBlank { "1st Year" }) }
            var ttSubject by remember { mutableStateOf("") }

            SectionHeader(
                title = "Weekly Timetable Auto-Schedule",
                subtitle = "Auto-assign recurring classes to Pocket"
            )
            GlossyCard(accentColor = p.accentDeep, contentPadding = 14.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("Mon", "Tue", "Wed", "Thu", "Fri").forEach { d ->
                        FilterChip(
                            selected = ttDay == d,
                            onClick = { ttDay = d },
                            label = { Text(d, fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = ttTime,
                        onValueChange = { ttTime = it },
                        label = { Text("Time") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                    OutlinedTextField(
                        value = ttSubject,
                        onValueChange = { ttSubject = it },
                        label = { Text("Subject") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = ttRoom,
                        onValueChange = { ttRoom = it },
                        label = { Text("Class / Lab") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (ttSubject.isNotBlank()) {
                                onSaveTimetable(ttDay, ttTime, ttRoom, ttSubject, RobotMode.TUTOR)
                                ttSubject = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.align(Alignment.CenterVertically).height(52.dp)
                    ) { Text("Add Slot") }
                }

                uiState.snapshot.timetable.forEach { slot ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.progressTrack.copy(alpha = 0.35f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${slot.dayOfWeek} ${slot.startTime} • ${slot.subject}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.textPrimary)
                            Text("${slot.location} • ${slot.mode.title}", fontSize = 11.sp, color = p.textMuted)
                        }
                        TextButton(onClick = { onDeleteTimetable(slot.id) }) {
                            Text("Remove", color = p.error, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(100.dp)) }
    }
}

@Composable
private fun ModeLaunchCard(
    mode: RobotMode,
    icon: ImageVector,
    accent: Color,
    isRunning: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val p = LocalRobotPalette.current
    GlossyCard(accentColor = if (isRunning) accent else null, contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBadge(icon = icon, tint = accent, size = 44.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(mode.title, fontWeight = FontWeight.Bold, color = p.textPrimary)
                    if (isRunning) StatusPill("LIVE", accent, showDot = true)
                }
                Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isRunning) {
                OutlinedButton(onClick = onStop, shape = RoundedCornerShape(12.dp)) { Text("Stop") }
            } else {
                Button(onClick = onStart, shape = RoundedCornerShape(12.dp)) { Text("Start") }
            }
        }
    }
}
