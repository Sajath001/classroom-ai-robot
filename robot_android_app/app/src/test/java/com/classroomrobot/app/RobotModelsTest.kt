package com.classroomrobot.app

import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.model.*
import org.junit.Assert.*
import org.junit.Test

class RobotModelsTest {
    @Test
    fun modeWireValuesMatchPi5StateMachine() {
        assertEquals("TUTOR", RobotMode.TUTOR.wireValue)
        assertEquals("ATTENDANCE", RobotMode.ATTENDANCE.wireValue)
        assertEquals("LAB_ASSISTANT", RobotMode.LAB_ASSISTANT.wireValue)
        assertEquals("CIRCUIT_DEBUG", RobotMode.CIRCUIT_DEBUG.wireValue)
        assertEquals("EXAM_PROCTOR", RobotMode.EXAM_PROCTOR.wireValue)
        assertEquals("EMERGENCY_STOP", RobotMode.EMERGENCY_STOP.wireValue)
    }

    @Test
    fun onlyStaffAndHodRolesAllowed() {
        val roles = UserRole.entries.map { it.name }
        assertEquals(listOf("STAFF", "HOD"), roles)
    }

    @Test
    fun staffAndHodAuthenticationWorksAndRejectsStudents() {
        val repo = RobotRepository()
        val staff = repo.authenticateUser(UserRole.STAFF, "staff01", "staff123")
        assertNotNull(staff)
        assertEquals(UserRole.STAFF, staff!!.role)

        val hod = repo.authenticateUser(UserRole.HOD, "hod01", "hod123")
        assertNotNull(hod)
        assertEquals(UserRole.HOD, hod!!.role)

        assertNull(repo.authenticateUser(UserRole.STAFF, "hod01", "hod123"))
        assertNull(repo.authenticateUser(UserRole.STAFF, "staff01", "wrongpass"))
        assertNull(repo.authenticateUser(UserRole.STAFF, "student01", "pass1234"))
    }

    @Test
    fun bookingAndLiveCameraDefaultsValid() {
        val booking = ClassBooking(
            id = "bk1",
            staffId = "staff01",
            staffName = "Prof. Arun Kumar",
            department = "ECE",
            className = "III-ECE",
            subject = "Embedded Systems",
            timeSlot = "10:00 - 11:00",
            mode = "TUTOR",
            status = "BOOKED",
            createdAt = "2026-12-18T10:00:00Z"
        )
        assertEquals("BOOKED", booking.status)

        val cam = LiveCameraFrame()
        assertFalse(cam.blocked)
        assertEquals(1.0f, cam.centerClearance)
    }

    @Test
    fun tamilAndEnglishVoicesAvailable() {
        assertEquals(8, TAMIL_VOICES.size)
        assertTrue(TAMIL_VOICES.any { it.id == "ta-IN-PallaviNeural" })
        assertTrue(ENGLISH_VOICES.any { it.id == "en-IN-NeerjaNeural" })
    }

    @Test
    fun defaultRobotConfigHasSafeDefaults() {
        val cfg = RobotConfig()
        assertEquals(0.65f, cfg.defaultDriveSpeed)
        assertEquals("auto", cfg.languageMode)
        assertTrue(cfg.enableResearch)
        assertTrue(cfg.obstacleAvoidanceEnabled)
    }
}
