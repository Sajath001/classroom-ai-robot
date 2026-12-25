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

        // Admin succeeds
        assertTrue(repo.sendManualControl(demoConn, UserRole.ADMIN, "safe_shutdown").isSuccess)
        assertTrue(repo.updateConfig(demoConn, UserRole.ADMIN, RobotConfig(chinUpAngle = 35f)).isSuccess)
    }

    @Test
    fun demoRepositorySupportsAllRobotFeaturesEndToEnd() = runBlocking {
        val repo = RobotRepository()
        val demoConn = ConnectionConfig(demoMode = true)

        assertTrue(repo.setClassroomLocation(demoConn, "2nd Year").isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "chin_up").isSuccess)
        assertTrue(repo.sendManualControl(demoConn, UserRole.STAFF, "lift_up").isSuccess)
        assertTrue(repo.requestFaceIdEnrollment(demoConn, "STU099", "Owshik", "2nd Year").isSuccess)

        val snap = repo.fetchSnapshot(demoConn, "2026-12-25", UserRole.ADMIN).getOrThrow()
        assertEquals("2nd Year", snap.status.currentLocation)
        assertEquals("UP", snap.status.motors.chinState)
        assertEquals("UP", snap.status.headState.state)
        assertEquals("COMPLETED", snap.enrollmentStatus.status)
        assertTrue(snap.enrolledStudents.any { it.name == "Owshik" && it.anglesEnrolled.size == 3 })
        assertTrue(snap.monthlySummary.students.any { it.lowAttendance })
        assertTrue(snap.status.system.cpuTempC > 0.0)
        assertTrue(snap.status.battery.available)
    }
}
