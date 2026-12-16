package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.theme.CyanAccent
import com.classroomrobot.app.ui.theme.EmeraldOk

@Composable
fun LoginScreen(
    initialConnection: ConnectionConfig,
    onSignIn: (role: UserRole, demoMode: Boolean, url: String, token: String) -> Unit
) {
    var selectedRole by remember { mutableStateOf(UserRole.TEACHER) }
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
        Icon(
            imageVector = Icons.Default.Build,
            contentDescription = null,
            tint = CyanAccent,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Classroom AI Robot",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Raspberry Pi 5 • தமிழ் + English • 5-in-1 Assistant",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Select Role", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = selectedRole == UserRole.TEACHER,
                        onClick = { selectedRole = UserRole.TEACHER },
                        label = { Text("Teacher / Admin") },
                        leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(18.dp)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedRole == UserRole.STUDENT,
                        onClick = { selectedRole = UserRole.STUDENT },
                        label = { Text("Student View") },
                        leadingIcon = { Icon(Icons.Default.Face, null, Modifier.size(18.dp)) },
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Offline Demo Mode", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Test all screens & Tamil/EN AI without Firebase",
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

                Button(
                    onClick = { onSignIn(selectedRole, useDemoMode, firebaseUrl, authToken) },
                    enabled = useDemoMode || firebaseUrl.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk)
                ) {
                    Text(
                        text = if (useDemoMode) "Launch in Demo Mode" else "Connect to Robot",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
