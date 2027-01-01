package com.classroomrobot.app

import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.DEFAULT_FIREBASE_URL
import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.model.*
import com.classroomrobot.app.security.InputValidator
import kotlinx.coroutines.runBlocking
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
}
