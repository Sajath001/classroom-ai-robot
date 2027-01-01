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
}
