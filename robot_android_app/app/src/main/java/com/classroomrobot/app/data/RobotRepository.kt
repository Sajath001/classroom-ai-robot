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
    val status: RobotStatus = RobotStatus(),
    val commandAck: CommandAck = CommandAck(),
    val attendance: AttendanceReport = AttendanceReport(),
    val monthlySummary: MonthlyAttendanceSummary = MonthlyAttendanceSummary(),
    val enrollmentStatus: EnrollmentStatus = EnrollmentStatus(),
    val enrolledStudents: List<EnrolledStudent> = emptyList(),
    val bookings: List<ClassBooking> = emptyList(),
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
            val statusJson = httpGetJson(conn, "robot/status")
            val locationJson = httpGetJson(conn, "robot/location")
            val headJson = httpGetJson(conn, "robot/head_state")
            val ackJson = httpGetJson(conn, "robot/command_ack")
            val attJson = httpGetJson(conn, "robot/attendance/$attendanceDate")
            val summaryJson = httpGetJson(conn, "robot/attendance_summary")
            val enrollStatusJson = httpGetJson(conn, "robot/enrollment_status")
            val studentsJson = httpGetJson(conn, "robot/students")
            val bookingsJson = httpGetJson(conn, "robot/bookings")
            val liveCamJson = httpGetJson(conn, "robot/live_camera")
            val qaJson = httpGetJson(conn, "robot/qa_history")
            val delivJson = httpGetJson(conn, "robot/deliveries")
            val circuitJson = httpGetJson(conn, "robot/circuit_debug")
            val alertJson = httpGetJson(conn, "robot/alerts")
            val notifJson = httpGetJson(conn, "robot/notifications")
            val logsJson = httpGetJson(conn, "robot/logs")
            val usersJson = if (role == UserRole.ADMIN) httpGetJson(conn, "users") else null

            RobotSnapshot(
                status = parseStatus(statusJson, locationJson, headJson),
                commandAck = parseCommandAck(ackJson),
                attendance = parseAttendance(attJson, attendanceDate),
                monthlySummary = parseMonthlySummary(summaryJson),
                enrollmentStatus = parseEnrollmentStatus(enrollStatusJson),
                enrolledStudents = parseEnrolledStudents(studentsJson),
                bookings = parseBookings(bookingsJson),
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
            demoState = demoState.copy(
                status = demoState.status.copy(
                    state = mode.wireValue,
                    currentLocation = location?.ifBlank { null } ?: demoState.status.currentLocation,
                    headState = newHead,
                    motors = demoState.status.motors.copy(
                        estopActive = estop,
                        headState = newHead.state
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
                    status = demoState.status.copy(currentLocation = clean),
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
            val updatedMotors = when (action) {
                "lift_up" -> m.copy(headState = "UP")
                "lift_down" -> m.copy(headState = "DOWN")
                "pan" -> m.copy(panAngleDeg = InputValidator.clampPanAngle(angle ?: m.panAngleDeg))
                "sweep" -> m.copy(panAngleDeg = 0f)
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
                "estop" -> m.copy(estopActive = true)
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
            val msg = when (action) {
                "speak" -> "Robot announced: \"${InputValidator.sanitizeSpeechText(text.orEmpty())}\""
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
                    motors = updatedMotors
                ),
                logs = listOf(LogEntry("act_${System.currentTimeMillis()}", "INFO", "CONTROL", msg, nowIso)) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/manual_control", payload) }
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

        val payload = JSONObject().apply {
            put("student_id", cleanId)
            put("name", cleanName)
            put("class_year", cleanYear)
            if (!imageB64.isNullOrBlank()) put("image_b64", imageB64)
            put("timestamp", System.currentTimeMillis())
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val nowIso = Instant.now().toString()
            val newStudent = EnrolledStudent(
                id = cleanId,
                name = cleanName,
                classYear = cleanYear,
                anglesEnrolled = if (imageB64.isNullOrBlank()) listOf("straight", "left", "right") else listOf("straight"),
                enrolledAt = nowIso
            )
            demoState = demoState.copy(
                enrollmentStatus = EnrollmentStatus(
                    studentId = cleanId,
                    name = cleanName,
                    step = 3,
                    totalSteps = 3,
                    pose = "done",
                    status = "COMPLETED",
                    instruction = "Enrolled $cleanName ($cleanId) with straight (blink), left, and right angles.",
                    capturedPoses = listOf("straight", "left", "right"),
                    updatedAt = nowIso
                ),
                enrolledStudents = listOf(newStudent) + demoState.enrolledStudents.filterNot { it.id == cleanId },
                logs = listOf(
                    LogEntry("enr_${System.currentTimeMillis()}", "INFO", "ENROLL", "3-Step Face ID enrolled: $cleanName ($cleanId, $cleanYear)", nowIso)
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/enroll_request", payload) }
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
            connectTimeout = 6000
            readTimeout = 6000
        }
        return try {
            val code = connection.responseCode
            if (code == 401 || code == 403) {
                throw SecurityException("Firebase HTTP $code (auth required or denied)")
            }
            if (code !in 200..299) return null
            val text = connection.inputStream.bufferedReader().use { it.readText() }.trim()
            if (text.isBlank() || text == "null") null else JSONObject(text)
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
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use {
                it.write(payload.toString())
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Firebase HTTP $code on $method $path")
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
        val s = json.optJSONObject("system")
        val b = json.optJSONObject("battery")
        val updatedAt = json.optString("updated_at", "")
        val headStateStr = headJson?.optString("state", "")?.ifBlank { null }
            ?: m?.optString("head_state", "DOWN")
            ?: "DOWN"
        val classesArr = locJson?.optJSONArray("available_classes")
        val availableClasses = if (classesArr != null && classesArr.length() > 0) {
            (0 until classesArr.length()).mapNotNull { classesArr.optString(it).takeIf { c -> c.isNotBlank() } }
        } else DEFAULT_CLASSROOM_LOCATIONS

        return RobotStatus(
            online = isTimestampFresh(updatedAt),
            state = json.optString("state", "IDLE"),
            currentLocation = json.optString("current_location", "")
                .ifBlank { locJson?.optString("current_location", "1st Year") ?: "1st Year" },
            availableClasses = availableClasses,
            uptimeSec = json.optDouble("uptime_sec", 0.0),
            simulationMode = json.optBoolean("simulation_mode", true),
            geminiMock = json.optBoolean("gemini_mock", true),
            languageMode = json.optString("language_mode", "auto"),
            tamilVoice = json.optString("tamil_voice", "ta-IN-PallaviNeural"),
            englishVoice = json.optString("english_voice", "en-IN-NeerjaNeural"),
            enableResearch = json.optBoolean("enable_research", true),
            obstacleAvoidance = json.optBoolean("obstacle_avoidance", true),
            ultrasonicCm = if (json.isNull("ultrasonic_cm") || !json.has("ultrasonic_cm")) null else json.optDouble("ultrasonic_cm"),
            updatedAt = updatedAt,
            headState = HeadState(
                state = headStateStr,
                isUp = headJson?.optBoolean("is_up", headStateStr == "UP") ?: (headStateStr == "UP"),
                updatedAt = headJson?.optString("updated_at", "") ?: ""
            ),
            motors = MotorStatus(
                headState = headStateStr,
                panAngleDeg = (m?.optDouble("pan_angle_deg", 0.0) ?: 0.0).toFloat(),
                chinAngleDeg = (m?.optDouble("chin_angle_deg", 0.0) ?: 0.0).toFloat(),
                chinState = m?.optString("chin_state", "CENTER") ?: "CENTER",
                estopActive = m?.optBoolean("estop_active", false) ?: false,
                driveSpeed = (m?.optDouble("drive_speed", 0.65) ?: 0.65).toFloat()
            ),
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
            ageSec < 25.0
        }.getOrDefault(true)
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
        return EnrollmentStatus(
            studentId = json.optString("student_id", ""),
            name = json.optString("name", ""),
            step = json.optInt("step", 0),
            totalSteps = json.optInt("total_steps", 3),
            pose = json.optString("pose", ""),
            status = json.optString("status", "IDLE"),
            instruction = json.optString("instruction", ""),
            capturedPoses = poses,
            updatedAt = json.optString("updated_at", "")
        )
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
                motors = MotorStatus(headState = "DOWN", panAngleDeg = 0f, chinAngleDeg = 0f, chinState = "CENTER", estopActive = false, driveSpeed = 0.65f),
                system = SystemHealth(cpuTempC = 46.2, overheating = false, cpuPct = 22.0, ramPct = 38.5, diskPct = 41.0, wifiRssiDbm = -49, wifiSignalPct = 82),
                battery = BatteryStatus(available = true, voltage = 12.4, batteryPct = 80.0, lowBattery = false)
            ),
            enrolledStudents = listOf(
                EnrolledStudent("STU001", "Arjun Kumar", "1st Year", listOf("straight", "left", "right"), enrolledAt = nowIso),
                EnrolledStudent("STU002", "Priya Dharshini", "1st Year", listOf("straight", "left", "right"), enrolledAt = nowIso),
                EnrolledStudent("STU005", "Owshik", "2nd Year", listOf("straight", "left", "right"), enrolledAt = nowIso)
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
