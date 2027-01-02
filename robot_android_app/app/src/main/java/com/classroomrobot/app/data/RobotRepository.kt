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

const val DEFAULT_FIREBASE_URL = "https://classroom-ai-robot-saj01-default-rtdb.firebaseio.com"

data class ConnectionConfig(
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
    val lessonPlan: LessonPlan = LessonPlan(),
    val qaHistory: List<QaEntry> = emptyList(),
    val deliveries: List<LabDelivery> = emptyList(),
    val circuitDebugs: List<CircuitDebugEntry> = emptyList(),
    val alerts: List<ProctorAlert> = emptyList(),
    val notifications: List<RobotNotification> = emptyList(),
    val managedUsers: List<ManagedUser> = emptyList(),
    val servoPresets: List<ServoPreset> = emptyList(),
    val timetable: List<TimetableSlot> = emptyList(),
    val logs: List<LogEntry> = emptyList()
)

class RobotRepository(
    val authClient: FirebaseAuthClient = FirebaseAuthClient()
) {

    suspend fun fetchSnapshot(
        conn: ConnectionConfig,
        attendanceDate: String,
        role: UserRole
    ): Result<RobotSnapshot> = withContext(Dispatchers.IO) {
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
        val manualJson = robotJson?.optJSONObject("manual_control")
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
        val lessonPlanJson = robotJson?.optJSONObject("lesson_plan")
        val qaJson = robotJson?.optJSONObject("qa_history")
        val delivJson = robotJson?.optJSONObject("deliveries")
        val circuitJson = robotJson?.optJSONObject("circuit_debug")
        val alertJson = robotJson?.optJSONObject("alerts")
        val notifJson = robotJson?.optJSONObject("notifications")
        val servoPresetsJson = robotJson?.optJSONObject("servo_presets")
        val timetableJson = robotJson?.optJSONObject("timetable")
        val logsJson = robotJson?.optJSONObject("logs")

        return RobotSnapshot(
            firebaseSynced = true,
            status = parseStatus(statusJson, locationJson, headJson, manualJson),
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
            lessonPlan = parseLessonPlan(lessonPlanJson),
            qaHistory = parseQaHistory(qaJson),
            deliveries = parseDeliveries(delivJson),
            circuitDebugs = parseCircuitDebugs(circuitJson),
            alerts = parseAlerts(alertJson),
            notifications = parseNotifications(notifJson),
            managedUsers = parseManagedUsers(usersJson),
            servoPresets = parseServoPresets(servoPresetsJson),
            timetable = parseTimetable(timetableJson),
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
        runCatching { httpRequest(conn, "PUT", "robot/command", payload) }
    }

    suspend fun setClassroomLocation(conn: ConnectionConfig, location: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val clean = InputValidator.sanitizeLocation(location)
            if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Location cannot be empty"))
            val payload = JSONObject().apply {
                put("action", "set_location")
                put("location", clean)
                put("last_updated_by", "app")
                put("timestamp", System.currentTimeMillis())
            }
            // PATCH preserves all other persisted manual control fields in /robot/manual_control
            runCatching { httpRequest(conn, "PATCH", "robot/manual_control", payload) }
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
            put("last_updated_by", role.wireValue)
            if (speed != null) {
                val clampedSpeed = InputValidator.clampSpeed(speed).toDouble()
                put("speed", clampedSpeed)
                put("drive_speed", clampedSpeed)
            }
            if (angle != null) {
                val clamped = if (action == "chin" || action == "chin_up" || action == "chin_down") {
                    InputValidator.clampChinAngle(angle)
                } else {
                    InputValidator.clampPanAngle(angle)
                }
                put("angle", clamped.toDouble())
                if (action == "pan") {
                    put("pan_angle_deg", clamped.toDouble())
                    put("sweep_active", false)
                } else if (action == "chin") {
                    put("chin_angle_deg", clamped.toDouble())
                    put(
                        "chin_state",
                        when {
                            clamped > 5f -> "UP"
                            clamped < -5f -> "DOWN"
                            else -> "CENTER"
                        }
                    )
                }
            }
            if (!text.isNullOrBlank()) {
                val cleanText = InputValidator.sanitizeSpeechText(text)
                put("text", cleanText)
                put("last_announcement", cleanText)
            }
            if (enabled != null) {
                put("enabled", enabled)
            }

            // Persist the specific control field without wiping any other control in /robot/manual_control
            when (action) {
                "forward", "backward", "left", "right", "rotate_left_90", "rotate_right_90", "turn_180" -> {
                    put("drive_direction", action.uppercase())
                    put("estop_active", false)
                }
                "stop" -> {
                    put("drive_direction", "STOPPED")
                    put("sweep_active", false)
                }
                "estop" -> {
                    put("drive_direction", "STOPPED")
                    put("estop_active", true)
                    put("sweep_active", false)
                }
                "clear_estop" -> {
                    put("estop_active", false)
                }
                "lift_up" -> {
                    put("head_lift", "UP")
                }
                "lift_down" -> {
                    put("head_lift", "DOWN")
                }
                "sweep" -> {
                    put("sweep_active", true)
                }
                "chin_up" -> {
                    val deg = InputValidator.clampChinAngle(angle ?: 30f).toDouble()
                    put("chin_state", "UP")
                    put("chin_angle_deg", deg)
                }
                "chin_down" -> {
                    val deg = InputValidator.clampChinAngle(angle ?: -30f).toDouble()
                    put("chin_state", "DOWN")
                    put("chin_angle_deg", deg)
                }
                "chin_center" -> {
                    put("chin_state", "CENTER")
                    put("chin_angle_deg", 0.0)
                }
                "obstacle_toggle" -> {
                    put("obstacle_avoidance", enabled ?: true)
                }
                "autofocus", "snapshot" -> {
                    put("last_camera_action", action)
                }
            }
            put("timestamp", System.currentTimeMillis())
        }
        // PATCH preserves every other manual control stored inside /robot/manual_control
        runCatching { httpRequest(conn, "PATCH", "robot/manual_control", payload) }
    }

    suspend fun patchManualControlExtra(
        conn: ConnectionConfig,
        role: UserRole,
        driveSpeed: Float? = null,
        liveCameraEnabled: Boolean? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("action", "stop")
            put("last_updated_by", role.wireValue)
            if (driveSpeed != null) {
                val clamped = InputValidator.clampSpeed(driveSpeed).toDouble()
                put("speed", clamped)
                put("drive_speed", clamped)
            }
            if (liveCameraEnabled != null) {
                put("live_camera_enabled", liveCameraEnabled)
            }
            put("timestamp", System.currentTimeMillis())
        }
        runCatching { httpRequest(conn, "PATCH", "robot/manual_control", payload) }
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
        val payload = JSONObject().apply {
            put("id", cleanId)
            put("name", cleanName)
            put("class_year", cleanYear)
            if (cleanRoll.isNotBlank()) put("roll_no", cleanRoll)
            if (cleanDept.isNotBlank()) put("department", cleanDept)
            if (student.createdBy.isNotBlank()) put("created_by", student.createdBy.take(80))
            put("created_at", nowIso.take(40))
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
        val payload = JSONObject().apply {
            put("student_id", cleanId)
            put("name", cleanName)
            put("class_year", cleanYear)
            if (!imageB64.isNullOrBlank()) put("image_b64", imageB64)
            put("timestamp", System.currentTimeMillis())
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
        val payload = JSONObject().apply {
            put("title", cleanTitle)
            put("class_name", cleanClass)
            put("mode", assignment.mode)
            put("status", assignment.status)
            if (assignment.assignedStaff.isNotBlank()) put("assigned_staff", assignment.assignedStaff.trim().take(80))
            if (assignment.timeSlot.isNotBlank()) put("time_slot", assignment.timeSlot.trim().take(30))
            if (assignment.instructions.isNotBlank()) put("instructions", assignment.instructions.trim().take(300))
            if (assignment.createdBy.isNotBlank()) put("created_by", assignment.createdBy.trim().take(80))
            put("created_at", assignment.createdAt.ifBlank { Instant.now().toString() }.take(40))
        }
        runCatching { httpRequest(conn, "PUT", "robot/assignments/${assignment.id}", payload) }
    }

    suspend fun updateWorkAssignmentStatus(
        conn: ConnectionConfig,
        assignment: WorkAssignment,
        newStatus: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        // Use standard HTTP PUT with full validated object (100% reliable on Android HttpURLConnection)
        val payload = JSONObject().apply {
            put("title", assignment.title.trim().take(100))
            put("class_name", InputValidator.sanitizeLocation(assignment.className.ifBlank { "1st Year" }))
            put("mode", assignment.mode)
            put("status", newStatus)
            if (assignment.assignedStaff.isNotBlank()) put("assigned_staff", assignment.assignedStaff.trim().take(80))
            if (assignment.timeSlot.isNotBlank()) put("time_slot", assignment.timeSlot.trim().take(30))
            if (assignment.instructions.isNotBlank()) put("instructions", assignment.instructions.trim().take(300))
            if (assignment.createdBy.isNotBlank()) put("created_by", assignment.createdBy.trim().take(80))
            if (assignment.createdAt.isNotBlank()) put("created_at", assignment.createdAt.take(40))
        }
        runCatching { httpRequest(conn, "PUT", "robot/assignments/${assignment.id}", payload) }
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
            runCatching { httpRequest(conn, "PUT", "robot/bookings/${booking.id}", payload) }
        }

    suspend fun updateBookingStatus(
        conn: ConnectionConfig,
        booking: ClassBooking,
        newStatus: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("staff_id", booking.staffId)
            put("staff_name", booking.staffName)
            put("department", booking.department)
            put("class_name", booking.className.take(60))
            put("subject", booking.subject.take(80))
            put("time_slot", booking.timeSlot.take(30))
            put("mode", booking.mode.take(20))
            put("status", newStatus)
            put("created_at", booking.createdAt)
        }
        runCatching { httpRequest(conn, "PUT", "robot/bookings/${booking.id}", payload) }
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
        authClient.createStaffAccount(conn.authToken, conn.firebaseUrl, email, password, name, department).onSuccess { createdUid ->
            // Mirror readable name entry in /staff_directory (keeps /users/<uid> secure for Firebase Auth)
            val safeKey = "${name.trim()}_staff".replace(Regex("[^A-Za-z0-9_-]"), "_").take(50)
            val mirror = JSONObject().apply {
                put("uid", createdUid)
                put("name", name.trim())
                put("role", "staff")
                put("email", email.trim())
                put("department", department.trim())
                put("active", true)
            }
            runCatching { httpRequest(conn, "PUT", "staff_directory/$safeKey", mirror) }
        }.map { Unit }
    }

    suspend fun saveServoPreset(
        conn: ConnectionConfig,
        preset: ServoPreset
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = preset.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40).ifBlank { "PRESET_${System.currentTimeMillis()}" }
        val payload = JSONObject().apply {
            put("id", cleanId)
            put("name", preset.name.trim().take(40))
            put("pan_deg", InputValidator.clampPanAngle(preset.panDeg).toDouble())
            put("chin_deg", InputValidator.clampChinAngle(preset.chinDeg).toDouble())
        }
        runCatching { httpRequest(conn, "PUT", "robot/servo_presets/$cleanId", payload) }
    }

    suspend fun deleteServoPreset(conn: ConnectionConfig, presetId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching { httpRequest(conn, "DELETE", "robot/servo_presets/$presetId", JSONObject()) }
        }

    suspend fun saveTimetableSlot(
        conn: ConnectionConfig,
        slot: TimetableSlot
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = slot.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40).ifBlank { "SLOT_${System.currentTimeMillis()}" }
        val payload = JSONObject().apply {
            put("id", cleanId)
            put("day", slot.dayOfWeek.trim().take(16))
            put("time", slot.startTime.trim().take(16))
            put("location", InputValidator.sanitizeLocation(slot.location))
            put("subject", slot.subject.trim().take(80))
            put("mode", slot.mode.wireValue)
            put("enabled", slot.enabled)
        }
        runCatching { httpRequest(conn, "PUT", "robot/timetable/$cleanId", payload) }
    }

    suspend fun deleteTimetableSlot(conn: ConnectionConfig, slotId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching { httpRequest(conn, "DELETE", "robot/timetable/$slotId", JSONObject()) }
        }

    suspend fun syncStaffDirectoryMirror(
        conn: ConnectionConfig,
        role: UserRole,
        users: List<ManagedUser>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin can sync staff directory."))
        }
        val root = JSONObject()
        users.forEach { u ->
            val safeKey = "${u.name.ifBlank { u.email.substringBefore("@") }}_${u.role}"
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .trim('_')
                .take(50)
                .ifBlank { u.uid.take(24) }
            root.put(
                safeKey,
                JSONObject().apply {
                    put("uid", u.uid)
                    put("name", u.name)
                    put("role", u.role)
                    put("email", u.email)
                    put("department", u.department)
                    put("active", u.active)
                }
            )
        }
        runCatching { httpRequest(conn, "PUT", "staff_directory", root) }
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
        val payload = JSONObject().apply {
            put("role", targetUser.role)
            put("name", targetUser.name)
            put("department", targetUser.department)
            put("email", targetUser.email)
            put("active", active)
        }
        runCatching { httpRequest(conn, "PUT", "users/${targetUser.uid}", payload) }
    }

    suspend fun uploadSyllabus(
        conn: ConnectionConfig,
        title: String,
        content: String,
        geminiClient: GeminiApiClient = GeminiApiClient()
    ): Result<LessonPlan?> = withContext(Dispatchers.IO) {
        val cleanTitle = title.ifBlank { "Course_Syllabus" }.take(120)
        val cleanContent = content.take(200_000)
        val payload = JSONObject().apply {
            put("title", cleanTitle)
            put("content", cleanContent)
            put("uploaded_at", Instant.now().toString())
        }
        runCatching {
            httpRequest(conn, "PUT", "robot/syllabus", payload)
            var generated: LessonPlan? = null
            if (geminiClient.isConfigured) {
                geminiClient.generateLessonPlan(cleanTitle, cleanContent).onSuccess { plan ->
                    generated = plan
                    saveLessonPlan(conn, plan)
                }
            }
            generated
        }
    }

    suspend fun saveLessonPlan(conn: ConnectionConfig, plan: LessonPlan): Result<Unit> =
        withContext(Dispatchers.IO) {
            val daysArr = JSONArray()
            plan.days.forEach { d ->
                val ptsArr = JSONArray()
                d.keyPoints.forEach { ptsArr.put(it) }
                daysArr.put(
                    JSONObject().apply {
                        put("day", d.day)
                        put("topic", d.topic.take(160))
                        put("key_points", ptsArr)
                        put("quiz_question", d.quizQuestion.take(400))
                        put("completed", d.completed)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("course_title", plan.courseTitle.ifBlank { "Course Plan" }.take(160))
                put("current_day_index", plan.currentDayIndex.coerceAtLeast(0))
                put("days", daysArr)
                put("updated_at", Instant.now().toString())
            }
            runCatching { httpRequest(conn, "PUT", "robot/lesson_plan", payload) }
        }

    suspend fun submitStudentQuestion(
        conn: ConnectionConfig,
        question: String,
        langMode: String,
        geminiClient: GeminiApiClient = GeminiApiClient()
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanQ = question.trim().take(500)
        val isTa = langMode == "tamil" ||
            cleanQ.any { it in '\u0B80'..'\u0BFF' } ||
            listOf("enna", "epdi", "eppadi", "panna", "podanum", "sollu").any { cleanQ.lowercase().contains(it) }
        var detectedLang = if (isTa) "ta" else "en"
        var replyLang = if (langMode == "english") "en" else if (isTa || langMode == "tamil") "ta" else "en"
        var answerText = "Sent to robot Tutor mode for live voice response."
        var answeredByAi = false

        if (geminiClient.isConfigured) {
            geminiClient.askBilingualQuestion(cleanQ, langMode).onSuccess { ai ->
                answerText = ai.answer
                detectedLang = ai.detectedLang
                replyLang = ai.replyLang
                answeredByAi = true
            }
        }

        val payload = JSONObject().apply {
            put("mode", "TUTOR")
            put("topic", "Staff Classroom Q&A")
            put("question", cleanQ)
            put("detected_lang", detectedLang)
            put("reply_lang", replyLang)
            put("researched", answeredByAi)
            put("answer", answerText)
            put("timestamp", Instant.now().toString())
        }
        runCatching {
            httpRequest(conn, "POST", "robot/qa_history", payload)
            answerText
        }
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
    private fun parseStatus(
        json: JSONObject?,
        locJson: JSONObject?,
        headJson: JSONObject?,
        manualJson: JSONObject? = null
    ): RobotStatus {
        if (json == null) return RobotStatus(online = false)
        val m = json.optJSONObject("motors")
        val c = json.optJSONObject("controls")
        val s = json.optJSONObject("system")
        val b = json.optJSONObject("battery")
        val updatedAt = json.optString("updated_at", "")
        val isOnline = isTimestampFresh(updatedAt)
        val useManualFallback = !isOnline && manualJson != null

        val headStateStr = (if (useManualFallback) manualJson?.optString("head_lift", "")?.ifBlank { null } else null)
            ?: headJson?.optString("state", "")?.ifBlank { null }
            ?: m?.optString("head_state", "DOWN")
            ?: "DOWN"
        val classesArr = locJson?.optJSONArray("available_classes")
        val availableClasses = if (classesArr != null && classesArr.length() > 0) {
            (0 until classesArr.length()).mapNotNull { classesArr.optString(it).takeIf { cl -> cl.isNotBlank() } }
        } else DEFAULT_CLASSROOM_LOCATIONS

        val stateStr = json.optString("state", "IDLE")
        val locStr = (if (useManualFallback) manualJson?.optString("location", "")?.ifBlank { null } else null)
            ?: json.optString("current_location", "")
                .ifBlank { locJson?.optString("current_location", "1st Year") ?: "1st Year" }
        val ultraVal = if (json.isNull("ultrasonic_cm") || !json.has("ultrasonic_cm")) null else json.optDouble("ultrasonic_cm")
        val langMode = json.optString("language_mode", "auto")
        val tamilVoice = json.optString("tamil_voice", "ta-IN-PallaviNeural")
        val englishVoice = json.optString("english_voice", "en-IN-NeerjaNeural")
        val enableRes = json.optBoolean("enable_research", true)
        val obsAvoid = if (useManualFallback && manualJson!!.has("obstacle_avoidance")) {
            manualJson.optBoolean("obstacle_avoidance", true)
        } else {
            json.optBoolean("obstacle_avoidance", true)
        }

        val fallbackPan = if (useManualFallback && manualJson!!.has("pan_angle_deg")) {
            manualJson.optDouble("pan_angle_deg", 0.0).toFloat()
        } else null
        val fallbackChin = if (useManualFallback && manualJson!!.has("chin_angle_deg")) {
            manualJson.optDouble("chin_angle_deg", 0.0).toFloat()
        } else null
        val fallbackChinState = if (useManualFallback && manualJson!!.has("chin_state")) {
            manualJson.optString("chin_state", "CENTER")
        } else null
        val fallbackDir = if (useManualFallback && manualJson!!.has("drive_direction")) {
            manualJson.optString("drive_direction", "STOPPED")
        } else null
        val fallbackSpeed = if (useManualFallback && manualJson!!.has("drive_speed")) {
            manualJson.optDouble("drive_speed", 0.65).toFloat()
        } else null
        val fallbackEstop = if (useManualFallback && manualJson!!.has("estop_active")) {
            manualJson.optBoolean("estop_active", false)
        } else null

        val motorStatus = MotorStatus(
            headState = headStateStr,
            driveDirection = fallbackDir ?: (m?.optString("drive_direction", "STOPPED") ?: "STOPPED"),
            activeDriveSpeed = (m?.optDouble("active_drive_speed", 0.0) ?: 0.0).toFloat(),
            leftPwm = (m?.optDouble("left_pwm", 0.0) ?: 0.0).toFloat(),
            rightPwm = (m?.optDouble("right_pwm", 0.0) ?: 0.0).toFloat(),
            panAngleDeg = fallbackPan ?: (m?.optDouble("pan_angle_deg", 0.0) ?: 0.0).toFloat(),
            chinAngleDeg = fallbackChin ?: (m?.optDouble("chin_angle_deg", 0.0) ?: 0.0).toFloat(),
            chinState = fallbackChinState ?: (m?.optString("chin_state", "CENTER") ?: "CENTER"),
            isSweeping = if (useManualFallback && manualJson!!.has("sweep_active")) manualJson.optBoolean("sweep_active", false) else (m?.optBoolean("is_sweeping", false) ?: false),
            estopActive = fallbackEstop ?: (m?.optBoolean("estop_active", false) ?: false),
            driveSpeed = fallbackSpeed ?: (m?.optDouble("drive_speed", 0.65) ?: 0.65).toFloat()
        )

        val controlsState = RealtimeControlsState(
            activeMode = c?.optString("active_mode", stateStr)?.ifBlank { stateStr } ?: stateStr,
            currentLocation = locStr,
            driveDirection = fallbackDir ?: (c?.optString("drive_direction", motorStatus.driveDirection) ?: motorStatus.driveDirection),
            driveSpeedPct = ((fallbackSpeed ?: (c?.optInt("drive_speed_pct", (motorStatus.driveSpeed * 100).toInt())?.div(100f) ?: motorStatus.driveSpeed)) * 100).toInt(),
            activeDriveSpeed = (c?.optDouble("active_drive_speed", motorStatus.activeDriveSpeed.toDouble()) ?: motorStatus.activeDriveSpeed.toDouble()).toFloat(),
            leftMotorPwm = (c?.optDouble("left_motor_pwm", motorStatus.leftPwm.toDouble()) ?: motorStatus.leftPwm.toDouble()).toFloat(),
            rightMotorPwm = (c?.optDouble("right_motor_pwm", motorStatus.rightPwm.toDouble()) ?: motorStatus.rightPwm.toDouble()).toFloat(),
            panAngleDeg = fallbackPan ?: (c?.optDouble("pan_angle_deg", motorStatus.panAngleDeg.toDouble()) ?: motorStatus.panAngleDeg.toDouble()).toFloat(),
            chinAngleDeg = fallbackChin ?: (c?.optDouble("chin_angle_deg", motorStatus.chinAngleDeg.toDouble()) ?: motorStatus.chinAngleDeg.toDouble()).toFloat(),
            chinState = fallbackChinState ?: (c?.optString("chin_state", motorStatus.chinState) ?: motorStatus.chinState),
            isSweeping = motorStatus.isSweeping,
            estopActive = fallbackEstop ?: (c?.optBoolean("estop_active", motorStatus.estopActive) ?: motorStatus.estopActive),
            obstacleAvoidance = obsAvoid,
            pathBlocked = c?.optBoolean("path_blocked", false) ?: false,
            obstacleReason = c?.optString("obstacle_reason", "clear") ?: "clear",
            ultrasonicCm = if (c == null || c.isNull("ultrasonic_cm") || !c.has("ultrasonic_cm")) ultraVal else c.optDouble("ultrasonic_cm"),
            cameraActive = if (useManualFallback && manualJson!!.has("live_camera_enabled")) manualJson.optBoolean("live_camera_enabled", true) else (c?.optBoolean("camera_active", true) ?: true),
            languageMode = c?.optString("language_mode", langMode) ?: langMode,
            tamilVoice = c?.optString("tamil_voice", tamilVoice) ?: tamilVoice,
            englishVoice = c?.optString("english_voice", englishVoice) ?: englishVoice,
            enableResearch = c?.optBoolean("enable_research", enableRes) ?: enableRes,
            lastAction = (if (useManualFallback) manualJson?.optString("action", "")?.ifBlank { null } else null) ?: (c?.optString("last_action", "none") ?: "none"),
            lastActionAt = c?.optString("last_action_at", "") ?: "",
            lastAnnouncement = (if (useManualFallback) manualJson?.optString("last_announcement", "")?.ifBlank { null } else null) ?: (c?.optString("last_announcement", "") ?: "")
        )

        return RobotStatus(
            online = isOnline,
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

    private fun parseLessonPlan(json: JSONObject?): LessonPlan {
        if (json == null) return LessonPlan()
        val arr = json.optJSONArray("days")
        val days = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val ptsArr = obj.optJSONArray("key_points")
            val pts = if (ptsArr == null) emptyList() else (0 until ptsArr.length())
                .mapNotNull { j -> ptsArr.optString(j).takeIf { it.isNotBlank() } }
            LessonDay(
                day = obj.optInt("day", i + 1),
                topic = obj.optString("topic", "Day ${i + 1}"),
                keyPoints = pts,
                quizQuestion = obj.optString("quiz_question", ""),
                completed = obj.optBoolean("completed", false)
            )
        }
        return LessonPlan(
            courseTitle = json.optString("course_title", ""),
            currentDayIndex = json.optInt("current_day_index", 0),
            days = days,
            updatedAt = json.optString("updated_at", "")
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

    private fun parseServoPresets(json: JSONObject?): List<ServoPreset> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            ServoPreset(
                id = obj.optString("id", key),
                name = obj.optString("name", key),
                panDeg = obj.optDouble("pan_deg", 0.0).toFloat(),
                chinDeg = obj.optDouble("chin_deg", 0.0).toFloat()
            )
        }.sortedBy { it.name.lowercase() }.toList()
    }

    private fun parseTimetable(json: JSONObject?): List<TimetableSlot> {
        if (json == null) return emptyList()
        return json.keys().asSequence().mapNotNull { key ->
            val obj = json.optJSONObject(key) ?: return@mapNotNull null
            TimetableSlot(
                id = obj.optString("id", key),
                dayOfWeek = obj.optString("day", "Mon"),
                startTime = obj.optString("time", "09:00"),
                location = obj.optString("location", "1st Year"),
                subject = obj.optString("subject", ""),
                mode = RobotMode.entries.firstOrNull { it.wireValue.equals(obj.optString("mode", "TUTOR"), ignoreCase = true) } ?: RobotMode.TUTOR,
                enabled = obj.optBoolean("enabled", true)
            )
        }.sortedWith(compareBy({ it.dayOfWeek }, { it.startTime })).toList()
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
}
