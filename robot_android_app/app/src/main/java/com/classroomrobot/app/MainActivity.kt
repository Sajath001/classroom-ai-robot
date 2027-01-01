package com.classroomrobot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.classroomrobot.app.model.RobotMode
import com.classroomrobot.app.model.ThemeMode
import com.classroomrobot.app.ui.components.GlossyBackground
import com.classroomrobot.app.ui.screens.*
import com.classroomrobot.app.ui.theme.ClassroomRobotTheme
import com.classroomrobot.app.ui.theme.LocalRobotPalette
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
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = p.navSurface,
                            scrolledContainerColor = p.navSurface,
                            titleContentColor = p.textPrimary,
                            actionIconContentColor = p.accent
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_app_logo),
                                    contentDescription = "Classroom AI Robot Logo",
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
                                    val syncTag = if (uiState.firebaseConnected) "DB SYNCED" else "CONNECTING..."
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
                            IconButton(onClick = { vm.refreshNow() }) {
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
                    HorizontalDivider(color = p.divider)
                }
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { vm.triggerMode(RobotMode.EMERGENCY_STOP) },
                    containerColor = Color(0xFFDC2626),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .testTag("estop_fab")
                        .border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                    icon = { Icon(Icons.Default.Warning, contentDescription = "Emergency Stop") },
                    text = {
                        Text(
                            if (uiState.snapshot.status.motors.estopActive) "E-STOPPED" else "E-STOP",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                )
            },
            bottomBar = {
                Column {
                    HorizontalDivider(color = p.divider)
                    NavigationBar(containerColor = p.navSurface) {
                        AppTab.entries.forEach { tab ->
                            val icon = when (tab) {
                                AppTab.HOME -> Icons.Default.Home
                                AppTab.DRIVE -> Icons.Default.PlayArrow
                                AppTab.CLASSROOM -> Icons.Default.Star
                                AppTab.LAB -> Icons.Default.Warning
                                AppTab.SETTINGS -> Icons.Default.Settings
                            }
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                icon = {
                                    if (tab == AppTab.LAB && alertCount > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge(
                                                    containerColor = Color(0xFFDC2626),
                                                    contentColor = Color.White
                                                ) {
                                                    Text(if (alertCount > 9) "9+" else "$alertCount")
                                                }
                                            }
                                        ) {
                                            Icon(icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = p.accent,
                                    selectedTextColor = p.accent,
                                    indicatorColor = p.accentSoft,
                                    unselectedIconColor = p.textMuted,
                                    unselectedTextColor = p.textMuted
                                )
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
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

                uiState.unreadNotificationBanner?.let { notif ->
                    AlertDialog(
                        onDismissRequest = { vm.dismissNotificationBanner() },
                        title = {
                            Text(
                                notif.title,
                                color = if (notif.severity == "CRITICAL") p.error else p.warning,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = { Text("${notif.message}\n\nType: ${notif.type}") },
                        confirmButton = {
                            Button(onClick = {
                                vm.dismissNotificationBanner()
                                selectedTab = AppTab.LAB
                            }) { Text("Inspect") }
                        },
                        dismissButton = {
                            TextButton(onClick = { vm.dismissNotificationBanner() }) { Text("Dismiss") }
                        }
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
                            onCancelBooking = vm::cancelBooking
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
                            onQuickAction = vm::sendQuickAction,
                            onSpeak = vm::speakAnnouncement,
                            onToggleObstacleAvoidance = vm::toggleObstacleAvoidance,
                            onToggleLiveCamera = vm::toggleLiveCamera,
                            onClearEstop = vm::clearEmergencyStop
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
                            onSelectTheme = vm::setThemeMode,
                            onSignOut = vm::signOut
                        )
                    }
                }
            }
        }
    }
}
