package com.classroomrobot.app.model

import java.time.LocalDate

enum class UserRole(val wireValue: String, val label: String) {
    STAFF("staff", "Staff"),
    ADMIN("admin", "Admin")
}

enum class ThemeMode(val wireValue: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromWire(value: String): ThemeMode =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: SYSTEM
    }
}

data class LoggedInUser(
    val userId: String,
    val email: String = "",
    val name: String,
    val department: String,
    val role: UserRole
)

data class ManagedUser(
    val uid: String,
    val name: String,
    val email: String,
    val department: String,
    val role: String,
    val active: Boolean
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

data class WorkAssignment(
    val id: String,
    val title: String,
    val className: String,
    val mode: String,
    val assignedStaff: String = "",
    val timeSlot: String = "",
    val instructions: String = "",
    val status: String = "ASSIGNED", // ASSIGNED | IN_PROGRESS | COMPLETED | CANCELLED
    val createdBy: String = "",
    val createdAt: String = ""
)

data class StudentProfile(
    val id: String,
    val name: String,
    val classYear: String,
    val rollNo: String = "",
    val department: String = "",
    val createdBy: String = "",
    val createdAt: String = ""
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
    ATTENDANCE("ATTENDANCE", "2. Attendance Scan", "Class-wise 180° sweep + 3-angle Face ID"),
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

val DEFAULT_CLASSROOM_LOCATIONS = listOf(
    "1st Year",
    "2nd Year",
    "3rd Year",
    "Robotics Lab",
    "Exam Hall",
    "Staff Room"
)

data class SystemHealth(
    val cpuTempC: Double = 0.0,
    val overheating: Boolean = false,
    val cpuPct: Double = 0.0,
    val ramPct: Double = 0.0,
    val diskPct: Double = 0.0,
    val wifiRssiDbm: Int? = null,
    val wifiSignalPct: Int? = null
)

data class BatteryStatus(
    val available: Boolean = false,
    val voltage: Double? = null,
    val batteryPct: Double? = null,
    val lowBattery: Boolean = false
)

data class HeadState(
    val state: String = "DOWN",
    val isUp: Boolean = false,
    val updatedAt: String = ""
)

data class MotorStatus(
    val headState: String = "DOWN",
    val driveDirection: String = "STOPPED",
    val activeDriveSpeed: Float = 0f,
    val leftPwm: Float = 0f,
    val rightPwm: Float = 0f,
    val panAngleDeg: Float = 0f,
    val chinAngleDeg: Float = 0f,
    val chinState: String = "CENTER",
    val isSweeping: Boolean = false,
    val estopActive: Boolean = false,
    val driveSpeed: Float = 0.65f
)

data class RealtimeControlsState(
    val activeMode: String = "IDLE",
    val currentLocation: String = "1st Year",
    val driveDirection: String = "STOPPED",
    val driveSpeedPct: Int = 65,
    val activeDriveSpeed: Float = 0f,
    val leftMotorPwm: Float = 0f,
    val rightMotorPwm: Float = 0f,
    val panAngleDeg: Float = 0f,
    val chinAngleDeg: Float = 0f,
    val chinState: String = "CENTER",
    val isSweeping: Boolean = false,
    val estopActive: Boolean = false,
    val obstacleAvoidance: Boolean = true,
    val pathBlocked: Boolean = false,
    val obstacleReason: String = "clear",
    val ultrasonicCm: Double? = null,
    val cameraActive: Boolean = true,
    val languageMode: String = "auto",
    val tamilVoice: String = "ta-IN-PallaviNeural",
    val englishVoice: String = "en-IN-NeerjaNeural",
    val enableResearch: Boolean = true,
    val lastAction: String = "none",
    val lastActionAt: String = "",
    val lastAnnouncement: String = ""
)

data class RobotStatus(
    val online: Boolean = false,
    val state: String = "IDLE",
    val currentLocation: String = "1st Year",
    val availableClasses: List<String> = DEFAULT_CLASSROOM_LOCATIONS,
    val uptimeSec: Double = 0.0,
    val simulationMode: Boolean = true,
    val geminiMock: Boolean = true,
    val languageMode: String = "auto",
    val tamilVoice: String = "ta-IN-PallaviNeural",
    val englishVoice: String = "en-IN-NeerjaNeural",
    val enableResearch: Boolean = true,
    val obstacleAvoidance: Boolean = true,
    val ultrasonicCm: Double? = null,
    val updatedAt: String = "",
    val motors: MotorStatus = MotorStatus(),
    val controls: RealtimeControlsState = RealtimeControlsState(),
    val headState: HeadState = HeadState(),
    val system: SystemHealth = SystemHealth(),
    val battery: BatteryStatus = BatteryStatus()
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
    val chinUpAngle: Float = 30f,
    val chinDownAngle: Float = -30f,
    val labBenchDriveSec: Float = 3.0f,
    val manualDriveTimeoutSec: Float = 3.0f,
    val languageMode: String = "auto",
    val tamilVoice: String = "ta-IN-PallaviNeural",
    val englishVoice: String = "en-IN-NeerjaNeural",
    val enableResearch: Boolean = true,
    val obstacleAvoidanceEnabled: Boolean = true,
    val obstacleBackupSec: Float = 0.8f
)

data class EnrollmentStatus(
    val studentId: String = "",
    val name: String = "",
    val classYear: String = "",
    val step: Int = 0,
    val totalSteps: Int = 3,
    val pose: String = "",
    val status: String = "IDLE", // IDLE | STARTING | SCANNING | CAPTURED | REVIEW | REATTEMPT | COMPLETED | CANCELLED | EXPIRED | FAILED
    val instruction: String = "",
    val capturedPoses: List<String> = emptyList(),
    val attempt: Int = 1,
    val requestTimestamp: Long = 0L,
    val previews: Map<String, String> = emptyMap(),
    val updatedAt: String = ""
)

data class EnrolledStudent(
    val id: String,
    val name: String,
    val classYear: String,
    val anglesEnrolled: List<String> = emptyList(),
    val thumbnailB64: String = "",
    val enrolledAt: String = ""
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
    val location: String = "",
    val totalPresent: Int = 0,
    val totalAbsent: Int = 0,
    val present: List<AttendanceRecord> = emptyList(),
    val absent: List<AttendanceRecord> = emptyList()
)

data class MonthlyStudentStat(
    val studentId: String,
    val name: String,
    val classYear: String,
    val daysPresent: Int,
    val daysAbsent: Int,
    val totalDays: Int,
    val attendancePct: Double,
    val lowAttendance: Boolean
)

data class MonthlyAttendanceSummary(
    val windowStart: String = "",
    val windowEnd: String = "",
    val lowAttendanceThresholdPct: Double = 75.0,
    val totalStudentsTracked: Int = 0,
    val lowAttendanceCount: Int = 0,
    val students: List<MonthlyStudentStat> = emptyList()
)

data class RobotNotification(
    val id: String,
    val type: String,
    val severity: String, // CRITICAL | WARNING | INFO
    val title: String,
    val message: String,
    val playSound: Boolean,
    val timestamp: String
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

data class LessonDay(
    val day: Int,
    val topic: String,
    val keyPoints: List<String> = emptyList(),
    val quizQuestion: String = "",
    val completed: Boolean = false
)

data class LessonPlan(
    val courseTitle: String = "",
    val currentDayIndex: Int = 0,
    val days: List<LessonDay> = emptyList(),
    val updatedAt: String = ""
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

data class ServoPreset(
    val id: String,
    val name: String,
    val panDeg: Float,
    val chinDeg: Float
)

data class TimetableSlot(
    val id: String,
    val dayOfWeek: String,
    val startTime: String,
    val location: String,
    val subject: String,
    val mode: RobotMode = RobotMode.TUTOR,
    val enabled: Boolean = true
)

data class QuizQuestion(
    val question: String,
    val options: List<String> = emptyList(),
    val correctIndex: Int = 0,
    val explanation: String = ""
)

data class OfflinePendingItem(
    val id: String,
    val kind: String, // "booking" | "assignment" | "lesson_day_done"
    val jsonPayload: String,
    val createdAtMs: Long
)
