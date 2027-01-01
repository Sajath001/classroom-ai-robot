package com.classroomrobot.app.data

import com.classroomrobot.app.model.*
import com.classroomrobot.app.security.InputValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

const val DEFAULT_FIREBASE_URL = "https://classroom-ai-robot-saj01-default-rtdb.firebaseio.com"

data class ConnectionConfig(
    val demoMode: Boolean = false,
    val firebaseUrl: String = DEFAULT_FIREBASE_URL,
    val authToken: String = ""
)

data class RobotSnapshot(
    val firebaseSynced: Boolean = false,
    val status: RobotStatus = RobotStatus(),
    val config: RobotConfig = RobotConfig(),
    val commandAck: CommandAck = CommandAck(),
    val attendance: AttendanceReport = AttendanceReport(),
    val availableAttendanceDates: List<String> = emptyList(),
    val monthlySummary: MonthlyAttendanceSummary = MonthlyAttendanceSummary(),
    val enrollmentStatus: EnrollmentStatus = EnrollmentStatus(),
    val enrolledStudents: List<EnrolledStudent> = emptyList(),
    val studentRegistry: List<StudentProfile> = emptyList(),
    val bookings: List<ClassBooking> = emptyList(),
    val assignments: List<WorkAssignment> = emptyList(),
    val liveCamera: LiveCameraFrame = LiveCameraFrame(),
    val qaHistory: List<QaEntry> = emptyList(),
    val deliveries: List<LabDelivery> = emptyList(),
    val circuitDebugs: List<CircuitDebugEntry> = emptyList(),
    val alerts: List<ProctorAlert> = emptyList(),
    val notifications: List<RobotNotification> = emptyList(),
    val managedUsers: List<ManagedUser> = emptyList(),
    val logs: List<LogEntry> = emptyList()
)

private data class DemoCredential(
    val email: String,
    val password: String,
    val uid: String,
    val name: String,
    val department: String,
    val role: UserRole
)

class RobotRepository(
    val authClient: FirebaseAuthClient = FirebaseAuthClient()
) {

    private var demoState = createInitialDemoSnapshot()
    private var demoConfig = RobotConfig()
    private val demoStartEpochSec = System.currentTimeMillis() / 1000.0

    private val demoCredentials = listOf(
        DemoCredential("admin@classroom-robot.app", "Admin@123", "demo_admin_1", "Sajath (Admin)", "Robotics", UserRole.ADMIN),
        DemoCredential("staff01@classroom-robot.app", "Staff@123", "demo_staff_1", "Prof. Arun Kumar", "ECE", UserRole.STAFF),
        DemoCredential("staff02@classroom-robot.app", "Staff@123", "demo_staff_2", "Prof. Meena Devi", "CSE", UserRole.STAFF)
    )

    fun authenticateDemoUser(role: UserRole, emailOrId: String, password: String): LoggedInUser? {
        val clean = emailOrId.trim()
        if (clean.isBlank() || password.length < 6) return null
        if (InputValidator.isStudentIdentifier(clean)) return null

        val match = demoCredentials.firstOrNull {
            it.email.equals(clean, ignoreCase = true) ||
                it.email.substringBefore("@").equals(clean, ignoreCase = true)
        } ?: return null
        if (match.password != password || match.role != role) return null
        return LoggedInUser(
            userId = match.uid,
            email = match.email,
            name = match.name,
            department = match.department,
            role = match.role
        )
    }

    suspend fun fetchSnapshot(
        conn: ConnectionConfig,
        attendanceDate: String,
        role: UserRole
    ): Result<RobotSnapshot> = withContext(Dispatchers.IO) {
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val uptime = (System.currentTimeMillis() / 1000.0) - demoStartEpochSec
            val nowIso = Instant.now().toString()
            return@withContext Result.success(
                demoState.copy(
                    firebaseSynced = true,
                    config = demoConfig,
                    availableAttendanceDates = listOf(demoState.attendance.date),
                    status = demoState.status.copy(
                        online = true,
                        uptimeSec = uptime,
                        updatedAt = nowIso
                    ),
                    liveCamera = demoState.liveCamera.copy(timestamp = nowIso)
                )
            )
        }

        runCatching {
            // Single atomic GET /robot.json avoids 19 sequential TLS calls & syncs all nodes cleanly
            val robotJson = httpGetJson(conn, "robot")
            val usersJson = if (role == UserRole.ADMIN) httpGetJson(conn, "users") else null
            parseFullRobotSnapshot(robotJson, usersJson, attendanceDate)
        }
    }

    internal fun parseFullRobotSnapshot(
        robotJson: JSONObject?,
        usersJson: JSONObject?,
        attendanceDate: String
    ): RobotSnapshot {
        val statusJson = robotJson?.optJSONObject("status")
        val locationJson = robotJson?.optJSONObject("location")
        val headJson = robotJson?.optJSONObject("head_state")
        val ackJson = robotJson?.optJSONObject("command_ack")
        val configJson = robotJson?.optJSONObject("config")
        val allAttJson = robotJson?.optJSONObject("attendance")
        val availableDates = if (allAttJson == null) {
            emptyList()
        } else {
            allAttJson.keys().asSequence().sortedDescending().toList()
        }
        val resolvedDate = when {
            allAttJson?.optJSONObject(attendanceDate) != null -> attendanceDate
            availableDates.isNotEmpty() -> availableDates.first()
            else -> attendanceDate
        }
        val attJson = allAttJson?.optJSONObject(resolvedDate)
        val summaryJson = robotJson?.optJSONObject("attendance_summary")
        val enrollStatusJson = robotJson?.optJSONObject("enrollment_status")
        val studentsJson = robotJson?.optJSONObject("students")
        val registryJson = robotJson?.optJSONObject("student_registry")
        val bookingsJson = robotJson?.optJSONObject("bookings")
        val assignmentsJson = robotJson?.optJSONObject("assignments")
        val liveCamJson = robotJson?.optJSONObject("live_camera")
        val qaJson = robotJson?.optJSONObject("qa_history")
        val delivJson = robotJson?.optJSONObject("deliveries")
        val circuitJson = robotJson?.optJSONObject("circuit_debug")
        val alertJson = robotJson?.optJSONObject("alerts")
        val notifJson = robotJson?.optJSONObject("notifications")
        val logsJson = robotJson?.optJSONObject("logs")

        return RobotSnapshot(
            firebaseSynced = true,
            status = parseStatus(statusJson, locationJson, headJson),
            config = parseConfig(configJson),
            commandAck = parseCommandAck(ackJson),
            attendance = parseAttendance(attJson, resolvedDate),
            availableAttendanceDates = availableDates,
            monthlySummary = parseMonthlySummary(summaryJson),
            enrollmentStatus = parseEnrollmentStatus(enrollStatusJson),
            enrolledStudents = parseEnrolledStudents(studentsJson),
            studentRegistry = parseStudentRegistry(registryJson),
            bookings = parseBookings(bookingsJson),
            assignments = parseAssignments(assignmentsJson),
            liveCamera = parseLiveCamera(liveCamJson),
            qaHistory = parseQaHistory(qaJson),
            deliveries = parseDeliveries(delivJson),
            circuitDebugs = parseCircuitDebugs(circuitJson),
            alerts = parseAlerts(alertJson),
            notifications = parseNotifications(notifJson),
            managedUsers = parseManagedUsers(usersJson),
            logs = parseLogs(logsJson)
        )
    }

    suspend fun sendModeCommand(
        conn: ConnectionConfig,
        mode: RobotMode,
        location: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("mode", mode.wireValue)
            if (!location.isNullOrBlank()) {
                put("location", InputValidator.sanitizeLocation(location))
            }
            put("timestamp", System.currentTimeMillis())
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val estop = mode == RobotMode.EMERGENCY_STOP
            val nowIso = Instant.now().toString()
            val newHead = if (mode == RobotMode.ATTENDANCE) HeadState("UP", true, nowIso) else demoState.status.headState
            val newNotifs = if (estop) {
                listOf(
                    RobotNotification(
                        id = "notif_${System.currentTimeMillis()}",
                        type = "EMERGENCY_STOP",
                        severity = "CRITICAL",
                        title = "Robot Emergency Stop",
                        message = "E-STOP triggered — all robot motors halted.",
                        playSound = true,
                        timestamp = nowIso
                    )
                ) + demoState.notifications
            } else demoState.notifications
            val newLoc = location?.ifBlank { null } ?: demoState.status.currentLocation
            val updatedMotors = demoState.status.motors.copy(
                estopActive = estop,
                headState = newHead.state,
                driveDirection = if (estop) "STOPPED" else demoState.status.motors.driveDirection,
                activeDriveSpeed = if (estop) 0f else demoState.status.motors.activeDriveSpeed,
                leftPwm = if (estop) 0f else demoState.status.motors.leftPwm,
                rightPwm = if (estop) 0f else demoState.status.motors.rightPwm
            )
            demoState = demoState.copy(
                status = demoState.status.copy(
                    state = mode.wireValue,
                    currentLocation = newLoc,
                    headState = newHead,
                    motors = updatedMotors,
                    controls = demoState.status.controls.copy(
                        activeMode = mode.wireValue,
                        currentLocation = newLoc,
                        driveDirection = updatedMotors.driveDirection,
                        activeDriveSpeed = updatedMotors.activeDriveSpeed,
                        leftMotorPwm = updatedMotors.leftPwm,
                        rightMotorPwm = updatedMotors.rightPwm,
                        estopActive = estop,
                        lastAction = "mode:${mode.wireValue}",
                        lastActionAt = nowIso
                    )
                ),
                commandAck = CommandAck(mode.wireValue, "accepted", nowIso),
                notifications = newNotifs,
                logs = listOf(
                    LogEntry(
                        id = "log_${System.currentTimeMillis()}",
                        level = if (estop) "WARNING" else "INFO",
                        mode = "MAIN",
                        message = "Mode switched -> ${mode.wireValue}",
                        timestamp = nowIso
                    )
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/command", payload) }
    }

    suspend fun setClassroomLocation(conn: ConnectionConfig, location: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val clean = InputValidator.sanitizeLocation(location)
            if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Location cannot be empty"))
            val nowIso = Instant.now().toString()
            if (conn.demoMode || conn.firebaseUrl.isBlank()) {
                demoState = demoState.copy(
                    status = demoState.status.copy(
                        currentLocation = clean,
                        controls = demoState.status.controls.copy(
                            currentLocation = clean,
                            lastAction = "location:$clean",
                            lastActionAt = nowIso
                        )
                    ),
                    logs = listOf(
                        LogEntry("loc_${System.currentTimeMillis()}", "INFO", "LOCATION", "Robot location -> $clean", nowIso)
                    ) + demoState.logs
                )
                return@withContext Result.success(Unit)
            }
            val payload = JSONObject().apply {
                put("action", "set_location")
                put("location", clean)
                put("timestamp", System.currentTimeMillis())
            }
            runCatching { httpRequest(conn, "PUT", "robot/manual_control", payload) }
        }

    suspend fun sendManualControl(
        conn: ConnectionConfig,
        role: UserRole,
        action: String,
        speed: Float? = null,
        angle: Float? = null,
        text: String? = null,
        enabled: Boolean? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!InputValidator.canExecuteAction(role, action)) {
            return@withContext Result.failure(SecurityException("Action '$action' is restricted to Admin."))
        }
        val payload = JSONObject().apply {
            put("action", action)
            if (speed != null) put("speed", InputValidator.clampSpeed(speed).toDouble())
            if (angle != null) {
                val clamped = if (action == "chin") InputValidator.clampChinAngle(angle) else InputValidator.clampPanAngle(angle)
                put("angle", clamped.toDouble())
            }
            if (!text.isNullOrBlank()) put("text", InputValidator.sanitizeSpeechText(text))
            if (enabled != null) put("enabled", enabled)
            put("timestamp", System.currentTimeMillis())
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val nowIso = Instant.now().toString()
            val m = demoState.status.motors
            val h = demoState.status.headState
            val updatedHead = when (action) {
                "lift_up" -> HeadState("UP", true, nowIso)
                "lift_down" -> HeadState("DOWN", false, nowIso)
                else -> h
            }
            val drvSpd = InputValidator.clampSpeed(speed ?: m.driveSpeed)
            val updatedMotors = when (action) {
                "forward" -> m.copy(driveDirection = "FORWARD", activeDriveSpeed = drvSpd, leftPwm = drvSpd, rightPwm = drvSpd, driveSpeed = drvSpd, estopActive = false)
                "backward" -> m.copy(driveDirection = "BACKWARD", activeDriveSpeed = drvSpd, leftPwm = -drvSpd, rightPwm = -drvSpd, driveSpeed = drvSpd, estopActive = false)
                "left" -> m.copy(driveDirection = "LEFT", activeDriveSpeed = drvSpd, leftPwm = -drvSpd, rightPwm = drvSpd, driveSpeed = drvSpd, estopActive = false)
                "right" -> m.copy(driveDirection = "RIGHT", activeDriveSpeed = drvSpd, leftPwm = drvSpd, rightPwm = -drvSpd, driveSpeed = drvSpd, estopActive = false)
                "stop" -> m.copy(driveDirection = "STOPPED", activeDriveSpeed = 0f, leftPwm = 0f, rightPwm = 0f, estopActive = false)
                "lift_up" -> m.copy(headState = "UP")
                "lift_down" -> m.copy(headState = "DOWN")
                "pan" -> m.copy(panAngleDeg = InputValidator.clampPanAngle(angle ?: m.panAngleDeg))
                "sweep" -> m.copy(panAngleDeg = 0f, isSweeping = false)
                "chin_up" -> m.copy(chinAngleDeg = demoConfig.chinUpAngle, chinState = "UP")
                "chin_down" -> m.copy(chinAngleDeg = demoConfig.chinDownAngle, chinState = "DOWN")
                "chin_center" -> m.copy(chinAngleDeg = 0f, chinState = "CENTER")
                "chin" -> {
                    val a = InputValidator.clampChinAngle(angle ?: 0f)
                    val st = when {
                        a > 5f -> "UP"
                        a < -5f -> "DOWN"
                        else -> "CENTER"
                    }
                    m.copy(chinAngleDeg = a, chinState = st)
                }
                "estop" -> m.copy(driveDirection = "STOPPED", activeDriveSpeed = 0f, leftPwm = 0f, rightPwm = 0f, isSweeping = false, estopActive = true)
                "clear_estop" -> m.copy(estopActive = false)
                else -> m.copy(driveSpeed = speed ?: m.driveSpeed, estopActive = false)
            }
            val newState = when (action) {
                "estop" -> "EMERGENCY_STOP"
                "clear_estop" -> "IDLE"
                "speak", "autofocus", "snapshot", "obstacle_toggle", "safe_shutdown", "reboot" -> demoState.status.state
                else -> "MANUAL_OVERRIDE"
            }
            val newAvoid = if (action == "obstacle_toggle") (enabled ?: !demoState.status.obstacleAvoidance)
            else demoState.status.obstacleAvoidance
            val cleanSpoken = if (action == "speak") InputValidator.sanitizeSpeechText(text.orEmpty()) else demoState.status.controls.lastAnnouncement
            val msg = when (action) {
                "speak" -> "Robot announced: \"$cleanSpoken\""
                "chin_up" -> "Chin servo tilted UP (+${demoConfig.chinUpAngle.toInt()}°)"
                "chin_down" -> "Chin servo tilted DOWN (${demoConfig.chinDownAngle.toInt()}°)"
                "chin_center" -> "Chin servo centered (0°)"
                "safe_shutdown" -> "Admin triggered SAFE SHUTDOWN"
                "reboot" -> "Admin triggered SAFE REBOOT"
                "clear_estop" -> "Emergency stop cleared -> IDLE"
                else -> "Control action: $action"
            }
            demoState = demoState.copy(
                status = demoState.status.copy(
                    state = newState,
                    obstacleAvoidance = newAvoid,
                    headState = updatedHead,
                    motors = updatedMotors,
                    controls = demoState.status.controls.copy(
                        activeMode = newState,
                        driveDirection = updatedMotors.driveDirection,
                        driveSpeedPct = (updatedMotors.driveSpeed * 100).toInt(),
                        activeDriveSpeed = updatedMotors.activeDriveSpeed,
                        leftMotorPwm = updatedMotors.leftPwm,
                        rightMotorPwm = updatedMotors.rightPwm,
                        panAngleDeg = updatedMotors.panAngleDeg,
                        chinAngleDeg = updatedMotors.chinAngleDeg,
                        chinState = updatedMotors.chinState,
                        isSweeping = updatedMotors.isSweeping,
                        estopActive = updatedMotors.estopActive,
                        obstacleAvoidance = newAvoid,
                        lastAction = action,
                        lastActionAt = nowIso,
                        lastAnnouncement = cleanSpoken
                    )
                ),
                logs = listOf(LogEntry("act_${System.currentTimeMillis()}", "INFO", "CONTROL", msg, nowIso)) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/manual_control", payload) }
    }

    suspend fun saveStudentProfile(
        conn: ConnectionConfig,
        student: StudentProfile
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanName = student.name.trim().take(60)
        if (cleanName.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter student name."))
        val cleanId = InputValidator.sanitizeStudentId(student.id.ifBlank { cleanName.uppercase() })
        val cleanYear = InputValidator.sanitizeLocation(student.classYear.ifBlank { "1st Year" })
        val cleanRoll = student.rollNo.trim().take(30)
        val cleanDept = student.department.trim().take(60)
        val nowIso = student.createdAt.ifBlank { Instant.now().toString() }
        val normalized = student.copy(
            id = cleanId,
            name = cleanName,
            classYear = cleanYear,
            rollNo = cleanRoll,
            department = cleanDept,
            createdAt = nowIso
        )
        val payload = JSONObject().apply {
            put("id", normalized.id)
            put("name", normalized.name)
            put("class_year", normalized.classYear)
            if (normalized.rollNo.isNotBlank()) put("roll_no", normalized.rollNo)
            if (normalized.department.isNotBlank()) put("department", normalized.department)
            if (normalized.createdBy.isNotBlank()) put("created_by", normalized.createdBy.take(80))
            put("created_at", normalized.createdAt.take(40))
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            demoState = demoState.copy(
                studentRegistry = listOf(normalized) + demoState.studentRegistry.filterNot { it.id == cleanId },
                logs = listOf(
                    LogEntry("stu_${System.currentTimeMillis()}", "INFO", "STUDENTS", "Student details saved: $cleanName ($cleanId, $cleanYear) — no login", nowIso)
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/student_registry/$cleanId", payload) }
    }

    suspend fun requestFaceIdEnrollment(
        conn: ConnectionConfig,
        studentId: String,
        name: String,
        classYear: String,
        imageB64: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanName = name.trim().take(60)
        if (cleanName.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter student name."))
        val cleanId = InputValidator.sanitizeStudentId(studentId.ifBlank { cleanName.uppercase() })
        val cleanYear = InputValidator.sanitizeLocation(classYear.ifBlank { "1st Year" })
        val reqTs = System.currentTimeMillis()

        val payload = JSONObject().apply {
            put("student_id", cleanId)
            put("name", cleanName)
            put("class_year", cleanYear)
            if (!imageB64.isNullOrBlank()) put("image_b64", imageB64)
            put("timestamp", reqTs)
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val nowIso = Instant.now().toString()
            val updatedRegistry = if (demoState.studentRegistry.any { it.id == cleanId }) {
                demoState.studentRegistry
            } else {
                listOf(StudentProfile(cleanId, cleanName, cleanYear, createdAt = nowIso)) + demoState.studentRegistry
            }
            demoState = demoState.copy(
                status = demoState.status.copy(state = "FACE_ENROLL"),
                studentRegistry = updatedRegistry,
                enrollmentStatus = EnrollmentStatus(
                    studentId = cleanId,
                    name = cleanName,
                    classYear = cleanYear,
                    step = 3,
                    totalSteps = 3,
                    pose = "review",
                    status = "REVIEW",
                    instruction = "3-step scan captured (1. Blink Straight, 2. Turn Left, 3. Turn Right). Staff: review and tap OK to save or Reattempt to rescan.",
                    capturedPoses = listOf("straight", "left", "right"),
                    attempt = 1,
                    requestTimestamp = reqTs,
                    previews = emptyMap(),
                    updatedAt = nowIso
                ),
                logs = listOf(
                    LogEntry("enr_${System.currentTimeMillis()}", "INFO", "ENROLL", "Robot camera opened for 3-Step Face ID scan: $cleanName ($cleanId) — awaiting staff OK/Reattempt", nowIso)
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/enroll_request", payload) }
    }

    suspend fun sendEnrollDecision(
        conn: ConnectionConfig,
        studentId: String,
        requestTimestamp: Long,
        attempt: Int,
        decision: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanDecision = decision.trim().lowercase()
        if (cleanDecision !in setOf("accept", "reattempt", "cancel")) {
            return@withContext Result.failure(IllegalArgumentException("Invalid decision: $decision"))
        }
        val cleanId = InputValidator.sanitizeStudentId(studentId)
        val payload = JSONObject().apply {
            put("student_id", cleanId)
            put("request_timestamp", requestTimestamp)
            put("attempt", attempt.coerceIn(1, 20))
            put("decision", cleanDecision)
            put("timestamp", System.currentTimeMillis())
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val nowIso = Instant.now().toString()
            val cur = demoState.enrollmentStatus
            when (cleanDecision) {
                "accept" -> {
                    val reg = demoState.studentRegistry.firstOrNull { it.id == cleanId }
                    val stuName = cur.name.ifBlank { reg?.name ?: cleanId }
                    val stuYear = cur.classYear.ifBlank { reg?.classYear ?: "1st Year" }
                    val enrolled = EnrolledStudent(
                        id = cleanId,
                        name = stuName,
                        classYear = stuYear,
                        anglesEnrolled = listOf("straight", "left", "right"),
                        enrolledAt = nowIso
                    )
                    demoState = demoState.copy(
                        status = demoState.status.copy(state = "IDLE"),
                        enrollmentStatus = cur.copy(
                            status = "COMPLETED",
                            pose = "done",
                            instruction = "Face ID confirmed & saved for $stuName ($cleanId) on attempt #$attempt.",
                            updatedAt = nowIso
                        ),
                        enrolledStudents = listOf(enrolled) + demoState.enrolledStudents.filterNot { it.id == cleanId },
                        logs = listOf(
                            LogEntry("enr_ok_${System.currentTimeMillis()}", "INFO", "ENROLL", "Staff clicked OK — Face ID saved for $stuName ($cleanId)", nowIso)
                        ) + demoState.logs
                    )
                }
                "reattempt" -> {
                    val nextAttempt = (attempt + 1).coerceAtMost(20)
                    demoState = demoState.copy(
                        status = demoState.status.copy(state = "FACE_ENROLL"),
                        enrollmentStatus = cur.copy(
                            status = "REVIEW",
                            pose = "review",
                            attempt = nextAttempt,
                            instruction = "Reattempt #$nextAttempt captured (Blink Straight, Left, Right). Check previews and click OK or Reattempt again.",
                            updatedAt = nowIso
                        ),
                        logs = listOf(
                            LogEntry("enr_re_${System.currentTimeMillis()}", "INFO", "ENROLL", "Staff clicked Reattempt (#$nextAttempt) for ${cur.name}", nowIso)
                        ) + demoState.logs
                    )
                }
                else -> {
                    demoState = demoState.copy(
                        status = demoState.status.copy(state = "IDLE"),
                        enrollmentStatus = cur.copy(
                            status = "CANCELLED",
                            pose = "cancelled",
                            instruction = "Enrollment cancelled by staff — no Face ID saved.",
                            updatedAt = nowIso
                        ),
                        logs = listOf(
                            LogEntry("enr_cx_${System.currentTimeMillis()}", "INFO", "ENROLL", "Staff cancelled Face ID enrollment for ${cur.name}", nowIso)
                        ) + demoState.logs
                    )
                }
            }
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/enroll_decision", payload) }
    }

    suspend fun createWorkAssignment(
        conn: ConnectionConfig,
        role: UserRole,
        assignment: WorkAssignment
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin can assign robot work."))
        }
        val cleanTitle = assignment.title.trim().take(100)
        if (cleanTitle.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter task title."))
        val cleanClass = InputValidator.sanitizeLocation(assignment.className.ifBlank { "1st Year" })
        val normalized = assignment.copy(
            title = cleanTitle,
            className = cleanClass,
            assignedStaff = assignment.assignedStaff.trim().take(80),
            timeSlot = assignment.timeSlot.trim().take(30),
            instructions = assignment.instructions.trim().take(300),
            createdBy = assignment.createdBy.trim().take(80),
            createdAt = assignment.createdAt.ifBlank { Instant.now().toString() }
        )
        val payload = JSONObject().apply {
            put("title", normalized.title)
            put("class_name", normalized.className)
            put("mode", normalized.mode)
            put("status", normalized.status)
            if (normalized.assignedStaff.isNotBlank()) put("assigned_staff", normalized.assignedStaff)
            if (normalized.timeSlot.isNotBlank()) put("time_slot", normalized.timeSlot)
            if (normalized.instructions.isNotBlank()) put("instructions", normalized.instructions)
            if (normalized.createdBy.isNotBlank()) put("created_by", normalized.createdBy)
            put("created_at", normalized.createdAt.take(40))
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            demoState = demoState.copy(
                assignments = listOf(normalized) + demoState.assignments,
                logs = listOf(
                    LogEntry("asgn_${System.currentTimeMillis()}", "INFO", "ASSIGN", "Admin assigned '${normalized.title}' -> ${normalized.className} (${normalized.mode})", normalized.createdAt)
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/assignments/${normalized.id}", payload) }
    }

    suspend fun updateWorkAssignmentStatus(
        conn: ConnectionConfig,
        assignmentId: String,
        newStatus: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val nowIso = Instant.now().toString()
            demoState = demoState.copy(
                assignments = demoState.assignments.map {
                    if (it.id == assignmentId) it.copy(status = newStatus) else it
                },
                logs = listOf(
                    LogEntry("asgn_st_${System.currentTimeMillis()}", "INFO", "ASSIGN", "Assignment $assignmentId -> $newStatus", nowIso)
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        val payload = JSONObject().apply { put("status", newStatus) }
        runCatching { httpRequest(conn, "PATCH", "robot/assignments/$assignmentId", payload) }
    }

    suspend fun createBooking(conn: ConnectionConfig, booking: ClassBooking): Result<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("staff_id", booking.staffId)
                put("staff_name", booking.staffName)
                put("department", booking.department)
                put("class_name", booking.className.take(60))
                put("subject", booking.subject.take(80))
                put("time_slot", booking.timeSlot.take(30))
                put("mode", booking.mode.take(20))
                put("status", booking.status)
                put("created_at", booking.createdAt)
            }
            if (conn.demoMode || conn.firebaseUrl.isBlank()) {
                demoState = demoState.copy(
                    bookings = listOf(booking) + demoState.bookings,
                    logs = listOf(
                        LogEntry(
                            id = "bk_${System.currentTimeMillis()}",
                            level = "INFO",
                            mode = "BOOKING",
                            message = "${booking.staffName} booked robot for ${booking.className} (${booking.timeSlot})",
                            timestamp = Instant.now().toString()
                        )
                    ) + demoState.logs
                )
                return@withContext Result.success(Unit)
            }
            runCatching { httpRequest(conn, "PUT", "robot/bookings/${booking.id}", payload) }
        }

    suspend fun updateBookingStatus(
        conn: ConnectionConfig,
        bookingId: String,
        newStatus: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val updated = demoState.bookings.map { b ->
                if (b.id == bookingId) b.copy(status = newStatus)
                else if (newStatus == "IN_PROGRESS" && b.status == "IN_PROGRESS") b.copy(status = "COMPLETED")
                else b
            }
            demoState = demoState.copy(
                bookings = updated,
                logs = listOf(
                    LogEntry("bk_${System.currentTimeMillis()}", "INFO", "BOOKING", "Booking $bookingId -> $newStatus", Instant.now().toString())
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        val payload = JSONObject().apply { put("status", newStatus) }
        runCatching { httpRequest(conn, "PATCH", "robot/bookings/$bookingId", payload) }
    }

    suspend fun updateConfig(conn: ConnectionConfig, role: UserRole, cfg: RobotConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (role != UserRole.ADMIN) {
                return@withContext Result.failure(SecurityException("Only Admin can modify robot calibration & config."))
            }
            val payload = JSONObject().apply {
                put("default_drive_speed", cfg.defaultDriveSpeed.toDouble())
                put("turn_speed", cfg.turnSpeed.toDouble())
                put("patrol_speed", cfg.patrolSpeed.toDouble())
                put("head_lift_speed", cfg.headLiftSpeed.toDouble())
                put("head_lift_up_sec", cfg.headLiftUpSec.toDouble())
                put("head_lift_down_sec", cfg.headLiftDownSec.toDouble())
                put("servo_step_deg", cfg.servoStepDeg)
                put("chin_up_angle", cfg.chinUpAngle.toDouble())
                put("chin_down_angle", cfg.chinDownAngle.toDouble())
                put("lab_bench_drive_sec", cfg.labBenchDriveSec.toDouble())
                put("manual_drive_timeout_sec", cfg.manualDriveTimeoutSec.toDouble())
                put("language_mode", cfg.languageMode)
                put("tamil_voice", cfg.tamilVoice)
                put("english_voice", cfg.englishVoice)
                put("enable_research", cfg.enableResearch)
                put("obstacle_avoidance_enabled", cfg.obstacleAvoidanceEnabled)
                put("obstacle_backup_sec", cfg.obstacleBackupSec.toDouble())
            }
            if (conn.demoMode || conn.firebaseUrl.isBlank()) {
                demoConfig = cfg
                demoState = demoState.copy(
                    status = demoState.status.copy(
                        languageMode = cfg.languageMode,
                        tamilVoice = cfg.tamilVoice,
                        englishVoice = cfg.englishVoice,
                        enableResearch = cfg.enableResearch,
                        obstacleAvoidance = cfg.obstacleAvoidanceEnabled,
                        motors = demoState.status.motors.copy(driveSpeed = cfg.defaultDriveSpeed)
                    ),
                    logs = listOf(
                        LogEntry(
                            id = "cfg_${System.currentTimeMillis()}",
                            level = "INFO",
                            mode = "CONFIG",
                            message = "Admin updated config (lang=${cfg.languageMode}, chin=+${cfg.chinUpAngle.toInt()}/${cfg.chinDownAngle.toInt()}°, speed=${cfg.defaultDriveSpeed})",
                            timestamp = Instant.now().toString()
                        )
                    ) + demoState.logs
                )
                return@withContext Result.success(Unit)
            }
            runCatching { httpRequest(conn, "PUT", "robot/config", payload) }
        }

    suspend fun createStaffAccount(
        conn: ConnectionConfig,
        role: UserRole,
        email: String,
        password: String,
        name: String,
        department: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin can create Staff accounts."))
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            if (!InputValidator.isValidEmail(email)) return@withContext Result.failure(IllegalArgumentException("Enter valid email."))
            if (!InputValidator.isStrongPassword(password)) return@withContext Result.failure(IllegalArgumentException("Password must be 8+ characters."))
            val newUser = ManagedUser(
                uid = "demo_staff_${System.currentTimeMillis()}",
                name = name.trim(),
                email = email.trim(),
                department = department.trim().ifBlank { "Engineering" },
                role = "staff",
                active = true
            )
            demoState = demoState.copy(managedUsers = demoState.managedUsers + newUser)
            return@withContext Result.success(Unit)
        }
        authClient.createStaffAccount(conn.authToken, conn.firebaseUrl, email, password, name, department).map { Unit }
    }

    suspend fun setUserActive(
        conn: ConnectionConfig,
        role: UserRole,
        targetUser: ManagedUser,
        active: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin can manage accounts."))
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            demoState = demoState.copy(
                managedUsers = demoState.managedUsers.map {
                    if (it.uid == targetUser.uid) it.copy(active = active) else it
                }
            )
            return@withContext Result.success(Unit)
        }
        val payload = JSONObject().apply {
            put("role", targetUser.role)
            put("name", targetUser.name)
            put("department", targetUser.department)
            put("email", targetUser.email)
            put("active", active)
        }
        runCatching { httpRequest(conn, "PUT", "users/${targetUser.uid}", payload) }
    }

    suspend fun uploadSyllabus(conn: ConnectionConfig, title: String, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("title", title.ifBlank { "Course_Syllabus" }.take(120))
                put("content", content.take(200_000))
                put("uploaded_at", Instant.now().toString())
            }
            if (conn.demoMode || conn.firebaseUrl.isBlank()) {
                demoState = demoState.copy(
                    logs = listOf(
                        LogEntry(
                            id = "syl_${System.currentTimeMillis()}",
                            level = "INFO",
                            mode = "TUTOR",
                            message = "Uploaded syllabus '${title.ifBlank { "Course_Syllabus" }}' (${content.length} chars)",
                            timestamp = Instant.now().toString()
                        )
                    ) + demoState.logs
                )
                return@withContext Result.success(Unit)
            }
            runCatching { httpRequest(conn, "PUT", "robot/syllabus", payload) }
        }

    suspend fun askDemoOrLogQuestion(conn: ConnectionConfig, question: String, langMode: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanQ = question.trim().take(500)
            val isTa = langMode == "tamil" ||
                cleanQ.any { it in '\u0B80'..'\u0BFF' } ||
                listOf("enna", "epdi", "eppadi", "panna", "podanum", "sollu").any { cleanQ.lowercase().contains(it) }
            val replyLang = if (langMode == "english") "en" else if (isTa || langMode == "tamil") "ta" else "en"
            val answer = if (replyLang == "ta") {
                "நல்ல கேள்வி! Raspberry Pi 5 GPIO-ல் 3.3V பாதுகாப்புக்காக LED உடன் 220 Ohm Resistor தொடரில் இணைக்க வேண்டும்."
            } else {
                "Great question! Always place a 220 ohm current-limiting resistor in series with an LED on a 3.3V Raspberry Pi 5 GPIO pin."
            }
            val payload = JSONObject().apply {
                put("mode", "TUTOR")
                put("topic", "Staff Classroom Q&A")
                put("question", cleanQ)
                put("detected_lang", if (isTa) "ta" else "en")
                put("reply_lang", replyLang)
                put("researched", true)
                put("answer", answer)
                put("timestamp", Instant.now().toString())
            }
            if (conn.demoMode || conn.firebaseUrl.isBlank()) {
                demoState = demoState.copy(
                    qaHistory = listOf(
                        QaEntry(
                            id = "qa_${System.currentTimeMillis()}",
                            mode = "TUTOR",
                            topic = "Staff Classroom Q&A",
                            question = cleanQ,
                            detectedLang = if (isTa) "ta" else "en",
                            replyLang = replyLang,
                            researched = true,
                            answer = answer,
                            timestamp = Instant.now().toString()
                        )
                    ) + demoState.qaHistory
                )
                return@withContext Result.success(Unit)
            }
            runCatching { httpRequest(conn, "POST", "robot/qa_history", payload) }
        }

    // -------------------------------------------------------------------------
    // Firebase RTDB HTTPS REST Helpers
    // -------------------------------------------------------------------------
    private fun buildUrl(conn: ConnectionConfig, path: String): String {
        val base = conn.firebaseUrl.trim().trimEnd('/')
        require(InputValidator.isValidFirebaseHttpsUrl(base)) {
            "Blocked insecure or non-Firebase URL."
        }
        val cleanPath = path.trimStart('/')
        return if (conn.authToken.isNotBlank()) {
            "$base/$cleanPath.json?auth=${conn.authToken.trim()}"
        } else {
            "$base/$cleanPath.json"
        }
    }

    private fun httpGetJson(conn: ConnectionConfig, path: String): JSONObject? {
        val url = URL(buildUrl(conn, path))
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        return try {
            val code = connection.responseCode
            if (code == 401 || code == 403) {
                val errBody = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw SecurityException("Firebase HTTP $code${if (errBody.isNotBlank()) ": $errBody" else ""}")
            }
            if (code !in 200..299) {
                throw IllegalStateException("Firebase HTTP $code on GET $path")
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }.trim()
            if (text.isBlank() || text == "null" || !text.startsWith("{")) null else JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun httpRequest(conn: ConnectionConfig, method: String, path: String, payload: JSONObject) {
        val url = URL(buildUrl(conn, path))
        val actualMethod = if (method == "PATCH") "POST" else method
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = actualMethod
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use {
                it.write(payload.toString())
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val errBody = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("Firebase HTTP $code on $method $path${if (errBody.isNotBlank()) ": $errBody" else ""}")
            }
        } finally {
            connection.disconnect()
        }
    }

    // -------------------------------------------------------------------------
    // JSON Parsers (match classroom_robot/core/cloud_sync.py schema 1-to-1)
    // -------------------------------------------------------------------------
    private fun parseStatus(json: JSONObject?, locJson: JSONObject?, headJson: JSONObject?): RobotStatus {
        if (json == null) return RobotStatus(online = false)
        val m = json.optJSONObject("motors")
        val c = json.optJSONObject("controls")
        val s = json.optJSONObject("system")
        val b = json.optJSONObject("battery")
        val updatedAt = json.optString("updated_at", "")
        val headStateStr = headJson?.optString("state", "")?.ifBlank { null }
            ?: m?.optString("head_state", "DOWN")
            ?: "DOWN"
        val classesArr = locJson?.optJSONArray("available_classes")
        val availableClasses = if (classesArr != null && classesArr.length() > 0) {
            (0 until classesArr.length()).mapNotNull { classesArr.optString(it).takeIf { cl -> cl.isNotBlank() } }
        } else DEFAULT_CLASSROOM_LOCATIONS

        val stateStr = json.optString("state", "IDLE")
        val locStr = json.optString("current_location", "")
            .ifBlank { locJson?.optString("current_location", "1st Year") ?: "1st Year" }
        val ultraVal = if (json.isNull("ultrasonic_cm") || !json.has("ultrasonic_cm")) null else json.optDouble("ultrasonic_cm")
        val langMode = json.optString("language_mode", "auto")
        val tamilVoice = json.optString("tamil_voice", "ta-IN-PallaviNeural")
        val englishVoice = json.optString("english_voice", "en-IN-NeerjaNeural")
        val enableRes = json.optBoolean("enable_research", true)
        val obsAvoid = json.optBoolean("obstacle_avoidance", true)

        val motorStatus = MotorStatus(
            headState = headStateStr,
            driveDirection = m?.optString("drive_direction", "STOPPED") ?: "STOPPED",
            activeDriveSpeed = (m?.optDouble("active_drive_speed", 0.0) ?: 0.0).toFloat(),
            leftPwm = (m?.optDouble("left_pwm", 0.0) ?: 0.0).toFloat(),
            rightPwm = (m?.optDouble("right_pwm", 0.0) ?: 0.0).toFloat(),
            panAngleDeg = (m?.optDouble("pan_angle_deg", 0.0) ?: 0.0).toFloat(),
            chinAngleDeg = (m?.optDouble("chin_angle_deg", 0.0) ?: 0.0).toFloat(),
            chinState = m?.optString("chin_state", "CENTER") ?: "CENTER",
            isSweeping = m?.optBoolean("is_sweeping", false) ?: false,
            estopActive = m?.optBoolean("estop_active", false) ?: false,
            driveSpeed = (m?.optDouble("drive_speed", 0.65) ?: 0.65).toFloat()
        )

        val controlsState = RealtimeControlsState(
            activeMode = c?.optString("active_mode", stateStr)?.ifBlank { stateStr } ?: stateStr,
            currentLocation = c?.optString("current_location", locStr)?.ifBlank { locStr } ?: locStr,
            driveDirection = c?.optString("drive_direction", motorStatus.driveDirection) ?: motorStatus.driveDirection,
            driveSpeedPct = c?.optInt("drive_speed_pct", (motorStatus.driveSpeed * 100).toInt()) ?: (motorStatus.driveSpeed * 100).toInt(),
            activeDriveSpeed = (c?.optDouble("active_drive_speed", motorStatus.activeDriveSpeed.toDouble()) ?: motorStatus.activeDriveSpeed.toDouble()).toFloat(),
            leftMotorPwm = (c?.optDouble("left_motor_pwm", motorStatus.leftPwm.toDouble()) ?: motorStatus.leftPwm.toDouble()).toFloat(),
            rightMotorPwm = (c?.optDouble("right_motor_pwm", motorStatus.rightPwm.toDouble()) ?: motorStatus.rightPwm.toDouble()).toFloat(),
            panAngleDeg = (c?.optDouble("pan_angle_deg", motorStatus.panAngleDeg.toDouble()) ?: motorStatus.panAngleDeg.toDouble()).toFloat(),
            chinAngleDeg = (c?.optDouble("chin_angle_deg", motorStatus.chinAngleDeg.toDouble()) ?: motorStatus.chinAngleDeg.toDouble()).toFloat(),
            chinState = c?.optString("chin_state", motorStatus.chinState) ?: motorStatus.chinState,
            isSweeping = c?.optBoolean("is_sweeping", motorStatus.isSweeping) ?: motorStatus.isSweeping,
            estopActive = c?.optBoolean("estop_active", motorStatus.estopActive) ?: motorStatus.estopActive,
            obstacleAvoidance = c?.optBoolean("obstacle_avoidance", obsAvoid) ?: obsAvoid,
            pathBlocked = c?.optBoolean("path_blocked", false) ?: false,
            obstacleReason = c?.optString("obstacle_reason", "clear") ?: "clear",
            ultrasonicCm = if (c == null || c.isNull("ultrasonic_cm") || !c.has("ultrasonic_cm")) ultraVal else c.optDouble("ultrasonic_cm"),
            cameraActive = c?.optBoolean("camera_active", true) ?: true,
            languageMode = c?.optString("language_mode", langMode) ?: langMode,
            tamilVoice = c?.optString("tamil_voice", tamilVoice) ?: tamilVoice,
            englishVoice = c?.optString("english_voice", englishVoice) ?: englishVoice,
            enableResearch = c?.optBoolean("enable_research", enableRes) ?: enableRes,
            lastAction = c?.optString("last_action", "none") ?: "none",
            lastActionAt = c?.optString("last_action_at", "") ?: "",
            lastAnnouncement = c?.optString("last_announcement", "") ?: ""
        )

        return RobotStatus(
            online = isTimestampFresh(updatedAt),
            state = stateStr,
            currentLocation = locStr,
            availableClasses = availableClasses,
            uptimeSec = json.optDouble("uptime_sec", 0.0),
            simulationMode = json.optBoolean("simulation_mode", true),
            geminiMock = json.optBoolean("gemini_mock", true),
            languageMode = langMode,
            tamilVoice = tamilVoice,
            englishVoice = englishVoice,
            enableResearch = enableRes,
            obstacleAvoidance = obsAvoid,
            ultrasonicCm = ultraVal,
            updatedAt = updatedAt,
            headState = HeadState(
                state = headStateStr,
                isUp = headJson?.optBoolean("is_up", headStateStr == "UP") ?: (headStateStr == "UP"),
                updatedAt = headJson?.optString("updated_at", "") ?: ""
            ),
            motors = motorStatus,
            controls = controlsState,
            system = SystemHealth(
                cpuTempC = s?.optDouble("cpu_temp_c", 0.0) ?: 0.0,
                overheating = s?.optBoolean("overheating", false) ?: false,
                cpuPct = s?.optDouble("cpu_pct", 0.0) ?: 0.0,
                ramPct = s?.optDouble("ram_pct", 0.0) ?: 0.0,
                diskPct = s?.optDouble("disk_pct", 0.0) ?: 0.0,
                wifiRssiDbm = if (s == null || s.isNull("wifi_rssi_dbm") || !s.has("wifi_rssi_dbm")) null else s.optInt("wifi_rssi_dbm"),
                wifiSignalPct = if (s == null || s.isNull("wifi_signal_pct") || !s.has("wifi_signal_pct")) null else s.optInt("wifi_signal_pct")
            ),
            battery = BatteryStatus(
                available = b?.optBoolean("available", false) ?: false,
                voltage = if (b == null || b.isNull("voltage") || !b.has("voltage")) null else b.optDouble("voltage"),
                batteryPct = if (b == null || b.isNull("battery_pct") || !b.has("battery_pct")) null else b.optDouble("battery_pct"),
                lowBattery = b?.optBoolean("low_battery", false) ?: false
            )
        )
    }

    private fun isTimestampFresh(iso: String): Boolean {
        if (iso.isBlank()) return false
        return runCatching {
            val ageSec = (System.currentTimeMillis() - Instant.parse(iso).toEpochMilli()) / 1000.0
            ageSec in -30.0..30.0
        }.getOrDefault(false)
    }

    private fun parseConfig(json: JSONObject?): RobotConfig {
        if (json == null) return RobotConfig()
        val d = RobotConfig()
        return RobotConfig(
            defaultDriveSpeed = json.optDouble("default_drive_speed", d.defaultDriveSpeed.toDouble()).toFloat(),
            turnSpeed = json.optDouble("turn_speed", d.turnSpeed.toDouble()).toFloat(),
            patrolSpeed = json.optDouble("patrol_speed", d.patrolSpeed.toDouble()).toFloat(),
            headLiftSpeed = json.optDouble("head_lift_speed", d.headLiftSpeed.toDouble()).toFloat(),
            headLiftUpSec = json.optDouble("head_lift_up_sec", d.headLiftUpSec.toDouble()).toFloat(),
            headLiftDownSec = json.optDouble("head_lift_down_sec", d.headLiftDownSec.toDouble()).toFloat(),
            servoStepDeg = json.optInt("servo_step_deg", d.servoStepDeg),
            chinUpAngle = json.optDouble("chin_up_angle", d.chinUpAngle.toDouble()).toFloat(),
            chinDownAngle = json.optDouble("chin_down_angle", d.chinDownAngle.toDouble()).toFloat(),
            labBenchDriveSec = json.optDouble("lab_bench_drive_sec", d.labBenchDriveSec.toDouble()).toFloat(),
            manualDriveTimeoutSec = json.optDouble("manual_drive_timeout_sec", d.manualDriveTimeoutSec.toDouble()).toFloat(),
            languageMode = json.optString("language_mode", d.languageMode),
            tamilVoice = json.optString("tamil_voice", d.tamilVoice),
            englishVoice = json.optString("english_voice", d.englishVoice),
            enableResearch = json.optBoolean("enable_research", d.enableResearch),
            obstacleAvoidanceEnabled = json.optBoolean("obstacle_avoidance_enabled", d.obstacleAvoidanceEnabled),
            obstacleBackupSec = json.optDouble("obstacle_backup_sec", d.obstacleBackupSec.toDouble()).toFloat()
        )
    }

    private fun parseCommandAck(json: JSONObject?): CommandAck {
        if (json == null) return CommandAck()
        return CommandAck(
            mode = json.optString("mode", ""),
            status = json.optString("status", ""),
            timestamp = json.optString("timestamp", "")
        )
    }

    private fun parseEnrollmentStatus(json: JSONObject?): EnrollmentStatus {
        if (json == null) return EnrollmentStatus()
        val posesArr = json.optJSONArray("captured_poses")
        val poses = if (posesArr == null) emptyList() else (0 until posesArr.length()).mapNotNull { posesArr.optString(it) }
        val previewsObj = json.optJSONObject("previews")
        val previews = mutableMapOf<String, String>()
        if (previewsObj != null) {
            previewsObj.keys().forEach { k ->
                val v = previewsObj.optString(k, "")
                if (v.isNotBlank()) previews[k] = v
            }
        }
        return EnrollmentStatus(
            studentId = json.optString("student_id", ""),
            name = json.optString("name", ""),
            classYear = json.optString("class_year", ""),
            step = json.optInt("step", 0),
            totalSteps = json.optInt("total_steps", 3),
            pose = json.optString("pose", ""),
            status = json.optString("status", "IDLE"),
            instruction = json.optString("instruction", ""),
            capturedPoses = poses,
            attempt = json.optInt("attempt", 1),
            requestTimestamp = json.optLong("request_timestamp", 0L),
            previews = previews,
            updatedAt = json.optString("updated_at", "")
        )
    }

    private fun parseStudentRegistry(json: JSONObject?): List<StudentProfile> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            StudentProfile(
                id = obj.optString("id", key),
                name = obj.optString("name", key),
                classYear = obj.optString("class_year", "1st Year"),
                rollNo = obj.optString("roll_no", ""),
                department = obj.optString("department", ""),
                createdBy = obj.optString("created_by", ""),
                createdAt = obj.optString("created_at", "")
            )
        }.sortedByDescending { it.createdAt }.toList()
    }

    private fun parseAssignments(json: JSONObject?): List<WorkAssignment> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            WorkAssignment(
                id = key,
                title = obj.optString("title", ""),
                className = obj.optString("class_name", ""),
                mode = obj.optString("mode", "TUTOR"),
                assignedStaff = obj.optString("assigned_staff", ""),
                timeSlot = obj.optString("time_slot", ""),
                instructions = obj.optString("instructions", ""),
                status = obj.optString("status", "ASSIGNED"),
                createdBy = obj.optString("created_by", ""),
                createdAt = obj.optString("created_at", "")
            )
        }.sortedByDescending { it.createdAt }.toList()
    }

    private fun parseEnrolledStudents(json: JSONObject?): List<EnrolledStudent> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            val anglesArr = obj.optJSONArray("angles_enrolled")
            val angles = if (anglesArr == null) emptyList() else (0 until anglesArr.length()).mapNotNull { anglesArr.optString(it) }
            EnrolledStudent(
                id = obj.optString("id", key),
                name = obj.optString("name", key),
                classYear = obj.optString("class_year", "1st Year"),
                anglesEnrolled = angles,
                thumbnailB64 = obj.optString("thumbnail_b64", ""),
                enrolledAt = obj.optString("enrolled_at", "")
            )
        }.sortedByDescending { it.enrolledAt }.toList()
    }

    private fun parseMonthlySummary(json: JSONObject?): MonthlyAttendanceSummary {
        if (json == null) return MonthlyAttendanceSummary()
        val studentsObj = json.optJSONObject("students")
        val list = if (studentsObj == null) emptyList() else studentsObj.keys().asSequence().mapNotNull { key ->
            val o = studentsObj.optJSONObject(key) ?: return@mapNotNull null
            MonthlyStudentStat(
                studentId = o.optString("student_id", key),
                name = o.optString("name", key),
                classYear = o.optString("class_year", ""),
                daysPresent = o.optInt("days_present", 0),
                daysAbsent = o.optInt("days_absent", 0),
                totalDays = o.optInt("total_days", 0),
                attendancePct = o.optDouble("attendance_pct", 0.0),
                lowAttendance = o.optBoolean("low_attendance", false)
            )
        }.sortedBy { it.attendancePct }.toList()
        return MonthlyAttendanceSummary(
            windowStart = json.optString("window_start", ""),
            windowEnd = json.optString("window_end", ""),
            lowAttendanceThresholdPct = json.optDouble("low_attendance_threshold_pct", 75.0),
            totalStudentsTracked = json.optInt("total_students_tracked", list.size),
            lowAttendanceCount = json.optInt("low_attendance_count", list.count { it.lowAttendance }),
            students = list
        )
    }

    private fun parseNotifications(json: JSONObject?): List<RobotNotification> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val o = json.optJSONObject(key) ?: return@mapNotNull null
            RobotNotification(
                id = key,
                type = o.optString("type", "INFO"),
                severity = o.optString("severity", "WARNING"),
                title = o.optString("title", "Robot Alert"),
                message = o.optString("message", ""),
                playSound = o.optBoolean("play_sound", true),
                timestamp = o.optString("timestamp", "")
            )
        }.sortedByDescending { it.timestamp }.take(40).toList()
    }

    private fun parseManagedUsers(json: JSONObject?): List<ManagedUser> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { uid ->
            val o = json.optJSONObject(uid) ?: return@mapNotNull null
            ManagedUser(
                uid = uid,
                name = o.optString("name", uid),
                email = o.optString("email", ""),
                department = o.optString("department", ""),
                role = o.optString("role", "staff"),
                active = o.optBoolean("active", true)
            )
        }.sortedBy { it.role }.toList()
    }

    private fun parseBookings(json: JSONObject?): List<ClassBooking> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            ClassBooking(
                id = key,
                staffId = obj.optString("staff_id", ""),
                staffName = obj.optString("staff_name", ""),
                department = obj.optString("department", ""),
                className = obj.optString("class_name", ""),
                subject = obj.optString("subject", ""),
                timeSlot = obj.optString("time_slot", ""),
                mode = obj.optString("mode", "TUTOR"),
                status = obj.optString("status", "BOOKED"),
                createdAt = obj.optString("created_at", "")
            )
        }.sortedByDescending { it.createdAt }.toList()
    }

    private fun parseLiveCamera(json: JSONObject?): LiveCameraFrame {
        if (json == null) return LiveCameraFrame()
        return LiveCameraFrame(
            frameB64 = json.optString("frame_b64", ""),
            blocked = json.optBoolean("blocked", false),
            reason = json.optString("reason", "clear"),
            leftClearance = json.optDouble("left_clearance", 1.0).toFloat(),
            centerClearance = json.optDouble("center_clearance", 1.0).toFloat(),
            rightClearance = json.optDouble("right_clearance", 1.0).toFloat(),
            timestamp = json.optString("timestamp", "")
        )
    }

    private fun parseAttendance(json: JSONObject?, date: String): AttendanceReport {
        if (json == null) return AttendanceReport(date = date)
        fun parseList(arr: JSONArray?): List<AttendanceRecord> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                AttendanceRecord(
                    studentId = obj.optString("student_id", ""),
                    name = obj.optString("name", ""),
                    status = obj.optString("status", ""),
                    confidence = obj.optDouble("confidence", 0.0),
                    panAngleDeg = obj.opt("pan_angle_deg")?.toString() ?: "",
                    timestamp = obj.optString("timestamp", "")
                )
            }
        }
        val present = parseList(json.optJSONArray("present"))
        val absent = parseList(json.optJSONArray("absent"))
        return AttendanceReport(
            date = json.optString("date", date),
            location = json.optString("location", ""),
            totalPresent = json.optInt("total_present", present.size),
            totalAbsent = json.optInt("total_absent", absent.size),
            present = present,
            absent = absent
        )
    }

    private fun parseQaHistory(json: JSONObject?): List<QaEntry> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            QaEntry(
                id = key,
                mode = obj.optString("mode", "TUTOR"),
                topic = obj.optString("topic", ""),
                question = obj.optString("question", ""),
                detectedLang = obj.optString("detected_lang", "en"),
                replyLang = obj.optString("reply_lang", "en"),
                researched = obj.optBoolean("researched", false),
                answer = obj.optString("answer", ""),
                timestamp = obj.optString("timestamp", "")
            )
        }.sortedByDescending { it.timestamp }.toList()
    }

    private fun parseDeliveries(json: JSONObject?): List<LabDelivery> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            val arr = obj.optJSONArray("items")
            val items = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
                val it = arr.optJSONObject(i) ?: return@mapNotNull null
                LabDeliveryItem(
                    name = it.optString("name", ""),
                    quantity = it.optInt("quantity", 1),
                    shelf = it.optString("shelf", "")
                )
            }
            LabDelivery(
                id = key,
                requestText = obj.optString("request_text", ""),
                items = items,
                safetyNote = obj.optString("safety_note", ""),
                status = obj.optString("status", "DELIVERED"),
                timestamp = obj.optString("timestamp", "")
            )
        }.sortedByDescending { it.timestamp }.toList()
    }

    private fun parseCircuitDebugs(json: JSONObject?): List<CircuitDebugEntry> {
        if (json == null) return emptyList()
        fun strList(arr: JSONArray?): List<String> =
            if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optString(it) }
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            val diag = obj.optJSONObject("diagnosis") ?: JSONObject()
            CircuitDebugEntry(
                id = key,
                round = obj.optInt("round", 1),
                symptom = obj.optString("symptom", ""),
                thumbnailB64 = obj.optString("thumbnail_b64", ""),
                componentsDetected = strList(diag.optJSONArray("components_detected")),
                safetyWarnings = strList(diag.optJSONArray("safety_warnings")),
                issuesFound = strList(diag.optJSONArray("issues_found")),
                steps = strList(diag.optJSONArray("steps")),
                resolved = diag.optBoolean("resolved", false),
                timestamp = obj.optString("timestamp", "")
            )
        }.sortedByDescending { it.timestamp }.toList()
    }

    private fun parseAlerts(json: JSONObject?): List<ProctorAlert> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            ProctorAlert(
                id = key,
                type = obj.optString("type", "EXAM_MALPRACTICE_SUSPECTED"),
                panAngleDeg = obj.optDouble("pan_angle_deg", 0.0),
                cvReason = obj.optString("cv_reason", ""),
                aiVerification = obj.optString("ai_verification", ""),
                thumbnailB64 = obj.optString("thumbnail_b64", ""),
                timestamp = obj.optString("timestamp", "")
            )
        }.sortedByDescending { it.timestamp }.toList()
    }

    private fun parseLogs(json: JSONObject?): List<LogEntry> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            LogEntry(
                id = key,
                level = obj.optString("level", "INFO"),
                mode = obj.optString("mode", "MAIN"),
                message = obj.optString("message", ""),
                timestamp = obj.optString("timestamp", "")
            )
        }.sortedByDescending { it.timestamp }.take(80).toList()
    }

    private fun createInitialDemoSnapshot(): RobotSnapshot {
        val today = LocalDate.now().toString()
        val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val nowIso = Instant.now().toString()
        return RobotSnapshot(
            status = RobotStatus(
                online = true,
                state = "TUTOR",
                currentLocation = "1st Year",
                uptimeSec = 42.0,
                simulationMode = true,
                geminiMock = false,
                languageMode = "auto",
                tamilVoice = "ta-IN-PallaviNeural",
                englishVoice = "en-IN-NeerjaNeural",
                enableResearch = true,
                obstacleAvoidance = true,
                ultrasonicCm = 112.5,
                updatedAt = nowIso,
                headState = HeadState("DOWN", false, nowIso),
                motors = MotorStatus(headState = "DOWN", driveDirection = "STOPPED", activeDriveSpeed = 0f, leftPwm = 0f, rightPwm = 0f, panAngleDeg = 0f, chinAngleDeg = 0f, chinState = "CENTER", isSweeping = false, estopActive = false, driveSpeed = 0.65f),
                controls = RealtimeControlsState(
                    activeMode = "TUTOR",
                    currentLocation = "1st Year",
                    driveDirection = "STOPPED",
                    driveSpeedPct = 65,
                    activeDriveSpeed = 0f,
                    leftMotorPwm = 0f,
                    rightMotorPwm = 0f,
                    panAngleDeg = 0f,
                    chinAngleDeg = 0f,
                    chinState = "CENTER",
                    isSweeping = false,
                    estopActive = false,
                    obstacleAvoidance = true,
                    pathBlocked = false,
                    obstacleReason = "clear",
                    ultrasonicCm = 112.5,
                    cameraActive = true,
                    languageMode = "auto",
                    tamilVoice = "ta-IN-PallaviNeural",
                    englishVoice = "en-IN-NeerjaNeural",
                    enableResearch = true,
                    lastAction = "mode:TUTOR",
                    lastActionAt = nowIso
                ),
                system = SystemHealth(cpuTempC = 46.2, overheating = false, cpuPct = 22.0, ramPct = 38.5, diskPct = 41.0, wifiRssiDbm = -49, wifiSignalPct = 82),
                battery = BatteryStatus(available = true, voltage = 12.4, batteryPct = 80.0, lowBattery = false)
            ),
            enrolledStudents = listOf(
                EnrolledStudent("STU001", "Arjun Kumar", "1st Year", listOf("straight", "left", "right"), enrolledAt = nowIso),
                EnrolledStudent("STU002", "Priya Dharshini", "1st Year", listOf("straight", "left", "right"), enrolledAt = nowIso)
            ),
            studentRegistry = listOf(
                StudentProfile("STU001", "Arjun Kumar", "1st Year", "26EC01", "ECE", "Prof. Arun Kumar", nowIso),
                StudentProfile("STU002", "Priya Dharshini", "1st Year", "26EC02", "ECE", "Prof. Arun Kumar", nowIso),
                StudentProfile("STU003", "Karthik Raja", "1st Year", "26EC03", "ECE", "Prof. Arun Kumar", nowIso),
                StudentProfile("STU004", "Divya Sri", "1st Year", "26EC04", "ECE", "Prof. Arun Kumar", nowIso),
                StudentProfile("STU005", "Owshik", "2nd Year", "25EC05", "ECE", "Prof. Meena Devi", nowIso)
            ),
            assignments = listOf(
                WorkAssignment(
                    id = "asgn_demo_1",
                    title = "Morning Attendance & Syllabus Recap",
                    className = "1st Year",
                    mode = "ATTENDANCE",
                    assignedStaff = "Prof. Arun Kumar",
                    timeSlot = "09:00 - 09:30",
                    instructions = "Run 180° Face ID attendance sweep then start Unit 2 Tutor mode.",
                    status = "ASSIGNED",
                    createdBy = "Sajath (Admin)",
                    createdAt = nowIso
                )
            ),
            monthlySummary = MonthlyAttendanceSummary(
                windowStart = LocalDate.now().minusMonths(1).toString(),
                windowEnd = today,
                lowAttendanceThresholdPct = 75.0,
                totalStudentsTracked = 4,
                lowAttendanceCount = 1,
                students = listOf(
                    MonthlyStudentStat("STU004", "Divya Sri", "1st Year", 11, 9, 20, 55.0, true),
                    MonthlyStudentStat("STU003", "Karthik Raja", "1st Year", 17, 3, 20, 85.0, false),
                    MonthlyStudentStat("STU002", "Priya Dharshini", "1st Year", 18, 2, 20, 90.0, false),
                    MonthlyStudentStat("STU001", "Arjun Kumar", "1st Year", 19, 1, 20, 95.0, false)
                )
            ),
            bookings = listOf(
                ClassBooking("bk_demo_1", "demo_staff_1", "Prof. Arun Kumar", "ECE", "1st Year", "Embedded Systems & PWM", "09:30 - 10:20", "TUTOR", "IN_PROGRESS", nowIso),
                ClassBooking("bk_demo_2", "demo_staff_2", "Prof. Meena Devi", "CSE", "2nd Year", "Breadboard Circuit Debugging", "11:00 - 12:00", "CIRCUIT_DEBUG", "BOOKED", nowIso)
            ),
            liveCamera = LiveCameraFrame("", false, "clear", 0.96f, 0.92f, 0.95f, nowIso),
            attendance = AttendanceReport(
                date = today,
                location = "1st Year",
                totalPresent = 3,
                totalAbsent = 1,
                present = listOf(
                    AttendanceRecord("STU001", "Arjun Kumar", "PRESENT", 0.94, "-30.0", nowTime),
                    AttendanceRecord("STU002", "Priya Dharshini", "PRESENT", 0.91, "0.0", nowTime),
                    AttendanceRecord("STU003", "Karthik Raja", "PRESENT", 0.88, "+30.0", nowTime)
                ),
                absent = listOf(
                    AttendanceRecord("STU004", "Divya Sri", "ABSENT", 0.0, "", nowTime)
                )
            ),
            qaHistory = listOf(
                QaEntry("qa_demo_1", "TUTOR", "DC Motors & PWM", "LED burn aagama irukka enna resistor podanum?", "ta", "ta", true, "Raspberry Pi 5-ன் 3.3V GPIO பின்களில் LED எரியாமல் இருக்க 220 Ohm Resistor தொடரில் இணைக்க வேண்டும்.", nowIso),
                QaEntry("qa_demo_2", "TUTOR", "Pi 5 GPIO", "Why use lgpio on Raspberry Pi 5?", "en", "en", true, "Raspberry Pi 5 uses the RP1 I/O controller, so gpiozero + lgpio is required.", nowIso)
            ),
            deliveries = listOf(
                LabDelivery("del_demo_1", "Bring two 220 ohm resistors and one red LED", listOf(LabDeliveryItem("220 ohm resistor", 2, "Shelf A1"), LabDeliveryItem("red led", 1, "Shelf A2")), "Always place a 220 ohm resistor in series.", "DELIVERED", nowIso)
            ),
            circuitDebugs = listOf(
                CircuitDebugEntry("cd_demo_1", 1, "Red LED not lighting up", "", listOf("Breadboard", "Red LED", "220 Ohm Resistor"), listOf("Disconnect 5V before moving wires."), listOf("LED cathode not on GND rail."), listOf("Connect anode through 220 ohm resistor to GPIO 17.", "Move cathode to GND rail."), false, nowIso)
            ),
            alerts = listOf(
                ProctorAlert("alert_demo_1", "EXAM_MALPRACTICE_SUSPECTED", 45.0, "Excessive head turn right (yaw=+38.4°) for 2.8s", "Subject glancing toward adjacent desk.", "", nowIso)
            ),
            notifications = listOf(
                RobotNotification("notif_demo_1", "EXAM_MALPRACTICE_SUSPECTED", "CRITICAL", "Exam Malpractice Alert", "Excessive head turn right detected at +45°.", true, nowIso)
            ),
            managedUsers = listOf(
                ManagedUser("demo_admin_1", "Sajath (Admin)", "admin@classroom-robot.app", "Robotics", "admin", true),
                ManagedUser("demo_staff_1", "Prof. Arun Kumar", "staff01@classroom-robot.app", "ECE", "staff", true),
                ManagedUser("demo_staff_2", "Prof. Meena Devi", "staff02@classroom-robot.app", "CSE", "staff", true)
            ),
            logs = listOf(
                LogEntry("log_1", "INFO", "MAIN", "Classroom Robot online [DEMO MODE]", nowIso),
                LogEntry("log_2", "INFO", "TUTOR", "Active in 1st Year — Embedded Systems & PWM", nowIso)
            )
        )
    }
}
