package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.model.ThemeMode
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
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
    var firebaseUrl by remember { mutableStateOf(initialConnection.firebaseUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            OutlinedButton(
                onClick = onCycleTheme,
                modifier = Modifier.testTag("login_theme_btn")
            ) {
                Text("Theme: ${themeMode.label}")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(p.accent.copy(alpha = 0.24f), p.accentSoft.copy(alpha = 0.45f))
                    )
                )
                .border(
                    1.5.dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.7f), p.accent.copy(alpha = 0.4f))),
                    CircleShape
                )
        ) {
            Icon(
                imageVector = Icons.Default.Build,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.size(42.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Classroom AI Robot",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = p.textPrimary
        )
        Text(
            text = "Admin & Staff Authorized Control Portal",
            style = MaterialTheme.typography.bodyMedium,
            color = p.accent,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(20.dp))

        GlossyCard(accentColor = p.accent, cornerRadius = 22.dp, contentPadding = 18.dp) {
            Text(
                "Select Authorized Role (Admin / Staff Only)",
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
                        }
                        onClearError()
                    },
                    label = { Text("Staff") },
                    leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f).testTag("role_staff_chip")
                )
            }

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    onClearError()
                },
                label = { Text(if (selectedRole == UserRole.ADMIN) "Admin Email" else "Staff Email") },
                placeholder = { Text("name@college.edu") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("login_email_field")
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    onClearError()
                },
                label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("login_password_field")
            )

            if (!loginError.isNullOrBlank()) {
                Surface(
                    color = p.error.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("login_error_box")
                ) {
                    Text(
                        text = loginError,
                        color = p.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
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
                        "Test all robot screens & controls offline without Firebase",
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
                    modifier = Modifier.fillMaxWidth()
                )
            }

            GlossyButton(
                text = if (isSigningIn) "Verifying..." else "Sign In as ${selectedRole.label}",
                onClick = { onSignIn(selectedRole, email, password, useDemoMode, firebaseUrl) },
                enabled = !isSigningIn && email.isNotBlank() && password.isNotBlank() && (useDemoMode || firebaseUrl.isNotBlank()),
                icon = Icons.Default.Check,
                modifier = Modifier.fillMaxWidth().testTag("sign_in_btn")
            )

            Text(
                text = if (useDemoMode) {
                    "Demo — Admin: admin@classroom-robot.app / Admin@123 • Staff: staff01@classroom-robot.app / Staff@123"
                } else {
                    "Secured by Firebase Auth + RTDB Role Rules. No public student registration."
                },
                style = MaterialTheme.typography.labelSmall,
                color = p.textMuted
            )
        }
    }
}
