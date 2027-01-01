package com.classroomrobot.app

import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.RobotSnapshot
import com.classroomrobot.app.model.*
import com.classroomrobot.app.viewmodel.RobotUiState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Test-only snapshot fixtures for Robolectric Compose UI verification (never shipped in production APK).
 */
object TestFixtures {

    fun sampleSnapshot(): RobotSnapshot {
        val today = LocalDate.now().toString()
        val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val nowIso = Instant.now().toString()
        return RobotSnapshot(
            firebaseSynced = true,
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
                motors = MotorStatus(
                    headState = "DOWN",
                    driveDirection = "STOPPED",
                    activeDriveSpeed = 0f,
                    leftPwm = 0f,
                    rightPwm = 0f,
                    panAngleDeg = 0f,
                    chinAngleDeg = 0f,
                    chinState = "CENTER",
                    isSweeping = false,
                    estopActive = false,
                    driveSpeed = 0.65f
                ),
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
                system = SystemHealth(46.2, false, 22.0, 38.5, 41.0, -49, 82),
                battery = BatteryStatus(true, 12.4, 80.0, false)
            ),
            enrolledStudents = listOf(
                EnrolledStudent("STU001", "Arjun Kumar", "1st Year", listOf("straight", "left", "right"), enrolledAt = nowIso),
                EnrolledStudent("STU002", "Priya Dharshini", "1st Year", listOf("straight", "left", "right"), enrolledAt = nowIso)
            ),
            studentRegistry = listOf(
                StudentProfile("STU001", "Arjun Kumar", "1st Year", "26EC01", "ECE", "Staff 01", nowIso),
                StudentProfile("STU002", "Priya Dharshini", "1st Year", "26EC02", "ECE", "Staff 01", nowIso),
                StudentProfile("STU003", "Karthik Raja", "1st Year", "26EC03", "ECE", "Staff 01", nowIso),
                StudentProfile("STU004", "Divya Sri", "1st Year", "26EC04", "ECE", "Staff 01", nowIso),
                StudentProfile("STU005", "Owshik", "2nd Year", "25EC05", "ECE", "Staff 01", nowIso)
            ),
            assignments = listOf(
                WorkAssignment(
                    id = "asgn_test_1",
                    title = "Morning Attendance & Syllabus Recap",
                    className = "1st Year",
                    mode = "ATTENDANCE",
                    assignedStaff = "Staff 01",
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
                    MonthlyStudentStat("STU003", "Karthik Raja", "1st Year", 17, 3, 20, 85.0, false)
                )
            ),
            bookings = listOf(
                ClassBooking("bk_1", "staff_uid_1", "Staff 01", "ECE", "1st Year", "Embedded Systems", "09:30 - 10:20", "TUTOR", "IN_PROGRESS", nowIso)
            ),
            liveCamera = LiveCameraFrame("", false, "clear", 0.96f, 0.92f, 0.95f, nowIso),
            attendance = AttendanceReport(
                date = today,
                location = "1st Year",
                totalPresent = 2,
                totalAbsent = 1,
                present = listOf(
                    AttendanceRecord("STU001", "Arjun Kumar", "PRESENT", 0.94, "-30.0", nowTime),
                    AttendanceRecord("STU002", "Priya Dharshini", "PRESENT", 0.91, "0.0", nowTime)
                ),
                absent = listOf(
                    AttendanceRecord("STU004", "Divya Sri", "ABSENT", 0.0, "", nowTime)
                )
            ),
            availableAttendanceDates = listOf(today),
            lessonPlan = LessonPlan(
                courseTitle = "EE301 Embedded Systems & Robotics",
                currentDayIndex = 1,
                days = listOf(
                    LessonDay(1, "Raspberry Pi 5 GPIO & 3.3V Safety", listOf("Use 220 ohm resistor with LEDs.", "Never apply 5V directly to GPIO."), "Why use a series resistor?", completed = true),
                    LessonDay(2, "DC Motors & PWM Speed Control", listOf("H-bridge reverses motor direction.", "PWM adjusts duty cycle smoothly."), "What does 50% PWM mean?", completed = false)
                ),
                updatedAt = nowIso
            ),
            deliveries = listOf(
                LabDelivery("del_1", "Two 220 ohm resistors", listOf(LabDeliveryItem("220 ohm resistor", 2, "Shelf A1")), "Use series resistor", "DELIVERED", nowIso)
            ),
            circuitDebugs = listOf(
                CircuitDebugEntry("cd_1", 1, "LED not lighting up", "", listOf("Breadboard", "LED"), listOf("Check polarity"), listOf("Cathode floating"), listOf("Connect cathode to GND"), false, nowIso)
            ),
            alerts = listOf(
                ProctorAlert("alert_1", "EXAM_MALPRACTICE_SUSPECTED", 45.0, "Head turn right", "Glancing at neighbor", "", nowIso)
            ),
            notifications = listOf(
                RobotNotification("notif_1", "EXAM_MALPRACTICE_SUSPECTED", "CRITICAL", "Exam Malpractice Alert", "Head turn detected", true, nowIso)
            ),
            managedUsers = listOf(
                ManagedUser("admin_uid_1", "Sajath (Admin)", "sajathbw@gmail.com", "Robotics", "admin", true),
                ManagedUser("staff_uid_1", "Staff 01", "staff01@classroom-robot.app", "ECE", "staff", true)
            ),
            logs = listOf(
                LogEntry("log_1", "INFO", "MAIN", "Classroom Robot online", nowIso)
            )
        )
    }

    fun sampleUiState(role: UserRole, themeMode: ThemeMode = ThemeMode.LIGHT): RobotUiState {
        val user = if (role == UserRole.ADMIN) {
            LoggedInUser("admin_uid_1", "sajathbw@gmail.com", "Sajath (Admin)", "Robotics", UserRole.ADMIN)
        } else {
            LoggedInUser("staff_uid_1", "staff01@classroom-robot.app", "Staff 01", "ECE", UserRole.STAFF)
        }
        return RobotUiState(
            isSplashVisible = false,
            isLoggedIn = true,
            currentUser = user,
            userRole = role,
            themeMode = themeMode,
            firebaseConnected = true,
            connection = ConnectionConfig(),
            snapshot = sampleSnapshot()
        )
    }
}
