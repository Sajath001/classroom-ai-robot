package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.R
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.model.ThemeMode
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette

@Composable
fun LoginScreen(
    initialConnection: ConnectionConfig,
    themeMode: ThemeMode,
    isSigningIn: Boolean,
    loginError: String?,
    loginInfo: String? = null,
    onCycleTheme: () -> Unit,
    onClearError: () -> Unit,
    onForgotPassword: (String) -> Unit = {},
    onSignIn: (
        role: UserRole,
        email: String,
        password: String,
        url: String
    ) -> Unit
) {
    val p = LocalRobotPalette.current
    var selectedRole by remember { mutableStateOf(UserRole.ADMIN) }
    var email by remember { mutableStateOf("sajathbw@gmail.com") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var firebaseUrl by remember { mutableStateOf(initialConnection.firebaseUrl) }
    var showServerUrl by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(label = "AES-256 • RBAC", color = p.success, showDot = true)
            OutlinedButton(
                onClick = onCycleTheme,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.testTag("login_theme_btn")
            ) {
                Text("Theme: ${themeMode.label}", style = MaterialTheme.typography.labelMedium)
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(98.dp)
                .shadow(10.dp, RoundedCornerShape(26.dp), ambientColor = p.accent.copy(alpha = 0.35f))
                .clip(RoundedCornerShape(26.dp))
                .border(2.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(26.dp))
                .testTag("app_logo_hero")
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_app_logo),
                contentDescription = "Classroom AI Robot Logo",
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Classroom AI Robot",
            style = MaterialTheme.typography.headlineMedium,
            color = p.textPrimary
        )
        Text(
            text = "Admin & Staff Authorized Control Portal",
            style = MaterialTheme.typography.bodyMedium,
            color = p.accent,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(22.dp))

        GlossyCard(accentColor = p.accent, cornerRadius = 24.dp, contentPadding = 20.dp) {
            Text(
                "Authorized Role (Admin / Staff Only)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = p.textPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = selectedRole == UserRole.ADMIN,
                    onClick = {
                        selectedRole = UserRole.ADMIN
                        if (email.isBlank() || email == "staff01@classroom-robot.app") {
                            email = "sajathbw@gmail.com"
                        }
                        onClearError()
                    },
                    label = { Text("Admin") },
                    leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f).testTag("role_admin_chip")
                )
                FilterChip(
                    selected = selectedRole == UserRole.STAFF,
                    onClick = {
                        selectedRole = UserRole.STAFF
                        if (email.isBlank() || email == "sajathbw@gmail.com") {
                            email = "staff01@classroom-robot.app"
                        }
                        onClearError()
                    },
                    label = { Text("Staff") },
                    leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f).testTag("role_staff_chip")
                )
            }

            Text(
                text = if (selectedRole == UserRole.ADMIN) {
                    "Full control: Robot modes, calibration, Pi 5 power, and Staff accounts."
                } else {
                    "Classroom control: Robot modes, bookings, Face ID scan, and Attendance."
                },
                style = MaterialTheme.typography.bodySmall,
                color = p.textMuted
            )

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    onClearError()
                },
                label = { Text(if (selectedRole == UserRole.ADMIN) "Admin Email" else "Staff Email") },
                placeholder = { Text("name@college.edu") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("login_email_field")
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    onClearError()
                },
                label = { Text("Password") },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { passwordVisible = !passwordVisible }) {
                        Text(
                            if (passwordVisible) "Hide" else "Show",
                            style = MaterialTheme.typography.labelMedium,
                            color = p.accent
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("login_password_field")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Connected: classroom-ai-robot-saj01",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.success,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = { onForgotPassword(email) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("forgot_password_btn")
                ) {
                    Text("Forgot Password?", style = MaterialTheme.typography.labelMedium, color = p.accent)
                }
            }

            if (!loginInfo.isNullOrBlank()) {
                Surface(
                    color = p.success.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("login_info_box")
                ) {
                    Text(
                        text = loginInfo,
                        color = p.success,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!loginError.isNullOrBlank()) {
                Surface(
                    color = p.error.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("login_error_box")
                ) {
                    Text(
                        text = loginError,
                        color = p.error,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            GlossyButton(
                text = if (isSigningIn) "Authenticating..." else "Sign In",
                onClick = { onSignIn(selectedRole, email, password, firebaseUrl) },
                enabled = email.isNotBlank() && password.isNotBlank() && firebaseUrl.isNotBlank(),
                loading = isSigningIn,
                icon = Icons.Default.Check,
                modifier = Modifier.fillMaxWidth().testTag("sign_in_btn")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live Firebase Auth + RBAC (No Student Access)",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.textMuted
                )
                TextButton(
                    onClick = { showServerUrl = !showServerUrl },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        if (showServerUrl) "Hide Server" else "Server URL",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.accent
                    )
                }
            }

            if (showServerUrl) {
                OutlinedTextField(
                    value = firebaseUrl,
                    onValueChange = { firebaseUrl = it },
                    label = { Text("Firebase RTDB HTTPS URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("firebase_url_field")
                )
            }
        }
    }
}
