package com.classroomrobot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.classroomrobot.app.model.RobotMode
import com.classroomrobot.app.ui.components.GlossyBackground
import com.classroomrobot.app.ui.screens.*
import com.classroomrobot.app.ui.theme.ClassroomRobotTheme
import com.classroomrobot.app.ui.theme.CrimsonAlert
import com.classroomrobot.app.ui.theme.GlassBorderLight
import com.classroomrobot.app.ui.theme.GlassSurfaceLight
import com.classroomrobot.app.ui.theme.OrangeDeep
import com.classroomrobot.app.ui.theme.OrangeSoft
import com.classroomrobot.app.ui.theme.TextMuted
import com.classroomrobot.app.ui.theme.TextPrimary
import com.classroomrobot.app.viewmodel.RobotViewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        setContent {
            ClassroomRobotTheme {
                ClassroomRobotApp()
            }
        }
    }
}

private enum class AppTab(val label: String) {
    HOME("Home"),
    DRIVE("Control"),
    CLASSROOM("Class"),
    LAB("Lab"),
    SETTINGS("Config")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassroomRobotApp(vm: RobotViewModel = viewModel()) {
    val uiState by vm.uiState.collectAsState()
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
                loginError = uiState.loginError,
                onClearError = vm::clearLoginError,
                onSignIn = { role, userId, password, demo, url, token ->
                    selectedTab = AppTab.HOME
                    vm.signIn(role, userId, password, demo, url, token)
                }
            )
        }
        return
    }

    val visibleTabs = AppTab.entries

    GlossyBackground {
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = GlassSurfaceLight,
                        scrolledContainerColor = GlassSurfaceLight,
                        titleContentColor = TextPrimary,
                        actionIconContentColor = OrangeDeep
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.refreshNow() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                        IconButton(onClick = { vm.signOut() }) {
                            Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Switch Role")
                        }
                    }
                )
                HorizontalDivider(color = GlassBorderLight)
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.triggerMode(RobotMode.EMERGENCY_STOP) },
                containerColor = CrimsonAlert,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.border(
                    1.dp,
                    Color.White.copy(alpha = 0.7f),
                    RoundedCornerShape(16.dp)
                ),
                icon = { Icon(Icons.Default.Warning, contentDescription = "Emergency Stop") },
                text = { Text("E-STOP", fontWeight = FontWeight.Bold) }
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = GlassBorderLight)
                NavigationBar(containerColor = GlassSurfaceLight) {
                    visibleTabs.forEach { tab ->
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
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = OrangeDeep,
                                selectedTextColor = OrangeDeep,
                                indicatorColor = OrangeSoft,
                                unselectedIconColor = TextMuted,
                                unselectedTextColor = TextMuted
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            uiState.errorMessage?.let { err ->
                Surface(color = CrimsonAlert.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Sync error: $err",
                        color = CrimsonAlert,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            uiState.unreadAlertBanner?.let { alert ->
                AlertDialog(
                    onDismissRequest = { vm.dismissAlertBanner() },
                    title = { Text("Exam Malpractice Alert!", color = CrimsonAlert, fontWeight = FontWeight.Bold) },
                    text = { Text("${alert.cvReason}\n\nAI: ${alert.aiVerification}") },
                    confirmButton = {
                        Button(onClick = {
                            vm.dismissAlertBanner()
                            selectedTab = AppTab.LAB
                        }) { Text("Inspect Alert") }
                    },
                    dismissButton = {
                        TextButton(onClick = { vm.dismissAlertBanner() }) { Text("Dismiss") }
                    }
                )
            }

            when (selectedTab) {
                AppTab.HOME -> ControlHomeScreen(
                    uiState = uiState,
                    onTriggerMode = vm::triggerMode,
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
                    onQuickAction = vm::sendQuickAction,
                    onSpeak = vm::speakAnnouncement,
                    onToggleObstacleAvoidance = vm::toggleObstacleAvoidance,
                    onToggleLiveCamera = vm::toggleLiveCamera,
                    onClearEstop = vm::clearEmergencyStop
                )
                AppTab.CLASSROOM -> ClassroomHubScreen(
                    uiState = uiState,
                    onUploadSyllabus = vm::uploadSyllabus,
                    onDateChange = vm::setAttendanceDate,
                    onAskQuestion = vm::sendStudentQuestion,
                    onBuildCsv = vm::buildAttendanceCsv
                )
                AppTab.LAB -> LabSecurityScreen(uiState = uiState)
                AppTab.SETTINGS -> CalibrationLogsScreen(
                    uiState = uiState,
                    onSaveConfig = vm::saveConfig,
                    onUpdateConnection = vm::updateConnection,
                    onSignOut = vm::signOut
                )
            }
        }
    }
    }
}
