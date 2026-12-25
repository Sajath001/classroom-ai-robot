package com.classroomrobot.app.security

import com.classroomrobot.app.model.UserRole

/**
 * Defense-in-depth client-side validation mirroring Firebase RTDB Security Rules.
 */
object InputValidator {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,30}$")
    private val ALLOWED_FIREBASE_HOSTS = listOf(".firebaseio.com", ".firebasedatabase.app")

    val ALLOWED_ACTIONS = setOf(
        "forward", "backward", "left", "right", "stop", "clear_estop", "estop",
        "speak", "autofocus", "snapshot", "obstacle_toggle", "set_location",
        "lift_up", "lift_down", "pan", "chin_up", "chin_down", "chin_center", "chin",
        "sweep", "rotate_left_90", "rotate_right_90", "turn_180",
        "safe_shutdown", "reboot"
    )

    val ADMIN_ONLY_ACTIONS = setOf("safe_shutdown", "reboot")

    fun isValidFirebaseHttpsUrl(url: String): Boolean {
        val clean = url.trim().lowercase()
        if (!clean.startsWith("https://")) return false
        val host = clean.removePrefix("https://").substringBefore("/")
        if (host.isBlank() || host.contains("@") || host.contains("..")) return false
        return ALLOWED_FIREBASE_HOSTS.any { host.endsWith(it) }
    }

    fun isValidEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

    fun isStudentIdentifier(identifier: String): Boolean {
        val lower = identifier.trim().lowercase()
        return lower.startsWith("stu") || lower.contains("student")
    }

    fun isStrongPassword(password: String): Boolean = password.length >= 8

    fun canExecuteAction(role: UserRole, action: String): Boolean {
        if (action !in ALLOWED_ACTIONS) return false
        if (action in ADMIN_ONLY_ACTIONS && role != UserRole.ADMIN) return false
        return true
    }

    fun sanitizeStudentId(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").take(30)
        return cleaned.ifBlank { "STU_${System.currentTimeMillis() % 10000}" }
    }

    fun isValidStudentId(id: String): Boolean = SAFE_ID_REGEX.matches(id.trim())

    fun sanitizeSpeechText(raw: String): String =
        raw.trim().replace(Regex("[\\u0000-\\u001F]"), " ").take(300)

    fun sanitizeLocation(raw: String): String =
        raw.trim().replace(Regex("[\\u0000-\\u001F]"), " ").take(40)

    fun clampSpeed(speed: Float): Float = speed.coerceIn(0.1f, 1.0f)

    fun clampPanAngle(angle: Float): Float = angle.coerceIn(-90f, 90f)

    fun clampChinAngle(angle: Float): Float = angle.coerceIn(-45f, 45f)
}
