package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.GlassBubbleBackdrop
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary

/**
 * Centered minimal dark frosted-glass Developer / Creator Credit card matching
 * SignWave's translucent camera & glass sheet aesthetic.
 */
@Composable
fun CreatorCreditSection(
    modifier: Modifier = Modifier,
    versionName: String = BuildConfig.VERSION_NAME,
    githubUrl: String = stringResource(R.string.creator_github_url),
    onOpenUrl: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val normalizedUrl = remember(githubUrl) { githubUrl.trim() }
    val hasValidUrl = remember(normalizedUrl) {
        normalizedUrl.startsWith("https://", ignoreCase = true) ||
            normalizedUrl.startsWith("http://", ignoreCase = true)
    }
    val unavailableMessage = stringResource(R.string.creator_github_unavailable)
    val githubCd = stringResource(R.string.creator_github_cd)

    val launchExternalLink: () -> Unit = {
        if (hasValidUrl) {
            if (onOpenUrl != null) {
                onOpenUrl(normalizedUrl)
            } else {
                openExternalUrlSafely(context, normalizedUrl, unavailableMessage)
            }
        }
    }

    val cardShape = RoundedCornerShape(22.dp)
    val baseModifier = modifier
        .fillMaxWidth()
        .clip(cardShape)
        .background(GlassBubbleBackdrop)
        .background(GlassCapsuleFill)
        .border(1.dp, GlassCapsuleBorder, cardShape)
        .testTag("creator_credit_section")

    val interactiveCardModifier = if (hasValidUrl) {
        val interactionSource = remember { MutableInteractionSource() }
        baseModifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = AuroraCyan.copy(alpha = 0.25f)),
            role = Role.Button,
            onClick = launchExternalLink
        )
    } else {
        baseModifier
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = interactiveCardModifier.padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.creator_app_title),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                color = GlassTextPrimary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.testTag("creator_app_version_text")
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(0.5.dp, GlassCapsuleBorder, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("creator_version_pill")
            ) {
                Text(
                    text = stringResource(R.string.creator_version_pill, versionName),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = GlassTextSecondary
                )
            }
        }

        Text(
            text = stringResource(R.string.creator_credit_line),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = AuroraCyan,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("creator_name_text")
        )

        Text(
            text = stringResource(R.string.creator_credit_subtitle),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = GlassTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("creator_subtitle_text")
        )

        if (hasValidUrl) {
            Spacer(modifier = Modifier.height(4.dp))
            val chipInteractionSource = remember { MutableInteractionSource() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(AuroraCyan.copy(alpha = 0.14f))
                    .border(1.dp, AuroraCyan.copy(alpha = 0.42f), CircleShape)
                    .clickable(
                        interactionSource = chipInteractionSource,
                        indication = ripple(color = AuroraCyan.copy(alpha = 0.30f)),
                        onClick = launchExternalLink
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("creator_github_chip")
                    .semantics(mergeDescendants = true) {
                        contentDescription = githubCd
                        role = Role.Button
                    }
            ) {
                Text(
                    text = stringResource(R.string.creator_github_chip),
                    style = MaterialTheme.typography.labelMedium,
                    color = GlassTextPrimary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = AuroraCyan,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

internal fun openExternalUrlSafely(
    context: Context,
    url: String,
    unavailableMessage: String
): Boolean {
    val cleanUrl = url.trim()
    if (cleanUrl.isEmpty()) return false
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, unavailableMessage, Toast.LENGTH_SHORT).show()
        false
    } catch (_: Throwable) {
        Toast.makeText(context, unavailableMessage, Toast.LENGTH_SHORT).show()
        false
    }
}
