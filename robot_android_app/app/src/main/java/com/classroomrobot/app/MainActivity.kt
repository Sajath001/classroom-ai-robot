package com.classroomrobot.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.classroomrobot.app.model.RobotMode
import com.classroomrobot.app.model.ThemeMode
import com.classroomrobot.app.ui.components.ElevatedPopupDialog
import com.classroomrobot.app.ui.components.FloatingBottomNavBar
import com.classroomrobot.app.ui.components.FloatingNavItem
import com.classroomrobot.app.ui.components.GlossyBackground
import com.classroomrobot.app.ui.screens.*
import com.classroomrobot.app.ui.theme.ClassroomRobotTheme
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.util.VoiceCommandParser
import com.classroomrobot.app.viewmodel.RobotViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: RobotViewModel = viewModel()
            val uiState by vm.uiState.collectAsState()
            val sysDark = isSystemInDarkTheme()
            val isDark = when (uiState.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> sysDark
            }
            SideEffect {
                val style = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            ClassroomRobotTheme(themeMode = uiState.themeMode) {
                ClassroomRobotApp(vm = vm)
            }
        }
    }
}

private enum class AppTab(val label: String) {
    HOME("Home"),
    DRIVE("Control"),
    CLASSROOM("Class"),
    LAB("Alerts"),
    SETTINGS("Admin")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassroomRobotApp(vm: RobotViewModel = viewModel()) {
    val uiState by vm.uiState.collectAsState()
    val p = LocalRobotPalette.current
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableStateOf(AppTab.HOME) }
    val alertCount = uiState.snapshot.notifications.size + uiState.snapshot.alerts.size
    val haptics = LocalHapticFeedback.current
    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            val parsed = VoiceCommandParser.parse(spoken)
            if (parsed != null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.executeVoiceCommand(parsed)
            } else if (spoken.isNotBlank()) {
                vm.speakAnnouncement(spoken)
            }
        }
    }
    val launchVoice: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak Tamil or English command...")
        }
        runCatching { voiceLauncher.launch(intent) }
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            vm.clearToast()
        }
    }

    if (uiState.isSplashVisible) {
        GlossyBackground {
            AppSplashScreen(statusText = uiState.splashStatus)
        }
        return
    }

    if (!uiState.isLoggedIn) {
        GlossyBackground {
            LoginScreen(
                initialConnection = uiState.connection,
                themeMode = uiState.themeMode,
                isSigningIn = uiState.isSigningIn,
                loginError = uiState.loginError,
                loginInfo = uiState.loginInfo,
                onCycleTheme = vm::cycleThemeMode,
                onClearError = vm::clearLoginError,
                onForgotPassword = vm::sendPasswordReset,
                onSignIn = { role, email, password, url ->
                    selectedTab = AppTab.HOME
                    vm.signIn(role, email, password, url)
                }
            )
        }
        return
    }

    GlossyBackground {
        Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 92.dp)
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(16.dp),
                        containerColor = if (p.isDark) Color(0xFF2B2724) else Color(0xFF1F1A17),
                        contentColor = Color.White,
                        actionColor = Color(0xFFFFB77C),
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .shadow(12.dp, RoundedCornerShape(16.dp))
                    )
                }
            },
            topBar = {
                Surface(
                    color = p.navSurface,
                    shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                    shadowElevation = if (p.isDark) 8.dp else 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                            titleContentColor = p.textPrimary,
                            actionIconContentColor = p.accent
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.pocket_robot_logo),
                                    contentDescription = "Pocket Robot Logo",
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                )
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        uiState.snapshot.status.online -> p.success
                                                        uiState.firebaseConnected -> p.accent
                                                        else -> p.error
                                                    }
                                                )
                                        )
                                        Text(
                                            "Classroom AI Robot",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    val syncTag = if (uiState.firebaseConnected) {
                                        val agoSec = if (uiState.lastSyncEpochMs > 0L) {
                                            ((System.currentTimeMillis() - uiState.lastSyncEpochMs) / 1000L).coerceAtLeast(0L)
                                        } else 0L
                                        if (agoSec < 60L) "SYNC ${agoSec}s AGO" else "DB SYNCED"
                                    } else "CONNECTING..."
                                    val userLine = uiState.currentUser?.let {
                                        "${it.role.label} • ${uiState.snapshot.status.currentLocation} • $syncTag"
                                    } ?: syncTag
                                    Text(
                                        userLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = p.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        actions = {
                            TextButton(
                                onClick = vm::cycleThemeMode,
                                modifier = Modifier.testTag("theme_toggle_btn")
                            ) {
                                Text(
                                    when (uiState.themeMode) {
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                        ThemeMode.SYSTEM -> "Auto"
                                    },
                                    color = p.accent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(onClick = launchVoice) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Voice Command", tint = p.accent)
                            }
                            IconButton(onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.refreshNow()
                            }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                            }
                            IconButton(
                                onClick = { vm.signOut() },
                                modifier = Modifier.testTag("sign_out_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Sign Out")
                            }
                        }
                    )
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(top = padding.calculateTopPadding())
                    .fillMaxSize()
            ) {
                uiState.errorMessage?.let { err ->
                    Surface(color = p.error.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Sync warning: $err",
                            color = p.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (!uiState.safetyAlertTitle.isNullOrBlank() && !uiState.safetyAlertMessage.isNullOrBlank()) {
                    ElevatedPopupDialog(
                        title = uiState.safetyAlertTitle!!,
                        message = uiState.safetyAlertMessage!!,
                        accentColor = p.error,
                        icon = Icons.Default.Warning,
                        confirmText = "Check Lab",
                        dismissText = "OK",
                        onConfirm = {
                            vm.dismissSafetyAlert()
                            selectedTab = AppTab.SETTINGS
                        },
                        onDismiss = { vm.dismissSafetyAlert() }
                    )
                }

                uiState.unreadNotificationBanner?.let { notif ->
                    ElevatedPopupDialog(
                        title = notif.title,
                        message = "${notif.message}\n\nAlert Type: ${notif.type}",
                        accentColor = if (notif.severity == "CRITICAL") p.error else p.warning,
                        icon = Icons.Default.Warning,
                        confirmText = "Inspect",
                        dismissText = "Dismiss",
                        onConfirm = {
                            vm.dismissNotificationBanner()
                            selectedTab = AppTab.LAB
                        },
                        onDismiss = { vm.dismissNotificationBanner() }
                    )
                }

                Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                    when (tab) {
                        AppTab.HOME -> ControlHomeScreen(
                            uiState = uiState,
                            onTriggerMode = vm::triggerMode,
                            onSelectLocation = vm::setClassroomLocation,
                            onSelectLanguage = vm::setLanguageMode,
                            onAssignWork = vm::assignRobotWork,
                            onStartAssignment = vm::startAssignedWork,
                            onCompleteAssignment = vm::completeAssignedWork,
                            onCancelAssignment = vm::cancelAssignedWork,
                            onBookClass = vm::bookRobotForClass,
                            onStartBooking = vm::startBookedClass,
                            onCompleteBooking = vm::completeBooking,
                            onCancelBooking = vm::cancelBooking,
                            onSaveTimetable = vm::saveTimetableSlot,
                            onDeleteTimetable = vm::deleteTimetableSlot,
                            onRefresh = vm::refreshNow
                        )
                        AppTab.DRIVE -> ManualDriveScreen(
                            uiState = uiState,
                            onStartDrive = vm::startManualDrive,
                            onStopDrive = vm::stopManualDrive,
                            onSpeedChange = vm::setDriveSpeed,
                            onHeadLift = vm::sendHeadLift,
                            onPanChange = vm::setPanAngle,
                            onChinChange = vm::setChinAngle,
                            onChinPreset = vm::sendChinPreset,
                            onSaveServoPreset = vm::saveServoPreset,
                            onDeleteServoPreset = vm::deleteServoPreset,
                            onApplyServoPreset = vm::applyServoPreset,
                            onQuickAction = vm::sendQuickAction,
                            onSpeak = vm::speakAnnouncement,
                            onToggleObstacleAvoidance = vm::toggleObstacleAvoidance,
                            onToggleLiveCamera = vm::toggleLiveCamera,
                            onClearEstop = vm::clearEmergencyStop,
                            onLaunchVoice = launchVoice
                        )
                        AppTab.CLASSROOM -> ClassroomHubScreen(
                            uiState = uiState,
                            onAddStudent = vm::addStudentProfile,
                            onEnrollStudent = vm::enrollStudentFaceId,
                            onConfirmEnroll = vm::confirmFaceIdEnrollment,
                            onReattemptEnroll = vm::reattemptFaceIdEnrollment,
                            onCancelEnroll = vm::cancelFaceIdEnrollment,
                            onUploadSyllabus = vm::uploadSyllabus,
                            onSetNextLessonDay = vm::setNextLessonDay,
                            onToggleLessonDayDone = vm::toggleLessonDayCompleted,
                            onGenerateQuiz = vm::generateQuizForDay,
                            onClearQuiz = vm::clearQuiz,
                            onDateChange = vm::setAttendanceDate,
                            onAskQuestion = vm::sendStudentQuestion,
                            onBuildDailyCsv = vm::buildAttendanceCsv,
                            onBuildMonthlyCsv = vm::buildMonthlySummaryCsv
                        )
                        AppTab.LAB -> LabSecurityScreen(uiState = uiState)
                        AppTab.SETTINGS -> CalibrationLogsScreen(
                            uiState = uiState,
                            onSaveConfig = vm::saveConfig,
                            onPowerAction = vm::sendQuickAction,
                            onCreateStaff = vm::createStaffAccount,
                            onToggleUserActive = vm::toggleUserActive,
                            onSyncStaffDirectory = vm::syncStaffDirectoryNow,
                            onSelectTheme = vm::setThemeMode,
                            onSignOut = vm::signOut
                        )
                    }
                }
            }
        }

        // True floating E-STOP button overlaying scrolling content
        ExtendedFloatingActionButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.triggerMode(RobotMode.EMERGENCY_STOP)
            },
            containerColor = Color(0xFFDC2626),
            contentColor = Color.White,
            shape = RoundedCornerShape(20.dp),
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 10.dp,
                pressedElevation = 4.dp,
                hoveredElevation = 14.dp
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 92.dp)
                .testTag("estop_fab")
                .shadow(14.dp, RoundedCornerShape(20.dp), spotColor = Color(0xFFDC2626).copy(alpha = 0.55f))
                .border(1.5.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(20.dp)),
            icon = { Icon(Icons.Default.Warning, contentDescription = "Emergency Stop") },
            text = {
                Text(
                    if (uiState.snapshot.status.motors.estopActive) "E-STOPPED" else "E-STOP",
                    fontWeight = FontWeight.ExtraBold
                )
            }
        )

        // True floating bottom navigation capsule overlaying scrolling content (no peach strip behind it)
        val navItems = remember(alertCount) {
            AppTab.entries.map { tab ->
                FloatingNavItem(
                    id = tab.name.lowercase(),
                    label = tab.label,
                    icon = when (tab) {
                        AppTab.HOME -> Icons.Default.Home
                        AppTab.DRIVE -> Icons.Default.PlayArrow
                        AppTab.CLASSROOM -> Icons.Default.Star
                        AppTab.LAB -> Icons.Default.Warning
                        AppTab.SETTINGS -> Icons.Default.Settings
                    },
                    badgeCount = if (tab == AppTab.LAB) alertCount else 0
                )
            }
        }
        FloatingBottomNavBar(
            items = navItems,
            selectedId = selectedTab.name.lowercase(),
            onSelect = { id ->
                AppTab.entries.firstOrNull { it.name.lowercase() == id }?.let { selectedTab = it }
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
        }
    }
}
