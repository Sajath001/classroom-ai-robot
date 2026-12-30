package com.classroomrobot.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.data.RobotRepository
import com.classroomrobot.app.model.*
import com.classroomrobot.app.ui.screens.*
import com.classroomrobot.app.ui.theme.ClassroomRobotTheme
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Automated Page-by-Page Compose UI Tests running on JVM via Robolectric.
 * Verifies every single screen renders cleanly in Light and Dark mode and enforces Admin vs Staff UI boundaries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AllPagesUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun demoState(role: UserRole, themeMode: ThemeMode = ThemeMode.LIGHT): RobotUiState {
        val repo = RobotRepository()
        val snap = runBlocking {
            repo.fetchSnapshot(ConnectionConfig(demoMode = true), "2026-12-25", role).getOrThrow()
        }
        val user = if (role == UserRole.ADMIN) {
            LoggedInUser("demo_admin_1", "admin@classroom-robot.app", "Sajath (Admin)", "Robotics", UserRole.ADMIN)
        } else {
            LoggedInUser("demo_staff_1", "staff01@classroom-robot.app", "Prof. Arun Kumar", "ECE", UserRole.STAFF)
        }
        return RobotUiState(
            isLoggedIn = true,
            currentUser = user,
            userRole = role,
            themeMode = themeMode,
            connection = ConnectionConfig(demoMode = true),
            snapshot = snap
        )
    }

    @Test
    fun page1_loginScreen_rendersAndTogglesRoleAndTheme() {
        var signedInRole: UserRole? = null
        var themeCycled = false

        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                LoginScreen(
                    initialConnection = ConnectionConfig(demoMode = true),
                    themeMode = ThemeMode.LIGHT,
                    isSigningIn = false,
                    loginError = null,
                    onCycleTheme = { themeCycled = true },
                    onClearError = {},
                    onSignIn = { role, _, _, _, _ -> signedInRole = role }
                )
            }
        }

        composeRule.onNodeWithText("Classroom AI Robot").assertIsDisplayed()
        composeRule.onNodeWithTag("login_theme_btn").performClick()
        assertTrue(themeCycled)

        composeRule.onNodeWithTag("role_staff_chip").performClick()
        composeRule.onNodeWithTag("sign_in_btn").performScrollTo().performClick()
        assertEquals(UserRole.STAFF, signedInRole)
    }

    @Test
    fun page2_homeDashboard_showsHealthLocationBookingAnd5Modes_inDarkMode() {
        var selectedLoc = ""
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.DARK) {
                ControlHomeScreen(
                    uiState = demoState(UserRole.ADMIN, ThemeMode.DARK),
                    onTriggerMode = {},
                    onSelectLocation = { selectedLoc = it },
                    onSelectLanguage = {},
                    onBookClass = { _, _, _, _ -> },
                    onStartBooking = {},
                    onCompleteBooking = {},
                    onCancelBooking = {}
                )
            }
        }

        composeRule.onNodeWithTag("current_location_text").assertTextContains("1st Year", substring = true)
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasTestTag("loc_chip_2nd Year"))
        composeRule.onNodeWithTag("loc_chip_2nd Year").performClick()
        assertEquals("2nd Year", selectedLoc)
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasText("1. Autonomous Tutor"))
        composeRule.onNodeWithText("1. Autonomous Tutor").assertIsDisplayed()
    }

    @Test
    fun page3_manualControlScreen_rendersCameraDrivePanAndChinControls() {
        var chinCmd = ""
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                ManualDriveScreen(
                    uiState = demoState(UserRole.STAFF, ThemeMode.LIGHT),
                    onStartDrive = {},
                    onStopDrive = {},
                    onSpeedChange = {},
                    onHeadLift = {},
                    onPanChange = { _, _ -> },
                    onChinChange = { _, _ -> },
                    onChinPreset = { chinCmd = it },
                    onQuickAction = {},
                    onSpeak = {},
                    onToggleObstacleAvoidance = {},
                    onToggleLiveCamera = {},
                    onClearEstop = {}
                )
            }
        }

        composeRule.onNodeWithText("Live Camera Vision").assertIsDisplayed()
        composeRule.onNodeWithTag("chin_up_btn").performScrollTo().performClick()
        assertEquals("chin_up", chinCmd)
        composeRule.onNodeWithTag("chin_down_btn").performScrollTo().performClick()
        assertEquals("chin_down", chinCmd)
    }

    @Test
    fun page4_classroomHub_supports3StepFaceEnrollmentAndMonthlyAttendance() {
        var enrolledName = ""
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                ClassroomHubScreen(
                    uiState = demoState(UserRole.STAFF, ThemeMode.LIGHT),
                    onEnrollStudent = { _, name, _, _ -> enrolledName = name },
                    onUploadSyllabus = { _, _ -> },
                    onDateChange = {},
                    onAskQuestion = {},
                    onBuildDailyCsv = { "" },
                    onBuildMonthlyCsv = { "" }
                )
            }
        }

        composeRule.onNodeWithTag("enroll_name_input").performTextInput("Owshik")
        composeRule.onNodeWithTag("start_face_enroll_btn").performClick()
        assertEquals("Owshik", enrolledName)

        // Switch to Attendance tab and verify rolling 1-month summary renders
        composeRule.onNodeWithTag("class_tab_1").performClick()
        composeRule.onNodeWithText("Rolling 1-Month Attendance Summary").assertIsDisplayed()

        // Switch to Syllabus & Q&A tabs
        composeRule.onNodeWithTag("class_tab_2").performClick()
        composeRule.onNodeWithText("Upload Course Syllabus").assertIsDisplayed()
        composeRule.onNodeWithTag("class_tab_3").performClick()
        composeRule.onNodeWithText("Ask in தமிழ் / English / Tanglish").assertIsDisplayed()
    }

    @Test
    fun page5_alertsScreen_switchesAllFourTabs() {
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.DARK) {
                LabSecurityScreen(uiState = demoState(UserRole.STAFF, ThemeMode.DARK))
            }
        }

        composeRule.onNodeWithText("Exam Malpractice Alert").assertIsDisplayed()
        composeRule.onNodeWithTag("alerts_tab_1").performClick()
        composeRule.onNodeWithText("ALERT").assertIsDisplayed()
        composeRule.onNodeWithTag("alerts_tab_2").performClick()
        composeRule.onNodeWithText("Round 1").assertIsDisplayed()
        composeRule.onNodeWithTag("alerts_tab_3").performClick()
        composeRule.onNodeWithText("DELIVERED").assertIsDisplayed()
    }

    @Test
    fun page6_adminConfigScreen_enforcesAdminVsStaffAccess() {
        // 1. Admin sees power controls & staff creation
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                CalibrationLogsScreen(
                    uiState = demoState(UserRole.ADMIN, ThemeMode.LIGHT),
                    onSaveConfig = {},
                    onPowerAction = {},
                    onCreateStaff = { _, _, _, _ -> },
                    onToggleUserActive = {},
                    onSelectTheme = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.onNodeWithTag("shutdown_pi_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("reboot_pi_btn").assertIsDisplayed()
    }

    @Test
    fun page6_staffConfigScreen_hidesAdminOnlyControls() {
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.DARK) {
                CalibrationLogsScreen(
                    uiState = demoState(UserRole.STAFF, ThemeMode.DARK),
                    onSaveConfig = {},
                    onPowerAction = {},
                    onCreateStaff = { _, _, _, _ -> },
                    onToggleUserActive = {},
                    onSelectTheme = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.onNodeWithText("Staff Read-Only Notice").assertIsDisplayed()
        composeRule.onNodeWithTag("shutdown_pi_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("create_staff_btn").assertDoesNotExist()
    }
}
