package com.classroomrobot.app

import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.DEFAULT_FIREBASE_URL
import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.model.*
import com.classroomrobot.app.security.InputValidator
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class RobotModelsTest {

    @Test
    fun securityValidatorBlocksHttpSsrfAndNonFirebaseHosts() {
        assertTrue(InputValidator.isValidFirebaseHttpsUrl(DEFAULT_FIREBASE_URL))
        assertTrue(InputValidator.isValidFirebaseHttpsUrl("https://my-app.asia-southeast1.firebasedatabase.app"))
        assertFalse(InputValidator.isValidFirebaseHttpsUrl("http://classroom-ai-robot-saj01-default-rtdb.firebaseio.com"))
        assertFalse(InputValidator.isValidFirebaseHttpsUrl("https://evil.com/robot"))
        assertFalse(InputValidator.isValidFirebaseHttpsUrl("https://attacker@classroom-ai-robot-saj01-default-rtdb.firebaseio.com"))
        assertFalse(InputValidator.isValidFirebaseHttpsUrl("javascript:alert(1)"))
    }

    @Test
    fun securityValidatorBlocksStudentsAndEnforcesRolePermissions() {
        assertTrue(InputValidator.isStudentIdentifier("student01@college.edu"))
        assertTrue(InputValidator.isStudentIdentifier("stu_2026"))
        assertFalse(InputValidator.isStudentIdentifier("staff01@classroom-robot.app"))
        assertFalse(InputValidator.isStudentIdentifier("sajathbw@gmail.com"))

        // Staff allowed normal controls, denied Admin-only power controls and unknown actions
        assertTrue(InputValidator.canExecuteAction(UserRole.STAFF, "forward"))
        assertTrue(InputValidator.canExecuteAction(UserRole.STAFF, "chin_up"))
        assertFalse(InputValidator.canExecuteAction(UserRole.STAFF, "safe_shutdown"))
        assertFalse(InputValidator.canExecuteAction(UserRole.STAFF, "reboot"))
        assertFalse(InputValidator.canExecuteAction(UserRole.STAFF, "rm_rf"))

        // Admin allowed power controls, still denied unknown actions
        assertTrue(InputValidator.canExecuteAction(UserRole.ADMIN, "safe_shutdown"))
        assertTrue(InputValidator.canExecuteAction(UserRole.ADMIN, "reboot"))
        assertFalse(InputValidator.canExecuteAction(UserRole.ADMIN, "drop_database"))
    }

    @Test
    fun securityValidatorSanitizesAndClampsInputs() {
        assertEquals(1.0f, InputValidator.clampSpeed(99f), 0.001f)
        assertEquals(0.1f, InputValidator.clampSpeed(-5f), 0.001f)
        assertEquals(90f, InputValidator.clampPanAngle(240f), 0.001f)
        assertEquals(-45f, InputValidator.clampChinAngle(-180f), 0.001f)
        assertEquals(300, InputValidator.sanitizeSpeechText("A".repeat(1000)).length)
        assertFalse(InputValidator.sanitizeSpeechText("hello\u0000world").contains('\u0000'))
    }

    @Test
    fun staffBlockedFromAdminRepositoryActionsBeforeNetworkCall() = runBlocking {
        val repo = RobotRepository()
        val conn = ConnectionConfig()
        assertTrue(repo.sendManualControl(conn, UserRole.STAFF, "safe_shutdown").isFailure)
        assertTrue(repo.sendManualControl(conn, UserRole.STAFF, "reboot").isFailure)
        assertTrue(repo.updateConfig(conn, UserRole.STAFF, RobotConfig()).isFailure)
        assertTrue(repo.createStaffAccount(conn, UserRole.STAFF, "x@y.com", "Strong123!", "X", "ECE").isFailure)
        assertTrue(
            repo.createWorkAssignment(
                conn,
                UserRole.STAFF,
                WorkAssignment("asgn_no", "Unauthorized", "1st Year", "TUTOR")
            ).isFailure
        )
        assertTrue(repo.sendEnrollDecision(conn, "STU01", 100L, 1, "invalid_action").isFailure)
        assertTrue(repo.saveStudentProfile(conn, StudentProfile("STU01", "", "1st Year")).isFailure)
    }

    @Test
    fun parseFullRobotSnapshotHandlesRealFirebaseTreeIncludingConfigAndFallbackDate() {
        val repo = RobotRepository()
        val robotJson = JSONObject(
            """
            {
              "attendance": {
                "2026-12-18": { "date": "2026-12-18", "location": "1st Year", "total_present": 2, "total_absent": 1 }
              },
              "config": {
                "default_drive_speed": 0.72,
                "head_lift_up_sec": 3.2,
                "chin_up_angle": 35.0,
                "language_mode": "tamil",
                "tamil_voice": "ta-IN-ValluvarNeural"
              },
              "head_state": { "is_up": true, "state": "UP", "updated_at": "2027-01-01T12:00:00Z" },
              "location": { "current_location": "2nd Year", "available_classes": ["1st Year", "2nd Year", "3rd Year"] },
              "status": {
                "state": "MANUAL_OVERRIDE",
                "current_location": "2nd Year",
                "updated_at": "2027-01-01T12:00:00Z",
                "motors": { "drive_direction": "FORWARD", "left_pwm": 0.72, "right_pwm": 0.72, "pan_angle_deg": 45.0, "chin_angle_deg": 35.0, "chin_state": "UP" },
                "controls": { "active_mode": "MANUAL_OVERRIDE", "drive_direction": "FORWARD", "drive_speed_pct": 72, "left_motor_pwm": 0.72, "right_motor_pwm": 0.72, "pan_angle_deg": 45.0, "chin_angle_deg": 35.0, "chin_state": "UP", "last_action": "forward", "last_announcement": "Vanakkam" }
              },
              "logs": {
                "-P1": { "level": "INFO", "mode": "MAIN", "message": "Connected", "timestamp": "2027-01-01T12:00:00Z" }
              }
            }
            """.trimIndent()
        )
        val usersJson = JSONObject(
            """
            {
              "u1": { "active": true, "department": "Robotics", "email": "sajathbw@gmail.com", "name": "Sajath (Admin)", "role": "admin" }
            }
            """.trimIndent()
        )

        val snap = repo.parseFullRobotSnapshot(robotJson, usersJson, "2027-01-01")
        assertTrue(snap.firebaseSynced)
        assertEquals("2nd Year", snap.status.currentLocation)
        assertEquals("UP", snap.status.headState.state)
        assertEquals("FORWARD", snap.status.controls.driveDirection)
        assertEquals(72, snap.status.controls.driveSpeedPct)
        assertEquals(45f, snap.status.controls.panAngleDeg, 0.1f)
        assertEquals("Vanakkam", snap.status.controls.lastAnnouncement)
        assertEquals(0.72f, snap.config.defaultDriveSpeed, 0.01f)
        assertEquals(3.2f, snap.config.headLiftUpSec, 0.01f)
        assertEquals("ta-IN-ValluvarNeural", snap.config.tamilVoice)
        // Automatically falls back to latest stored Firebase attendance date when today has no records
        assertEquals(listOf("2026-12-18"), snap.availableAttendanceDates)
        assertEquals("2026-12-18", snap.attendance.date)
        assertEquals(2, snap.attendance.totalPresent)
        assertEquals(1, snap.logs.size)
        assertEquals(1, snap.managedUsers.size)
    }

    @Test
    fun liveEndToEndFirebaseAuthAndAllAppPortionsSyncTest() = runBlocking {
        // Locate gitignored .secrets/accounts.json (present on developer workstation)
        val secretsFile = listOf(
            File("../.secrets/accounts.json"),
            File("../../.secrets/accounts.json"),
            File("d:/Robot/.secrets/accounts.json")
        ).firstOrNull { it.isFile } ?: return@runBlocking

        val cfg = JSONObject(secretsFile.readText(Charsets.UTF_8))
        val arr = cfg.getJSONArray("accounts")
        var adminEmail = ""
        var adminPass = ""
        var staffEmail = ""
        var staffPass = ""
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            when (o.getString("role")) {
                "admin" -> {
                    adminEmail = o.getString("email")
                    adminPass = o.getString("password")
                }
                "staff" -> {
                    staffEmail = o.getString("email")
                    staffPass = o.getString("password")
                }
            }
        }

        val repo = RobotRepository()

        // 1. Login Resilience: trailing whitespace + wrong role tab selected still authenticates verified role!
        val adminSession = repo.authClient.signInWithEmail(
            email = "  ${adminEmail.uppercase()}  ",
            password = "$adminPass ",
            expectedRole = UserRole.STAFF,
            firebaseUrl = DEFAULT_FIREBASE_URL
        ).getOrThrow()
        assertEquals(UserRole.ADMIN, adminSession.user.role)

        // 2. Session Restore from encrypted refresh token
        val restoredAdmin = repo.authClient.restoreSession(
            savedRefreshToken = adminSession.refreshToken,
            savedEmail = adminEmail,
            firebaseUrl = DEFAULT_FIREBASE_URL
        ).getOrThrow()
        assertEquals(UserRole.ADMIN, restoredAdmin.user.role)

        // 3. Staff Login (even if Admin role chip was left selected)
        val staffSession = repo.authClient.signInWithEmail(
            email = staffEmail,
            password = staffPass,
            expectedRole = UserRole.ADMIN,
            firebaseUrl = DEFAULT_FIREBASE_URL
        ).getOrThrow()
        assertEquals(UserRole.STAFF, staffSession.user.role)

        val adminConn = ConnectionConfig(DEFAULT_FIREBASE_URL, restoredAdmin.idToken)
        val staffConn = ConnectionConfig(DEFAULT_FIREBASE_URL, staffSession.idToken)

        fun deleteRtdbNode(path: String) {
            val u = URL("$DEFAULT_FIREBASE_URL/$path.json?auth=${restoredAdmin.idToken}")
            val c = (u.openConnection() as HttpURLConnection).apply { requestMethod = "DELETE" }
            try {
                c.responseCode
            } finally {
                c.disconnect()
            }
        }

        try {
            // 4. Snapshot Fetch (Admin + Staff)
            val snap0 = repo.fetchSnapshot(adminConn, "2027-01-01", UserRole.ADMIN).getOrThrow()
            assertTrue(snap0.firebaseSynced)
            assertTrue(snap0.managedUsers.size >= 2)

            // 5. Mode Command & Classroom Location
            assertTrue(repo.sendModeCommand(staffConn, RobotMode.IDLE, "1st Year").isSuccess)
            assertTrue(repo.setClassroomLocation(staffConn, "1st Year").isSuccess)

            // 6. Manual Controls (Stop, Pan, Chin, Obstacle Toggle)
            assertTrue(repo.sendManualControl(staffConn, UserRole.STAFF, "pan", angle = 0f).isSuccess)
            assertTrue(repo.sendManualControl(staffConn, UserRole.STAFF, "chin_center").isSuccess)
            assertTrue(repo.sendManualControl(staffConn, UserRole.STAFF, "obstacle_toggle", enabled = true).isSuccess)
            assertTrue(repo.sendManualControl(staffConn, UserRole.STAFF, "stop").isSuccess)

            // 7. Admin Assign Robot Work + Staff Status Update (PUT validation)
            val testAsgn = WorkAssignment(
                id = "asgn_e2e_live",
                title = "Live Sync Verification Task",
                className = "1st Year",
                mode = "ATTENDANCE",
                assignedStaff = staffSession.user.name,
                timeSlot = "10:00 - 10:30",
                instructions = "Automated E2E verification",
                status = "ASSIGNED",
                createdBy = restoredAdmin.user.name,
                createdAt = "2027-01-01T12:00:00Z"
            )
            assertTrue(repo.createWorkAssignment(adminConn, UserRole.ADMIN, testAsgn).isSuccess)
            assertTrue(repo.updateWorkAssignmentStatus(staffConn, testAsgn, "IN_PROGRESS").isSuccess)

            // 8. Staff Class Booking Create + Update
            val testBk = ClassBooking(
                id = "bk_e2e_live",
                staffId = staffSession.user.userId,
                staffName = staffSession.user.name,
                department = staffSession.user.department,
                className = "1st Year",
                subject = "Robotics Lab Sync Check",
                timeSlot = "11:00 - 11:50",
                mode = "TUTOR",
                status = "BOOKED",
                createdAt = "2027-01-01T12:00:00Z"
            )
            assertTrue(repo.createBooking(staffConn, testBk).isSuccess)
            assertTrue(repo.updateBookingStatus(staffConn, testBk, "COMPLETED").isSuccess)

            // 9. Staff Student Details (No Login) + 3-Step Face ID Request & Decision
            val testStu = StudentProfile(
                id = "STU_E2E_LIVE",
                name = "Live Test Student",
                classYear = "1st Year",
                rollNo = "27EC01",
                department = "ECE",
                createdBy = staffSession.user.name,
                createdAt = "2027-01-01T12:00:00Z"
            )
            assertTrue(repo.saveStudentProfile(staffConn, testStu).isSuccess)
            assertTrue(repo.requestFaceIdEnrollment(staffConn, "STU_E2E_LIVE", "Live Test Student", "1st Year").isSuccess)
            assertTrue(repo.sendEnrollDecision(staffConn, "STU_E2E_LIVE", System.currentTimeMillis(), 1, "cancel").isSuccess)

            // 10. Admin Config Calibration Save & Readback Sync Verification
            assertTrue(repo.updateConfig(adminConn, UserRole.ADMIN, RobotConfig()).isSuccess)

            val verifySnap = repo.fetchSnapshot(staffConn, "2027-01-01", UserRole.STAFF).getOrThrow()
            assertTrue(verifySnap.assignments.any { it.id == "asgn_e2e_live" && it.status == "IN_PROGRESS" })
            assertTrue(verifySnap.bookings.any { it.id == "bk_e2e_live" && it.status == "COMPLETED" })
            assertTrue(verifySnap.studentRegistry.any { it.id == "STU_E2E_LIVE" })
        } finally {
            deleteRtdbNode("robot/assignments/asgn_e2e_live")
            deleteRtdbNode("robot/bookings/bk_e2e_live")
            deleteRtdbNode("robot/student_registry/STU_E2E_LIVE")
            deleteRtdbNode("robot/enroll_request")
            deleteRtdbNode("robot/enroll_decision")
        }
    }

    @Test
    fun liveGeminiApiRespondsInBilingualMode() = runBlocking {
        val gemini = com.classroomrobot.app.data.GeminiApiClient()
        if (!gemini.isConfigured) return@runBlocking
        val resp = gemini.askBilingualQuestion("What is PWM in one short sentence?", "english").getOrThrow()
        assertTrue(resp.answer.isNotBlank())
        assertEquals("en", resp.replyLang)
    }

    @Test
    fun parseFullRobotSnapshotParsesLessonPlanAndDayProgress() {
        val repo = RobotRepository()
        val robotJson = JSONObject(
            """
            {
              "lesson_plan": {
                "course_title": "EE301 Robotics",
                "current_day_index": 1,
                "days": [
                  { "day": 1, "topic": "Intro to Pi 5", "key_points": ["3.3V GPIO logic."], "quiz_question": "What voltage?", "completed": true },
                  { "day": 2, "topic": "PWM Motors", "key_points": ["Duty cycle controls speed."], "quiz_question": "What is PWM?", "completed": false }
                ]
              }
            }
            """.trimIndent()
        )
        val snap = repo.parseFullRobotSnapshot(robotJson, null, "2027-01-01")
        assertEquals("EE301 Robotics", snap.lessonPlan.courseTitle)
        assertEquals(2, snap.lessonPlan.days.size)
        assertEquals(1, snap.lessonPlan.currentDayIndex)
        assertTrue(snap.lessonPlan.days[0].completed)
        assertFalse(snap.lessonPlan.days[1].completed)
        assertEquals("PWM Motors", snap.lessonPlan.days[1].topic)
    }
}
