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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.theme.CrimsonAlert
import com.classroomrobot.app.ui.theme.DividerLight
import com.classroomrobot.app.ui.theme.OrangeDeep
import com.classroomrobot.app.ui.theme.OrangeLight
import com.classroomrobot.app.ui.theme.OrangePrimary
import com.classroomrobot.app.ui.theme.TextPrimary

@Composable
fun LoginScreen(
    initialConnection: ConnectionConfig,
    loginError: String?,
    onClearError: () -> Unit,
    onSignIn: (
        role: UserRole,
        userId: String,
        password: String,
        demoMode: Boolean,
        url: String,
        token: String
    ) -> Unit
) {
    var selectedRole by remember { mutableStateOf(UserRole.STAFF) }
    var userId by remember { mutableStateOf("staff01") }
    var password by remember { mutableStateOf("staff123") }
    var useDemoMode by remember { mutableStateOf(initialConnection.demoMode) }
    var firebaseUrl by remember { mutableStateOf(initialConnection.firebaseUrl) }
    var authToken by remember { mutableStateOf(initialConnection.authToken) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Glossy Circular Glass Emblem
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(86.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            OrangeLight.copy(alpha = 0.28f),
                            OrangePrimary.copy(alpha = 0.12f)
                        )
                    )
                )
                .border(
                    1.5.dp,
                    Brush.verticalGradient(
                        listOf(Color.White, OrangePrimary.copy(alpha = 0.40f))
                    ),
                    CircleShape
                )
        ) {
            Icon(
                imageVector = Icons.Default.Build,
                contentDescription = null,
                tint = OrangeDeep,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Classroom AI Robot",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Text(
            text = "Staff & HOD Authorized Control Portal",
            style = MaterialTheme.typography.bodyMedium,
            color = OrangeDeep,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(20.dp))

        GlossyCard(
            accentColor = OrangePrimary,
            cornerRadius = 22.dp,
            contentPadding = 18.dp
        ) {
            Text(
                "Select Authorized Role (Staff / HOD Only)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = selectedRole == UserRole.STAFF,
                    onClick = {
                        selectedRole = UserRole.STAFF
                        if (userId == "hod01") {
                            userId = "staff01"
                            password = "staff123"
                        }
                        onClearError()
                    },
                    label = { Text("Staff") },
                    leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = selectedRole == UserRole.HOD,
                    onClick = {
                        selectedRole = UserRole.HOD
                        if (userId == "staff01" || userId == "staff02") {
                            userId = "hod01"
                            password = "hod123"
                        }
                        onClearError()
                    },
                    label = { Text("HOD") },
                    leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = userId,
                onValueChange = {
                    userId = it
                    onClearError()
                },
                label = { Text(if (selectedRole == UserRole.HOD) "HOD ID" else "Staff ID") },
                placeholder = { Text("e.g. staff01 or hod01") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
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
                modifier = Modifier.fillMaxWidth()
            )

            if (!loginError.isNullOrBlank()) {
                Surface(
                    color = CrimsonAlert.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = loginError,
                        color = CrimsonAlert,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            HorizontalDivider(color = DividerLight)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline Demo Mode", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Test robot work, booking, live cam & controls offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = useDemoMode, onCheckedChange = { useDemoMode = it })
            }

            if (!useDemoMode) {
                OutlinedTextField(
                    value = firebaseUrl,
                    onValueChange = { firebaseUrl = it },
                    label = { Text("Firebase RTDB URL") },
                    placeholder = { Text("https://your-project-default-rtdb.firebaseio.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = authToken,
                    onValueChange = { authToken = it },
                    label = { Text("Firebase Auth Token (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            GlossyButton(
                text = "Sign In as ${selectedRole.label}",
                onClick = {
                    onSignIn(selectedRole, userId, password, useDemoMode, firebaseUrl, authToken)
                },
                enabled = (useDemoMode || firebaseUrl.isNotBlank()) && userId.isNotBlank() && password.isNotBlank(),
                gradientColors = listOf(OrangeLight, OrangeDeep),
                contentColor = Color.White,
                icon = Icons.Default.Check,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "Demo credentials — Staff: staff01 / staff123  •  HOD: hod01 / hod123 (Students cannot access)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
