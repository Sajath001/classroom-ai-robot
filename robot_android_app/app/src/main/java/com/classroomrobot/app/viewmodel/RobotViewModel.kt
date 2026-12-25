package com.classroomrobot.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.DEFAULT_FIREBASE_URL
import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.data.RobotSnapshot
import com.classroomrobot.app.model.*
import com.classroomrobot.app.security.SecureSessionStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate

data class RobotUiState(
    val isLoggedIn: Boolean = false,
    val isSigningIn: Boolean = false,
    val currentUser: LoggedInUser? = null,
    val userRole: UserRole = UserRole.STAFF,
    val loginError: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val connection: ConnectionConfig = ConnectionConfig(),
    val snapshot: RobotSnapshot = RobotSnapshot(),
    val config: RobotConfig = RobotConfig(),
    val selectedAttendanceDate: String = LocalDate.now().toString(),
    val driveSpeed: Float = 0.65f,
    val panAngle: Float = 0f,
    val chinAngle: Float = 0f,
    val activeDriveDirection: String? = null,
    val liveCameraEnabled: Boolean = true,
    val liveCameraTick: Int = 0,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
    val lastNotificationIdSeen: String? = null,
    val unreadNotificationBanner: RobotNotification? = null
)

class RobotViewModel(application: Application) : AndroidViewModel(application) {

    private val store = SecureSessionStore(application)
    private val repository = RobotRepository()

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<RobotUiState> = _uiState.asStateFlow()

    private var refreshToken: String = ""
    private var tokenExpiryMs: Long = 0L
    private var pollingJob: Job? = null
    private var driveHeartbeatJob: Job? = null

    private fun loadInitialState(): RobotUiState {
        val demo = store.getBoolean(SecureSessionStore.KEY_DEMO_MODE, false)
        val savedUrl = store.getString(SecureSessionStore.KEY_FIREBASE_URL, "")
        val url = savedUrl.ifBlank { DEFAULT_FIREBASE_URL }
        val theme = ThemeMode.fromWire(store.getString(SecureSessionStore.KEY_THEME_MODE, "system"))
        return RobotUiState(
            themeMode = theme,
            connection = ConnectionConfig(demoMode = demo, firebaseUrl = url, authToken = "")
        )
    }

    fun setThemeMode(mode: ThemeMode) {
        store.putString(SecureSessionStore.KEY_THEME_MODE, mode.wireValue)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun cycleThemeMode() {
        val next = when (_uiState.value.themeMode) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    fun signIn(
        role: UserRole,
        email: String,
        password: String,
        demoMode: Boolean,
        firebaseUrl: String
    ) {
        val cleanUrl = firebaseUrl.trim().trimEnd('/').ifBlank { DEFAULT_FIREBASE_URL }
        if (demoMode) {
            val user = repository.authenticateDemoUser(role, email, password)
            if (user == null) {
                _uiState.update {
                    it.copy(
                        loginError = "Invalid Demo credentials. Use admin@classroom-robot.app / Admin@123 or staff01@classroom-robot.app / Staff@123 (Students blocked)."
                    )
                }
                return
            }
            store.putBoolean(SecureSessionStore.KEY_DEMO_MODE, true)
            store.putString(SecureSessionStore.KEY_FIREBASE_URL, cleanUrl)
            _uiState.update {
                it.copy(
                    isLoggedIn = true,
                    isSigningIn = false,
                    currentUser = user,
                    userRole = user.role,
                    loginError = null,
                    connection = ConnectionConfig(demoMode = true, firebaseUrl = cleanUrl, authToken = ""),
                    errorMessage = null
                )
            }
            startPolling()
            return
        }

        _uiState.update { it.copy(isSigningIn = true, loginError = null) }
        viewModelScope.launch {
            repository.authClient.signInWithEmail(email, password, role, cleanUrl)
                .onSuccess { session ->
                    refreshToken = session.refreshToken
                    tokenExpiryMs = session.expiresAtMs
                    store.putBoolean(SecureSessionStore.KEY_DEMO_MODE, false)
                    store.putString(SecureSessionStore.KEY_FIREBASE_URL, cleanUrl)
                    store.putString(SecureSessionStore.KEY_ID_TOKEN, session.idToken)
                    store.putString(SecureSessionStore.KEY_REFRESH_TOKEN, session.refreshToken)
                    store.putString(SecureSessionStore.KEY_UID, session.user.userId)
                    store.putString(SecureSessionStore.KEY_EMAIL, session.user.email)

                    _uiState.update {
                        it.copy(
                            isLoggedIn = true,
                            isSigningIn = false,
                            currentUser = session.user,
                            userRole = session.user.role,
                            loginError = null,
                            connection = ConnectionConfig(demoMode = false, firebaseUrl = cleanUrl, authToken = session.idToken),
                            errorMessage = null
                        )
                    }
                    startPolling()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSigningIn = false,
                            loginError = err.message ?: "Authentication failed."
                        )
                    }
                }
        }
    }

    fun clearLoginError() {
        _uiState.update { it.copy(loginError = null) }
    }

    fun signOut() {
        pollingJob?.cancel()
        stopManualDrive()
        refreshToken = ""
        tokenExpiryMs = 0L
        store.clearSession()
        _uiState.update {
            it.copy(
                isLoggedIn = false,
                currentUser = null,
                loginError = null,
                connection = it.connection.copy(authToken = ""),
                unreadNotificationBanner = null
            )
        }
    }

    private suspend fun ensureFreshToken() {
        val state = _uiState.value
        if (state.connection.demoMode || refreshToken.isBlank()) return
        if (System.currentTimeMillis() < tokenExpiryMs - 300_000L) return
        repository.authClient.refreshIdToken(refreshToken)
            .onSuccess { (newToken, newExpiry) ->
                tokenExpiryMs = newExpiry
                store.putString(SecureSessionStore.KEY_ID_TOKEN, newToken)
                _uiState.update { it.copy(connection = it.connection.copy(authToken = newToken)) }
            }
            .onFailure {
                _uiState.update { it.copy(errorMessage = "Session expired — please sign in again.") }
            }
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                refreshNow()
                delay(1800L)
            }
        }
    }

    fun refreshNow() {
        viewModelScope.launch {
            ensureFreshToken()
            val state = _uiState.value
            repository.fetchSnapshot(state.connection, state.selectedAttendanceDate, state.userRole)
                .onSuccess { snap ->
                    val newestNotif = snap.notifications.firstOrNull()
                    val prevId = _uiState.value.lastNotificationIdSeen
                    val banner = if (newestNotif != null && prevId != null && newestNotif.id != prevId) {
                        newestNotif
                    } else {
                        _uiState.value.unreadNotificationBanner
                    }
                    _uiState.update {
                        it.copy(
                            snapshot = snap,
                            errorMessage = null,
                            lastNotificationIdSeen = newestNotif?.id ?: prevId,
                            unreadNotificationBanner = banner,
                            liveCameraTick = if (it.liveCameraEnabled) it.liveCameraTick + 1 else it.liveCameraTick
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Firebase sync failed") }
                }
        }
    }

    fun dismissNotificationBanner() {
        _uiState.update { it.copy(unreadNotificationBanner = null) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    // -------------------------------------------------------------------------
    // Robot Modes & Classroom Location
    // -------------------------------------------------------------------------
    fun triggerMode(mode: RobotMode) {
        viewModelScope.launch {
            val loc = _uiState.value.snapshot.status.currentLocation
            repository.sendModeCommand(_uiState.value.connection, mode, loc)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Command sent: ${mode.title}") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Failed: ${err.message}") }
                }
        }
    }

    fun setClassroomLocation(location: String) {
        viewModelScope.launch {
            repository.setClassroomLocation(_uiState.value.connection, location)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Robot location set to $location") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Location update failed: ${err.message}") }
                }
        }
    }

    fun setLanguageMode(langMode: LanguageMode) {
        if (_uiState.value.userRole != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Only Admin can change global voice configuration.") }
            return
        }
        saveConfig(_uiState.value.config.copy(languageMode = langMode.wireValue))
    }

    fun saveConfig(newConfig: RobotConfig) {
        val role = _uiState.value.userRole
        if (role != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Admin role required to update calibration.") }
            return
        }
        _uiState.update { it.copy(config = newConfig, driveSpeed = newConfig.defaultDriveSpeed) }
        viewModelScope.launch {
            repository.updateConfig(_uiState.value.connection, role, newConfig)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Robot configuration applied") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Config failed: ${err.message}") }
                }
        }
    }

    // -------------------------------------------------------------------------
    // Class Booking Actions (Staff & Admin)
    // -------------------------------------------------------------------------
    fun bookRobotForClass(className: String, subject: String, timeSlot: String, mode: RobotMode) {
        val user = _uiState.value.currentUser ?: return
        if (className.isBlank() || subject.isBlank() || timeSlot.isBlank()) {
            _uiState.update { it.copy(toastMessage = "Enter class, subject, and time slot") }
            return
        }
        val booking = ClassBooking(
            id = "bk_${System.currentTimeMillis()}",
            staffId = user.userId,
            staffName = user.name,
            department = user.department,
            className = className.trim(),
            subject = subject.trim(),
            timeSlot = timeSlot.trim(),
            mode = mode.wireValue,
            status = "BOOKED",
            createdAt = Instant.now().toString()
        )
        viewModelScope.launch {
            repository.createBooking(_uiState.value.connection, booking)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Robot marked BOOKED for ${booking.className}") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Booking failed: ${err.message}") }
                }
        }
    }

    fun startBookedClass(booking: ClassBooking) {
        val user = _uiState.value.currentUser ?: return
        if (user.role != UserRole.ADMIN && booking.staffId != user.userId) {
            _uiState.update { it.copy(toastMessage = "Only ${booking.staffName} or Admin can start this booking") }
            return
        }
        viewModelScope.launch {
            repository.updateBookingStatus(_uiState.value.connection, booking.id, "IN_PROGRESS")
            val targetMode = RobotMode.entries.firstOrNull { it.wireValue == booking.mode } ?: RobotMode.TUTOR
            repository.sendModeCommand(_uiState.value.connection, targetMode, booking.className)
            _uiState.update { it.copy(toastMessage = "Started ${booking.className} (${targetMode.title})") }
            refreshNow()
        }
    }

    fun completeBooking(booking: ClassBooking) {
        val user = _uiState.value.currentUser ?: return
        if (user.role != UserRole.ADMIN && booking.staffId != user.userId) {
            _uiState.update { it.copy(toastMessage = "Only ${booking.staffName} or Admin can release this booking") }
            return
        }
        viewModelScope.launch {
            repository.updateBookingStatus(_uiState.value.connection, booking.id, "COMPLETED")
            if (booking.status == "IN_PROGRESS") {
                repository.sendModeCommand(_uiState.value.connection, RobotMode.IDLE)
            }
            _uiState.update { it.copy(toastMessage = "Class completed — robot released") }
            refreshNow()
        }
    }

    fun cancelBooking(booking: ClassBooking) {
        val user = _uiState.value.currentUser ?: return
        if (user.role != UserRole.ADMIN && booking.staffId != user.userId) {
            _uiState.update { it.copy(toastMessage = "Only ${booking.staffName} or Admin can cancel this booking") }
            return
        }
        viewModelScope.launch {
            repository.updateBookingStatus(_uiState.value.connection, booking.id, "CANCELLED")
            if (booking.status == "IN_PROGRESS") {
                repository.sendModeCommand(_uiState.value.connection, RobotMode.IDLE)
            }
            _uiState.update { it.copy(toastMessage = "Booking cancelled") }
            refreshNow()
        }
    }

    // -------------------------------------------------------------------------
    // Full Manual Controls (Drive, Head-Lift, Pan, Chin, Voice, Power)
    // -------------------------------------------------------------------------
    fun startManualDrive(direction: String) {
        if (_uiState.value.activeDriveDirection == direction) return
        driveHeartbeatJob?.cancel()
        _uiState.update { it.copy(activeDriveDirection = direction) }
        driveHeartbeatJob = viewModelScope.launch {
            while (isActive) {
                repository.sendManualControl(
                    _uiState.value.connection,
                    _uiState.value.userRole,
                    action = direction,
                    speed = _uiState.value.driveSpeed
                )
                delay(950L)
            }
        }
    }

    fun stopManualDrive() {
        driveHeartbeatJob?.cancel()
        driveHeartbeatJob = null
        if (_uiState.value.activeDriveDirection == null) return
        _uiState.update { it.copy(activeDriveDirection = null) }
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "stop")
            refreshNow()
        }
    }

    fun setDriveSpeed(speed: Float) {
        _uiState.update { it.copy(driveSpeed = speed) }
    }

    fun sendHeadLift(up: Boolean) {
        val action = if (up) "lift_up" else "lift_down"
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = action)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = if (up) "Lifting head UP..." else "Lowering head DOWN...") }
                    refreshNow()
                }
        }
    }

    fun setPanAngle(angle: Float, commit: Boolean) {
        _uiState.update { it.copy(panAngle = angle) }
        if (commit) {
            viewModelScope.launch {
                repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "pan", angle = angle)
                refreshNow()
            }
        }
    }

    fun setChinAngle(angle: Float, commit: Boolean) {
        _uiState.update { it.copy(chinAngle = angle) }
        if (commit) {
            viewModelScope.launch {
                repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "chin", angle = angle)
                refreshNow()
            }
        }
    }

    fun sendChinPreset(action: String) {
        val presetDeg = when (action) {
            "chin_up" -> _uiState.value.config.chinUpAngle
            "chin_down" -> _uiState.value.config.chinDownAngle
            else -> 0f
        }
        _uiState.update { it.copy(chinAngle = presetDeg) }
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = action)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Chin servo: ${action.replace('_', ' ').uppercase()}") }
                    refreshNow()
                }
        }
    }

    fun speakAnnouncement(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "speak", text = text.trim())
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Robot speaking announcement...") }
                    refreshNow()
                }
        }
    }

    fun sendQuickAction(action: String) {
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = action)
                .onSuccess {
                    val label = when (action) {
                        "sweep" -> "180° pan servo sweep started"
                        "rotate_left_90" -> "Turning 90° Left"
                        "rotate_right_90" -> "Turning 90° Right"
                        "turn_180" -> "Turning 180°"
                        "snapshot" -> "Camera snapshot saved"
                        "autofocus" -> "Camera autofocus triggered"
                        "safe_shutdown" -> "Safe Pi 5 shutdown sent"
                        "reboot" -> "Safe Pi 5 reboot sent"
                        else -> "Action '$action' sent"
                    }
                    _uiState.update { it.copy(toastMessage = label) }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Action failed") }
                }
        }
    }

    fun toggleObstacleAvoidance(enabled: Boolean) {
        _uiState.update { it.copy(config = it.config.copy(obstacleAvoidanceEnabled = enabled)) }
        viewModelScope.launch {
            repository.sendManualControl(
                _uiState.value.connection,
                _uiState.value.userRole,
                action = "obstacle_toggle",
                enabled = enabled
            ).onSuccess {
                _uiState.update {
                    it.copy(toastMessage = if (enabled) "Camera Obstacle Avoidance ON" else "Camera Obstacle Avoidance OFF")
                }
                refreshNow()
            }
        }
    }

    fun toggleLiveCamera(enabled: Boolean) {
        _uiState.update {
            it.copy(
                liveCameraEnabled = enabled,
                toastMessage = if (enabled) "Live Camera Vision resumed" else "Live Camera Vision paused"
            )
        }
    }

    fun clearEmergencyStop() {
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "clear_estop")
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Emergency Stop cleared — Robot IDLE") }
                    refreshNow()
                }
        }
    }

    // -------------------------------------------------------------------------
    // Face ID Enrollment, Attendance, Syllabus & Admin User Management
    // -------------------------------------------------------------------------
    fun enrollStudentFaceId(studentId: String, name: String, classYear: String, imageB64: String? = null) {
        viewModelScope.launch {
            repository.requestFaceIdEnrollment(_uiState.value.connection, studentId, name, classYear, imageB64)
                .onSuccess {
                    _uiState.update {
                        it.copy(toastMessage = "Started 3-Step Face ID scan for $name (Blink → Left → Right)")
                    }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Enrollment request failed") }
                }
        }
    }

    fun setAttendanceDate(dateStr: String) {
        _uiState.update { it.copy(selectedAttendanceDate = dateStr) }
        refreshNow()
    }

    fun uploadSyllabus(title: String, content: String) {
        if (content.isBlank()) {
            _uiState.update { it.copy(toastMessage = "Enter or select a syllabus file") }
            return
        }
        viewModelScope.launch {
            repository.uploadSyllabus(_uiState.value.connection, title, content)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Syllabus uploaded to robot!") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Upload failed: ${err.message}") }
                }
        }
    }

    fun sendStudentQuestion(question: String) {
        if (question.isBlank()) return
        viewModelScope.launch {
            repository.askDemoOrLogQuestion(
                _uiState.value.connection,
                question.trim(),
                _uiState.value.snapshot.status.languageMode
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "Question analyzed & answered!") }
                refreshNow()
            }
        }
    }

    fun createStaffAccount(email: String, password: String, name: String, department: String) {
        viewModelScope.launch {
            repository.createStaffAccount(
                _uiState.value.connection,
                _uiState.value.userRole,
                email,
                password,
                name,
                department
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "Staff account created for $email") }
                refreshNow()
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Account creation failed") }
            }
        }
    }

    fun toggleUserActive(user: ManagedUser) {
        viewModelScope.launch {
            repository.setUserActive(_uiState.value.connection, _uiState.value.userRole, user, !user.active)
                .onSuccess {
                    _uiState.update {
                        it.copy(toastMessage = "${user.name} ${if (!user.active) "enabled" else "disabled"}")
                    }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Update failed") }
                }
        }
    }

    fun buildAttendanceCsv(): String {
        val report = _uiState.value.snapshot.attendance
        val sb = StringBuilder("student_id,name,class,status,confidence,pan_angle_deg,timestamp\n")
        (report.present + report.absent).forEach { r ->
            sb.append("${r.studentId},\"${r.name}\",\"${report.location}\",${r.status},${r.confidence},${r.panAngleDeg},${r.timestamp}\n")
        }
        return sb.toString()
    }

    fun buildMonthlySummaryCsv(): String {
        val summary = _uiState.value.snapshot.monthlySummary
        val sb = StringBuilder("student_id,name,class_year,days_present,days_absent,total_days,attendance_pct,low_attendance\n")
        summary.students.forEach { s ->
            sb.append("${s.studentId},\"${s.name}\",\"${s.classYear}\",${s.daysPresent},${s.daysAbsent},${s.totalDays},${s.attendancePct},${s.lowAttendance}\n")
        }
        return sb.toString()
    }
}
