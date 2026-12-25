package com.classroomrobot.app.ui.screens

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.*
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun ControlHomeScreen(
    uiState: RobotUiState,
    onTriggerMode: (RobotMode) -> Unit,
    onSelectLocation: (String) -> Unit,
    onSelectLanguage: (LanguageMode) -> Unit,
    onBookClass: (className: String, subject: String, timeSlot: String, mode: RobotMode) -> Unit,
    onStartBooking: (ClassBooking) -> Unit,
    onCompleteBooking: (ClassBooking) -> Unit,
    onCancelBooking: (ClassBooking) -> Unit
) {
    val p = LocalRobotPalette.current
    val status = uiState.snapshot.status
    val ack = uiState.snapshot.commandAck
    val bookings = uiState.snapshot.bookings
    val currentUser = uiState.currentUser
    val activeBooking = bookings.firstOrNull { it.status == "IN_PROGRESS" }
    val nextBooked = bookings.firstOrNull { it.status == "BOOKED" }

    var classNameInput by remember { mutableStateOf("") }
    var subjectInput by remember { mutableStateOf("") }
    var timeSlotInput by remember { mutableStateOf("10:30 - 11:20") }
    var bookingMode by remember { mutableStateOf(RobotMode.TUTOR) }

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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Robot Status, Current Location & Pi 5 Health Card
        item {
            val availabilityLabel = when {
                status.motors.estopActive -> "E-STOP LOCKED"
                activeBooking != null -> "IN CLASS"
                nextBooked != null -> "BOOKED"
                else -> "AVAILABLE"
            }
            val availabilityColor = when (availabilityLabel) {
                "E-STOP LOCKED" -> p.error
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
                        label = if (status.online) "ONLINE" else "OFFLINE",
                        color = if (status.online) p.success else p.error,
                        showDot = true
                    )
                    StatusPill(label = availabilityLabel, color = availabilityColor, showDot = true)
                    StatusPill(
                        label = when {
                            uiState.connection.demoMode -> "DEMO"
                            status.simulationMode -> "PC SIM"
                            else -> "PI 5"
                        },
                        color = p.accent
                    )
                }

                Text(
                    text = "Location: ${status.currentLocation}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = p.textPrimary,
                    modifier = Modifier.testTag("current_location_text")
                )

                if (activeBooking != null) {
                    Surface(
                        color = p.warning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${activeBooking.className} • ${activeBooking.subject}",
                                fontWeight = FontWeight.Bold,
                                color = p.warning
                            )
                            Text(
                                text = "Staff: ${activeBooking.staffName} (${activeBooking.department}) • ${activeBooking.timeSlot}",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textPrimary
                            )
                        }
                    }
                }

                // Pi 5 Health & 12V Battery Telemetry Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricTile("Mode", status.state)
                    MetricTile(
                        "CPU",
                        if (status.system.cpuTempC > 0) "${status.system.cpuTempC.roundToInt()}°C" else "--",
                        valueColor = if (status.system.overheating) p.error else p.textPrimary
                    )
                    MetricTile(
                        "Battery",
                        status.battery.batteryPct?.let { "${it.roundToInt()}%" } ?: "--",
                        valueColor = if (status.battery.lowBattery) p.error else p.success
                    )
                    MetricTile(
                        "Wi-Fi",
                        status.system.wifiSignalPct?.let { "$it%" } ?: "--"
                    )
                }

                if (ack.mode.isNotBlank()) {
                    Text(
                        text = "Last ACK: ${ack.mode} (${ack.status})",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted
                    )
                }
            }
        }

        // 2. 1-Tap Classroom Location Switcher
        item {
            SectionHeader(
                title = "Robot Classroom Location",
                subtitle = "Sets /robot/location & filters class-wise attendance"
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

        // 3. Book Robot for Class
        item {
            SectionHeader(
                title = "Book Robot for Class",
                subtitle = "Reserve the robot so other staff see it marked as BOOKED"
            )
            GlossyCard(accentColor = p.accent) {
                OutlinedTextField(
                    value = classNameInput,
                    onValueChange = { classNameInput = it },
                    label = { Text("Class / Room (e.g. 2nd Year Room 102)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("booking_class_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subjectInput,
                        onValueChange = { subjectInput = it },
                        label = { Text("Subject / Topic") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f).testTag("booking_subject_input")
                    )
                    OutlinedTextField(
                        value = timeSlotInput,
                        onValueChange = { timeSlotInput = it },
                        label = { Text("Time Slot") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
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
                        StatusPill(bk.status, pillColor)
                    }
                    Text("${bk.subject} (${bk.mode})", style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
                    Text(
                        "Booked by: ${bk.staffName} (${bk.department})",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted
                    )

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

        // 5. Bilingual Language Mode (Admin editable)
        item {
            SectionHeader(
                title = "Voice Language Mode",
                subtitle = if (uiState.userRole == UserRole.ADMIN) "Controls Tamil / English speech & Gemini research"
                else "Current language mode (Admin configurable)"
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

        item { Spacer(modifier = Modifier.height(76.dp)) }
    }
}

@Composable
private fun MetricTile(label: String, value: String, valueColor: Color? = null) {
    val p = LocalRobotPalette.current
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = p.textMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = valueColor ?: p.textPrimary
        )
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
    GlossyCard(accentColor = if (isRunning) accent else null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(30.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(mode.title, fontWeight = FontWeight.Bold, color = p.textPrimary)
                Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isRunning) {
                OutlinedButton(onClick = onStop) { Text("Stop") }
            } else {
                Button(onClick = onStart) { Text("Start") }
            }
        }
    }
}
