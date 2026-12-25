package com.classroomrobot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            vm.clearToast()
        }
    }

    if (!uiState.isLoggedIn) {
        GlossyBackground {
            LoginScreen(
                initialConnection = uiState.connection,
                themeMode = uiState.themeMode,
                isSigningIn = uiState.isSigningIn,
                loginError = uiState.loginError,
                onCycleTheme = vm::cycleThemeMode,
                onClearError = vm::clearLoginError,
                onSignIn = { role, email, password, demo, url ->
                    selectedTab = AppTab.HOME
                    vm.signIn(role, email, password, demo, url)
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
                            Column {
                                Text("Classroom AI Robot", fontWeight = FontWeight.Bold)
                                val userLine = uiState.currentUser?.let {
                                    "${it.name} • ${it.role.label} (${it.department})"
                                } ?: uiState.userRole.label
                                Text(
                                    userLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.textMuted
                                )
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
                                    fontWeight = FontWeight.SemiBold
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
                        .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(16.dp)),
                    icon = { Icon(Icons.Default.Warning, contentDescription = "Emergency Stop") },
                    text = { Text("E-STOP", fontWeight = FontWeight.Bold) }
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
                                icon = { Icon(icon, contentDescription = tab.label) },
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
                    Surface(color = p.error.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Sync warning: $err",
                            color = p.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall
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

                when (selectedTab) {
                    AppTab.HOME -> ControlHomeScreen(
                        uiState = uiState,
                        onTriggerMode = vm::triggerMode,
                        onSelectLocation = vm::setClassroomLocation,
                        onSelectLanguage = vm::setLanguageMode,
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
                        onEnrollStudent = vm::enrollStudentFaceId,
                        onUploadSyllabus = vm::uploadSyllabus,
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
