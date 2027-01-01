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
    fun demoAuthAllowsAdminAndStaffAndBlocksStudents() {
        val repo = RobotRepository()
        assertNotNull(repo.authenticateDemoUser(UserRole.ADMIN, "admin@classroom-robot.app", "Admin@123"))
        assertNotNull(repo.authenticateDemoUser(UserRole.STAFF, "staff01@classroom-robot.app", "Staff@123"))
        // Role mismatch rejected
        assertNull(repo.authenticateDemoUser(UserRole.ADMIN, "staff01@classroom-robot.app", "Staff@123"))
        // Student rejected
        assertNull(repo.authenticateDemoUser(UserRole.STAFF, "student01@college.edu", "Staff@123"))
        // Wrong password rejected
        assertNull(repo.authenticateDemoUser(UserRole.ADMIN, "admin@classroom-robot.app", "wrongpass"))
    }

    @Test
    fun staffBlockedFromAdminRepositoryActions() = runBlocking {
        val repo = RobotRepository()
        val demoConn = ConnectionConfig(demoMode = true)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "safe_shutdown").isFailure)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "reboot").isFailure)
        assertTrue(repo.updateConfig(demoConn, UserRole.STAFF, RobotConfig()).isFailure)
        assertTrue(repo.createStaffAccount(demoConn, UserRole.STAFF, "x@y.com", "Strong123!", "X", "ECE").isFailure)
        assertTrue(
            repo.createWorkAssignment(
                demoConn,
                UserRole.STAFF,
                WorkAssignment("asgn_no", "Unauthorized", "1st Year", "TUTOR")
            ).isFailure
        )

        // Admin succeeds
        assertTrue(repo.sendManualControl(demoConn, UserRole.ADMIN, "safe_shutdown").isSuccess)
        assertTrue(repo.updateConfig(demoConn, UserRole.ADMIN, RobotConfig(chinUpAngle = 35f)).isSuccess)
        assertTrue(
            repo.createWorkAssignment(
                demoConn,
                UserRole.ADMIN,
                WorkAssignment("asgn_ok", "Morning Lab Setup", "Robotics Lab", "LAB_ASSISTANT", "Prof. Arun Kumar", "10:00")
            ).isSuccess
        )
        val snap = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.ADMIN).getOrThrow()
        assertTrue(snap.assignments.any { it.id == "asgn_ok" && it.title == "Morning Lab Setup" })
    }

    @Test
    fun demoRepositorySupportsAllRobotFeaturesEndToEnd() = runBlocking {
        val repo = RobotRepository()
        val demoConn = ConnectionConfig(demoMode = true)

        assertTrue(repo.setClassroomLocation(demoConn, "2nd Year").isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "forward", speed = 0.75f).isSuccess)
        val drivingSnap = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.STAFF).getOrThrow()
        assertEquals("FORWARD", drivingSnap.status.controls.driveDirection)
        assertEquals(0.75f, drivingSnap.status.controls.leftMotorPwm, 0.01f)
        assertEquals("forward", drivingSnap.status.controls.lastAction)

        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "pan", angle = 30f).isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "speak", text = "Hello class").isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "stop").isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "chin_up").isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "lift_up").isSuccess)

        // 1. Staff creates student details (no login)
        assertTrue(
            repo.saveStudentProfile(
                demoConn,
                StudentProfile("STU099", "Sanjay Kumar", "2nd Year", "25EC99", "ECE", "Prof. Arun Kumar")
            ).isSuccess
        )
        val beforeEnroll = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.STAFF).getOrThrow()
        assertTrue(beforeEnroll.studentRegistry.any { it.id == "STU099" })
        assertFalse(beforeEnroll.enrolledStudents.any { it.id == "STU099" })

        // 2. Staff clicks Enroll -> robot opens camera & enters REVIEW (not saved yet)
        assertTrue(repo.requestFaceIdEnrollment(demoConn, "STU099", "Sanjay Kumar", "2nd Year").isSuccess)
        val inReview = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.STAFF).getOrThrow()
        assertEquals("FACE_ENROLL", inReview.status.state)
        assertEquals("REVIEW", inReview.enrollmentStatus.status)
        assertEquals(1, inReview.enrollmentStatus.attempt)
        assertFalse(inReview.enrolledStudents.any { it.id == "STU099" })

        // 3. Staff clicks Reattempt -> attempt increments, still NOT saved
        assertTrue(
            repo.sendEnrollDecision(
                demoConn,
                "STU099",
                inReview.enrollmentStatus.requestTimestamp,
                inReview.enrollmentStatus.attempt,
                "reattempt"
            ).isSuccess
        )
        val afterReattempt = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.STAFF).getOrThrow()
        assertEquals("REVIEW", afterReattempt.enrollmentStatus.status)
        assertEquals(2, afterReattempt.enrollmentStatus.attempt)
        assertFalse(afterReattempt.enrolledStudents.any { it.id == "STU099" })

        // 4. Staff clicks OK -> saved with 3 angles & robot returns to IDLE
        assertTrue(
            repo.sendEnrollDecision(
                demoConn,
                "STU099",
                afterReattempt.enrollmentStatus.requestTimestamp,
                afterReattempt.enrollmentStatus.attempt,
                "accept"
            ).isSuccess
        )

        val snap = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.ADMIN).getOrThrow()
        assertEquals("2nd Year", snap.status.currentLocation)
        assertEquals("UP", snap.status.motors.chinState)
        assertEquals("UP", snap.status.headState.state)
        assertEquals("STOPPED", snap.status.controls.driveDirection)
        assertEquals(30f, snap.status.controls.panAngleDeg, 0.1f)
        assertEquals("Hello class", snap.status.controls.lastAnnouncement)
        assertEquals("IDLE", snap.status.state)
        assertEquals("COMPLETED", snap.enrollmentStatus.status)
        assertTrue(snap.enrolledStudents.any { it.id == "STU099" && it.anglesEnrolled.size == 3 })
        assertTrue(snap.monthlySummary.students.any { it.lowAttendance })
        assertTrue(snap.status.system.cpuTempC > 0.0)
        assertTrue(snap.status.battery.available)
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
}
