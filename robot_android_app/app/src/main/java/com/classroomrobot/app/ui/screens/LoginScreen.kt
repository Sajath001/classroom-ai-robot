package com.classroomrobot.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.R
import com.classroomrobot.app.data.ConnectionConfig
import com.classroomrobot.app.model.ThemeMode
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.floatingShadow
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
    val isDark = p.isDark

    var selectedRole by remember { mutableStateOf(UserRole.ADMIN) }
    var email by remember { mutableStateOf("sajathbw@gmail.com") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    // Exact colors matched from user's Pocket Login design mockup (with clean Dark Mode counterpart)
    val bgBrush = if (isDark) {
        Brush.verticalGradient(listOf(Color(0xFF1A1614), Color(0xFF141312), Color(0xFF1B1512)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFFFE9DB), Color(0xFFFFF6EF), Color(0xFFFDF1E4)))
    }
    val cardBg = if (isDark) Color(0xFF211E1B) else Color(0xFFFFFFFF)
    val cardBorder = if (isDark) Color(0xFF5A3C2D) else Color(0xFFFBC0A2)
    val titleColor = if (isDark) Color(0xFFEDE0DB) else Color(0xFF1A1A1A)
    val subtitleColor = if (isDark) Color(0xFFFFA97A) else Color(0xFFD16A3E)
    val descColor = if (isDark) Color(0xFFB8A99F) else Color(0xFF3E3B39)
    val inputBg = if (isDark) Color(0xFF2B2724) else Color(0xFFF1F4F8)
    val inputBorder = if (isDark) Color(0xFF504943) else Color(0xFFAAB3BE)
    val linkColor = if (isDark) Color(0xFFFFA97A) else Color(0xFFC85A26)
    val themeBtnBg = if (isDark) Color(0xFF2C231E) else Color(0xFFFFF3EB)
    val themeBtnBorder = if (isDark) Color(0xFF6B4735) else Color(0xFFF6C2A3)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top-right Sun Theme Toggle Button (matches mockup)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 56.dp, height = 44.dp)
                        .floatingShadow(
                            color = if (isDark) Color(0x99000000) else Color(0x48C25A28),
                            cornerRadius = 22.dp,
                            blurRadius = 14.dp,
                            offsetY = 7.dp
                        )
                        .shadow(
                            elevation = 6.dp,
                            shape = RoundedCornerShape(22.dp),
                            ambientColor = Color(0x38EA580C),
                            spotColor = Color(0x48EA580C)
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.verticalGradient(
                                if (isDark) listOf(Color(0xFF362A24), themeBtnBg)
                                else listOf(Color(0xFFFFFFFF), themeBtnBg)
                            )
                        )
                        .border(1.5.dp, themeBtnBorder, RoundedCornerShape(22.dp))
                        .clickable(onClick = onCycleTheme)
                        .testTag("login_theme_btn")
                ) {
                    SunIcon(
                        color = if (isDark) Color(0xFFFFB77C) else Color(0xFFE57A44),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Pocket Robot Hero Logo Card (exact user robot image on peach-coral rounded square)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(112.dp)
                    .floatingShadow(
                        color = if (isDark) Color(0x88000000) else Color(0x55E06838),
                        cornerRadius = 28.dp,
                        blurRadius = 22.dp,
                        offsetY = 12.dp,
                        layers = 8
                    )
                    .shadow(
                        elevation = 12.dp,
                        shape = RoundedCornerShape(28.dp),
                        ambientColor = Color(0x48EF7953),
                        spotColor = Color(0x55EF7953)
                    )
                    .clip(RoundedCornerShape(28.dp))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = if (isDark) 0.25f else 0.70f),
                        shape = RoundedCornerShape(28.dp)
                    )
                    .testTag("app_logo_hero")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.pocket_robot_logo),
                    contentDescription = "Pocket Robot Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Pocket",
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                color = titleColor
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Admin & Staff Authorized Control Portal",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = subtitleColor,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Main Crisp White Card with Warm Peach Border & Rich Floating 3D Popup Shadow
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .floatingShadow(
                        color = if (isDark) Color(0xAA000000) else Color(0x44B55828),
                        cornerRadius = 28.dp,
                        blurRadius = 26.dp,
                        offsetY = 14.dp,
                        spread = 1.dp,
                        layers = 8
                    )
                    .shadow(
                        elevation = if (isDark) 12.dp else 10.dp,
                        shape = RoundedCornerShape(28.dp),
                        ambientColor = if (isDark) Color(0x88000000) else Color(0x38C25A28),
                        spotColor = if (isDark) Color(0x55EA7B2D) else Color(0x44EF7953)
                    )
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            if (isDark) listOf(Color(0xFF282420), cardBg)
                            else listOf(Color(0xFFFFFFFF), Color(0xFFFFFCFA))
                        )
                    )
                    .border(2.dp, cardBorder, RoundedCornerShape(28.dp))
                    .padding(horizontal = 20.dp, vertical = 22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Authorized Role (Admin / Staff Only)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleColor
                    )

                    // Role Selector Pills (matches mockup gradient Admin / soft slate Staff)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RoleTogglePill(
                            label = "Admin",
                            icon = Icons.Default.Star,
                            selected = selectedRole == UserRole.ADMIN,
                            isDark = isDark,
                            onClick = {
                                selectedRole = UserRole.ADMIN
                                if (email.isBlank() || email == "staff01@classroom-robot.app") {
                                    email = "sajathbw@gmail.com"
                                }
                                onClearError()
                            },
                            modifier = Modifier.weight(1f).testTag("role_admin_chip")
                        )
                        RoleTogglePill(
                            label = "Staff",
                            icon = Icons.Default.Person,
                            selected = selectedRole == UserRole.STAFF,
                            isDark = isDark,
                            onClick = {
                                selectedRole = UserRole.STAFF
                                if (email.isBlank() || email == "sajathbw@gmail.com") {
                                    email = "staff01@classroom-robot.app"
                                }
                                onClearError()
                            },
                            modifier = Modifier.weight(1f).testTag("role_staff_chip")
                        )
                    }

                    Text(
                        text = if (selectedRole == UserRole.ADMIN) {
                            "Full control: Robot modes, calibration, Pi 5 power, and Staff accounts."
                        } else {
                            "Classroom control: Robot modes, bookings, Face ID scan, and Attendance."
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = descColor
                    )

                    // Email Field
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
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = inputBg,
                            unfocusedContainerColor = inputBg,
                            focusedBorderColor = Color(0xFFEF7953),
                            unfocusedBorderColor = inputBorder,
                            focusedLabelColor = linkColor,
                            unfocusedLabelColor = if (isDark) Color(0xFFB8A99F) else Color(0xFF5A626D),
                            focusedTextColor = titleColor,
                            unfocusedTextColor = titleColor
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("login_email_field")
                    )

                    // Password Field with right-aligned burnt-orange Show/Hide
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            onClearError()
                        },
                        label = { Text("Password") },
                        placeholder = { Text("Password") },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                Text(
                                    text = if (passwordVisible) "Hide" else "Show",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = linkColor
                                )
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = inputBg,
                            unfocusedContainerColor = inputBg,
                            focusedBorderColor = Color(0xFFEF7953),
                            unfocusedBorderColor = inputBorder,
                            focusedLabelColor = linkColor,
                            unfocusedLabelColor = if (isDark) Color(0xFFB8A99F) else Color(0xFF5A626D),
                            focusedTextColor = titleColor,
                            unfocusedTextColor = titleColor
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("login_password_field")
                    )

                    // Right-aligned Forgot Password link
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { onForgotPassword(email) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("forgot_password_btn")
                        ) {
                            Text(
                                text = "Forgot Password?",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = linkColor
                            )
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

                    // Peach-Coral Gradient Sign In Button (matches mockup exactly)
                    PocketSignInButton(
                        text = if (isSigningIn) "Signing In..." else "Sign In",
                        enabled = email.isNotBlank() && password.isNotBlank() && initialConnection.firebaseUrl.isNotBlank(),
                        loading = isSigningIn,
                        onClick = { onSignIn(selectedRole, email, password, initialConnection.firebaseUrl) },
                        modifier = Modifier.fillMaxWidth().testTag("sign_in_btn")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun RoleTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "role_pill_scale"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> Color.White
            isDark -> Color(0xFFB8A99F)
            else -> Color(0xFF5D6570)
        },
        label = "role_pill_color"
    )
    val shape = RoundedCornerShape(12.dp)

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .scale(scale)
            .height(44.dp)
            .then(
                if (selected) {
                    Modifier
                        .floatingShadow(
                            color = Color(0x5AE8683A),
                            cornerRadius = 12.dp,
                            blurRadius = 12.dp,
                            offsetY = 6.dp
                        )
                        .shadow(6.dp, shape, spotColor = Color(0x66F87851))
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFFF87851), Color(0xFFFB9C62))),
                            shape
                        )
                        .background(
                            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent)),
                            shape
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.62f), shape)
                } else {
                    Modifier
                        .floatingShadow(
                            color = if (isDark) Color(0x44000000) else Color(0x1E4A5568),
                            cornerRadius = 12.dp,
                            blurRadius = 6.dp,
                            offsetY = 3.dp,
                            layers = 4
                        )
                        .background(if (isDark) Color(0xFF2B2724) else Color(0xFFEFF2F7), shape)
                        .border(1.dp, if (isDark) Color(0xFF4A433D) else Color(0xFFCDD4DD), shape)
                }
            )
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = if (selected) Color.White.copy(alpha = 0.3f) else Color(0x33EA580C)),
                onClick = onClick
            )
            .padding(horizontal = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                color = contentColor,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PocketSignInButton(
    text: String,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()
    val active = enabled && !loading

    val scale by animateFloatAsState(
        targetValue = when {
            !active -> 1f
            isPressed -> 0.97f
            isHovered -> 1.015f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "signin_scale"
    )
    val shape = RoundedCornerShape(16.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .scale(scale)
            .height(54.dp)
            .then(
                if (active) {
                    Modifier.floatingShadow(
                        color = Color(0x5CE06838),
                        cornerRadius = 16.dp,
                        blurRadius = 16.dp,
                        offsetY = if (isPressed) 3.dp else 9.dp
                    )
                } else {
                    Modifier.floatingShadow(
                        color = Color(0x38E06838),
                        cornerRadius = 16.dp,
                        blurRadius = 12.dp,
                        offsetY = 6.dp
                    )
                }
            )
            .shadow(
                elevation = if (active) (if (isPressed) 2.dp else 8.dp) else 4.dp,
                shape = shape,
                ambientColor = Color(0x48EF7953),
                spotColor = Color(0x66F87851)
            )
            .clip(shape)
            .alpha(if (active) 1f else 0.90f)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFFFF966B), Color(0xFFFEAE81), Color(0xFFFF9A6E))
                )
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)
                )
            )
            .border(1.2.dp, Color.White.copy(alpha = 0.55f), shape)
            .hoverable(interactionSource, enabled = active)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.35f)),
                enabled = active,
                onClick = onClick
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SunIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.22f
        val rStart = size.minDimension * 0.33f
        val rEnd = size.minDimension * 0.45f
        val sw = size.minDimension * 0.085f
        drawCircle(color = color, radius = r, center = c, style = Stroke(width = sw))
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val sx = c.x + (cos(angle) * rStart).toFloat()
            val sy = c.y + (sin(angle) * rStart).toFloat()
            val ex = c.x + (cos(angle) * rEnd).toFloat()
            val ey = c.y + (sin(angle) * rEnd).toFloat()
            drawLine(color = color, start = Offset(sx, sy), end = Offset(ex, ey), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}
