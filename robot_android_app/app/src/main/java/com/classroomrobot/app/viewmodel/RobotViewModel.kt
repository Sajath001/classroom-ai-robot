package com.classroomrobot.app.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.data.RobotSnapshot
import com.classroomrobot.app.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate

data class RobotUiState(
    val isLoggedIn: Boolean = false,
    val userRole: UserRole = UserRole.TEACHER,
    val connection: ConnectionConfig = ConnectionConfig(),
    val snapshot: RobotSnapshot = RobotSnapshot(),
    val config: RobotConfig = RobotConfig(),
    val selectedAttendanceDate: String = LocalDate.now().toString(),
    val driveSpeed: Float = 0.65f,
    val panAngle: Float = 0f,
    val activeDriveDirection: String? = null,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
    val lastAlertIdSeen: String? = null,
    val unreadAlertBanner: ProctorAlert? = null
)

class RobotViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("classroom_robot_prefs", Context.MODE_PRIVATE)
    private val repository = RobotRepository()

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<RobotUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var driveHeartbeatJob: Job? = null

    private fun loadInitialState(): RobotUiState {
        val demo = prefs.getBoolean("demo_mode", true)
        val url = prefs.getString("firebase_url", "") ?: ""
        val token = prefs.getString("auth_token", "") ?: ""
        return RobotUiState(
            connection = ConnectionConfig(demoMode = demo, firebaseUrl = url, authToken = token)
        )
    }

    fun signIn(role: UserRole, demoMode: Boolean, firebaseUrl: String, authToken: String) {
        val cleanUrl = firebaseUrl.trim().trimEnd('/')
        prefs.edit()
            .putBoolean("demo_mode", demoMode)
            .putString("firebase_url", cleanUrl)
            .putString("auth_token", authToken.trim())
            .apply()

        _uiState.update {
            it.copy(
                isLoggedIn = true,
                userRole = role,
                connection = ConnectionConfig(demoMode, cleanUrl, authToken.trim()),
                errorMessage = null
            )
        }
        startPolling()
    }

    fun signOut() {
        pollingJob?.cancel()
        stopManualDrive()
        _uiState.update { it.copy(isLoggedIn = false) }
    }

    fun updateConnection(demoMode: Boolean, firebaseUrl: String, authToken: String) {
        val cleanUrl = firebaseUrl.trim().trimEnd('/')
        prefs.edit()
            .putBoolean("demo_mode", demoMode)
            .putString("firebase_url", cleanUrl)
            .putString("auth_token", authToken.trim())
            .apply()

        _uiState.update {
            it.copy(
                connection = ConnectionConfig(demoMode, cleanUrl, authToken.trim()),
                toastMessage = if (demoMode) "Switched to Offline Demo Mode" else "Connected to Firebase RTDB"
            )
        }
        refreshNow()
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
        val state = _uiState.value
        viewModelScope.launch {
            val result = repository.fetchSnapshot(state.connection, state.selectedAttendanceDate)
            result.onSuccess { snap ->
                val newestAlert = snap.alerts.firstOrNull()
                val prevId = _uiState.value.lastAlertIdSeen
                val banner = if (newestAlert != null && prevId != null && newestAlert.id != prevId) {
                    newestAlert
                } else {
                    _uiState.value.unreadAlertBanner
                }
                _uiState.update {
                    it.copy(
                        snapshot = snap,
                        errorMessage = null,
                        lastAlertIdSeen = newestAlert?.id ?: prevId,
                        unreadAlertBanner = banner
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Firebase sync failed")
                }
            }
        }
    }

    fun dismissAlertBanner() {
        _uiState.update { it.copy(unreadAlertBanner = null) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun triggerMode(mode: RobotMode) {
        viewModelScope.launch {
            repository.sendModeCommand(_uiState.value.connection, mode)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Command sent: ${mode.title}") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Failed: ${err.message}") }
                }
        }
    }

    fun setLanguageMode(langMode: LanguageMode) {
        val updated = _uiState.value.config.copy(languageMode = langMode.wireValue)
        saveConfig(updated)
    }

    fun saveConfig(newConfig: RobotConfig) {
        _uiState.update { it.copy(config = newConfig, driveSpeed = newConfig.defaultDriveSpeed) }
        viewModelScope.launch {
            repository.updateConfig(_uiState.value.connection, newConfig)
                .onSuccess {
                    _uiState.update { it.copy(toastMessage = "Robot configuration updated") }
                    refreshNow()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Config update failed: ${err.message}") }
                }
        }
    }

    // Hold-to-drive keeps sending every 1s to satisfy the robot's 3s dead-man watchdog
    fun startManualDrive(direction: String) {
        if (_uiState.value.activeDriveDirection == direction) return
        driveHeartbeatJob?.cancel()
        _uiState.update { it.copy(activeDriveDirection = direction) }
        driveHeartbeatJob = viewModelScope.launch {
            while (isActive) {
                repository.sendManualControl(
                    _uiState.value.connection,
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
            repository.sendManualControl(_uiState.value.connection, action = "stop")
            refreshNow()
        }
    }

    fun setDriveSpeed(speed: Float) {
        _uiState.update { it.copy(driveSpeed = speed) }
    }

    fun sendHeadLift(up: Boolean) {
        val action = if (up) "lift_up" else "lift_down"
        viewModelScope.launch {
            repository.sendManualControl(_uiState.value.connection, action = action)
                .onSuccess {
                    _uiState.update {
                        it.copy(toastMessage = if (up) "Lifting head UP..." else "Lowering head DOWN...")
                    }
                    refreshNow()
                }
        }
    }

    fun setPanAngle(angle: Float, commit: Boolean) {
        _uiState.update { it.copy(panAngle = angle) }
        if (commit) {
            viewModelScope.launch {
                repository.sendManualControl(_uiState.value.connection, action = "pan", angle = angle)
                refreshNow()
            }
        }
    }

    fun setAttendanceDate(dateStr: String) {
        _uiState.update { it.copy(selectedAttendanceDate = dateStr) }
        refreshNow()
    }

    fun uploadSyllabus(title: String, content: String) {
        if (content.isBlank()) {
            _uiState.update { it.copy(toastMessage = "Please enter or select a syllabus file") }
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

    fun buildAttendanceCsv(): String {
        val report = _uiState.value.snapshot.attendance
        val sb = StringBuilder("student_id,name,status,confidence,pan_angle_deg,timestamp\n")
        (report.present + report.absent).forEach { r ->
            sb.append("${r.studentId},\"${r.name}\",${r.status},${r.confidence},${r.panAngleDeg},${r.timestamp}\n")
        }
        return sb.toString()
    }
}
