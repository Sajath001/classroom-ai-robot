package com.classroomrobot.app.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.R
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette

@Composable
fun AppSplashScreen(
    statusText: String = "Connecting to Firebase Realtime Database..."
) {
    val p = LocalRobotPalette.current
    val transition = rememberInfiniteTransition(label = "splash_pulse")
    val pulseScale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 32.dp)
            .testTag("splash_screen"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(148.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(p.accent.copy(alpha = 0.14f))
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(116.dp)
                    .shadow(14.dp, RoundedCornerShape(30.dp), ambientColor = p.accent.copy(alpha = 0.40f))
                    .clip(RoundedCornerShape(30.dp))
                    .border(2.5.dp, Color.White.copy(alpha = 0.80f), RoundedCornerShape(30.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_app_logo),
                    contentDescription = "Classroom AI Robot Logo",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Classroom AI Robot",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            color = p.textPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Autonomous 5-in-1 Classroom & Lab Assistant",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = p.accent,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(28.dp))

        LinearProgressIndicator(
            color = p.accent,
            trackColor = p.progressTrack,
            modifier = Modifier
                .width(210.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(50))
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = p.textMuted,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(24.dp))

        StatusPill(
            label = "RASPBERRY PI 5 • FIREBASE RTDB • AES-256",
            color = p.success,
            showDot = true
        )
    }
}
