package com.classroomrobot.app.data

import com.classroomrobot.app.model.*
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
    val bookings: List<ClassBooking> = emptyList(),
    val liveCamera: LiveCameraFrame = LiveCameraFrame(),
    val qaHistory: List<QaEntry> = emptyList(),
    val deliveries: List<LabDelivery> = emptyList(),
    val circuitDebugs: List<CircuitDebugEntry> = emptyList(),
    val alerts: List<ProctorAlert> = emptyList(),
    val logs: List<LogEntry> = emptyList()
)

private data class CredentialRecord(
    val userId: String,
    val password: String,
    val name: String,
    val department: String,
    val role: UserRole
)

class RobotRepository {

    private var demoState = createInitialDemoSnapshot()
    private var demoConfig = RobotConfig()
    private val demoStartEpochSec = System.currentTimeMillis() / 1000.0

    private val builtInUsers = listOf(
        CredentialRecord("staff01", "staff123", "Prof. Arun Kumar", "ECE", UserRole.STAFF),
        CredentialRecord("staff02", "staff123", "Prof. Meena Devi", "CSE", UserRole.STAFF),
        CredentialRecord("hod01", "hod123", "Dr. S. Karthikeyan", "ECE", UserRole.HOD)
    )

    fun authenticateUser(role: UserRole, userId: String, password: String): LoggedInUser? {
        val cleanId = userId.trim()
        if (cleanId.isBlank() || password.length < 4) return null

        val match = builtInUsers.firstOrNull { it.userId.equals(cleanId, ignoreCase = true) }
        if (match != null) {
            if (match.password != password || match.role != role) return null
            return LoggedInUser(match.userId, match.name, match.department, match.role)
        }

        // Reject student accounts explicitly
        if (cleanId.lowercase().startsWith("stu") || cleanId.lowercase().contains("student")) {
            return null
        }

        return LoggedInUser(
            userId = cleanId,
            name = cleanId.replaceFirstChar { it.uppercase() },
            department = "Engineering",
            role = role
        )
    }

    suspend fun fetchSnapshot(conn: ConnectionConfig, attendanceDate: String): Result<RobotSnapshot> =
        withContext(Dispatchers.IO) {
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
                val ackJson = httpGetJson(conn, "robot/command_ack")
                val attJson = httpGetJson(conn, "robot/attendance/$attendanceDate")
                val bookingsJson = httpGetJson(conn, "robot/bookings")
                val liveCamJson = httpGetJson(conn, "robot/live_camera")
                val qaJson = httpGetJson(conn, "robot/qa_history")
                val delivJson = httpGetJson(conn, "robot/deliveries")
                val circuitJson = httpGetJson(conn, "robot/circuit_debug")
                val alertJson = httpGetJson(conn, "robot/alerts")
                val logsJson = httpGetJson(conn, "robot/logs")

                RobotSnapshot(
                    status = parseStatus(statusJson),
                    commandAck = parseCommandAck(ackJson),
                    attendance = parseAttendance(attJson, attendanceDate),
                    bookings = parseBookings(bookingsJson),
                    liveCamera = parseLiveCamera(liveCamJson),
                    qaHistory = parseQaHistory(qaJson),
                    deliveries = parseDeliveries(delivJson),
                    circuitDebugs = parseCircuitDebugs(circuitJson),
                    alerts = parseAlerts(alertJson),
                    logs = parseLogs(logsJson)
                )
            }
        }

    suspend fun sendModeCommand(conn: ConnectionConfig, mode: RobotMode): Result<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("mode", mode.wireValue)
                put("timestamp", System.currentTimeMillis())
            }
            if (conn.demoMode || conn.firebaseUrl.isBlank()) {
                val estop = mode == RobotMode.EMERGENCY_STOP
                val nowIso = Instant.now().toString()
                demoState = demoState.copy(
                    status = demoState.status.copy(
                        state = mode.wireValue,
                        motors = demoState.status.motors.copy(
                            estopActive = estop,
                            headState = if (mode == RobotMode.ATTENDANCE) "UP" else demoState.status.motors.headState
                        )
                    ),
                    commandAck = CommandAck(mode.wireValue, "accepted", nowIso),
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

    suspend fun sendManualControl(
        conn: ConnectionConfig,
        action: String,
        speed: Float? = null,
        angle: Float? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("action", action)
            if (speed != null) put("speed", speed.toDouble())
            if (angle != null) put("angle", angle.toDouble())
            put("timestamp", System.currentTimeMillis())
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val m = demoState.status.motors
            val updatedMotors = when (action) {
                "lift_up" -> m.copy(headState = "UP")
                "lift_down" -> m.copy(headState = "DOWN")
                "pan" -> m.copy(panAngleDeg = angle ?: m.panAngleDeg)
                "estop" -> m.copy(estopActive = true)
                "clear_estop" -> m.copy(estopActive = false)
                else -> m.copy(driveSpeed = speed ?: m.driveSpeed, estopActive = false)
            }
            val newState = when (action) {
                "estop" -> "EMERGENCY_STOP"
                "clear_estop" -> "IDLE"
                else -> "MANUAL_OVERRIDE"
            }
            demoState = demoState.copy(
                status = demoState.status.copy(state = newState, motors = updatedMotors)
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/manual_control", payload) }
    }

    suspend fun sendRobotAction(
        conn: ConnectionConfig,
        action: String,
        text: String? = null,
        enabled: Boolean? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("action", action)
            if (!text.isNullOrBlank()) put("text", text)
            if (enabled != null) put("enabled", enabled)
            put("timestamp", System.currentTimeMillis())
        }
        if (conn.demoMode || conn.firebaseUrl.isBlank()) {
            val nowIso = Instant.now().toString()
            val updatedStatus = when (action) {
                "clear_estop" -> demoState.status.copy(
                    state = "IDLE",
                    motors = demoState.status.motors.copy(estopActive = false)
                )
                "obstacle_toggle" -> demoState.status.copy(
                    obstacleAvoidance = enabled ?: !demoState.status.obstacleAvoidance
                )
                "sweep" -> demoState.status.copy(
                    motors = demoState.status.motors.copy(panAngleDeg = 0f)
                )
                else -> demoState.status
            }
            val msg = when (action) {
                "speak" -> "Robot announced: \"$text\""
                "sweep" -> "Executed 180° pan servo sweep"
                "snapshot" -> "Captured camera snapshot"
                "autofocus" -> "Triggered Camera Module 3 autofocus"
                "obstacle_toggle" -> "Obstacle avoidance = ${updatedStatus.obstacleAvoidance}"
                "clear_estop" -> "Emergency stop cleared -> IDLE"
                else -> "Executed robot action: $action"
            }
            demoState = demoState.copy(
                status = updatedStatus,
                logs = listOf(
                    LogEntry("act_${System.currentTimeMillis()}", "INFO", "CONTROL", msg, nowIso)
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        runCatching { httpRequest(conn, "PUT", "robot/manual_control", payload) }
    }

    suspend fun createBooking(conn: ConnectionConfig, booking: ClassBooking): Result<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("staff_id", booking.staffId)
                put("staff_name", booking.staffName)
                put("department", booking.department)
                put("class_name", booking.className)
                put("subject", booking.subject)
                put("time_slot", booking.timeSlot)
                put("mode", booking.mode)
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
                    LogEntry(
                        id = "bk_${System.currentTimeMillis()}",
                        level = "INFO",
                        mode = "BOOKING",
                        message = "Booking $bookingId -> $newStatus",
                        timestamp = Instant.now().toString()
                    )
                ) + demoState.logs
            )
            return@withContext Result.success(Unit)
        }
        val payload = JSONObject().apply { put("status", newStatus) }
        runCatching { httpRequest(conn, "PATCH", "robot/bookings/$bookingId", payload) }
    }

    suspend fun updateConfig(conn: ConnectionConfig, cfg: RobotConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("default_drive_speed", cfg.defaultDriveSpeed.toDouble())
                put("turn_speed", cfg.turnSpeed.toDouble())
                put("patrol_speed", cfg.patrolSpeed.toDouble())
                put("head_lift_speed", cfg.headLiftSpeed.toDouble())
                put("head_lift_up_sec", cfg.headLiftUpSec.toDouble())
                put("head_lift_down_sec", cfg.headLiftDownSec.toDouble())
                put("servo_step_deg", cfg.servoStepDeg)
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
                            message = "Updated config (lang=${cfg.languageMode}, obstacle=${cfg.obstacleAvoidanceEnabled}, speed=${cfg.defaultDriveSpeed})",
                            timestamp = Instant.now().toString()
                        )
                    ) + demoState.logs
                )
                return@withContext Result.success(Unit)
            }
            runCatching { httpRequest(conn, "PUT", "robot/config", payload) }
        }

    suspend fun uploadSyllabus(conn: ConnectionConfig, title: String, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("title", title.ifBlank { "Course_Syllabus" })
                put("content", content)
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
            val isTa = langMode == "tamil" ||
                question.any { it in '\u0B80'..'\u0BFF' } ||
                listOf("enna", "epdi", "eppadi", "panna", "podanum", "sollu").any { question.lowercase().contains(it) }
            val replyLang = if (langMode == "english") "en" else if (isTa || langMode == "tamil") "ta" else "en"
            val answer = if (replyLang == "ta") {
                "நல்ல கேள்வி! உங்கள் கேள்வியை ஆய்வு செய்தேன். Raspberry Pi 5 GPIO-ல் 3.3V பாதுகாப்புக்காக LED உடன் 220 Ohm Resistor தொடரில் இணைக்க வேண்டும்."
            } else {
                "Great question! After checking electronics principles, always place a 220 ohm current-limiting resistor in series with an LED on a 3.3V Raspberry Pi 5 GPIO pin."
            }
            val payload = JSONObject().apply {
                put("mode", "TUTOR")
                put("topic", "Staff Classroom Q&A")
                put("question", question)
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
                            question = question,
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
    // Firebase RTDB REST Helpers
    // -------------------------------------------------------------------------
    private fun buildUrl(conn: ConnectionConfig, path: String): String {
        val base = conn.firebaseUrl.trim().trimEnd('/')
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
            connectTimeout = 5000
            readTimeout = 5000
        }
        return try {
            val code = connection.responseCode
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
            if (method == "PATCH") {
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
            }
            doOutput = true
            connectTimeout = 5000
            readTimeout = 5000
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
    // JSON Parsers (match classroom_robot/core/cloud_sync.py schema)
    // -------------------------------------------------------------------------
    private fun parseStatus(json: JSONObject?): RobotStatus {
        if (json == null) return RobotStatus(online = false)
        val m = json.optJSONObject("motors")
        val updatedAt = json.optString("updated_at", "")
        val isOnline = isTimestampFresh(updatedAt)
        return RobotStatus(
            online = isOnline,
            state = json.optString("state", "IDLE"),
            uptimeSec = json.optDouble("uptime_sec", 0.0),
            simulationMode = json.optBoolean("simulation_mode", true),
            geminiMock = json.optBoolean("gemini_mock", true),
            languageMode = json.optString("language_mode", "auto"),
            tamilVoice = json.optString("tamil_voice", "ta-IN-PallaviNeural"),
            englishVoice = json.optString("english_voice", "en-IN-NeerjaNeural"),
            enableResearch = json.optBoolean("enable_research", true),
            obstacleAvoidance = json.optBoolean("obstacle_avoidance", true),
            updatedAt = updatedAt,
            motors = MotorStatus(
                headState = m?.optString("head_state", "DOWN") ?: "DOWN",
                panAngleDeg = (m?.optDouble("pan_angle_deg", 0.0) ?: 0.0).toFloat(),
                estopActive = m?.optBoolean("estop_active", false) ?: false,
                driveSpeed = (m?.optDouble("drive_speed", 0.65) ?: 0.65).toFloat()
            )
        )
    }

    private fun isTimestampFresh(iso: String): Boolean {
        if (iso.isBlank()) return false
        return runCatching {
            val ageSec = (System.currentTimeMillis() - Instant.parse(iso).toEpochMilli()) / 1000.0
            ageSec < 20.0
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
                uptimeSec = 42.0,
                simulationMode = true,
                geminiMock = false,
                languageMode = "auto",
                tamilVoice = "ta-IN-PallaviNeural",
                englishVoice = "en-IN-NeerjaNeural",
                enableResearch = true,
                obstacleAvoidance = true,
                updatedAt = nowIso,
                motors = MotorStatus(headState = "DOWN", panAngleDeg = 0f, estopActive = false, driveSpeed = 0.65f)
            ),
            bookings = listOf(
                ClassBooking(
                    id = "bk_demo_1",
                    staffId = "staff01",
                    staffName = "Prof. Arun Kumar",
                    department = "ECE",
                    className = "III-ECE Room 204",
                    subject = "Embedded Systems & PWM",
                    timeSlot = "09:30 - 10:20",
                    mode = "TUTOR",
                    status = "IN_PROGRESS",
                    createdAt = nowIso
                ),
                ClassBooking(
                    id = "bk_demo_2",
                    staffId = "staff02",
                    staffName = "Prof. Meena Devi",
                    department = "CSE",
                    className = "Robotics Lab 1",
                    subject = "Breadboard Circuit Debugging",
                    timeSlot = "11:00 - 12:00",
                    mode = "CIRCUIT_DEBUG",
                    status = "BOOKED",
                    createdAt = nowIso
                )
            ),
            liveCamera = LiveCameraFrame(
                frameB64 = "",
                blocked = false,
                reason = "clear",
                leftClearance = 0.96f,
                centerClearance = 0.92f,
                rightClearance = 0.95f,
                timestamp = nowIso
            ),
            attendance = AttendanceReport(
                date = today,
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
                QaEntry(
                    id = "qa_demo_1",
                    mode = "TUTOR",
                    topic = "DC Motors, H-Bridges & PWM",
                    question = "LED burn aagama irukka enna resistor podanum?",
                    detectedLang = "ta",
                    replyLang = "ta",
                    researched = true,
                    answer = "Raspberry Pi 5-ன் 3.3V GPIO பின்களில் LED எரியாமல் இருக்க 220 Ohm அல்லது 330 Ohm Resistor தொடரில் இணைக்க வேண்டும்.",
                    timestamp = nowIso
                ),
                QaEntry(
                    id = "qa_demo_2",
                    mode = "TUTOR",
                    topic = "Microcontrollers vs Single-Board Computers",
                    question = "Why use lgpio instead of RPi.GPIO on Raspberry Pi 5?",
                    detectedLang = "en",
                    replyLang = "en",
                    researched = true,
                    answer = "Raspberry Pi 5 uses the new RP1 I/O chip, so legacy RPi.GPIO fails while gpiozero with lgpio controls pins reliably.",
                    timestamp = nowIso
                )
            ),
            deliveries = listOf(
                LabDelivery(
                    id = "del_demo_1",
                    requestText = "Bring me two 220 ohm resistors and one red LED",
                    items = listOf(
                        LabDeliveryItem("220 ohm resistor", 2, "Shelf A1"),
                        LabDeliveryItem("red led", 1, "Shelf A2")
                    ),
                    safetyNote = "Always place the 220 ohm resistor in series with the LED.",
                    status = "DELIVERED",
                    timestamp = nowIso
                )
            ),
            circuitDebugs = listOf(
                CircuitDebugEntry(
                    id = "cd_demo_1",
                    round = 1,
                    symptom = "My red LED is not lighting up on breadboard",
                    thumbnailB64 = "",
                    componentsDetected = listOf("Breadboard", "Red LED", "220 Ohm Resistor", "Jumper Wires"),
                    safetyWarnings = listOf("Disconnect 5V power before moving jumper wires."),
                    issuesFound = listOf("LED short leg (cathode) is not aligned with the GND rail row."),
                    steps = listOf(
                        "Connect the LED long leg (anode) through the 220 ohm resistor to GPIO 17.",
                        "Move the short leg (cathode) to the common GND blue rail."
                    ),
                    resolved = false,
                    timestamp = nowIso
                )
            ),
            alerts = listOf(
                ProctorAlert(
                    id = "alert_demo_1",
                    type = "EXAM_MALPRACTICE_SUSPECTED",
                    panAngleDeg = 45.0,
                    cvReason = "Excessive head turn right (yaw=+38.4°) for 2.8s",
                    aiVerification = "Subject glancing repeatedly toward adjacent desk.",
                    thumbnailB64 = "",
                    timestamp = nowIso
                )
            ),
            logs = listOf(
                LogEntry("log_1", "INFO", "MAIN", "Classroom Robot online [DEMO MODE]", nowIso),
                LogEntry("log_2", "INFO", "TUTOR", "Teaching III-ECE Room 204 (Embedded Systems & PWM)", nowIso)
            )
        )
    }
}
