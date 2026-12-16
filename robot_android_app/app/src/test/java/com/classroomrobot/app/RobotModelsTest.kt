package com.classroomrobot.app

import com.classroomrobot.app.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    }
}
