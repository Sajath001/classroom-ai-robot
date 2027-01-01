package com.classroomrobot.app.util

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import com.classroomrobot.app.model.AttendanceReport
import com.classroomrobot.app.model.RobotMode
import java.util.Locale

/**
 * Lightweight Android Text-to-Speech wrapper supporting Tamil (ta-IN) and English (en-IN).
 */
class AppTtsSpeaker(context: Context) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }

    fun speak(text: String, lang: String = "en") {
        if (!ready || text.isBlank()) return
        val locale = if (lang.lowercase().startsWith("ta") || text.any { it in '\u0B80'..'\u0BFF' }) {
            Locale("ta", "IN")
        } else {
            Locale("en", "IN")
        }
        val res = tts.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US)
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pocket_qa_${System.currentTimeMillis()}")
    }

    fun stop() {
        runCatching { tts.stop() }
    }

    fun shutdown() {
        runCatching {
            tts.stop()
            tts.shutdown()
        }
    }
}

/**
 * Parsed result from a spoken Tamil / English / Tanglish voice command.
 */
data class ParsedVoiceCommand(
    val mode: RobotMode? = null,
    val location: String? = null,
    val manualAction: String? = null,
    val panDeg: Float? = null,
    val label: String
)

object VoiceCommandParser {
    fun parse(raw: String): ParsedVoiceCommand? {
        val text = raw.trim().lowercase()
        if (text.isBlank()) return null

        val location = when {
            listOf("1st year", "first year", "முதல்").any { text.contains(it) } -> "1st Year"
            listOf("2nd year", "second year", "இரண்டாம்").any { text.contains(it) } -> "2nd Year"
            listOf("3rd year", "third year", "மூன்றாம்").any { text.contains(it) } -> "3rd Year"
            listOf("lab", "ஆய்வகம்").any { text.contains(it) } -> "Electronics Lab"
            else -> null
        }

        return when {
            listOf("emergency", "e-stop", "estop", "stop immediately", "நிறுத்து").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.EMERGENCY_STOP, label = "Emergency Stop")
            listOf("attendance", "present", "வருகை").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.ATTENDANCE, location = location, label = "Start Attendance")
            listOf("tutor", "teach", "class", "வகுப்பு").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.TUTOR, location = location, label = "Start Tutor Mode")
            listOf("circuit", "debug", "breadboard").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.CIRCUIT_DEBUG, location = location, label = "Start Circuit Debug")
            listOf("exam", "proctor", "தேர்வு").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.EXAM_PROCTOR, location = location, label = "Start Exam Proctor")
            listOf("lab assistant", "deliver", "component").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.LAB_ASSISTANT, location = location, label = "Start Lab Assistant")
            listOf("idle", "rest", "home").any { text.contains(it) } ->
                ParsedVoiceCommand(mode = RobotMode.IDLE, label = "Set IDLE Mode")
            text.contains("sweep") ->
                ParsedVoiceCommand(manualAction = "sweep", label = "Run 180° Pan Sweep")
            text.contains("chin up") ->
                ParsedVoiceCommand(manualAction = "chin_up", label = "Chin UP")
            text.contains("chin down") ->
                ParsedVoiceCommand(manualAction = "chin_down", label = "Chin DOWN")
            text.contains("center") ->
                ParsedVoiceCommand(panDeg = 0f, label = "Center Pan (0°)")
            text.contains("pan left") || text.contains("look left") ->
                ParsedVoiceCommand(panDeg = -45f, label = "Pan Left (-45°)")
            text.contains("pan right") || text.contains("look right") ->
                ParsedVoiceCommand(panDeg = 45f, label = "Pan Right (+45°)")
            location != null ->
                ParsedVoiceCommand(location = location, label = "Move to $location")
            else -> null
        }
    }
}

object ShareSummaryHelper {
    fun buildAttendanceShareText(report: AttendanceReport): String {
        val total = report.present.size + report.absent.size
        val sb = StringBuilder()
        sb.append("Pocket Classroom Robot — Daily Attendance\n")
        sb.append("Date: ${report.date}\n")
        sb.append("Class: ${report.location.ifBlank { "All" }}\n")
        sb.append("Present: ${report.present.size} / $total | Absent: ${report.absent.size}\n")
        if (report.absent.isNotEmpty()) {
            sb.append("\nAbsent Students:\n")
            report.absent.forEachIndexed { idx, r ->
                sb.append("${idx + 1}. ${r.name} (${r.studentId})\n")
            }
        } else if (total > 0) {
            sb.append("\nFull attendance today!\n")
        }
        return sb.toString().trim()
    }

    fun shareText(context: Context, title: String, body: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
