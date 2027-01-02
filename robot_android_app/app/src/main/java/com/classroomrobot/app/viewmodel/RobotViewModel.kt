package com.classroomrobot.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.DEFAULT_FIREBASE_URL
import com.classroomrobot.app.data.GeminiApiClient
import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.data.RobotSnapshot
import com.classroomrobot.app.model.*
import com.classroomrobot.app.security.InputValidator
import com.classroomrobot.app.security.SecureSessionStore
import com.classroomrobot.app.util.ParsedVoiceCommand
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
    val isSplashVisible: Boolean = true,
    val splashStatus: String = "Connecting to Firebase Realtime Database...",
    val isLoggedIn: Boolean = false,
    val isSigningIn: Boolean = false,
    val currentUser: LoggedInUser? = null,
    val userRole: UserRole = UserRole.STAFF,
    val loginError: String? = null,
    val loginInfo: String? = null,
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
    val firebaseConnected: Boolean = false,
    val lastSyncTime: String = "",
    val lastSyncEpochMs: Long = 0L,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
    val lastNotificationIdSeen: String? = null,
    val unreadNotificationBanner: RobotNotification? = null,
    val safetyAlertTitle: String? = null,
    val safetyAlertMessage: String? = null,
    val quizQuestions: List<QuizQuestion> = emptyList(),
    val quizTopic: String = "",
    val isGeneratingQuiz: Boolean = false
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
    private var isDraggingPan: Boolean = false
    private var isDraggingChin: Boolean = false
    private var pendingPanAngle: Float? = null
    private var pendingChinAngle: Float? = null
    private var hasLoadedRemoteConfig: Boolean = false
    private var lastSafetyAlertKey: String? = null
    private val geminiClient = GeminiApiClient()

    init {
        initializeSessionWithSplash()
    }

    private fun initializeSessionWithSplash() {
        viewModelScope.launch {
            val startMs = System.currentTimeMillis()
            val savedRefresh = store.getString(SecureSessionStore.KEY_REFRESH_TOKEN, "")
            val savedEmail = store.getString(SecureSessionStore.KEY_EMAIL, "")
            val url = _uiState.value.connection.firebaseUrl.ifBlank { DEFAULT_FIREBASE_URL }

            if (savedRefresh.isNotBlank()) {
                _uiState.update { it.copy(splashStatus = "Restoring encrypted Firebase session...") }
                repository.authClient.restoreSession(savedRefresh, savedEmail, url)
                    .onSuccess { session ->
                        refreshToken = session.refreshToken
                        tokenExpiryMs = session.expiresAtMs
                        store.putString(SecureSessionStore.KEY_ID_TOKEN, session.idToken)
                        store.putString(SecureSessionStore.KEY_REFRESH_TOKEN, session.refreshToken)
                        store.putString(SecureSessionStore.KEY_UID, session.user.userId)
                        store.putString(SecureSessionStore.KEY_EMAIL, session.user.email)

                        val elapsed = System.currentTimeMillis() - startMs
                        if (elapsed < 750L) delay(750L - elapsed)

                        _uiState.update {
                            it.copy(
                                isSplashVisible = false,
                                isLoggedIn = true,
                                currentUser = session.user,
                                userRole = session.user.role,
                                connection = ConnectionConfig(firebaseUrl = url, authToken = session.idToken),
                                errorMessage = null
                            )
                        }
                        startPolling()
                        return@launch
                    }
                    .onFailure {
                        store.clearSession()
                    }
            }

            val elapsed = System.currentTimeMillis() - startMs
            if (elapsed < 900L) delay(900L - elapsed)
            _uiState.update { it.copy(isSplashVisible = false) }
        }
    }

    private fun loadInitialState(): RobotUiState {
        val savedUrl = store.getString(SecureSessionStore.KEY_FIREBASE_URL, "")
        val url = savedUrl.ifBlank { DEFAULT_FIREBASE_URL }
        val theme = ThemeMode.fromWire(store.getString(SecureSessionStore.KEY_THEME_MODE, "system"))
        return RobotUiState(
            themeMode = theme,
            connection = ConnectionConfig(firebaseUrl = url, authToken = "")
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
        firebaseUrl: String
    ) {
        val cleanUrl = firebaseUrl.trim().trimEnd('/').ifBlank { DEFAULT_FIREBASE_URL }
        _uiState.update { it.copy(isSigningIn = true, loginError = null, loginInfo = null) }
        viewModelScope.launch {
            repository.authClient.signInWithEmail(email, password, role, cleanUrl)
                .onSuccess { session ->
                    refreshToken = session.refreshToken
                    tokenExpiryMs = session.expiresAtMs
                    hasLoadedRemoteConfig = false
                    store.putString(SecureSessionStore.KEY_FIREBASE_URL, cleanUrl)
                    store.putString(SecureSessionStore.KEY_ID_TOKEN, session.idToken)
                    store.putString(SecureSessionStore.KEY_REFRESH_TOKEN, session.refreshToken)
                    store.putString(SecureSessionStore.KEY_UID, session.user.userId)
                    store.putString(SecureSessionStore.KEY_EMAIL, session.user.email)

                    _uiState.update {
                        it.copy(
                            isSplashVisible = false,
                            isLoggedIn = true,
                            isSigningIn = false,
                            currentUser = session.user,
                            userRole = session.user.role,
                            loginError = null,
                            loginInfo = null,
                            connection = ConnectionConfig(firebaseUrl = cleanUrl, authToken = session.idToken),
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

    fun sendPasswordReset(email: String) {
        _uiState.update { it.copy(loginError = null, loginInfo = null) }
        viewModelScope.launch {
            repository.authClient.sendPasswordResetEmail(email)
                .onSuccess {
                    _uiState.update {
                        it.copy(loginInfo = "Password reset link sent to ${email.trim()}. Check your inbox.")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(loginError = err.message ?: "Could not send reset email.")
                    }
                }
        }
    }

    fun clearLoginError() {
        _uiState.update { it.copy(loginError = null, loginInfo = null) }
    }

    fun signOut() {
        pollingJob?.cancel()
        stopManualDrive()
        refreshToken = ""
        tokenExpiryMs = 0L
        hasLoadedRemoteConfig = false
        store.clearSession()
        _uiState.update {
            it.copy(
                isLoggedIn = false,
                currentUser = null,
                loginError = null,
                firebaseConnected = false,
                lastSyncTime = "",
                connection = it.connection.copy(authToken = ""),
                unreadNotificationBanner = null
            )
        }
    }

    private suspend fun ensureFreshToken() {
        if (refreshToken.isBlank()) return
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
                refreshNowSuspend()
                delay(1200L)
            }
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refreshNowSuspend() }
    }

    private suspend fun refreshNowSuspend() {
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
                val remotePan = snap.status.controls.panAngleDeg
                val remoteChin = snap.status.controls.chinAngleDeg
                if (pendingPanAngle != null && kotlin.math.abs(remotePan - pendingPanAngle!!) <= 2f) {
                    pendingPanAngle = null
                }
                if (pendingChinAngle != null && kotlin.math.abs(remoteChin - pendingChinAngle!!) <= 2f) {
                    pendingChinAngle = null
                }
                val shouldAdoptConfig = !hasLoadedRemoteConfig
                hasLoadedRemoteConfig = true
                _uiState.update {
                    it.copy(
                        snapshot = snap,
                        config = if (shouldAdoptConfig) snap.config else it.config,
                        driveSpeed = if (shouldAdoptConfig) snap.config.defaultDriveSpeed else it.driveSpeed,
                        panAngle = when {
                            isDraggingPan -> it.panAngle
                            pendingPanAngle != null -> pendingPanAngle!!
                            else -> remotePan
                        },
                        chinAngle = when {
                            isDraggingChin -> it.chinAngle
                            pendingChinAngle != null -> pendingChinAngle!!
                            else -> remoteChin
                        },
                        firebaseConnected = snap.firebaseSynced,
                        lastSyncTime = Instant.now().toString().substringAfter("T").take(8),
                        lastSyncEpochMs = System.currentTimeMillis(),
                        errorMessage = null,
                        lastNotificationIdSeen = newestNotif?.id ?: prevId,
                        unreadNotificationBanner = banner,
                        safetyAlertTitle = run {
                            val temp = snap.status.system.cpuTempC
                            val batt = snap.status.battery.batteryPct ?: 100.0
                            val key = when {
                                temp >= 75.0 -> "high_temp_${temp.toInt()}"
                                batt in 1.0..20.0 -> "low_batt_${batt.toInt()}"
                                else -> null
                            }
                            if (key != null && key != lastSafetyAlertKey) {
                                lastSafetyAlertKey = key
                                if (temp >= 75.0) "High Pi 5 Temperature" else "Low Robot Battery"
                            } else {
                                it.safetyAlertTitle
                            }
                        },
                        safetyAlertMessage = run {
                            val temp = snap.status.system.cpuTempC
                            val batt = snap.status.battery.batteryPct ?: 100.0
                            when {
                                temp >= 75.0 && lastSafetyAlertKey == "high_temp_${temp.toInt()}" && it.safetyAlertTitle == null ->
                                    "Raspberry Pi 5 CPU temperature reached ${"%.1f".format(temp)}°C. Check cooling vents or pause heavy modes."
                                batt in 1.0..20.0 && lastSafetyAlertKey == "low_batt_${batt.toInt()}" && it.safetyAlertTitle == null ->
                                    "12V robot battery is at ${batt.toInt()}%. Please plug in the charger soon."
                                else -> it.safetyAlertMessage
                            }
                        },
                        liveCameraTick = if (it.liveCameraEnabled) it.liveCameraTick + 1 else it.liveCameraTick
                    )
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(
                        firebaseConnected = false,
                        errorMessage = err.message ?: "Firebase sync failed"
                    )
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
            repository.updateBookingStatus(_uiState.value.connection, booking, "IN_PROGRESS")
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
            repository.updateBookingStatus(_uiState.value.connection, booking, "COMPLETED")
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
            repository.updateBookingStatus(_uiState.value.connection, booking, "CANCELLED")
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
        val clamped = InputValidator.clampSpeed(speed)
        _uiState.update { it.copy(driveSpeed = clamped) }
        viewModelScope.launch {
            repository.patchManualControlExtra(
                _uiState.value.connection,
                _uiState.value.userRole,
                driveSpeed = clamped
            )
        }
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
        val clamped = InputValidator.clampPanAngle(angle)
        isDraggingPan = !commit
        if (commit) pendingPanAngle = clamped
        _uiState.update { it.copy(panAngle = clamped) }
        if (commit) {
            viewModelScope.launch {
                repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "pan", angle = clamped)
                    .onSuccess {
                        _uiState.update { it.copy(toastMessage = "Pan servo set to ${clamped.toInt()}°") }
                    }
                    .onFailure { err ->
                        pendingPanAngle = null
                        _uiState.update { it.copy(toastMessage = "Pan failed: ${err.message}") }
                    }
            }
        }
    }

    fun setChinAngle(angle: Float, commit: Boolean) {
        val clamped = InputValidator.clampChinAngle(angle)
        isDraggingChin = !commit
        if (commit) pendingChinAngle = clamped
        _uiState.update { it.copy(chinAngle = clamped) }
        if (commit) {
            viewModelScope.launch {
                repository.sendManualControl(_uiState.value.connection, _uiState.value.userRole, action = "chin", angle = clamped)
                    .onSuccess {
                        _uiState.update { it.copy(toastMessage = "Chin servo set to ${clamped.toInt()}°") }
                    }
                    .onFailure { err ->
                        pendingChinAngle = null
                        _uiState.update { it.copy(toastMessage = "Chin failed: ${err.message}") }
                    }
            }
        }
    }

    fun sendChinPreset(action: String) {
        val presetDeg = when (action) {
            "chin_up" -> _uiState.value.config.chinUpAngle
            "chin_down" -> _uiState.value.config.chinDownAngle
            else -> 0f
        }
        pendingChinAngle = presetDeg
        _uiState.update { it.copy(chinAngle = presetDeg) }
        viewModelScope.launch {
            repository.sendManualControl(
                _uiState.value.connection,
                _uiState.value.userRole,
                action = action,
                angle = presetDeg
            )
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Chin servo: ${action.replace('_', ' ').uppercase()}") }
                }
                .onFailure { err ->
                    pendingChinAngle = null
                    _uiState.update { it.copy(toastMessage = "Chin failed: ${err.message}") }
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
        viewModelScope.launch {
            repository.patchManualControlExtra(
                _uiState.value.connection,
                _uiState.value.userRole,
                liveCameraEnabled = enabled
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
    // Admin Work Assignments (Admin assigns, Staff & Admin execute)
    // -------------------------------------------------------------------------
    fun assignRobotWork(
        title: String,
        className: String,
        mode: RobotMode,
        assignedStaff: String,
        timeSlot: String,
        instructions: String
    ) {
        val user = _uiState.value.currentUser ?: return
        if (user.role != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Only Admin can assign robot work.") }
            return
        }
        if (title.isBlank()) {
            _uiState.update { it.copy(toastMessage = "Enter a task title to assign.") }
            return
        }
        val assignment = WorkAssignment(
            id = "asgn_${System.currentTimeMillis()}",
            title = title.trim(),
            className = className.ifBlank { "1st Year" },
            mode = mode.wireValue,
            assignedStaff = assignedStaff.trim(),
            timeSlot = timeSlot.trim(),
            instructions = instructions.trim(),
            status = "ASSIGNED",
            createdBy = user.name,
            createdAt = Instant.now().toString()
        )
        viewModelScope.launch {
            repository.createWorkAssignment(_uiState.value.connection, user.role, assignment)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Assigned '${assignment.title}' for ${assignment.className}") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Assignment failed: ${err.message}") }
                }
        }
    }

    fun startAssignedWork(assignment: WorkAssignment) {
        viewModelScope.launch {
            repository.updateWorkAssignmentStatus(_uiState.value.connection, assignment, "IN_PROGRESS")
            val targetMode = RobotMode.entries.firstOrNull { it.wireValue == assignment.mode } ?: RobotMode.TUTOR
            repository.sendModeCommand(_uiState.value.connection, targetMode, assignment.className)
            _uiState.update { it.copy(toastMessage = "Started assigned task: ${assignment.title}") }
            refreshNow()
        }
    }

    fun completeAssignedWork(assignment: WorkAssignment) {
        viewModelScope.launch {
            repository.updateWorkAssignmentStatus(_uiState.value.connection, assignment, "COMPLETED")
            if (assignment.status == "IN_PROGRESS") {
                repository.sendModeCommand(_uiState.value.connection, RobotMode.IDLE)
            }
            _uiState.update { it.copy(toastMessage = "Marked '${assignment.title}' completed") }
            refreshNow()
        }
    }

    fun cancelAssignedWork(assignment: WorkAssignment) {
        if (_uiState.value.userRole != UserRole.ADMIN) {
            _uiState.update { it.copy(toastMessage = "Only Admin can cancel assigned work.") }
            return
        }
        viewModelScope.launch {
            repository.updateWorkAssignmentStatus(_uiState.value.connection, assignment, "CANCELLED")
            if (assignment.status == "IN_PROGRESS") {
                repository.sendModeCommand(_uiState.value.connection, RobotMode.IDLE)
            }
            _uiState.update { it.copy(toastMessage = "Cancelled '${assignment.title}'") }
            refreshNow()
        }
    }

    // -------------------------------------------------------------------------
    // Student Details (No Login), 3-Step Face ID Enrollment & Staff Review
    // -------------------------------------------------------------------------
    fun addStudentProfile(
        studentId: String,
        name: String,
        classYear: String,
        rollNo: String,
        department: String
    ) {
        val user = _uiState.value.currentUser
        val profile = StudentProfile(
            id = studentId,
            name = name,
            classYear = classYear,
            rollNo = rollNo,
            department = department,
            createdBy = user?.name ?: "",
            createdAt = Instant.now().toString()
        )
        viewModelScope.launch {
            repository.saveStudentProfile(_uiState.value.connection, profile)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Saved student details for ${name.trim()} (no login created)") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Failed to save student details") }
                }
        }
    }

    fun enrollStudentFaceId(studentId: String, name: String, classYear: String, imageB64: String? = null) {
        viewModelScope.launch {
            repository.requestFaceIdEnrollment(_uiState.value.connection, studentId, name, classYear, imageB64)
                .onSuccess {
                    _uiState.update {
                        it.copy(toastMessage = "Robot opening camera for 3-Step Face ID scan: $name (Blink → Left → Right)")
                    }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Enrollment request failed") }
                }
        }
    }

    fun confirmFaceIdEnrollment() {
        val st = _uiState.value.snapshot.enrollmentStatus
        if (st.studentId.isBlank()) return
        viewModelScope.launch {
            repository.sendEnrollDecision(
                _uiState.value.connection,
                st.studentId,
                st.requestTimestamp,
                st.attempt,
                "accept"
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "OK confirmed — Face ID saved for ${st.name}!") }
                refreshNow()
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Confirm failed") }
            }
        }
    }

    fun reattemptFaceIdEnrollment() {
        val st = _uiState.value.snapshot.enrollmentStatus
        if (st.studentId.isBlank()) return
        viewModelScope.launch {
            repository.sendEnrollDecision(
                _uiState.value.connection,
                st.studentId,
                st.requestTimestamp,
                st.attempt,
                "reattempt"
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "Reattempt triggered — robot rescanning ${st.name}...") }
                refreshNow()
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Reattempt failed") }
            }
        }
    }

    fun cancelFaceIdEnrollment() {
        val st = _uiState.value.snapshot.enrollmentStatus
        if (st.studentId.isBlank()) return
        viewModelScope.launch {
            repository.sendEnrollDecision(
                _uiState.value.connection,
                st.studentId,
                st.requestTimestamp,
                st.attempt,
                "cancel"
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "Enrollment cancelled — nothing saved") }
                refreshNow()
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Cancel failed") }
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
            _uiState.update { it.copy(toastMessage = "Uploading syllabus & generating Day-by-Day Lesson Plan...") }
            repository.uploadSyllabus(_uiState.value.connection, title, content)
                .onSuccess { plan ->
                    val msg = if (plan != null) {
                        "Syllabus uploaded! ${plan.days.size}-day lesson plan ready."
                    } else {
                        "Syllabus uploaded to robot!"
                    }
                    _uiState.update { it.copy(toastMessage = msg) }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Upload failed: ${err.message}") }
                }
        }
    }

    fun setNextLessonDay(dayIndex: Int) {
        val current = _uiState.value.snapshot.lessonPlan
        if (current.days.isEmpty()) return
        val clamped = dayIndex.coerceIn(0, current.days.lastIndex)
        val updated = current.copy(currentDayIndex = clamped)
        viewModelScope.launch {
            repository.saveLessonPlan(_uiState.value.connection, updated)
                .onSuccess {
                    _uiState.update {
                        it.copy(toastMessage = "Robot will teach Day ${updated.days[clamped].day} next!")
                    }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Update failed: ${err.message}") }
                }
        }
    }

    fun toggleLessonDayCompleted(dayIndex: Int) {
        val current = _uiState.value.snapshot.lessonPlan
        if (dayIndex !in current.days.indices) return
        val updatedDays = current.days.mapIndexed { idx, d ->
            if (idx == dayIndex) d.copy(completed = !d.completed) else d
        }
        val nextIdx = updatedDays.indexOfFirst { !it.completed }.let { if (it >= 0) it else current.currentDayIndex }
        val updated = current.copy(days = updatedDays, currentDayIndex = nextIdx)
        viewModelScope.launch {
            repository.saveLessonPlan(_uiState.value.connection, updated)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Updated Day ${updatedDays[dayIndex].day} progress") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Update failed: ${err.message}") }
                }
        }
    }

    fun sendStudentQuestion(question: String) {
        if (question.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = "Asking Gemini AI...") }
            repository.submitStudentQuestion(
                _uiState.value.connection,
                question.trim(),
                _uiState.value.snapshot.status.languageMode
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "Gemini answer saved to Q&A history!") }
                refreshNow()
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Q&A request failed") }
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

    fun dismissSafetyAlert() {
        _uiState.update { it.copy(safetyAlertTitle = null, safetyAlertMessage = null) }
    }

    fun saveServoPreset(name: String, panDeg: Float, chinDeg: Float) {
        if (name.isBlank()) return
        val preset = ServoPreset(
            id = "PRESET_${System.currentTimeMillis()}",
            name = name.trim(),
            panDeg = panDeg,
            chinDeg = chinDeg
        )
        viewModelScope.launch {
            repository.saveServoPreset(_uiState.value.connection, preset)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Saved preset '${preset.name}'") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Could not save preset") }
                }
        }
    }

    fun deleteServoPreset(presetId: String) {
        viewModelScope.launch {
            repository.deleteServoPreset(_uiState.value.connection, presetId)
                .onSuccess { refreshNow() }
        }
    }

    fun applyServoPreset(preset: ServoPreset) {
        setPanAngle(preset.panDeg, commit = true)
        setChinAngle(preset.chinDeg, commit = true)
        _uiState.update { it.copy(toastMessage = "Aiming: ${preset.name}") }
    }

    fun saveTimetableSlot(day: String, time: String, location: String, subject: String, mode: RobotMode) {
        if (subject.isBlank()) return
        val slot = TimetableSlot(
            id = "TT_${System.currentTimeMillis()}",
            dayOfWeek = day,
            startTime = time,
            location = location,
            subject = subject.trim(),
            mode = mode,
            enabled = true
        )
        viewModelScope.launch {
            repository.saveTimetableSlot(_uiState.value.connection, slot)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Scheduled: $day $time • $subject") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Could not save schedule") }
                }
        }
    }

    fun deleteTimetableSlot(slotId: String) {
        viewModelScope.launch {
            repository.deleteTimetableSlot(_uiState.value.connection, slotId)
                .onSuccess { refreshNow() }
        }
    }

    fun generateQuizForDay(day: LessonDay, language: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingQuiz = true, quizTopic = day.topic) }
            geminiClient.generateQuizFromTopic(day.topic, day.keyPoints, language)
                .onSuccess { questions ->
                    _uiState.update {
                        it.copy(
                            isGeneratingQuiz = false,
                            quizQuestions = questions,
                            toastMessage = "Generated ${questions.size} quiz questions!"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isGeneratingQuiz = false,
                            toastMessage = err.message ?: "Quiz generation failed"
                        )
                    }
                }
        }
    }

    fun clearQuiz() {
        _uiState.update { it.copy(quizQuestions = emptyList(), quizTopic = "") }
    }

    fun syncStaffDirectoryNow() {
        viewModelScope.launch {
            repository.syncStaffDirectoryMirror(
                _uiState.value.connection,
                _uiState.value.userRole,
                _uiState.value.snapshot.managedUsers
            ).onSuccess {
                _uiState.update { it.copy(toastMessage = "Synced readable /staff_directory in Firebase") }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Directory sync failed") }
            }
        }
    }

    fun executeVoiceCommand(cmd: ParsedVoiceCommand) {
        cmd.location?.let { setClassroomLocation(it) }
        cmd.mode?.let { triggerMode(it) }
        cmd.panDeg?.let { setPanAngle(it, commit = true) }
        cmd.manualAction?.let { sendQuickAction(it) }
        _uiState.update { it.copy(toastMessage = "Voice: ${cmd.label}") }
    }
}
