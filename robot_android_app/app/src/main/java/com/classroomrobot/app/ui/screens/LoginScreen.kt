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
    onCycleTheme: () -> Unit,
    onClearError: () -> Unit,
    onSignIn: (
        role: UserRole,
        email: String,
        password: String,
        demoMode: Boolean,
        url: String
    ) -> Unit
) {
    val p = LocalRobotPalette.current
    var selectedRole by remember { mutableStateOf(UserRole.ADMIN) }
    var useDemoMode by remember { mutableStateOf(initialConnection.demoMode) }
    var email by remember { mutableStateOf(if (initialConnection.demoMode) "admin@classroom-robot.app" else "sajathbw@gmail.com") }
    var password by remember { mutableStateOf(if (initialConnection.demoMode) "Admin@123" else "") }
    var passwordVisible by remember { mutableStateOf(false) }
    var firebaseUrl by remember { mutableStateOf(initialConnection.firebaseUrl) }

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
                        if (useDemoMode) {
                            email = "admin@classroom-robot.app"
                            password = "Admin@123"
                        } else if (email.isBlank() || email == "staff01@classroom-robot.app") {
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
                        if (useDemoMode) {
                            email = "staff01@classroom-robot.app"
                            password = "Staff@123"
                        } else if (email.isBlank() || email == "sajathbw@gmail.com") {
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

            HorizontalDivider(color = p.divider)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline Demo Mode", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                    Text(
                        "Preview all 6 screens & controls offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted
                    )
                }
                Switch(
                    checked = useDemoMode,
                    onCheckedChange = { checked ->
                        useDemoMode = checked
                        if (checked) {
                            email = if (selectedRole == UserRole.ADMIN) "admin@classroom-robot.app" else "staff01@classroom-robot.app"
                            password = if (selectedRole == UserRole.ADMIN) "Admin@123" else "Staff@123"
                        } else {
                            password = ""
                        }
                        onClearError()
                    },
                    modifier = Modifier.testTag("demo_mode_switch")
                )
            }

            if (!useDemoMode) {
                OutlinedTextField(
                    value = firebaseUrl,
                    onValueChange = { firebaseUrl = it },
                    label = { Text("Firebase RTDB HTTPS URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            GlossyButton(
                text = if (isSigningIn) "Authenticating..." else "Sign In as ${selectedRole.label}",
                onClick = { onSignIn(selectedRole, email, password, useDemoMode, firebaseUrl) },
                enabled = email.isNotBlank() && password.isNotBlank() && (useDemoMode || firebaseUrl.isNotBlank()),
                loading = isSigningIn,
                icon = Icons.Default.Check,
                modifier = Modifier.fillMaxWidth().testTag("sign_in_btn")
            )

            Text(
                text = if (useDemoMode) {
                    "Demo — Admin: admin@classroom-robot.app / Admin@123 • Staff: staff01@classroom-robot.app / Staff@123"
                } else {
                    "Protected by Firebase Auth + Server RBAC Rules. Students cannot access."
                },
                style = MaterialTheme.typography.labelSmall,
                color = p.textMuted
            )
        }
    }
}
