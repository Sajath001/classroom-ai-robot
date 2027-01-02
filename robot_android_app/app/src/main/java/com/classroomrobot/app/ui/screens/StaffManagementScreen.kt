package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.ManagedUser
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.EmptyStateCard
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun StaffManagementScreen(
    uiState: RobotUiState,
    onCreateStaff: (email: String, password: String, name: String, department: String) -> Unit,
    onToggleUserActive: (ManagedUser) -> Unit,
    onSyncStaffDirectory: () -> Unit
) {
    val p = LocalRobotPalette.current
    val haptics = LocalHapticFeedback.current
    val isAdmin = uiState.userRole == UserRole.ADMIN

    var newStaffName by remember { mutableStateOf("") }
    var newStaffEmail by remember { mutableStateOf("") }
    var newStaffDept by remember { mutableStateOf("ECE") }
    var newStaffPass by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var roleFilter by remember { mutableStateOf("ALL") }

    val users = uiState.snapshot.managedUsers
    val activeStaffCount = users.count { it.role == "staff" && it.active }
    val filteredUsers = remember(users, searchQuery, roleFilter) {
        val q = searchQuery.trim().lowercase()
        users.filter { u ->
            val matchRole = roleFilter == "ALL" || u.role.equals(roleFilter, ignoreCase = true)
            val matchQ = q.isBlank() ||
                u.name.lowercase().contains(q) ||
                u.email.lowercase().contains(q) ||
                u.department.lowercase().contains(q)
            matchRole && matchQ
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("staff_management_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Staff Account Management",
                subtitle = "Create, enable/disable, and sync authorized Staff logins"
            )
            GlossyCard(accentColor = p.success, contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Account Overview", fontWeight = FontWeight.Bold, color = p.textPrimary)
                    StatusPill("${users.size} TOTAL", p.accent)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("Active Staff: $activeStaffCount", p.success, showDot = true)
                    StatusPill("Admins: ${users.count { it.role == "admin" }}", p.accentDeep)
                }
                if (isAdmin) {
                    OutlinedButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSyncStaffDirectory()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync Readable /staff_directory in Firebase")
                    }
                }
            }
        }

        if (!isAdmin) {
            item {
                GlossyCard(accentColor = p.warning) {
                    Text("Admin-Only Access", fontWeight = FontWeight.Bold, color = p.warning)
                    Text(
                        "Only Admin accounts can create new Staff logins, enable/disable accounts, or sync the Firebase staff directory.",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted
                    )
                }
            }
        } else {
            // Create Staff Form
            item {
                SectionHeader(
                    title = "Create New Staff Account",
                    subtitle = "Generates live Firebase Auth login + /users & /staff_directory entries"
                )
                GlossyCard(accentColor = p.accent) {
                    OutlinedTextField(
                        value = newStaffName,
                        onValueChange = { newStaffName = it },
                        label = { Text("Staff Full Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newStaffEmail,
                            onValueChange = { newStaffEmail = it },
                            label = { Text("Staff Email") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = newStaffDept,
                            onValueChange = { newStaffDept = it },
                            label = { Text("Dept") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    OutlinedTextField(
                        value = newStaffPass,
                        onValueChange = { newStaffPass = it },
                        label = { Text("Initial Password (8+ chars)") },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                Text(if (passwordVisible) "Hide" else "Show", color = p.accent, fontWeight = FontWeight.SemiBold)
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlossyButton(
                        text = "Create Staff Account",
                        icon = Icons.Default.Person,
                        enabled = newStaffEmail.isNotBlank() && newStaffPass.length >= 8 && newStaffName.isNotBlank(),
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCreateStaff(newStaffEmail, newStaffPass, newStaffName, newStaffDept)
                            newStaffEmail = ""
                            newStaffPass = ""
                            newStaffName = ""
                        },
                        modifier = Modifier.fillMaxWidth().testTag("create_staff_btn")
                    )
                }
            }

            // Directory Search + Filter
            item {
                SectionHeader(
                    title = "Authorized Users (${filteredUsers.size})",
                    subtitle = "Toggle switch to enable or suspend a Staff login instantly"
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search name, email, or department") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    listOf("ALL", "ADMIN", "STAFF", "ROBOT").forEach { rf ->
                        FilterChip(
                            selected = roleFilter == rf,
                            onClick = { roleFilter = rf },
                            label = { Text(rf) }
                        )
                    }
                }
            }

            if (filteredUsers.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Person,
                        title = "No Matching Accounts",
                        subtitle = "Create a Staff account above or clear your search filter."
                    )
                }
            } else {
                items(filteredUsers, key = { it.uid }) { u ->
                    val roleColor = when (u.role.lowercase()) {
                        "admin" -> p.accent
                        "staff" -> p.success
                        else -> p.accentDeep
                    }
                    GlossyCard(accentColor = roleColor, cornerRadius = 16.dp, contentPadding = 14.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(u.name.ifBlank { u.email }, fontWeight = FontWeight.Bold, color = p.textPrimary)
                                    StatusPill(u.role.uppercase(), roleColor)
                                }
                                Text(
                                    "${u.email}${if (u.department.isNotBlank()) " • ${u.department}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.textMuted
                                )
                            }
                            if (u.role == "staff") {
                                Switch(
                                    checked = u.active,
                                    onCheckedChange = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleUserActive(u)
                                    }
                                )
                            } else {
                                StatusPill(if (u.active) "ACTIVE" else "OFF", if (u.active) p.success else p.error)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(100.dp)) }
    }
}
