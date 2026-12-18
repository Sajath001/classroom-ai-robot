package com.classroomrobot.app.model

import java.time.LocalDate

enum class UserRole(val label: String) {
    STAFF("Staff"),
    HOD("HOD (Head of Dept)")
}

data class LoggedInUser(
    val userId: String,
    val name: String,
    val department: String,
    val role: UserRole
)

data class ClassBooking(
    val id: String,
    val staffId: String,
    val staffName: String,
    val department: String,
    val className: String,
    val subject: String,
    val timeSlot: String,
    val mode: String,
    val status: String, // BOOKED | IN_PROGRESS | COMPLETED | CANCELLED
    val createdAt: String
)

data class LiveCameraFrame(
    val frameB64: String = "",
    val blocked: Boolean = false,
    val reason: String = "clear",
    val leftClearance: Float = 1.0f,
    val centerClearance: Float = 1.0f,
    val rightClearance: Float = 1.0f,
    val timestamp: String = ""
)

enum class RobotMode(
    val wireValue: String,
    val title: String,
    val subtitle: String
) {
    IDLE("IDLE", "Idle / Standby", "All autonomous modes stopped"),
    TUTOR("TUTOR", "1. Autonomous Tutor", "Syllabus planner & Tamil/EN Q&A"),
    ATTENDANCE("ATTENDANCE", "2. Attendance Scan", "Head-lift + 180° sweep + Face ID"),
    LAB_ASSISTANT("LAB_ASSISTANT", "3. Lab Assistant", "Voice component pickup & delivery"),
    CIRCUIT_DEBUG("CIRCUIT_DEBUG", "4. Circuit Debugger", "Camera breadboard safety & fix loop"),
    EXAM_PROCTOR("EXAM_PROCTOR", "5. Exam Proctor", "Aisle patrol & malpractice detection"),
    EMERGENCY_STOP("EMERGENCY_STOP", "Emergency Stop", "Immediately halt all motors")
}

enum class LanguageMode(val wireValue: String, val label: String) {
    AUTO("auto", "Auto (தமிழ் + EN)"),
    TAMIL("tamil", "தமிழ் Only"),
    ENGLISH("english", "English Only")
}

data class VoiceOption(val id: String, val displayName: String, val locale: String)

val TAMIL_VOICES = listOf(
    VoiceOption("ta-IN-PallaviNeural", "Pallavi (Female, India)", "ta-IN"),
    VoiceOption("ta-IN-ValluvarNeural", "Valluvar (Male, India)", "ta-IN"),
    VoiceOption("ta-SG-VenbaNeural", "Venba (Female, Singapore)", "ta-SG"),
    VoiceOption("ta-SG-AnbuNeural", "Anbu (Male, Singapore)", "ta-SG"),
    VoiceOption("ta-MY-KaniNeural", "Kani (Female, Malaysia)", "ta-MY"),
    VoiceOption("ta-MY-SuryaNeural", "Surya (Male, Malaysia)", "ta-MY"),
    VoiceOption("ta-LK-SaranyaNeural", "Saranya (Female, Sri Lanka)", "ta-LK"),
    VoiceOption("ta-LK-KumarNeural", "Kumar (Male, Sri Lanka)", "ta-LK")
)

val ENGLISH_VOICES = listOf(
    VoiceOption("en-IN-NeerjaNeural", "Neerja (Female, Indian EN)", "en-IN"),
    VoiceOption("en-IN-PrabhatNeural", "Prabhat (Male, Indian EN)", "en-IN")
)

data class MotorStatus(
    val headState: String = "DOWN",
    val panAngleDeg: Float = 0f,
    val estopActive: Boolean = false,
    val driveSpeed: Float = 0.65f
)

data class RobotStatus(
    val online: Boolean = false,
    val state: String = "IDLE",
    val uptimeSec: Double = 0.0,
    val simulationMode: Boolean = true,
    val geminiMock: Boolean = true,
    val languageMode: String = "auto",
    val tamilVoice: String = "ta-IN-PallaviNeural",
    val englishVoice: String = "en-IN-NeerjaNeural",
    val enableResearch: Boolean = true,
    val obstacleAvoidance: Boolean = true,
    val updatedAt: String = "",
    val motors: MotorStatus = MotorStatus()
)

data class CommandAck(
    val mode: String = "",
    val status: String = "",
    val timestamp: String = ""
)

data class RobotConfig(
    val defaultDriveSpeed: Float = 0.65f,
    val turnSpeed: Float = 0.55f,
    val patrolSpeed: Float = 0.45f,
    val headLiftSpeed: Float = 0.75f,
    val headLiftUpSec: Float = 2.5f,
    val headLiftDownSec: Float = 2.3f,
    val servoStepDeg: Int = 30,
    val labBenchDriveSec: Float = 3.0f,
    val manualDriveTimeoutSec: Float = 3.0f,
    val languageMode: String = "auto",
    val tamilVoice: String = "ta-IN-PallaviNeural",
    val englishVoice: String = "en-IN-NeerjaNeural",
    val enableResearch: Boolean = true,
    val obstacleAvoidanceEnabled: Boolean = true,
    val obstacleBackupSec: Float = 0.8f
)

data class AttendanceRecord(
    val studentId: String,
    val name: String,
    val status: String,
    val confidence: Double,
    val panAngleDeg: String,
    val timestamp: String
)

data class AttendanceReport(
    val date: String = LocalDate.now().toString(),
    val totalPresent: Int = 0,
    val totalAbsent: Int = 0,
    val present: List<AttendanceRecord> = emptyList(),
    val absent: List<AttendanceRecord> = emptyList()
)

data class QaEntry(
    val id: String,
    val mode: String,
    val topic: String,
    val question: String,
    val detectedLang: String,
    val replyLang: String,
    val researched: Boolean,
    val answer: String,
    val timestamp: String
)

data class LabDeliveryItem(
    val name: String,
    val quantity: Int,
    val shelf: String
)

data class LabDelivery(
    val id: String,
    val requestText: String,
    val items: List<LabDeliveryItem>,
    val safetyNote: String,
    val status: String,
    val timestamp: String
)

data class CircuitDebugEntry(
    val id: String,
    val round: Int,
    val symptom: String,
    val thumbnailB64: String,
    val componentsDetected: List<String>,
    val safetyWarnings: List<String>,
    val issuesFound: List<String>,
    val steps: List<String>,
    val resolved: Boolean,
    val timestamp: String
)

data class ProctorAlert(
    val id: String,
    val type: String,
    val panAngleDeg: Double,
    val cvReason: String,
    val aiVerification: String,
    val thumbnailB64: String,
    val timestamp: String
)

data class LogEntry(
    val id: String,
    val level: String,
    val mode: String,
    val message: String,
    val timestamp: String
)
