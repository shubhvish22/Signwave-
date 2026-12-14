package com.example.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.MainActivity
import com.example.R
import com.example.SignWaveApplication
import com.example.security.InputSanitizer
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary
import com.example.ui.theme.ObsidianBackdrop
import com.example.ui.theme.SignVoiceTheme

class CrashRecoveryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val rawExtraReport = runCatching { intent?.getStringExtra(EXTRA_CRASH_REPORT) }.getOrNull()
        val rawReport = rawExtraReport
            ?: getSharedPreferences(SignWaveApplication.CRASH_PREFS, MODE_PRIVATE)
                .getString(SignWaveApplication.KEY_LAST_CRASH, "")
                .orEmpty()
        val report = InputSanitizer.sanitizeMultilineText(rawReport)

        setContent {
            SignVoiceTheme {
                CrashRecoveryContent(
                    report = report,
                    onRestart = {
                        val restartIntent = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        }
                        startActivity(restartIntent)
                        finish()
                    }
                )
            }
        }
    }

    companion object {
        const val EXTRA_CRASH_REPORT = "extra_crash_report"
    }
}

@Composable
private fun CrashRecoveryContent(
    report: String,
    onRestart: () -> Unit
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackdrop)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(GlassCapsuleFill)
                .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(24.dp))
                .padding(20.dp)
        ) {
            Text(
                text = stringResource(R.string.recovery_title),
                style = MaterialTheme.typography.titleLarge,
                color = GlassTextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.recovery_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = GlassTextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (report.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianBackdrop.copy(alpha = 0.72f))
                        .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = report,
                        style = MaterialTheme.typography.labelSmall,
                        color = GlassTextSecondary,
                        modifier = Modifier.testTag("crash_report_text")
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        copyToClipboard(context, report)
                        copied = true
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                ) {
                    Text(
                        text = stringResource(
                            if (copied) R.string.copied_to_clipboard else R.string.recovery_copy
                        ),
                        color = GlassTextPrimary
                    )
                }

                Button(
                    onClick = onRestart,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuroraCyan,
                        contentColor = ObsidianBackdrop
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                ) {
                    Text(text = stringResource(R.string.recovery_restart))
                }
            }
        }
    }
}
