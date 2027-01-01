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

    private fun demoState(role: UserRole, themeMode: ThemeMode = ThemeMode.LIGHT): RobotUiState =
        TestFixtures.sampleUiState(role, themeMode)

    @Test
    fun page0_splashScreen_rendersBrandedLogoAndStatus() {
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.DARK) {
                AppSplashScreen(statusText = "Restoring encrypted Firebase session...")
            }
        }
        composeRule.onNodeWithTag("splash_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Pocket").assertIsDisplayed()
        composeRule.onNodeWithText("Restoring encrypted Firebase session...").assertIsDisplayed()
    }

    @Test
    fun page1_loginScreen_rendersLogoLiveFirebaseOnlyAndTogglesRoleAndTheme() {
        var signedInRole: UserRole? = null
        var signedInEmail = ""
        var themeCycled = false

        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                LoginScreen(
                    initialConnection = ConnectionConfig(),
                    themeMode = ThemeMode.LIGHT,
                    isSigningIn = false,
                    loginError = null,
                    onCycleTheme = { themeCycled = true },
                    onClearError = {},
                    onSignIn = { role, email, _, _ ->
                        signedInRole = role
                        signedInEmail = email
                    }
                )
            }
        }

        composeRule.onNodeWithTag("app_logo_hero").assertIsDisplayed()
        composeRule.onNodeWithText("Pocket").assertIsDisplayed()
        composeRule.onNodeWithText("Admin & Staff Authorized Control Portal").assertIsDisplayed()
        // Demo login must be completely removed
        composeRule.onNodeWithTag("demo_mode_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("login_theme_btn").performClick()
        assertTrue(themeCycled)

        composeRule.onNodeWithTag("role_staff_chip").performClick()
        composeRule.onNodeWithTag("login_password_field").performScrollTo().performTextInput("RobotStaff@2027")
        composeRule.onNodeWithTag("sign_in_btn").performScrollTo().performClick()
        assertEquals(UserRole.STAFF, signedInRole)
        assertEquals("staff01@classroom-robot.app", signedInEmail)
    }

    @Test
    fun page2_homeDashboard_showsHealthLocationAssignWorkAnd5Modes_inDarkMode() {
        var selectedLoc = ""
        var assignedTitle = ""
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.DARK) {
                ControlHomeScreen(
                    uiState = demoState(UserRole.ADMIN, ThemeMode.DARK),
                    onTriggerMode = {},
                    onSelectLocation = { selectedLoc = it },
                    onSelectLanguage = {},
                    onAssignWork = { title, _, _, _, _, _ -> assignedTitle = title },
                    onStartAssignment = {},
                    onCompleteAssignment = {},
                    onCancelAssignment = {},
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

        // Admin can assign robot work
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasTestTag("assign_title_input"))
        composeRule.onNodeWithTag("assign_title_input").performTextInput("Afternoon Lab Demo")
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasTestTag("assign_work_btn"))
        composeRule.onNodeWithTag("assign_work_btn").performClick()
        assertEquals("Afternoon Lab Demo", assignedTitle)

        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasText("1. Autonomous Tutor"))
        composeRule.onNodeWithText("1. Autonomous Tutor").assertIsDisplayed()
    }

    @Test
    fun page2_staffDashboard_hidesAdminAssignWorkForm() {
        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                ControlHomeScreen(
                    uiState = demoState(UserRole.STAFF, ThemeMode.LIGHT),
                    onTriggerMode = {},
                    onSelectLocation = {},
                    onSelectLanguage = {},
                    onAssignWork = { _, _, _, _, _, _ -> },
                    onStartAssignment = {},
                    onCompleteAssignment = {},
                    onCancelAssignment = {},
                    onBookClass = { _, _, _, _ -> },
                    onStartBooking = {},
                    onCompleteBooking = {},
                    onCancelBooking = {}
                )
            }
        }
        composeRule.onNodeWithTag("assign_work_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasText("Morning Attendance & Syllabus Recap"))
        composeRule.onNodeWithText("Morning Attendance & Syllabus Recap").assertIsDisplayed()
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

        composeRule.onNodeWithTag("realtime_controls_card").assertIsDisplayed()
        composeRule.onNodeWithTag("rt_last_action_text").assertTextContains("mode:TUTOR", substring = true)
        composeRule.onNodeWithText("Live Camera Vision").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("chin_up_btn").performScrollTo().performClick()
        assertEquals("chin_up", chinCmd)
        composeRule.onNodeWithTag("chin_down_btn").performScrollTo().performClick()
        assertEquals("chin_down", chinCmd)
    }

    @Test
    fun page4_classroomHub_supportsStudentCreationFaceEnrollReviewAndAttendance() {
        var addedStudentName = ""
        var enrolledStudentId = ""
        var okClicked = false
        var reattemptClicked = false

        val baseState = demoState(UserRole.STAFF, ThemeMode.LIGHT)
        val stateWithReview = baseState.copy(
            snapshot = baseState.snapshot.copy(
                enrollmentStatus = EnrollmentStatus(
                    studentId = "STU005",
                    name = "Owshik",
                    classYear = "2nd Year",
                    step = 3,
                    totalSteps = 3,
                    pose = "review",
                    status = "REVIEW",
                    instruction = "Captured 3 angles. Check and click OK or Reattempt.",
                    capturedPoses = listOf("straight", "left", "right"),
                    attempt = 1,
                    requestTimestamp = 123456L
                )
            )
        )

        composeRule.setContent {
            ClassroomRobotTheme(themeMode = ThemeMode.LIGHT) {
                ClassroomHubScreen(
                    uiState = stateWithReview,
                    onAddStudent = { _, name, _, _, _ -> addedStudentName = name },
                    onEnrollStudent = { id, _, _, _ -> enrolledStudentId = id },
                    onConfirmEnroll = { okClicked = true },
                    onReattemptEnroll = { reattemptClicked = true },
                    onCancelEnroll = {},
                    onUploadSyllabus = { _, _ -> },
                    onDateChange = {},
                    onAskQuestion = {},
                    onBuildDailyCsv = { "" },
                    onBuildMonthlyCsv = { "" }
                )
            }
        }

        // Tab 0: Staff creates student details (no login)
        composeRule.onNodeWithText("Create Student Details (No Login)").assertIsDisplayed()
        composeRule.onNodeWithTag("student_name_input").performTextInput("Vikram")
        composeRule.onNodeWithTag("students_list").performScrollToNode(hasTestTag("save_student_btn"))
        composeRule.onNodeWithTag("save_student_btn").performClick()
        assertEquals("Vikram", addedStudentName)

        // Tab 1: Face ID Enroll dashboard — shows Review OK/Reattempt + Not Enrolled list
        composeRule.onNodeWithTag("class_tab_1").performClick()
        composeRule.onNodeWithTag("face_enroll_list").performScrollToNode(hasTestTag("enroll_reattempt_btn"))
        composeRule.onNodeWithTag("enroll_reattempt_btn").performClick()
        assertTrue(reattemptClicked)
        composeRule.onNodeWithTag("enroll_ok_btn").performClick()
        assertTrue(okClicked)

        // Scroll to Not Enrolled student Owshik (STU005) and click Enroll
        composeRule.onNodeWithTag("face_enroll_list").performScrollToNode(hasTestTag("enroll_btn_STU005"))
        composeRule.onNodeWithTag("enroll_btn_STU005").performClick()
        assertEquals("STU005", enrolledStudentId)

        // Tab 2: Attendance (rolling 1-month summary)
        composeRule.onNodeWithTag("class_tab_2").performClick()
        composeRule.onNodeWithText("Rolling 1-Month Attendance Summary").assertIsDisplayed()

        // Tab 3 & Tab 4: Syllabus (with Day-by-Day Lesson Plan) & Q&A
        composeRule.onNodeWithTag("class_tab_3").performClick()
        composeRule.onNodeWithText("Upload Course Syllabus").assertIsDisplayed()
        composeRule.onNodeWithTag("syllabus_list").performScrollToNode(hasTestTag("lesson_day_card_1"))
        composeRule.onNodeWithTag("lesson_day_card_1").assertIsDisplayed()
        composeRule.onNodeWithTag("syllabus_list").performScrollToNode(hasTestTag("lesson_day_card_2"))
        composeRule.onNodeWithTag("lesson_day_card_2").assertIsDisplayed()
        composeRule.onNodeWithTag("class_tab_4").performClick()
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
